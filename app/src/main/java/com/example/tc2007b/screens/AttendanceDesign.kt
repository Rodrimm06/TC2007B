package com.example.tc2007b.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tc2007b.components.Avatar
import com.example.tc2007b.components.Choice
import com.example.tc2007b.components.DemoNote
import com.example.tc2007b.data.OpenDeparture
import com.example.tc2007b.data.Option
import com.example.tc2007b.data.Shift
import com.example.tc2007b.components.DetailRow
import com.example.tc2007b.components.Pill
import com.example.tc2007b.components.PrimaryButton
import com.example.tc2007b.components.ScreenHeader
import com.example.tc2007b.components.SecondaryButton
import com.example.tc2007b.model.AttendanceRecord
import com.example.tc2007b.model.Worker
import com.example.tc2007b.ui.theme.Amber
import com.example.tc2007b.ui.theme.Green
import com.example.tc2007b.ui.theme.Ink
import com.example.tc2007b.ui.theme.Line
import com.example.tc2007b.ui.theme.Muted
import com.example.tc2007b.ui.theme.PaleBlue
import com.example.tc2007b.ui.theme.PaleTeal
import com.example.tc2007b.ui.theme.Shape
import com.example.tc2007b.ui.theme.SoftGray
import com.example.tc2007b.ui.theme.Teal
import com.example.tc2007b.ui.theme.clock
import com.example.tc2007b.ui.theme.today

