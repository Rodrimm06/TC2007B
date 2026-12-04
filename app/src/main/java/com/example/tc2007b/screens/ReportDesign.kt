package com.example.tc2007b.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tc2007b.components.Choice
import com.example.tc2007b.components.Field
import com.example.tc2007b.components.Pill
import com.example.tc2007b.components.PrimaryButton
import com.example.tc2007b.components.ScreenHeader
import com.example.tc2007b.components.SecondaryButton
import com.example.tc2007b.data.Coverage
import com.example.tc2007b.data.DayRecord
import com.example.tc2007b.data.Incident
import com.example.tc2007b.data.MonthReport
import com.example.tc2007b.data.Option
import com.example.tc2007b.data.Shift
import com.example.tc2007b.data.attendanceCsv
import com.example.tc2007b.data.historyCsv
import com.example.tc2007b.data.serviceZone
import com.example.tc2007b.model.Worker
import com.example.tc2007b.ui.theme.Amber
import com.example.tc2007b.ui.theme.Green
import com.example.tc2007b.ui.theme.Ink
import com.example.tc2007b.ui.theme.Line
import com.example.tc2007b.ui.theme.Muted
import com.example.tc2007b.ui.theme.PaleBlue
import com.example.tc2007b.ui.theme.Shape
import com.example.tc2007b.ui.theme.SoftGray
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun dateInput(value: String): LocalDate? =
    runCatching { LocalDate.parse(value) }.getOrNull()
        ?.takeIf { it >= LocalDate.of(2000, 1, 1) && it <= LocalDate.now(serviceZone) }

@Composable
fun DateSearch(label: String, date: LocalDate, onDate: (LocalDate) -> Unit) {
    var value by rememberSaveable(date.toString()) { mutableStateOf(date.toString()) }
    val valid = dateInput(value)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Field("$label (AAAA-MM-DD)", value, { value = it.take(10) })
        if (valid == null) Text("Escribe una fecha válida hasta hoy.", color = Muted, fontSize = 11.sp)
        PrimaryButton("Consultar", { valid?.let(onDate) }, enabled = valid != null)
    }
}

