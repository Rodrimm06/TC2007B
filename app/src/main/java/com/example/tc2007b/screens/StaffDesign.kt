package com.example.tc2007b.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tc2007b.components.Avatar
import com.example.tc2007b.components.Choice
import com.example.tc2007b.components.DemoNote
import com.example.tc2007b.data.positions
import com.example.tc2007b.components.Field
import com.example.tc2007b.components.Pill
import com.example.tc2007b.components.PrimaryButton
import com.example.tc2007b.components.ScreenHeader
import com.example.tc2007b.components.SecondaryButton
import com.example.tc2007b.model.Worker
import com.example.tc2007b.ui.theme.Green
import com.example.tc2007b.ui.theme.Ink
import com.example.tc2007b.ui.theme.Line
import com.example.tc2007b.ui.theme.Muted
import com.example.tc2007b.ui.theme.PaleTeal
import com.example.tc2007b.ui.theme.SoftGray
import com.example.tc2007b.ui.theme.Teal

// Lista del personal de la estancia
@Composable
fun StaffMockup(
    residence: String,
    workers: List<Worker>,
    onAdd: () -> Unit,
    onPerson: (Worker) -> Unit,
    demo: Boolean = true,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var active by rememberSaveable { mutableStateOf(true) }
    val people = workers.filter { it.residence == residence }
    val filtered =
        people.filter {
            it.active == active &&
                (it.name.contains(search, true) || it.type.contains(search, true))
        }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Personal", "$residence · Tu estancia asignada", "Coordinadora")
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                search,
                { search = it },
                Modifier.fillMaxWidth(),
                placeholder = {
                    Text("Buscar por nombre o puesto", fontSize = 12.sp, color = Muted)
                },
                leadingIcon = {
                    Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = Muted)
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors =
                    OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = SoftGray,
                        focusedContainerColor = SoftGray,
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = Teal,
                    ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = active,
                    onClick = { active = true },
                    label = { Text("Activo · ${people.count { it.active }}", fontSize = 11.sp) },
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PaleTeal,
                            selectedLabelColor = Teal,
                        ),
                )
                FilterChip(
                    selected = !active,
                    onClick = { active = false },
                    label = { Text("Terminado · ${people.count { !it.active }}", fontSize = 11.sp) },
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PaleTeal,
                            selectedLabelColor = Teal,
                        ),
                )
            }
            PrimaryButton("Agregar personal", onAdd, Icons.Default.Add)
            Text(
                "PERSONAL ${if (active) "ACTIVO" else "TERMINADO"} · ${filtered.size} PERSONAS",
                color = Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
            if (filtered.isEmpty())
                Text("No se encontraron personas.", color = Muted, fontSize = 12.sp)
            filtered.forEach { worker ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPerson(worker) }.padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(worker.name)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            worker.name,
                            color = Ink,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(worker.type, color = Muted, fontSize = 10.sp)
                        if (worker.active) Text("${worker.start}–${worker.end}", color = Muted, fontSize = 10.sp)
                        else if (worker.leaveDate.isNotEmpty()) Text("Baja: ${worker.leaveDate}", color = Muted, fontSize = 10.sp)
                    }
                    Pill(
                        if (worker.active) "Activo" else "Terminado",
                        if (worker.active) Green else SoftGray,
                        if (worker.active) Color(0xFF237452) else Muted,
                    )
                }
                HorizontalDivider(color = Line)
            }
            if (demo) DemoNote()
        }
    }
}

// Formulario para agregar personal (RF-02: solo nombre y tipo, RNF-11)
@Composable
fun AddWorkerMockup(
    residence: String,
    onBack: () -> Unit,
    demo: Boolean = true,
    busy: Boolean = false,
    onSave: (String, String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(positions.values.first()) }
    var error by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Agregar personal", "Coordinadora · $residence", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Registra el nombre y el tipo de personal de la persona en tu estancia.", color = Muted, fontSize = 11.sp)
            Column { Field("Nombre completo", name, { name = it }) }
            Choice("Tipo de personal", type, positions.values.toList()) { type = it }
            Text("Estancia asignada", color = Muted, fontSize = 10.sp)
            Row(
                Modifier.fillMaxWidth()
                    .background(SoftGray, RoundedCornerShape(6.dp))
                    .border(1.dp, Line, RoundedCornerShape(6.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(residence, Modifier.weight(1f), color = Ink, fontSize = 12.sp)
                Icon(Icons.Default.Lock, null, Modifier.size(16.dp), tint = Muted)
            }
            Text("Asignada a tu cuenta. No se puede modificar.", color = Muted, fontSize = 10.sp)
            if (error.isNotEmpty())
                Text(error, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
            PrimaryButton(
                "Guardar personal",
                {
                    error = if (name.isBlank() || name.length > 255) "Escribe el nombre completo." else ""
                    if (error.isEmpty()) onSave(name.trim(), type)
                },
                Icons.Default.Check,
                enabled = !busy,
            )
            SecondaryButton("Cancelar", onBack)
            if (demo) DemoNote()
        }
    }
}