// Pantalla para registrar una entrada o salida
@Composable
fun AttendanceMockup(
    residence: String,
    workers: List<Worker>,
    onBack: () -> Unit,
    demo: Boolean = true,
    busy: Boolean = false,
    shifts: List<Shift> = emptyList(),
    rooms: List<Option> = emptyList(),
    // RF-04: entrada de todos los que aún no la tienen, con el turno y sala para quien no tiene horario
    onAllEntries: ((Shift, Int) -> Unit)? = null,
    openDepartures: List<OpenDeparture> = emptyList(),
    onAllExits: ((List<OpenDeparture>) -> Unit)? = null,
    onRegister: (Worker, Boolean, Shift?, Int) -> Unit,
) {
    val people = workers.filter { it.residence == residence && it.active && (demo || it.id > 0) }
    var selectedId by rememberSaveable(residence) { mutableIntStateOf(-1) }
    val worker = people.firstOrNull { it.id == selectedId } ?: people.firstOrNull()
    var entry by rememberSaveable { mutableStateOf(true) }
    var shiftId by rememberSaveable(worker?.id) { mutableIntStateOf(0) }
    var roomId by rememberSaveable(worker?.id) { mutableIntStateOf(0) }
    LaunchedEffect(worker?.id) { entry = worker?.entry == null }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Registrar asistencia", "$residence · Coordinadora", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(today, color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Pill("◷ $clock h", PaleTeal, Teal)
            }
            val withoutEntry = people.filter { it.entry == null && !it.absent }
            if (onAllEntries != null && withoutEntry.isNotEmpty()) {
                AllEntriesCard(withoutEntry, shifts, rooms, busy, onAllEntries)
            }
            if (onAllExits != null && openDepartures.isNotEmpty()) {
                AllExitsCard(openDepartures, busy, onAllExits)
            }
            if (people.isEmpty())
                Text("No hay personal activo para registrar.", color = Muted, fontSize = 12.sp)
            else {
                val options = people.map { "${it.name} · SC-${it.id.toString().padStart(3, '0')}" }
                val selection =
                    if (worker != null) {
                        "${worker.name} · SC-${worker.id.toString().padStart(3, '0')}"
                    } else {
                        "Seleccionar"
                    }
                Choice("Seleccionar persona", selection, options) { selected ->
                    val index = options.indexOf(selected)
                    if (index >= 0) {
                        selectedId = people[index].id
                    }
                }
                if (worker != null) {
                    Column(
                        Modifier.fillMaxWidth()
                            .border(1.dp, Line, Shape)
                            .background(Color.White, Shape)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(worker.name)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    worker.name,
                                    color = Ink,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                )
                                Text(
                                    "${worker.type} · SC-${worker.id.toString().padStart(3, '0')}",
                                    color = Muted,
                                    fontSize = 10.sp,
                                )
                            }
                        }
                        DetailRow("Horario asignado", "${worker.start}–${worker.end}")
                        DetailRow("Entrada registrada", worker.entry ?: "Pendiente")
                        DetailRow("Salida registrada", worker.exit ?: "Pendiente")
                        Pill(
                            when {
                                worker.exit != null -> "Jornada completa"
                                worker.absent -> "Falta registrada hoy"
                                worker.entry != null -> "Entrada registrada · Salida pendiente"
                                else -> "Entrada pendiente"
                            },
                            if (worker.exit != null) Green else Amber,
                            if (worker.exit != null) Color(0xFF237452) else Color(0xFF966000),
                        )
                    }
                    Text(
                        "¿Qué deseas registrar?",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                    )
                    Row(
                        Modifier.fillMaxWidth().border(1.dp, Line, RoundedCornerShape(50)),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        listOf(true to "Entrada", false to "Salida").forEach { (isEntry, label) ->
                            Box(
                                Modifier.weight(1f)
                                    .background(
                                        if (entry == isEntry) PaleTeal else Color.Transparent,
                                        RoundedCornerShape(50),
                                    )
                                    .clickable { entry = isEntry }
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    color = if (entry == isEntry) Teal else Muted,
                                    fontSize = 12.sp,
                                    fontWeight =
                                        if (entry == isEntry) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                    val shift = shifts.firstOrNull { it.id == worker.shiftId } ?: shifts.firstOrNull { it.id == shiftId }
                    val room = rooms.firstOrNull { it.id == worker.roomId } ?: rooms.firstOrNull { it.id == roomId }
                    if (!demo && worker.entry == null) {
                        if (shifts.none { it.id == worker.shiftId }) {
                            Choice("Turno", shift?.name ?: "Seleccionar", shifts.map { it.name }) { value ->
                                shiftId = shifts.first { it.name == value }.id
                            }
                        }
                        if (rooms.none { it.id == worker.roomId }) {
                            Choice("Sala", room?.name ?: "Seleccionar", rooms.map { it.name }) { value ->
                                roomId = rooms.first { it.name == value }.id
                            }
                        }
                        if (shifts.isEmpty() || rooms.isEmpty()) {
                            Text("Conéctate para cargar los turnos y salas.", color = Muted, fontSize = 11.sp)
                        }
                    }
                    val allowed =
                        if (entry) worker.entry == null && !worker.absent
                        else worker.entry != null && worker.exit == null
                    Column(
                        Modifier.fillMaxWidth().background(PaleBlue, Shape).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DetailRow(
                            "Hora de ${if (entry) "entrada" else "salida"} a registrar",
                            clock,
                        )
                        Text(
                            if (allowed)
                                "Registrarás la ${if (entry) "entrada" else "salida"} de ${worker.name} en tu estancia. Aún no está confirmada."
                            else if (entry && worker.absent) "Esta persona tiene registrada una falta hoy."
                            else if (entry) "La entrada de esta persona ya está registrada."
                            else if (worker.entry == null)
                                "Primero registra la entrada de esta persona."
                            else "La salida de esta persona ya está registrada.",
                            color = Muted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                    PrimaryButton(
                        "Registrar ${if (entry) "entrada" else "salida"} · $clock",
                        { onRegister(worker, entry, shift, room?.id ?: 0) },
                        if (entry) Icons.Default.Login else Icons.Default.Logout,
                        enabled = allowed && !busy && (demo || (shift != null && room != null)),
                    )
                }
            }
            if (demo) DemoNote()
        }
    }
}

