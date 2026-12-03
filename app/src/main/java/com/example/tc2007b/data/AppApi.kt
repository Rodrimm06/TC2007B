package com.example.tc2007b.data

import android.util.Base64
import com.example.tc2007b.model.role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI

data class ApiSession(
    val server: String,
    val token: String,
    val email: String,
    val id: Int,
    val profile: role,
    val residenceId: Int,
    val expires: Long,
    val name: String = "",
) {
    val owner get() = "$server|$id|${profile.name}|$residenceId"
    val expired get() = System.currentTimeMillis() / 1000 >= expires
}

class ApiError(val status: Int, message: String) : Exception(message)

fun json(vararg fields: Pair<String, Any?>): JSONObject {
    val body = JSONObject()
    for ((key, value) in fields) body.put(key, value ?: JSONObject.NULL)
    return body
}

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)

fun sessionFromToken(server: String, email: String, token: String): ApiSession {
    val part = token.split(".")[1]
    val claims = JSONObject(String(Base64.decode(part, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8))
    val profile = when (claims.getString("rol")) {
        "DIRECCION" -> role.direccion
        "COORDINADORA" -> role.coordinacion
        else -> error("Perfil desconocido")
    }
    val id = claims.getString("sub").toInt()
    val residenceId = claims.optInt("estancia_id")
    check(id > 0 && (profile == role.direccion || residenceId > 0))
    return ApiSession(server, token, email, id, profile, residenceId, claims.getLong("exp"))
}

class AppApi {
    suspend fun login(serverText: String, email: String, password: String): ApiSession {
        val server = serverText.trim().trimEnd('/')
        if (server.isBlank()) throw ApiError(0, "El servidor de la app aún no está configurado.")
        val uri = try {
            URI(server)
        } catch (_: Exception) {
            throw ApiError(0, "El servidor de la app debe tener una dirección válida.")
        }
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null ||
            !uri.path.isNullOrEmpty() || uri.query != null || uri.fragment != null
        ) {
            throw ApiError(0, "El servidor de la app debe tener una dirección HTTPS válida.")
        }
        val body = json("correo" to email, "password" to password)
        val response = JSONObject(request(server, null, "/login", "POST", body))
        return sessionFromToken(server, email, response.getString("access_token")).copy(name = response.text("nombre"))
    }

    suspend fun list(session: ApiSession, path: String): JSONArray =
        JSONArray(request(session.server, session.token, path, "GET", null))

    suspend fun get(session: ApiSession, path: String): JSONObject =
        JSONObject(request(session.server, session.token, path, "GET", null))

    suspend fun post(session: ApiSession, path: String, body: JSONObject): JSONObject =
        JSONObject(request(session.server, session.token, path, "POST", body))

    suspend fun put(session: ApiSession, path: String, body: JSONObject): JSONObject =
        JSONObject(request(session.server, session.token, path, "PUT", body))

    suspend fun delete(session: ApiSession, path: String): JSONObject =
        JSONObject(request(session.server, session.token, path, "DELETE", null))

    private suspend fun request(
        server: String,
        token: String?,
        path: String,
        method: String,
        body: JSONObject?,
    ): String = withContext(Dispatchers.IO) {
        val connection = URI(server + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 6500
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                val message = when (status) {
                    401 -> if (token == null) "Correo o contraseña incorrectos." else "La sesión venció."
                    403 -> "Tu perfil no tiene permiso para realizar esta acción."
                    404 -> "El registro no está disponible en el servidor."
                    // En un conflicto la API explica qué pasó (por ejemplo, por qué no se puede eliminar)
                    409 -> conflictDetail(connection) ?: "Ya existe un registro que entra en conflicto."
                    422 -> "Revisa los datos capturados."
                    429 -> "Hubo demasiados intentos. Intenta más tarde."
                    else -> "El servidor no pudo completar la operación ($status)."
                }
                throw ApiError(status, message)
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun conflictDetail(connection: HttpURLConnection): String? = try {
        val text = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        (JSONObject(text).opt("detail") as? String)?.takeIf { it.isNotBlank() && it.length <= 200 }
    } catch (_: Exception) {
        null
    }
}