@Composable
fun CoverageList(title: String, coverage: List<Coverage>) {
    Column(
        Modifier.fillMaxWidth().background(PaleBlue, Shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        if (coverage.isEmpty()) Text("Sin actividad programada.", color = Muted, fontSize = 11.sp)
        for (item in coverage) {
            val status = when (item.status) {
                "COMPLETA" -> "Completa"
                "INSUFICIENTE" -> "Insuficiente"
                "PENDIENTE" -> "Pendiente"
                else -> "Sin actividad"
            }
            val color = when (item.status) {
                "COMPLETA" -> Green
                "INSUFICIENTE", "PENDIENTE" -> Amber
                else -> SoftGray
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.name, Modifier.weight(1f), color = Ink, fontSize = 12.sp)
                    Pill(status, color, Ink)
                }
                if (item.shift.isNotEmpty()) {
                    Text("${item.shift} · ${item.present} presentes · mínimo ${item.minimum}", color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun IncidentsScreen(
    residence: String,
    workers: List<Worker>,
    shifts: List<Shift>,
    rooms: List<Option>,
    incidents: List<Incident>?,
    busy: Boolean,
    online: Boolean,
    feedback: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSave: (Worker, String, LocalDate, String, Int?, Int?) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("Falta") }
    var date by rememberSaveable { mutableStateOf(LocalDate.now(serviceZone).toString()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var selectedShift by rememberSaveable { mutableStateOf("Usar horario asignado") }
    var selectedRoom by rememberSaveable { mutableStateOf("") }
    val shift = shifts.firstOrNull { it.name == selectedShift && type == "Falta" }
    val room = rooms.firstOrNull { it.name == selectedRoom && shift != null }
    val options = workers.filter { it.id > 0 }
    val worker = options.firstOrNull { it.name == selected }
    val day = dateInput(date)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Faltas e incidencias", "Coordinadora · $residence", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Choice("Persona", worker?.name ?: "Seleccionar", options.map { it.name }) { selected = it }
            Choice("Tipo", type, listOf("Falta", "Retardo", "Incidencia")) { type = it }
            Field("Fecha (AAAA-MM-DD)", date, { date = it.take(10) })
            Field("Motivo", reason, { reason = it.take(255) })
            if (type == "Falta" && shifts.isNotEmpty() && rooms.isNotEmpty()) {
                Text("Para una fecha sin horario asignado, puedes elegir turno y sala.", color = Muted, fontSize = 11.sp)
                Choice("Turno", selectedShift, listOf("Usar horario asignado") + shifts.map { it.name }) { selectedShift = it }
                if (shift != null) Choice("Sala", room?.name ?: "Seleccionar", rooms.map { it.name }) { selectedRoom = it }
            }
            if (day == null) Text("Escribe una fecha válida hasta hoy.", color = Muted, fontSize = 11.sp)
            if (!online) Text("Conéctate para registrar y consultar incidencias.", color = Muted, fontSize = 12.sp)
            if (feedback.isNotBlank()) Text(feedback, color = Ink, fontSize = 12.sp)
            PrimaryButton(
                if (busy) "Guardando…" else "Guardar registro",
                { if (worker != null && day != null) onSave(worker, type.uppercase(), day, reason, shift?.id, room?.id) },
                enabled = online && !busy && worker != null && day != null && reason.isNotBlank() && (shift == null || room != null),
            )
            Text("Registros de la estancia", color = Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (incidents == null && online && !busy) SecondaryButton("Actualizar registros", onRetry)
            if (incidents?.isEmpty() == true) Text("Todavía no hay incidencias.", color = Muted, fontSize = 12.sp)
            for (item in incidents.orEmpty()) {
                Text(item.person, color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("${item.date} · ${item.type}", color = Muted, fontSize = 11.sp)
                Text(item.reason, color = Ink, fontSize = 12.sp)
                HorizontalDivider(color = Line)
            }
        }
    }
}

@Composable
fun ReportMockup(
    residence: String,
    residences: List<String>,
    date: LocalDate,
    monthly: Boolean,
    daily: List<DayRecord>?,
    month: MonthReport?,
    incidents: List<Incident>?,
    feedback: String,
    onResidence: (String) -> Unit,
    onDate: (LocalDate) -> Unit,
    onMode: () -> Unit,
) {
    val inPeriod = if (month != null) incidents?.filter { it.date >= month.from && it.date <= month.until } else null
    val canExport = residence.isNotBlank() && if (monthly) month?.until == date.toString() && inPeriod != null else daily != null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader(if (monthly) "Reporte histórico" else "Consulta de asistencia", "Dirección · Solo consulta")
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Choice("Estancia", residence, residences, onResidence)
            DateSearch(if (monthly) "Fecha final del periodo" else "Fecha de asistencia", date, onDate)
            SecondaryButton(if (monthly) "Ver asistencia por día" else "Ver reporte de 30 días", onMode)
            val fileName = if (monthly) "reporte-historico-$date.csv" else "asistencia-$date.csv"
            ExportCsvButton(fileName, canExport) {
                if (monthly) historyCsv(residence, requireNotNull(month), requireNotNull(inPeriod))
                else attendanceCsv(residence, date.toString(), requireNotNull(daily))
            }
            if (feedback.isNotBlank()) Text(feedback, color = Muted, fontSize = 12.sp)
            if (monthly && month != null) {
                Text("${month.from} a ${month.until}", color = Muted, fontSize = 12.sp)
                ReportSection("Altas", month.hires)
                ReportSection("Bajas", month.departures)
                ReportSection("Ausencias", month.absences)
                if (inPeriod != null) {
                    ReportSection("Incidencias", inPeriod.map { "${it.person} · ${it.date} · ${it.type}\n${it.reason}" })
                }
            }
            if (!monthly && daily != null) {
                val present = daily.count { it.entry.isNotEmpty() && it.status !in listOf("FALTA", "AUSENTE") }
                val absent = daily.count { it.status in listOf("FALTA", "AUSENTE") }
                val late = daily.count { it.status == "RETARDO" }
                Column(
                    Modifier.fillMaxWidth().background(PaleBlue, Shape).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("$present entradas registradas", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("$absent faltas · $late retardos", color = Muted, fontSize = 12.sp)
                }
                Text("Jornada del personal", color = Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (daily.isEmpty()) Text("Sin registros para esta fecha.", color = Muted, fontSize = 12.sp)
                for (item in daily) {
                    Text(item.person, color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("${item.shift} · ${item.status}", color = Muted, fontSize = 11.sp)
                    if (item.status in listOf("FALTA", "AUSENTE")) {
                        Text("Falta capturada por ${item.entryCapture}", color = Ink, fontSize = 12.sp)
                    } else {
                        Text("Entrada: ${item.entry.ifEmpty { "Sin entrada" }} · ${item.entryCapture}", color = Ink, fontSize = 12.sp)
                        val departure = if (item.exit.isEmpty()) "Pendiente" else "${item.exit} · ${item.exitCapture}"
                        Text("Salida: $departure", color = Ink, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = Line)
                }
            }
        }
    }
}

@Composable
private fun ExportCsvButton(fileName: String, enabled: Boolean, contents: () -> String) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val name = pendingFile
        pendingFile = null
        if (name != null) {
            val source = File(context.cacheDir, name)
            if (uri == null) source.delete()
            else {
                busy = true
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        try {
                            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                                source.inputStream().use { it.copyTo(output) }
                            } != null
                        } catch (_: Exception) {
                            false
                        } finally {
                            source.delete()
                        }
                    }
                    busy = false
                    val message = if (saved) "CSV guardado." else "No se pudo guardar el CSV."
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    PrimaryButton("Exportar CSV", {
        busy = true
        scope.launch {
            var source: File? = null
            try {
                withContext(Dispatchers.IO) {
                    source = File.createTempFile("reporte-", ".csv", context.cacheDir)
                    requireNotNull(source).writeText(contents())
                }
                pendingFile = requireNotNull(source).name
                saveFile.launch(fileName)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                pendingFile = null
                Toast.makeText(context, "No se pudo preparar el CSV.", Toast.LENGTH_SHORT).show()
            } finally {
                if (pendingFile != source?.name) source?.delete()
                busy = false
            }
        }
    }, enabled = enabled && !busy && pendingFile == null)
}

@Composable
private fun ReportSection(title: String, records: List<String>) {
    Column(
        Modifier.fillMaxWidth().background(PaleBlue, Shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("$title · ${records.size}", color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        for (record in records) Text(record, color = Ink, fontSize = 12.sp)
    }
}