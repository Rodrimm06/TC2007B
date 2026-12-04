package com.example.tc2007b

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.tc2007b.data.ApiSession
import com.example.tc2007b.data.AppData
import com.example.tc2007b.data.CachedData
import com.example.tc2007b.data.LocalData
import com.example.tc2007b.data.PendingChange
import com.example.tc2007b.data.Shift
import com.example.tc2007b.data.json
import com.example.tc2007b.data.serviceZone
import com.example.tc2007b.model.role
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OfflineRegistrationTest {
    @Test
    fun offlineChangesSurviveReopeningAndStayInTheSameAccount() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "sonrisas-test-${UUID.randomUUID()}"
        val session = ApiSession("https://prueba.invalid", "", "prueba@example.com", 9, role.coordinacion, 2, Long.MAX_VALUE)
        suspend fun inDatabase(check: suspend (LocalData) -> Unit) {
            val database = Room.databaseBuilder(context, LocalData::class.java, file).build()
            try {
                check(database)
            } finally {
                database.close()
            }
        }
        try {
            inDatabase { database ->
                val dao = database.dao()
                val seed = json(
                    "date" to LocalDate.now(serviceZone).toString(),
                    "offices" to JSONArray().put(json("id" to 2, "nombre" to "Estancia de prueba")),
                    "workers" to JSONArray().put(json(
                        "id" to 4, "nombre" to "Persona de prueba", "estancia_id" to 2,
                        "tipo" to "ASISTENTE", "estatus" to "ACTIVO",
                    )),
                )
                dao.saveCache(CachedData(session.owner, "datos", seed.toString()))
                val app = AppData(context, dao)
                val worker = app.snapshot(session).workers.single()
                app.queueStaff(session, "Alta sin conexión", "Asistente")
                app.queueAttendance(session, worker, true, Shift(3, "Mañana", "08:00", "16:00"), 5)
            }
            inDatabase { database ->
                val app = AppData(context, database.dao())
                val snapshot = app.snapshot(session)
                assertEquals(listOf("personal", "entrada"), snapshot.queued.map { it.kind })
                assertTrue(snapshot.workers.any { it.id < 0 && it.name == "Alta sin conexión" })
                assertTrue(snapshot.workers.single { it.id == 4 }.entry != null)
                val other = app.snapshot(session.copy(residenceId = 3))
                assertTrue(other.queued.isEmpty())
                assertTrue(other.workers.isEmpty())
            }
        } finally {
            context.deleteDatabase(file)
        }
    }

    @Test
    fun groupExitUsesOpenShiftsAndDoesNotRepeatPendingExits() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, LocalData::class.java).build()
        val session = ApiSession("https://prueba.invalid", "", "prueba@example.com", 9, role.coordinacion, 2, Long.MAX_VALUE)
        val date = LocalDate.now(serviceZone).toString()
        val dao = database.dao()

        fun worker(id: Int) = json(
            "id" to id, "nombre" to "Persona $id", "estancia_id" to 2, "tipo" to "ASISTENTE", "estatus" to "ACTIVO",
        )

        fun attendance(id: Int, shift: Int, entry: String?, exit: String? = null) = json(
            "id_personal" to id, "id_turno" to shift, "id_sala" to 5,
            "hora_entrada" to entry, "hora_salida" to exit,
            "estatus" to if (entry == null) "FALTA" else "PRESENTE",
        )

        suspend fun pending(id: Int, shift: Int, kind: String) {
            val body = json("id_personal" to id, "id_turno" to shift, "id_sala" to 5, "fecha" to date, "hora" to "00:00:00")
            dao.add(PendingChange(owner = session.owner, kind = kind, contents = body.toString()))
        }

        try {
            val cached = json(
                "date" to date,
                "workers" to JSONArray().put(worker(1)).put(worker(2)).put(worker(3)),
                "attendances" to JSONArray()
                    .put(attendance(1, 1, "00:00:00"))
                    .put(attendance(1, 2, "00:00:00"))
                    .put(attendance(1, 3, "00:00:00", "00:01:00"))
                    .put(attendance(1, 4, "00:00:00"))
                    .put(attendance(3, 1, null)),
            )
            dao.saveCache(CachedData(session.owner, "datos", cached.toString()))
            pending(1, 4, "salida")
            pending(2, 1, "entrada")
            val app = AppData(context, dao)
            val open = app.snapshot(session).openDepartures
            assertEquals(setOf(1 to 1, 1 to 2, 2 to 1), open.map { it.key }.toSet())
            assertEquals(3, app.queueExitForAll(session, open))
            assertEquals(0, app.queueExitForAll(session, open))
            assertTrue(app.snapshot(session).openDepartures.isEmpty())
            val exits = dao.pending(session.owner).filter { it.kind == "salida" }
                .map { JSONObject(it.contents) }
                .filterNot { it.getInt("id_turno") == 4 }
            assertEquals(3, exits.size)
            assertEquals(1, exits.map { it.getString("hora") }.distinct().size)
            assertTrue(exits.all { it.getString("fecha") == date && it.getInt("id_sala") == 5 })
        } finally {
            database.close()
        }
    }
}
