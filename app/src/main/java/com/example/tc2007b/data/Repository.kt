package com.example.tc2007b.data

import com.example.tc2007b.model.User
import com.example.tc2007b.model.Worker
import com.example.tc2007b.model.role
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

// Turno o sala para elegir en pantalla
data class Option(val id: Int, val name: String, val start: String = "")

// Lo que la coordinadora necesita para trabajar en su estancia
data class ResidenceData(
    val name: String,
    val workers: List<Worker>,
    val shifts: List<Option>,
    val rooms: List<Option>,
)

// Acceso a la API. Convierte las respuestas JSON a los modelos que usan las pantallas
object Repository {
    private val zona = ZoneId.of("America/Monterrey")
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

    fun hoy(): String = LocalDate.now(zona).toString()

    fun ahora(): String = LocalTime.now(zona).format(hhmm)

    // RF-01: inicia sesion y guarda el token en memoria
    suspend fun login(correo: String, password: String): User {
        val body = JSONObject().put("correo", correo.trim()).put("password", password)
        val res = JSONObject(ApiClient.post("/login", body))
        ApiClient.token = res.getString("access_token")
        val rol = if (res.getString("rol") == "DIRECCION") role.direccion else role.coordinacion
        val estanciaId = res.optInt("estancia_id", 0)
        val nombre = res.optString("nombre", correo.substringBefore('@'))
        val estancia =
            if (rol == role.coordinacion) {
                ApiClient.getObject("/estancias/$estanciaId").getString("nombre")
            } else ""
        return User(0, nombre.substringBefore(' '), "", estancia, estanciaId, rol)
    }

    // Cierra la sesion: borra el token (no queda nada guardado en el telefono)
    fun logout() {
        ApiClient.token = null
    }

    // Personal de una estancia con su horario y su asistencia de hoy
    suspend fun residence(estanciaId: Int, nombre: String? = null): ResidenceData {
        val fecha = hoy()
        val name = nombre ?: ApiClient.getObject("/estancias/$estanciaId").getString("nombre")
        val personal = ApiClient.getArray("/personal/estancia/$estanciaId")
        val horarios = ApiClient.getArray("/horarios/estancia/$estanciaId?fecha=$fecha")
        val asistencia = ApiClient.getArray("/asistencia/estancia/$estanciaId?fecha=$fecha")
        val turnos = ApiClient.getArray("/turnos")
        val salas = ApiClient.getArray("/sala/$estanciaId")
        val shifts =
            objetos(turnos).map {
                Option(
                    it.getInt("id"),
                    "${it.getString("nombre")} ${hora(it, "hora_inicio")}–${hora(it, "hora_fin")}",
                    hora(it, "hora_inicio") ?: "",
                )
            }
        val rooms = objetos(salas).map { Option(it.getInt("id"), it.getString("nombre")) }
        val porPersonaHorario = objetos(horarios).associateBy { it.getInt("id_personal") }
        val porPersonaAsistencia = objetos(asistencia).associateBy { it.getInt("id_personal") }
        val workers =
            objetos(personal).map { p ->
                val id = p.getInt("id")
                val h = porPersonaHorario[id]
                val a = porPersonaAsistencia[id]
                Worker(
                    id = id,
                    name = p.getString("nombre"),
                    type = tipoTexto(p.getString("tipo")),
                    residence = name,
                    start = h?.let { hora(it, "hora_inicio") } ?: "--:--",
                    end = h?.let { hora(it, "hora_fin") } ?: "--:--",
                    entry = a?.let { hora(it, "hora_entrada") },
                    exit = a?.let { hora(it, "hora_salida") },
                    active = p.optString("estatus") == "ACTIVO",
                    residenceId = estanciaId,
                    shiftId = h?.optInt("id_turno") ?: a?.optInt("id_turno"),
                    roomId = h?.optInt("id_sala") ?: a?.optInt("id_sala"),
                    room = rooms.firstOrNull { it.id == (h?.optInt("id_sala") ?: a?.optInt("id_sala")) }?.name,
                    attendanceId = a?.getInt("id"),
                    late = a?.optString("estatus") == "RETARDO",
                )
            }
        return ResidenceData(name, workers, shifts, rooms)
    }

    // RF-07: Direccion ve el personal y la asistencia de hoy de todas las estancias
    suspend fun allResidences(): List<Worker> =
        objetos(ApiClient.getArray("/estancias")).flatMap {
            residence(it.getInt("id"), it.getString("nombre")).workers
        }

    // RF-02: alta de personal (solo nombre y tipo, RNF-11)
    suspend fun addWorker(estanciaId: Int, nombre: String, tipo: String) {
        val body =
            JSONObject()
                .put("estancia_id", estanciaId)
                .put("nombre", nombre.trim())
                .put("tipo", tipoApi(tipo))
        ApiClient.post("/personal", body)
    }

