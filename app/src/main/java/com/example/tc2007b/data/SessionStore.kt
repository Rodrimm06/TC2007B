package com.example.tc2007b.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.sessionData by preferencesDataStore(name = "sonrisas_session")

class SessionStore(
    context: Context,
    private val preferences: DataStore<Preferences> = context.sessionData,
) {
    private val server = stringPreferencesKey("server")
    private val email = stringPreferencesKey("email")
    private val token = stringPreferencesKey("token")
    private val displayName = stringPreferencesKey("name")

    suspend fun lastServer(): String = preferences.data.first()[server].orEmpty()

    suspend fun read(): ApiSession? = withContext(Dispatchers.IO) {
        val values = preferences.data.first()
        val savedToken = values[token] ?: return@withContext null
        val savedServer = values[server] ?: return@withContext null
        val savedEmail = values[email] ?: return@withContext null
        val session = runCatching {
            sessionFromToken(savedServer, savedEmail, decrypt(savedToken, savedServer, savedEmail))
                .copy(name = values[displayName].orEmpty())
        }.getOrNull()
        if (session == null || session.expired) {
            clear()
            return@withContext null
        }
        session
    }

    suspend fun save(session: ApiSession) = withContext(Dispatchers.IO) {
        val encrypted = encrypt(session.token, session.server, session.email)
        preferences.edit {
            it[server] = session.server
            it[email] = session.email
            it[token] = encrypted
            it[displayName] = session.name
        }
    }

    suspend fun clear() {
        preferences.edit {
            it.remove(email)
            it.remove(token)
            it.remove(displayName)
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore")
        store.load(null)
        val alias = "sonrisas_token"
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String, server: String, email: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD("$server|$email".toByteArray(Charsets.UTF_8))
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val encrypted = Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$iv.$encrypted"
    }

    private fun decrypt(value: String, server: String, email: String): String {
        val (iv, encrypted) = value.split(".")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        cipher.updateAAD("$server|$email".toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
    }
}