// Datos de una persona del personal, con la baja (estatus terminado y fecha de baja) y la opción de eliminar
@Composable
fun WorkerDetail(
    worker: Worker?,
    onBack: () -> Unit,
    demo: Boolean = true,
    busy: Boolean = false,
    online: Boolean = true,
    onDismiss: ((String) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    var askLeave by rememberSaveable { mutableStateOf(false) }
    var askDelete by rememberSaveable { mutableStateOf(false) }
    var leaveDate by rememberSaveable { mutableStateOf(java.time.LocalDate.now(com.example.tc2007b.data.serviceZone).toString()) }
    var dateError by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Detalle del personal", worker?.residence ?: "Personal", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (worker == null) Text("No se encontró a la persona.", color = Ink)
            else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(worker.name, Modifier.weight(1f), color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Pill(
                        if (worker.active) "Activo" else "Terminado",
                        if (worker.active) Green else SoftGray,
                        if (worker.active) Color(0xFF237452) else Muted,
                    )
                }
                Text(worker.type, color = Muted)
                if (worker.active) {
                    Text("Horario: ${worker.start}–${worker.end}", color = Ink)
                    Text("Entrada: ${worker.entry ?: "Sin registrar"}", color = Ink)
                    Text("Salida: ${worker.exit ?: "Sin registrar"}", color = Ink)
                } else {
                    Text("Fecha de baja: ${worker.leaveDate.ifEmpty { "Sin registrar" }}", color = Ink)
                }
                if (!demo && worker.id > 0 && (onDismiss != null || onDelete != null)) {
                    if (!online) Text("Conéctate a internet para dar de baja o eliminar.", color = Muted, fontSize = 11.sp)
                    if (worker.active && onDismiss != null) {
                        PrimaryButton("Dar de baja (terminado)", { dateError = ""; askLeave = true }, Icons.Default.PersonOff, enabled = online && !busy)
                    }
                    if (onDelete != null) {
                        SecondaryButton("Eliminar persona", { askDelete = true }, Icons.Default.Delete)
                        Text(
                            "Eliminar es solo para altas capturadas por error. Si ya tiene asistencias, dala de baja para conservar su historial.",
                            color = Muted,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
            SecondaryButton("Volver", onBack)
            if (demo) DemoNote()
        }
    }
    if (worker != null && askLeave && onDismiss != null) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            title = { Text("Dar de baja a ${worker.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Su estatus cambiará a terminado y ya no aparecerá para registrar asistencia. Su historial se conserva.", fontSize = 12.sp)
                    Field("Fecha de baja (AAAA-MM-DD)", leaveDate, { leaveDate = it.take(10) })
                    if (dateError.isNotEmpty()) Text(dateError, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val date = try { java.time.LocalDate.parse(leaveDate.trim()) } catch (_: Exception) { null }
                    val today = java.time.LocalDate.now(com.example.tc2007b.data.serviceZone)
                    dateError = when {
                        date == null -> "Escribe la fecha como 2026-12-02."
                        date.isAfter(today) -> "La fecha de baja no puede ser futura."
                        else -> ""
                    }
                    if (date != null && dateError.isEmpty()) {
                        askLeave = false
                        onDismiss(date.toString())
                    }
                }, enabled = online && !busy) { Text("Dar de baja") }
            },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text("Cancelar") } },
        )
    }
    if (worker != null && askDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Eliminar a ${worker.name}") },
            text = { Text("Se borrará del catálogo de personal. Esta acción no se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = { askDelete = false; onDelete() }, enabled = online && !busy) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancelar") } },
        )
    }
}