    // RF-03: arma el registro de entrada. Si la persona no tiene horario hoy se le asignará el
    // turno y la sala elegidos
    fun entryRecord(worker: Worker, shift: Option, roomId: Int, hora: String) =
        PendingRecord(
            key = java.util.UUID.randomUUID().toString(),
            estanciaId = worker.residenceId,
            isEntry = true,
            workerId = worker.id,
            workerName = worker.name,
            shiftId = shift.id,
            roomId = roomId,
            fecha = hoy(),
            hora = hora,
            needsSchedule = worker.shiftId == null || worker.roomId == null,
            late = shift.start.isNotEmpty() && hora > shift.start,
        )

    // RF-03: arma el registro de salida de una persona que ya tiene entrada
    fun exitRecord(worker: Worker, hora: String) =
        PendingRecord(
            key = java.util.UUID.randomUUID().toString(),
            estanciaId = worker.residenceId,
            isEntry = false,
            workerId = worker.id,
            workerName = worker.name,
            shiftId = worker.shiftId ?: 0,
            roomId = worker.roomId ?: 0,
            fecha = hoy(),
            hora = hora,
            attendanceId = worker.attendanceId,
        )

    // Envía un registro a la API. Un 409 (ya existe) cuenta como enviado: así un reintento al
    // recuperar la conexión nunca duplica la asistencia (RF-08)
    suspend fun send(r: PendingRecord) {
        if (r.isEntry) {
            if (r.needsSchedule) {
                val horario =
                    JSONObject()
                        .put("id_personal", r.workerId)
                        .put("id_turno", r.shiftId)
                        .put("id_sala", r.roomId)
                        .put("fecha", r.fecha)
                ignoreConflict { ApiClient.post("/horarios", horario) }
            }
            val body =
                JSONObject()
                    .put("id_personal", r.workerId)
                    .put("id_turno", r.shiftId)
                    .put("id_sala", r.roomId)
                    .put("fecha", r.fecha)
                    .put("hora_entrada", r.hora)
                    .put("estatus", if (r.late) "RETARDO" else "PRESENTE")
            ignoreConflict { ApiClient.post("/asistencia", body) }
        } else {
            // Si la entrada también se capturó sin internet, el id se busca al sincronizar
            val id = r.attendanceId ?: findAttendance(r)
            ignoreConflict {
                ApiClient.put("/asistencia/$id/salida", JSONObject().put("hora_salida", r.hora))
            }
        }
    }

    // Envía en orden los pendientes de la estancia. Se detiene si vuelve a fallar la red.
    // Regresa los mensajes de los registros que la API rechazó (y que ya no se reintentan)
    suspend fun sync(estanciaId: Int): List<String> {
        val rechazados = mutableListOf<String>()
        for (r in PendingQueue.forResidence(estanciaId)) {
            try {
                send(r)
                PendingQueue.remove(r.key)
            } catch (e: ApiException) {
                if (e.code == 401) throw e
                PendingQueue.remove(r.key)
                rechazados.add("${r.workerName}: ${e.message}")
            }
        }
        return rechazados
    }

    private suspend fun findAttendance(r: PendingRecord): Int {
        val lista = objetos(ApiClient.getArray("/asistencia/estancia/${r.estanciaId}?fecha=${r.fecha}"))
        val a =
            lista.firstOrNull { it.getInt("id_personal") == r.workerId && it.getInt("id_turno") == r.shiftId }
                ?: lista.firstOrNull { it.getInt("id_personal") == r.workerId }
                ?: throw ApiException(404, "No se encontró su entrada")
        return a.getInt("id")
    }

    private suspend fun ignoreConflict(call: suspend () -> Unit) {
        try {
            call()
        } catch (e: ApiException) {
            if (e.code != 409) throw e
        }
    }

    // Aplica a la lista los registros que siguen pendientes, para que la pantalla los muestre
    fun withPending(workers: List<Worker>, estanciaId: Int): List<Worker> {
        val pendientes = PendingQueue.forResidence(estanciaId).filter { it.fecha == hoy() }
        return workers.map { w ->
            val propios = pendientes.filter { it.workerId == w.id }
            if (propios.isEmpty()) w
            else
                propios.fold(w.copy(pending = true)) { acc, r ->
                    if (r.isEntry) acc.copy(entry = acc.entry ?: r.hora, late = r.late, shiftId = r.shiftId, roomId = r.roomId)
                    else acc.copy(exit = r.hora)
                }
        }
    }

    // Tipos de personal de RF-02: como los guarda la API y como se muestran
    val tipos =
        listOf(
            "MAESTRA_TITULAR" to "Maestra titular",
            "ASISTENTE" to "Asistente",
            "COCINA" to "Cocina",
            "LIMPIEZA" to "Limpieza",
            "ADMINISTRATIVO" to "Administrativo",
        )

    fun tipoTexto(api: String) = tipos.firstOrNull { it.first == api }?.second ?: api

    private fun tipoApi(texto: String) = tipos.firstOrNull { it.second == texto }?.first ?: texto

    private fun objetos(arr: JSONArray): List<JSONObject> =
        (0 until arr.length()).map { arr.getJSONObject(it) }

    // "08:00:00" -> "08:00"; null si viene vacio
    private fun hora(o: JSONObject, campo: String): String? =
        if (o.isNull(campo)) null else o.getString(campo).take(5)
}
