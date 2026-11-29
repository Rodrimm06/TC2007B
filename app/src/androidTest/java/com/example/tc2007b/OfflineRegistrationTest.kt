package com.example.tc2007b

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.tc2007b.data.ApiSession
import com.example.tc2007b.data.AppData
import com.example.tc2007b.data.CachedData
import com.example.tc2007b.data.LocalData
import com.example.tc2007b.data.Shift
import com.example.tc2007b.data.json
import com.example.tc2007b.data.serviceZone
import com.example.tc2007b.model.role
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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
                app.queueStaff(session, "Alta sin conexión", "Auxiliar educativa")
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
}
