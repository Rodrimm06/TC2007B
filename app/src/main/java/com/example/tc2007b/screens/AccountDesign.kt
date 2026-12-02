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
