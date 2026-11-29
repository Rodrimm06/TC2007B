package com.example.tc2007b.data

import com.example.tc2007b.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// Error que regresa la API (401, 403, 409, 422...) con su mensaje
class ApiException(val code: Int, message: String) : Exception(message)

// Cliente HTTP minimo para la API de FastAPI (sin librerias externas)
object ApiClient {
    // Se configura en gradle.properties o local.properties con apiBaseUrl=https://xxxx.trycloudflare.com
    private val baseUrl = BuildConfig.API_BASE_URL.trimEnd('/')

    // Token JWT de la sesion actual. Solo vive en memoria: al cerrar sesion o la app se pierde
    @Volatile var token: String? = null

    suspend fun get(path: String): String = request("GET", path, null)

    suspend fun post(path: String, body: JSONObject): String = request("POST", path, body.toString())

    suspend fun put(path: String, body: JSONObject?): String =
        request("PUT", path, body?.toString())

    suspend fun getArray(path: String): JSONArray = JSONArray(get(path))

    suspend fun getObject(path: String): JSONObject = JSONObject(get(path))

    // Hace la peticion en un hilo de red. Lanza IOException si no hay conexion y ApiException si
    // la API responde con error
    private suspend fun request(method: String, path: String, body: String?): String =
        withContext(Dispatchers.IO) {
            val conn = URL(baseUrl + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("Accept", "application/json")
                token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code !in 200..299) throw ApiException(code, detalle(code, text))
                text
            } finally {
                conn.disconnect()
            }
        }

    // Saca un mensaje entendible del cuerpo de error de FastAPI
    private fun detalle(code: Int, text: String): String {
        val detail =
            try {
                JSONObject(text).opt("detail")
            } catch (e: Exception) {
                null
            }
        return when {
            code == 429 -> "Demasiados intentos. Espera un minuto e inténtalo de nuevo."
            code == 422 && detail !is String -> "Revisa los datos capturados."
            detail is String -> detail
            detail is JSONObject && detail.has("mensaje") -> detail.getString("mensaje")
            else -> "Error del servidor ($code)"
        }
    }

    fun esSinConexion(e: Throwable) = e is IOException
}
