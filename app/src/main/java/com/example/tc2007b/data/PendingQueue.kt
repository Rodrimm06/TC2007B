package com.example.tc2007b.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

// Registro de entrada o salida que no se pudo enviar por falta de internet (RF-08)
data class PendingRecord(
    // Id local para quitarlo de la cola
    val key: String,
    // Estancia de la coordinadora que lo capturó: solo se envía con una sesión de esa estancia
    val estanciaId: Int,
    val isEntry: Boolean,
    val workerId: Int,
    val workerName: String,
    val shiftId: Int,
    val roomId: Int,
    val fecha: String,
    val hora: String,
    // Solo entrada: si hay que crear primero el horario de hoy y si llegó tarde
    val needsSchedule: Boolean = false,
    val late: Boolean = false,
    // Solo salida: el registro de asistencia, si ya se conocía
    val attendanceId: Int? = null,
) {
    fun toJson(): JSONObject =
        JSONObject()
            .put("key", key)
            .put("estanciaId", estanciaId)
            .put("isEntry", isEntry)
            .put("workerId", workerId)
            .put("workerName", workerName)
            .put("shiftId", shiftId)
            .put("roomId", roomId)
            .put("fecha", fecha)
            .put("hora", hora)
            .put("needsSchedule", needsSchedule)
            .put("late", late)
            .put("attendanceId", attendanceId ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) =
            PendingRecord(
                key = o.getString("key"),
                estanciaId = o.getInt("estanciaId"),
                isEntry = o.getBoolean("isEntry"),
                workerId = o.getInt("workerId"),
                workerName = o.getString("workerName"),
                shiftId = o.getInt("shiftId"),
                roomId = o.getInt("roomId"),
                fecha = o.getString("fecha"),
                hora = o.getString("hora"),
                needsSchedule = o.optBoolean("needsSchedule"),
                late = o.optBoolean("late"),
                attendanceId = if (o.isNull("attendanceId")) null else o.getInt("attendanceId"),
            )
    }
}

// Cola de registros pendientes. Se guarda en un archivo privado de la app para que no se pierda
// si se cierra la app sin conexión. Solo contiene ids, fecha y horas (sin contraseñas ni tokens)
object PendingQueue {
    private var file: File? = null

    // Lista observable para que las pantallas muestren los pendientes
    val items = mutableStateListOf<PendingRecord>()

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "pendientes.json")
        items.clear()
        try {
            val f = file!!
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) items.add(PendingRecord.fromJson(arr.getJSONObject(i)))
            }
        } catch (e: Exception) {
            // Un archivo dañado no debe impedir que la app abra
            items.clear()
        }
    }

    fun forResidence(estanciaId: Int) = items.filter { it.estanciaId == estanciaId }

    fun add(record: PendingRecord) {
        items.add(record)
        save()
    }

    fun remove(key: String) {
        items.removeAll { it.key == key }
        save()
    }

    private fun save() {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        file?.writeText(arr.toString())
    }
}
