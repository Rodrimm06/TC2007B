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

    // RF-03: entrada. Si la persona no tiene horario hoy se le asigna el turno y la sala elegidos
    suspend fun registerEntry(worker: Worker, shift: Option, roomId: Int, hora: String) {
        val fecha = hoy()
        if (worker.shiftId == null || worker.roomId == null) {
            val horario =
                JSONObject()
                    .put("id_personal", worker.id)
                    .put("id_turno", shift.id)
                    .put("id_sala", roomId)
                    .put("fecha", fecha)
            ApiClient.post("/horarios", horario)
        }
        val retardo = shift.start.isNotEmpty() && hora > shift.start
        val body =
            JSONObject()
                .put("id_personal", worker.id)
                .put("id_turno", shift.id)
                .put("id_sala", roomId)
                .put("fecha", fecha)
                .put("hora_entrada", hora)
                .put("estatus", if (retardo) "RETARDO" else "PRESENTE")
        ApiClient.post("/asistencia", body)
    }

    // RF-03: salida de un registro que ya tiene entrada
    suspend fun registerExit(attendanceId: Int, hora: String) {
        ApiClient.put("/asistencia/$attendanceId/salida", JSONObject().put("hora_salida", hora))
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
