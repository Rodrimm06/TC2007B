package com.example.tc2007b.model

// Persona del personal con su horario y asistencia de hoy
data class Worker(
    // ID
    val id: Int,
    // Nombre
    val name: String,
    // Tipo de empleado
    val type: String,
    // Estancia
    val residence: String,
    // Horario de turno
    val start: String = "08:00",
    val end: String = "16:00",
    // Entrada y salida registradas
    val entry: String? = null,
    val exit: String? = null,
    // Estado del personal
    val active: Boolean = true,
    // Datos de la API: estancia, turno y sala asignados hoy y registro de asistencia de hoy
    val residenceId: Int = 0,
    val shiftId: Int? = null,
    val roomId: Int? = null,
    val room: String? = null,
    val attendanceId: Int? = null,
    val late: Boolean = false,
    // Tiene registros guardados en el teléfono que faltan por enviar (RF-08)
    val pending: Boolean = false,
) {
    // Horario para mostrar ("Sin horario hoy" si no tiene uno asignado)
    val schedule: String
        get() = if (start == "--:--") "Sin horario hoy" else "$start–$end"
}

// Registro de una entrada o una salida
data class AttendanceRecord(
    // ID de la persona
    val workerId: Int,
    // Nombre y tipo de empleado
    val name: String,
    val type: String,
    // Hora del registro
    val time: String,
    // Saber si es entrada o salida
    val isEntry: Boolean,
    // Estancia
    val residence: String,
)
