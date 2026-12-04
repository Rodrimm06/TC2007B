package com.example.tc2007b.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.tc2007b.model.AttendanceRecord
import com.example.tc2007b.model.Worker
import com.example.tc2007b.model.role
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

val positions = linkedMapOf(
    "MAESTRA_TITULAR" to "Maestra titular",
    "ASISTENTE" to "Asistente",
    "COCINA" to "Cocina",
    "LIMPIEZA" to "Limpieza",
    "ADMINISTRATIVO" to "Administrativo",
)

val serviceZone: ZoneId = ZoneId.of("America/Monterrey")

data class Option(val id: Int, val name: String)
data class Account(val id: Int, val name: String, val email: String, val direction: Boolean, val officeId: Int, val access: Boolean)
data class Shift(val id: Int, val name: String, val start: String, val end: String)

data class Coverage(val name: String, val shift: String, val status: String, val present: Int, val minimum: Int)
data class Incident(val person: String, val type: String, val date: String, val reason: String)
data class DayRecord(
    val person: String,
    val shift: String,
    val status: String,
    val entry: String,
    val exit: String,
    val entryCapture: String,
    val exitCapture: String,
)
data class MonthReport(
    val from: String,
    val until: String,
    val hires: List<String>,
    val departures: List<String>,
    val absences: List<String>,
)

data class OpenDeparture(
    val workerId: Int,
    val name: String,
    val shiftId: Int,
    val roomId: Int,
    val entry: LocalTime,
) {
    val key get() = workerId to shiftId
}

data class AppSnapshot(
    val residences: List<Option> = emptyList(),
    val workers: List<Worker> = emptyList(),
    val records: List<AttendanceRecord> = emptyList(),
    val shifts: List<Shift> = emptyList(),
    val rooms: List<Option> = emptyList(),
    val queued: List<PendingChange> = emptyList(),
    val hasData: Boolean = false,
    val openDepartures: List<OpenDeparture> = emptyList(),
)

