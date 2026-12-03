package com.example.tc2007b

import android.util.Base64
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.tc2007b.data.SessionStore
import com.example.tc2007b.data.json
import com.example.tc2007b.data.sessionFromToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SavedSessionTest {
    @Test
    fun restoresSessionFromEncryptedLocalData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "sonrisas-${UUID.randomUUID()}.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val preferences = PreferenceDataStoreFactory.create(scope = scope) { file }
            val claims = json(
                "sub" to "4", "rol" to "COORDINADORA", "estancia_id" to 1,
                "exp" to (System.currentTimeMillis() / 1000 + 600),
            )
            val payload = Base64.encodeToString(
                claims.toString().toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
            )
            val token = "local.$payload.demo"
            val session = sessionFromToken("https://prueba.invalid", "prueba@example.com", token)
            SessionStore(context, preferences).save(session)
            assertFalse(preferences.data.first().asMap().values.any { it.toString().contains(token) })

            val reopened = SessionStore(context, preferences)
            assertEquals(session, reopened.read())
            reopened.clear()
            assertNull(reopened.read())
        } finally {
            scope.cancel()
            file.delete()
        }
    }
}