// Tarjeta para registrar la entrada de todo el personal que todavía no la tiene
@Composable
private fun AllEntriesCard(
    people: List<Worker>,
    shifts: List<Shift>,
    rooms: List<Option>,
    busy: Boolean,
    onConfirm: (Shift, Int) -> Unit,
) {
    var shiftId by rememberSaveable { mutableIntStateOf(0) }
    var roomId by rememberSaveable { mutableIntStateOf(0) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val shift = shifts.firstOrNull { it.id == shiftId } ?: shifts.firstOrNull()
    val room = rooms.firstOrNull { it.id == roomId } ?: rooms.firstOrNull()
    val needsChoice = people.any { worker -> shifts.none { it.id == worker.shiftId } || rooms.none { it.id == worker.roomId } }
    Column(
        Modifier.fillMaxWidth().background(PaleBlue, Shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Entrada de todos", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(
            "${people.size} persona(s) todavía no tienen entrada hoy. Se registra a la hora actual; " +
                "quien llegue después de su turno queda con retardo.",
            color = Muted,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
        if (needsChoice) {
            Choice("Turno (para quien no tiene horario)", shift?.name ?: "Seleccionar", shifts.map { it.name }) { value ->
                shiftId = shifts.first { it.name == value }.id
            }
            Choice("Sala (para quien no tiene horario)", room?.name ?: "Seleccionar", rooms.map { it.name }) { value ->
                roomId = rooms.first { it.name == value }.id
            }
        }
        if (shifts.isEmpty() || rooms.isEmpty()) {
            Text("Conéctate para cargar los turnos y salas.", color = Muted, fontSize = 11.sp)
        }
        PrimaryButton(
            "Registrar entrada de todos (${people.size})",
            { confirm = true },
            Icons.Default.Groups,
            enabled = !busy && shift != null && room != null,
        )
    }
    if (confirm && shift != null && room != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Registrar entrada de todos") },
            text = {
                Text(
                    "Se registrará la entrada de ${people.size} persona(s) a las $clock: " +
                        people.joinToString(", ") { it.name } + "."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; onConfirm(shift, room.id) }) { Text("Registrar") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun AllExitsCard(
    departures: List<OpenDeparture>,
    busy: Boolean,
    onConfirm: (List<OpenDeparture>) -> Unit,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val people = departures.distinctBy { it.workerId }
    Column(
        Modifier.fillMaxWidth().background(PaleBlue, Shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Salida de todos", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text("Marca la salida de quienes ya tienen entrada.", color = Muted, fontSize = 11.sp)
        PrimaryButton(
            "Registrar salida de todos (${people.size})",
            { confirm = true },
            Icons.Default.Logout,
            enabled = !busy,
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Registrar salida de todos") },
            text = {
                Text("Se registrarán ${departures.size} salida(s) a las $clock para " +
                    people.joinToString(", ") { it.name } + ".")
            },
            confirmButton = {
                TextButton(
                    onClick = { confirm = false; onConfirm(departures) },
                    enabled = !busy,
                ) { Text("Registrar salidas") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

// Muestra el registro que se acaba de guardar
@Composable
fun ConfirmationMockup(
    record: AttendanceRecord?,
    workers: List<Worker>,
    onAgain: () -> Unit,
    onHome: () -> Unit,
    demo: Boolean = true,
    queued: Boolean = false,
) {
    val worker = workers.firstOrNull { it.id == record?.workerId }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Asistencia registrada", "Coordinadora · ${record?.residence ?: ""}")
        Column(
            Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.size(72.dp).background(PaleTeal, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Check, null, Modifier.size(35.dp), tint = Teal)
            }
            Text(
                "${if (record?.isEntry == true) "Entrada" else "Salida"} registrada",
                color = Ink,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (queued) "Guardada en el dispositivo a las ${record?.time ?: ""}. Pendiente de enviar."
                else "La ${if (record?.isEntry == true) "entrada" else "salida"} de ${record?.name ?: ""} quedó registrada correctamente a las ${record?.time ?: ""}.",
                color = Muted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
            if (worker != null)
                Column(
                    Modifier.fillMaxWidth()
                        .border(1.dp, Line, Shape)
                        .background(Color.White, Shape)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            worker.name,
                            Modifier.weight(1f),
                            fontWeight = FontWeight.Bold,
                            color = Ink,
                            fontSize = 14.sp,
                        )
                        if (queued) Pill("Pendiente de enviar", Amber, Color(0xFF966000))
                        else Pill("✓ Confirmada", Green, Color(0xFF237452))
                    }
                    Text(worker.type, color = Muted, fontSize = 10.sp)
                    DetailRow("Estancia", worker.residence)
                    DetailRow("Fecha", today)
                    DetailRow("Horario asignado", "${worker.start}–${worker.end}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(
                            Modifier.weight(1f)
                                .background(SoftGray, RoundedCornerShape(6.dp))
                                .padding(10.dp)
                        ) {
                            Text("Entrada", color = Muted, fontSize = 10.sp)
                            Text(
                                worker.entry ?: "—",
                                color = Teal,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(
                            Modifier.weight(1f)
                                .background(SoftGray, RoundedCornerShape(6.dp))
                                .padding(10.dp)
                        ) {
                            Text("Salida", color = Muted, fontSize = 10.sp)
                            Text(
                                worker.exit ?: "—",
                                color = Teal,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            PrimaryButton("Registrar otra asistencia", onAgain, Icons.Default.Add)
            SecondaryButton("Volver al inicio", onHome)
            if (demo) DemoNote()
        }
    }
}
