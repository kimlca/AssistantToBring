package io.github.kimlca.assistanttobring.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore

/**
 * Runs against the real Android Keystore, so it needs a device or emulator:
 * `./gradlew connectedDebugAndroidTest`. Uses its own key alias and directory
 * and removes both afterwards, so the app's real secrets are not touched.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreSecretStoreTest {

    private val alias = "assistanttobring.test.${System.nanoTime()}"
    private val dir = File(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
        "secret-store-test-${System.nanoTime()}",
    )

    @After
    fun cleanUp() {
        dir.deleteRecursively()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }

    @Test
    fun roundTripThroughTheKeystore() {
        val store = SecretStore(dir, KeystoreAesGcm(alias))
        val token = Secret("aas_et/instrumented+/=")
        store.write("master_token", token)
        assertEquals(SecretStore.Read.Present(token), SecretStore(dir, KeystoreAesGcm(alias)).read("master_token"))
    }

    @Test
    fun deletedKeyReadsAsUnreadable() {
        val store = SecretStore(dir, KeystoreAesGcm(alias))
        store.write("master_token", Secret("aas_et/x"))
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        assertTrue(store.read("master_token") is SecretStore.Read.Unreadable)
    }

    @Test
    fun tamperedBlobReadsAsUnreadable() {
        val store = SecretStore(dir, KeystoreAesGcm(alias))
        store.write("master_token", Secret("aas_et/x"))
        val file = File(dir, "master_token.bin")
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertTrue(store.read("master_token") is SecretStore.Read.Unreadable)
    }
}
