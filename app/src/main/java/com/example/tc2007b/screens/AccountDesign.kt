package com.example.tc2007b.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tc2007b.components.Choice
import com.example.tc2007b.components.Field
import com.example.tc2007b.components.PrimaryButton
import com.example.tc2007b.components.ScreenHeader
import com.example.tc2007b.components.SecondaryButton
import com.example.tc2007b.data.Account
import com.example.tc2007b.data.Option
import com.example.tc2007b.data.PendingChange
import com.example.tc2007b.model.role
import com.example.tc2007b.ui.theme.Ink
import com.example.tc2007b.ui.theme.Muted
import org.json.JSONObject

@Composable
fun AddAccount(
    offices: List<Option>,
    busy: Boolean,
    online: Boolean,
    error: String,
    onBack: () -> Unit,
    onSave: (String, String, String, role, Int?) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var profile by rememberSaveable { mutableStateOf("Coordinadora") }
    var office by rememberSaveable { mutableStateOf("") }
    val selected = offices.firstOrNull { it.name == office }
    val direction = profile == "Dirección"
    val validEmail = android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val validPassword = password.length >= 10 && password.toByteArray(Charsets.UTF_8).size <= 72
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Registrar usuario", "Dirección", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Nombre completo", name, { name = it })
            Field("Correo electrónico", email, { email = it })
            Field("Contraseña", password, { password = it }, password = true)
            Text("Usa una contraseña de 10 caracteres como mínimo.", fontSize = 11.sp, color = Muted)
            Choice("Perfil", profile, listOf("Coordinadora", "Dirección")) { profile = it }
            if (!direction) {
                Choice("Estancia", selected?.name ?: "Seleccionar", offices.map { it.name }) { office = it }
            }
            if (!online) Text("Conéctate a internet para registrar una cuenta.", color = Muted, fontSize = 12.sp)
            if (error.isNotEmpty()) Text(error, color = Ink, fontSize = 12.sp)
            PrimaryButton(
                if (busy) "Guardando…" else "Guardar usuario",
                {
                    val secret = password
                    password = ""
                    onSave(name.trim(), email.trim(), secret, if (direction) role.direccion else role.coordinacion, if (direction) null else selected?.id)
                },
                enabled = online && !busy && name.isNotBlank() && name.length <= 255 && email.length <= 255 &&
                    validEmail && validPassword && (direction || selected != null),
            )
            SecondaryButton("Cancelar", onBack)
        }
    }
}

@Composable
fun PendingScreen(
    items: List<PendingChange>,
    busy: Boolean,
    names: Map<Int, String> = emptyMap(),
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onDiscard: (Int) -> Unit,
) {
    var discard by remember { mutableStateOf<PendingChange?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Registros pendientes", "Guardados en el dispositivo", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (items.isEmpty()) Text("No hay registros pendientes.", color = Muted)
            for (item in items) {
                val payload = JSONObject(item.contents)
                val title = if (item.kind == "personal") payload.optString("nombre")
                    else "${item.kind.replaceFirstChar { it.uppercase() }} · ${names[payload.optInt("id_personal")] ?: "Persona ${payload.optInt("id_personal")}"}"
                Text(title, color = Ink)
                Text(item.error.ifEmpty { "Pendiente de enviar" }, color = Muted, fontSize = 12.sp)
                TextButton(onClick = { discard = item }, enabled = !busy) { Text("Descartar") }
            }
            if (items.isNotEmpty()) PrimaryButton("Reintentar envío", onRetry, enabled = !busy)
        }
    }
    val item = discard
    if (item != null) {
        AlertDialog(
            onDismissRequest = { discard = null },
            title = { Text("Descartar registro local") },
            text = { Text("Se quitará este registro de la lista de pendientes del teléfono.") },
            confirmButton = {
                TextButton(onClick = { discard = null; onDiscard(item.id) }) { Text("Descartar") }
            },
            dismissButton = {
                TextButton(onClick = { discard = null }) { Text("Cancelar") }
            },
        )
    }
}

// Alta de una estancia nueva con su primera sala (Dirección)
@Composable
fun AddResidence(
    busy: Boolean,
    online: Boolean,
    error: String,
    onBack: () -> Unit,
    onSave: (String, String, String, Int) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    var room by rememberSaveable { mutableStateOf("Sala general") }
    var minimum by rememberSaveable { mutableStateOf("1") }
    val count = minimum.trim().toIntOrNull()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Nueva estancia", "Dirección", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Nombre de la estancia", name, { name = it })
            Field("Ubicación", location, { location = it })
            Text("La estancia necesita al menos una sala para registrar asistencia.", fontSize = 11.sp, color = Muted)
            Field("Nombre de la primera sala", room, { room = it })
            Field("Personal mínimo en la sala", minimum, { minimum = it.filter(Char::isDigit).take(3) })
            if (!online) Text("Conéctate a internet para registrar la estancia.", color = Muted, fontSize = 12.sp)
            if (error.isNotEmpty()) Text(error, color = Ink, fontSize = 12.sp)
            PrimaryButton(
                if (busy) "Guardando…" else "Guardar estancia",
                { onSave(name.trim(), location.trim(), room.trim(), count ?: 1) },
                enabled = online && !busy && name.isNotBlank() && name.length <= 255 && location.isNotBlank() &&
                    location.length <= 255 && room.isNotBlank() && room.length <= 255 && count != null && count in 1..1000,
            )
            SecondaryButton("Cancelar", onBack)
        }
    }
}

// Lista de cuentas para que Dirección pueda eliminarlas
@Composable
fun AccountsScreen(
    accounts: List<Account>,
    offices: List<Option>,
    ownId: Int,
    busy: Boolean,
    online: Boolean,
    error: String,
    onBack: () -> Unit,
    onDelete: (Account) -> Unit,
) {
    var remove by remember { mutableStateOf<Account?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Usuarios", "Dirección", back = onBack)
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!online) Text("Conéctate a internet para ver y eliminar cuentas.", color = Muted, fontSize = 12.sp)
            if (error.isNotEmpty()) Text(error, color = Ink, fontSize = 12.sp)
            if (accounts.isEmpty() && online && error.isEmpty()) Text(if (busy) "Cargando…" else "No hay cuentas.", color = Muted)
            for (account in accounts) {
                val office = offices.firstOrNull { it.id == account.officeId }?.name
                Text(account.name, color = Ink)
                Text(
                    (if (account.direction) "Dirección" else "Coordinadora · ${office ?: "Estancia ${account.officeId}"}") +
                        " · ${account.email}" + if (account.access) "" else " · Sin acceso",
                    color = Muted,
                    fontSize = 11.sp,
                )
                if (account.id == ownId) Text("Tu cuenta", color = Muted, fontSize = 11.sp)
                else if (account.access) TextButton(onClick = { remove = account }, enabled = online && !busy) { Text("Eliminar cuenta") }
            }
        }
    }
    val item = remove
    if (item != null) {
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Eliminar cuenta") },
            text = {
                Text(
                    "${item.name} ya no podrá entrar a la app. Si la cuenta ya registró asistencias, se conserva su nombre " +
                        "en el historial (quién capturó cada dato) y solo se le quita el acceso."
                )
            },
            confirmButton = { TextButton(onClick = { remove = null; onDelete(item) }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancelar") } },
        )
    }
}