class AppData(
    context: Context,
    private val dao: LocalDataDao = LocalData.open(context).dao(),
) {
    private val api = AppApi()
    private val lock = Mutex()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    fun connected(): Boolean {
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    fun connectionChanges() = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(true) }
            override fun onLost(network: Network) { trySend(connected()) }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        trySend(connected())
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    suspend fun login(server: String, email: String, password: String): ApiSession =
        api.login(server, email, password)

    suspend fun newAccount(session: ApiSession, name: String, email: String, password: String, profile: role, office: Int?) {
        api.post(session, "/usuarios", json(
            "nombre" to name, "correo" to email, "password" to password,
            "rol" to if (profile == role.direccion) "DIRECCION" else "COORDINADORA",
            "estancia_id" to office,
        ))
    }

    suspend fun queueStaff(session: ApiSession, name: String, position: String) = lock.withLock {
        val code = positions.entries.first { it.value == position }.key
        val body = json("nombre" to name, "tipo" to code, "estancia_id" to session.residenceId)
        val exists = dao.pending(session.owner).any {
            it.kind == "personal" && JSONObject(it.contents).getString("nombre") == name
        }
        if (exists) throw ApiError(409, "Esta persona ya está pendiente de enviar.")
        dao.add(PendingChange(owner = session.owner, kind = "personal", contents = body.toString()))
    }

    suspend fun queueAttendance(session: ApiSession, worker: Worker, entry: Boolean, shift: Shift, room: Int): AttendanceRecord =
        lock.withLock {
            check(worker.id > 0 && room > 0)
            val date = LocalDate.now(serviceZone).toString()
            val time = LocalTime.now(serviceZone).truncatedTo(ChronoUnit.SECONDS).toString()
            val exists = dao.pending(session.owner).any {
                it.kind == (if (entry) "entrada" else "salida") && JSONObject(it.contents).let { body ->
                    body.getInt("id_personal") == worker.id && body.getString("fecha") == date && body.getInt("id_turno") == shift.id
                }
            }
            if (exists) throw ApiError(409, "Este registro ya está pendiente de enviar.")
            val status = if (time.take(5) > shift.start) "RETARDO" else "PRESENTE"
            val body = json(
                "id_personal" to worker.id, "id_turno" to shift.id, "id_sala" to room,
                "fecha" to date, "hora" to time, "estatus" to status,
            )
            dao.add(PendingChange(owner = session.owner, kind = if (entry) "entrada" else "salida", contents = body.toString()))
            AttendanceRecord(worker.id, worker.name, worker.type, time.take(5), entry, worker.residence)
        }

    // RF-04: entrada de todo el personal que todavía no la tiene. Cada registro entra a la cola
    // local igual que uno individual, así también funciona sin internet (RF-08)
    suspend fun queueEntryForAll(session: ApiSession, items: List<Triple<Worker, Shift, Int>>): Int {
        var saved = 0
        for ((worker, shift, room) in items) {
            try {
                queueAttendance(session, worker, true, shift, room)
                saved++
            } catch (error: ApiError) {
                if (error.status != 409) throw error
            }
        }
        return saved
    }

    suspend fun queueExitForAll(session: ApiSession, selected: List<OpenDeparture>): Int = lock.withLock {
        val now = LocalDateTime.now(serviceZone)
        val date = now.toLocalDate().toString()
        val time = now.toLocalTime().truncatedTo(ChronoUnit.SECONDS)
        val keys = selected.map { it.key }.toSet()
        val open = openDepartures(session, readCache(session), dao.pending(session.owner), date)
        val changes = open.filter { it.key in keys && time > it.entry }.map {
            val body = json(
                "id_personal" to it.workerId, "id_turno" to it.shiftId, "id_sala" to it.roomId,
                "fecha" to date, "hora" to time.toString(),
            )
            PendingChange(owner = session.owner, kind = "salida", contents = body.toString())
        }
        if (changes.isNotEmpty()) dao.addAll(changes)
        changes.size
    }

    // Baja del personal: cambia su estatus y guarda la fecha de baja (fecha_baja en la base)
    suspend fun dismissWorker(session: ApiSession, id: Int, date: String) {
        api.put(session, "/personal/$id/baja", json("fecha_baja" to date))
    }

    // Solo para altas capturadas por error: la API no deja borrar a alguien con historial
    suspend fun deleteWorker(session: ApiSession, id: Int) {
        api.delete(session, "/personal/$id")
    }

    suspend fun accounts(session: ApiSession): List<Account> =
        api.list(session, "/usuarios").objects().map {
            Account(
                it.getInt("id"), it.text("nombre"), it.text("correo"), it.text("rol") == "DIRECCION",
                it.optInt("estancia_id"), it.optBoolean("con_acceso", true),
            )
        }

    // Regresa true si la cuenta se borró y false si solo se le quitó el acceso (tenía registros)
    suspend fun deleteAccount(session: ApiSession, id: Int): Boolean =
        api.delete(session, "/usuarios/$id").optBoolean("eliminado")

    // Nueva estancia con su primera sala, para que la coordinadora pueda registrar asistencia
    suspend fun newResidence(session: ApiSession, name: String, location: String, room: String, minimum: Int) {
        val office = api.post(session, "/estancias", json("nombre" to name, "ubicacion" to location))
        api.post(session, "/sala", json("estancia_id" to office.getInt("id"), "nombre" to room, "personal_minimo" to minimum))
    }

    suspend fun deleteResidence(session: ApiSession, id: Int) {
        api.delete(session, "/estancias/$id")
    }

    suspend fun coverage(session: ApiSession, date: LocalDate): List<Coverage> {
        if (session.profile == role.direccion) {
            return api.get(session, "/cobertura?fecha=$date").getJSONArray("estancias").objects().map {
                Coverage(it.getString("nombre"), "", it.getString("estado"), it.getInt("presentes"), 0)
            }
        }
        return api.get(session, "/cobertura/estancia/${session.residenceId}?fecha=$date")
            .getJSONArray("salas").objects().map {
                Coverage(it.getString("sala"), it.getString("turno"), it.getString("estado"), it.getInt("presentes"), it.getInt("minimo"))
            }
    }

    suspend fun incidents(session: ApiSession, officeId: Int = session.residenceId): List<Incident> =
        api.list(session, "/incidencias/estancia/$officeId").objects().map {
            Incident(it.getString("persona"), it.text("tipo"), it.text("fecha"), it.text("motivo"))
        }

    suspend fun saveIncident(
        session: ApiSession, worker: Worker, type: String, date: LocalDate, reason: String, shift: Int?, room: Int?,
    ) {
        api.post(session, "/incidencias", json(
            "id_personal" to worker.id, "tipo" to type, "fecha" to date.toString(), "motivo" to reason.trim(),
            "id_turno" to shift, "id_sala" to room,
        ))
    }

    suspend fun dailyReport(session: ApiSession, officeId: Int, date: LocalDate): List<DayRecord> =
        api.list(session, "/asistencia/estancia/$officeId?fecha=$date").objects().map {
            DayRecord(
                it.getString("persona"), it.text("turno"), it.text("estatus"),
                it.text("hora_entrada").take(5), it.text("hora_salida").take(5),
                capture(it, "entrada"), capture(it, "salida"),
            )
        }

    private fun capture(record: JSONObject, event: String): String {
        val name = record.text("encargado_$event")
        val time = record.text("captura_$event").replace('T', ' ').take(16)
        if (name.isEmpty() || time.isEmpty()) return "Sin datos de captura"
        return "$name · $time"
    }

    suspend fun monthlyReport(session: ApiSession, officeId: Int, date: LocalDate): MonthReport {
        val report = api.get(session, "/reportes/estancia/$officeId?hasta=$date")
        fun lines(key: String) = report.getJSONArray(key).objects().map {
            "${it.getString("persona")} · ${it.getString("fecha")}"
        }
        return MonthReport(report.getString("desde"), report.getString("hasta"), lines("altas"), lines("bajas"), lines("faltas"))
    }

    suspend fun retry(session: ApiSession) = lock.withLock {
        for (change in dao.pending(session.owner)) {
            if (change.error.isNotEmpty()) dao.mark(session.owner, change.id, "")
        }
    }

    suspend fun reconcile(session: ApiSession) = lock.withLock {
        if (session.expired) throw ApiError(401, "La sesión venció.")
        if (session.profile == role.coordinacion) upload(session)
        val offices = if (session.profile == role.direccion) api.list(session, "/estancias")
        else JSONArray().put(api.get(session, "/estancias/${session.residenceId}"))
        val workers = if (session.profile == role.direccion) api.list(session, "/personal")
        else api.list(session, "/personal/estancia/${session.residenceId}")
        val day = LocalDate.now(serviceZone).toString()
        val assignments = JSONArray()
        val attendances = JSONArray()
        for (office in offices.objects()) {
            val id = office.getInt("id")
            for (assignment in api.list(session, "/horarios/estancia/$id?fecha=$day").objects()) assignments.put(assignment)
            for (attendance in api.list(session, "/asistencia/estancia/$id?fecha=$day").objects()) attendances.put(attendance)
        }
        val rooms = if (session.profile == role.coordinacion) api.list(session, "/sala/${session.residenceId}") else JSONArray()
        val shifts = api.list(session, "/turnos")
        val contents = json(
            "date" to day, "offices" to offices, "workers" to workers, "assignments" to assignments,
            "attendances" to attendances, "rooms" to rooms, "shifts" to shifts,
        )
        dao.saveCache(CachedData(session.owner, "datos", contents.toString()))
    }

    private suspend fun upload(session: ApiSession) {
        for (change in dao.pending(session.owner)) {
            if (change.error.isNotEmpty()) continue
            val body = JSONObject(change.contents)
            val result: JSONObject
            try {
                result = when (change.kind) {
                    "personal" -> sendStaff(session, body)
                    "entrada", "salida" -> sendAttendance(session, change.kind, body)
                    else -> error("Registro local desconocido")
                }
            } catch (error: ApiError) {
                if (error.status in listOf(401, 429) || error.status >= 500) throw error
                dao.mark(session.owner, change.id, error.message.orEmpty())
                continue
            }
            val contents = readCache(session)
            val list = if (change.kind == "personal") "workers" else "attendances"
            if (list == "workers" || result.text("fecha") == contents.text("date")) {
                val previous = contents.optJSONArray(list)?.objects().orEmpty()
                val next = previous.filter { it.optInt("id") != result.optInt("id") } + result
                contents.put(list, JSONArray(next))
                dao.saveCache(CachedData(session.owner, "datos", contents.toString()))
            }
            dao.remove(session.owner, change.id)
        }
    }

    private suspend fun sendStaff(session: ApiSession, body: JSONObject): JSONObject {
        try {
            return api.post(session, "/personal", body)
        } catch (error: ApiError) {
            if (error.status != 409) throw error
            val existing = api.list(session, "/personal/estancia/${session.residenceId}").objects().firstOrNull {
                it.text("nombre") == body.text("nombre") && it.text("tipo") == body.text("tipo") &&
                        it.text("estatus") == "ACTIVO"
            }
            return existing ?: throw error
        }
    }

    private suspend fun sendAttendance(session: ApiSession, kind: String, body: JSONObject): JSONObject {
        val date = body.getString("fecha")
        val id = body.getInt("id_personal")
        val shift = body.getInt("id_turno")
        val room = body.getInt("id_sala")
        val time = LocalTime.parse(body.getString("hora"))
        suspend fun existing() = api.list(session, "/asistencia/estancia/${session.residenceId}?fecha=$date").objects()
            .firstOrNull { it.getInt("id_personal") == id && it.getInt("id_turno") == shift }
        if (kind == "entrada") {
            try {
                return api.post(session, "/asistencia", json(
                    "id_personal" to id, "id_turno" to shift, "id_sala" to room, "fecha" to date,
                    "hora_entrada" to time.toString(), "estatus" to body.getString("estatus"),
                ))
            } catch (error: ApiError) {
                if (error.status != 409) throw error
                val saved = existing() ?: throw error
                if (saved.getInt("id_sala") != room || !sameTime(saved.text("hora_entrada"), time)) throw error
                return saved
            }
        }
        val saved = existing() ?: throw ApiError(409, "La salida necesita una entrada sincronizada.")
        if (sameTime(saved.text("hora_salida"), time)) return saved
        if (saved.text("hora_salida").isNotEmpty()) throw ApiError(409, "La salida ya fue registrada con otra hora.")
        return api.put(session, "/asistencia/${saved.getInt("id")}/salida", json("hora_salida" to time.toString()))
    }

    private fun sameTime(value: String, time: LocalTime) = value.isNotEmpty() && LocalTime.parse(value) == time

    private suspend fun readCache(session: ApiSession): JSONObject {
        val value = dao.cached(session.owner, "datos")
        return if (value == null) json("date" to LocalDate.now(serviceZone).toString()) else JSONObject(value)
    }

    // Revisa cada turno de hoy y toma en cuenta las entradas y salidas pendientes del celular.
    private fun openDepartures(
        session: ApiSession, contents: JSONObject, pending: List<PendingChange>, date: String,
    ): List<OpenDeparture> {
        if (session.profile != role.coordinacion) return emptyList()
        val people = contents.optJSONArray("workers")?.objects().orEmpty()
            .filter { it.optInt("estancia_id") == session.residenceId && it.text("estatus") == "ACTIVO" }
            .associate { it.getInt("id") to it.getString("nombre") }
        val records = if (contents.text("date") == date) contents.optJSONArray("attendances")?.objects().orEmpty()
            else emptyList()
        val recorded = mutableSetOf<Pair<Int, Int>>()
        val open = mutableMapOf<Pair<Int, Int>, OpenDeparture>()

        fun add(item: JSONObject, timeField: String) {
            val worker = item.optInt("id_personal")
            val name = people[worker] ?: return
            val shift = item.optInt("id_turno")
            val room = item.optInt("id_sala")
            val time = item.text(timeField)
            if (shift > 0 && room > 0 && time.isNotEmpty()) {
                open[worker to shift] = OpenDeparture(worker, name, shift, room, LocalTime.parse(time))
            }
        }

        for (record in records) {
            recorded.add(record.optInt("id_personal") to record.optInt("id_turno"))
            if (record.text("hora_salida").isEmpty() && record.text("estatus").uppercase() !in listOf("FALTA", "AUSENTE")) {
                add(record, "hora_entrada")
            }
        }
        val queuedExits = mutableSetOf<Pair<Int, Int>>()
        for (change in pending) {
            if (change.kind != "entrada" && change.kind != "salida") continue
            val item = JSONObject(change.contents)
            if (item.text("fecha") != date) continue
            val key = item.optInt("id_personal") to item.optInt("id_turno")
            if (change.kind == "salida") {
                open.remove(key)
                queuedExits.add(key)
            } else if (key !in recorded && key !in queuedExits && change.error.isEmpty()) {
                add(item, "hora")
            }
        }
        return open.values.sortedBy { it.name }
    }

    suspend fun snapshot(session: ApiSession): AppSnapshot = lock.withLock {
        val contents = readCache(session)
        val currentDate = LocalDate.now(serviceZone).toString()
        val today = contents.text("date") == currentDate
        val offices = (contents.optJSONArray("offices")?.objects().orEmpty()).map { Option(it.getInt("id"), it.getString("nombre")) }
        val shifts = (contents.optJSONArray("shifts")?.objects().orEmpty()).map {
            Shift(it.getInt("id"), it.getString("nombre"), it.text("hora_inicio").take(5), it.text("hora_fin").take(5))
        }
        val rooms = (contents.optJSONArray("rooms")?.objects().orEmpty()).map { Option(it.getInt("id"), it.getString("nombre")) }
        val assigned = if (today) contents.optJSONArray("assignments")?.objects().orEmpty() else emptyList()
        val attendance = if (today) contents.optJSONArray("attendances")?.objects().orEmpty() else emptyList()
        val pending = dao.pending(session.owner)
        val workers = contents.optJSONArray("workers")?.objects().orEmpty().map { item ->
            val id = item.getInt("id")
            val officeId = item.getInt("estancia_id")
            val scheduled = assigned.firstOrNull { it.optInt("id_personal") == id }
            val record = attendance.lastOrNull { it.optInt("id_personal") == id }
            Worker(
                id, item.getString("nombre"), positions[item.text("tipo")] ?: item.text("tipo"),
                offices.firstOrNull { it.id == officeId }?.name ?: "Estancia $officeId",
                start = scheduled?.text("hora_inicio")?.take(5) ?: "—",
                end = scheduled?.text("hora_fin")?.take(5) ?: "—",
                entry = record?.text("hora_entrada")?.takeIf { it.isNotEmpty() }?.take(5),
                exit = record?.text("hora_salida")?.takeIf { it.isNotEmpty() }?.take(5),
                active = item.text("estatus") == "ACTIVO",
                shiftId = record?.optInt("id_turno") ?: scheduled?.optInt("id_turno") ?: 0,
                roomId = record?.optInt("id_sala") ?: scheduled?.optInt("id_sala") ?: 0,
                absent = record != null && record.text("hora_entrada").isEmpty(),
                leaveDate = item.text("fecha_baja"),
            )
        }.toMutableList()
        val records = mutableListOf<AttendanceRecord>()
        for (worker in workers) {
            worker.entry?.let { records.add(AttendanceRecord(worker.id, worker.name, worker.type, it, true, worker.residence)) }
            worker.exit?.let { records.add(AttendanceRecord(worker.id, worker.name, worker.type, it, false, worker.residence)) }
        }
        for (change in pending.filter { it.error.isEmpty() }) {
            val item = JSONObject(change.contents)
            if (change.kind == "personal") {
                val office = offices.firstOrNull { it.id == session.residenceId }?.name ?: "Estancia ${session.residenceId}"
                if (workers.none { it.name == item.text("nombre") && it.residence == office }) {
                    workers.add(Worker(-change.id, item.text("nombre"), positions[item.text("tipo")].orEmpty(), office, start = "—", end = "—"))
                }
            } else if (item.text("fecha") == currentDate) {
                val index = workers.indexOfFirst { it.id == item.optInt("id_personal") }
                if (index == -1) continue
                val worker = workers[index]
                val time = item.getString("hora").take(5)
                val entry = change.kind == "entrada"
                workers[index] = if (entry) worker.copy(entry = time, exit = null, shiftId = item.getInt("id_turno"), roomId = item.getInt("id_sala"))
                else worker.copy(exit = time)
                records.add(AttendanceRecord(worker.id, worker.name, worker.type, time, entry, worker.residence))
            }
        }
        AppSnapshot(
            offices, workers, records.distinct().sortedByDescending { it.time }, shifts, rooms, pending,
            contents.has("workers"), openDepartures(session, contents, pending, currentDate),
        )
    }

    suspend fun discard(session: ApiSession, id: Int) = lock.withLock { dao.remove(session.owner, id) }

    suspend fun logout(session: ApiSession) = lock.withLock { dao.clearCache(session.owner, "datos") }
}