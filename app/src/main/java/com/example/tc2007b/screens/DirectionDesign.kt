package com.example.tc2007b.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tc2007b.components.Choice
import com.example.tc2007b.components.DemoNote
import com.example.tc2007b.components.PrimaryButton
import com.example.tc2007b.components.SecondaryButton
import com.example.tc2007b.components.PercentCard
import com.example.tc2007b.components.Pill
import com.example.tc2007b.components.ResidenceCard
import com.example.tc2007b.components.ScreenHeader
import com.example.tc2007b.model.Worker
import com.example.tc2007b.data.Coverage
import com.example.tc2007b.ui.theme.Ink
import com.example.tc2007b.ui.theme.Muted
import com.example.tc2007b.ui.theme.SoftGray
import com.example.tc2007b.ui.theme.today
import java.time.LocalDate

// Resumen de asistencia para dirección
@Composable
fun DirectionMockup(
    name: String,
    workers: List<Worker>,
    onResidence: (String) -> Unit,
    onLogout: () -> Unit,
    residences: List<String> = workers.map { it.residence }.distinct(),
    onAddAccount: (() -> Unit)? = null,
    demo: Boolean = true,
    onAccounts: (() -> Unit)? = null,
    coverage: List<Coverage>? = null,
    coverageDate: LocalDate? = null,
    onCoverageDate: (LocalDate) -> Unit = {},
) {
    var filter by rememberSaveable { mutableStateOf("Todas las estancias") }
    val shown =
        if (filter == "Todas las estancias") workers else workers.filter { it.residence == filter }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader(
            "Hola, $name",
            "Panorama de todas las estancias",
            "Dirección",
            onLogout = onLogout,
        )
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(today, Modifier.weight(1f), color = Muted, fontSize = 11.sp)
                if (demo) Pill("♧ Solo consulta", SoftGray, Muted)
            }
            Choice("Estancia", filter, listOf("Todas las estancias") + residences) { filter = it }
            if (onAddAccount != null) SecondaryButton("Registrar usuario", onAddAccount)
            if (onAccounts != null) SecondaryButton("Ver y eliminar usuarios", onAccounts)
            PercentCard(shown, "Asistencia general de hoy", general = true)
            if (coverageDate != null) {
                DateSearch("Fecha de cobertura", coverageDate, onCoverageDate)
                val results = coverage?.filter { filter == "Todas las estancias" || it.name == filter }
                if (results != null) CoverageList("Cobertura por estancia", results)
                else Text("Cobertura no disponible para esta fecha.", color = Muted, fontSize = 12.sp)
            }
            Text("Por estancia", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            residences
                .filter { filter == "Todas las estancias" || it == filter }
                .forEach { residence ->
                    ResidenceCard(
                        residence,
                        workers.filter { it.residence == residence },
                        { onResidence(residence) },
                    )
                }
            if (demo) DemoNote("Solo consulta · Datos de demostración")
        }
    }
}

// Lista de estancias para dirección
@Composable
fun ResidencesMockup(
    workers: List<Worker>,
    residences: List<String> = workers.map { it.residence }.distinct(),
    demo: Boolean = true,
    onAdd: (() -> Unit)? = null,
    onDelete: ((String) -> Unit)? = null,
    busy: Boolean = false,
    onResidence: (String) -> Unit,
) {
    var remove by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Estancias", if (onAdd == null) "Dirección · Solo consulta" else "Dirección", "Dirección")
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Selecciona una estancia para consultar su asistencia.",
                color = Muted,
                fontSize = 11.sp,
            )
            if (onAdd != null) PrimaryButton("Nueva estancia", onAdd, Icons.Default.Add, enabled = !busy)
            residences.forEach { residence ->
                    ResidenceCard(
                        residence,
                        workers.filter { it.residence == residence },
                        { onResidence(residence) },
                    )
                    if (onDelete != null) {
                        TextButton(onClick = { remove = residence }, enabled = !busy) { Text("Eliminar $residence") }
                    }
                }
            if (demo) DemoNote("Solo consulta · Datos de demostración")
        }
    }
    if (remove.isNotEmpty() && onDelete != null) {
        val name = remove
        AlertDialog(
            onDismissRequest = { remove = "" },
            title = { Text("Eliminar estancia") },
            text = {
                Text(
                    "Se eliminará $name con sus salas. Solo se puede si ya no tiene personal ni cuentas asignadas. " +
                        "Esta acción no se puede deshacer."
                )
            },
            confirmButton = { TextButton(onClick = { remove = ""; onDelete(name) }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { remove = "" }) { Text("Cancelar") } },
        )
    }
}
