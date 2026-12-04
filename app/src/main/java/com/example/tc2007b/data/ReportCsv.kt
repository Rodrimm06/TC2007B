package com.example.tc2007b.data

internal fun attendanceCsv(residence: String, date: String, daily: List<DayRecord>): String {
    val header = listOf("Estancia", "Fecha", "Persona", "Turno", "Estado", "Entrada", "Salida",
        "Capturó entrada o falta", "Capturó salida")
    val rows = daily.map {
        listOf(residence, date, it.person, it.shift, it.status, it.entry, it.exit, it.entryCapture, it.exitCapture)
    }
    return csv(listOf(header) + rows)
}

internal fun historyCsv(residence: String, month: MonthReport, incidents: List<Incident>): String {
    val header = listOf("Estancia", "Desde", "Hasta", "Movimiento", "Persona", "Fecha", "Tipo", "Motivo")
    fun changes(kind: String, people: List<String>) = people.map {
        listOf(residence, month.from, month.until, kind,
            it.substringBeforeLast(" · "), it.substringAfterLast(" · ", ""), "", "")
    }
    val incidentRows = incidents.map {
        listOf(residence, month.from, month.until, "Incidencia", it.person, it.date, it.type, it.reason)
    }
    return csv(listOf(header) + changes("Alta", month.hires) + changes("Baja", month.departures) +
        changes("Ausencia", month.absences) + incidentRows)
}

private fun csv(rows: List<List<String>>): String = buildString {
    append('\uFEFF')
    for (row in rows) {
        append(row.joinToString(",") { csvCell(it) })
        append("\r\n")
    }
}

private fun csvCell(value: String): String {
    val formula = value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') ||
        value.firstOrNull() in listOf('\t', '\r', '\n')
    val text = if (formula) "'$value" else value
    return "\"${text.replace("\"", "\"\"")}\""
}
