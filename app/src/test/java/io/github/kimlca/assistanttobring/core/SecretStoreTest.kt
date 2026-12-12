package io.github.kimlca.assistanttobring.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SecretStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val cipher = SoftwareAesGcm()
    private val dir: File by lazy { File(tmp.root, "secrets") }
    private val store by lazy { SecretStore(dir, cipher) }

    private val token = Secret("aas_et/AbC+/x==")

    @Test
    fun `missing secret reads as Missing`() {
        assertEquals(SecretStore.Read.Missing, store.read("master_token"))
    }

    @Test
    fun `written secret reads back`() {
        store.write("master_token", token)
        assertEquals(SecretStore.Read.Present(token), store.read("master_token"))
    }

    @Test
    fun `secret survives a new store instance`() {
        store.write("master_token", token)
        assertEquals(SecretStore.Read.Present(token), SecretStore(dir, cipher).read("master_token"))
    }

    @Test
    fun `overwrite replaces the value and leaves no temp file`() {
        store.write("master_token", token)
        store.write("master_token", Secret("aas_et/second"))
        assertEquals(SecretStore.Read.Present(Secret("aas_et/second")), store.read("master_token"))
        assertEquals(listOf("master_token.bin"), dir.list()!!.toList())
    }

    @Test
    fun `file holds no plaintext`() {
        store.write("master_token", token)
        val bytes = File(dir, "master_token.bin").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(bytes.contains("aas_et"))
        assertFalse(bytes.contains("AbC"))
    }

    @Test
    fun `tampered file reads as Unreadable`() {
        store.write("master_token", token)
        val file = File(dir, "master_token.bin")
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertTrue(store.read("master_token") is SecretStore.Read.Unreadable)
    }

    @Test
    fun `file moved to another name does not decrypt`() {
        store.write("master_token", token)
        File(dir, "master_token.bin").copyTo(File(dir, "bring_password.bin"))
        assertTrue(store.read("bring_password") is SecretStore.Read.Unreadable)
    }

    @Test
    fun `lost key reads as Unreadable, not as a crash`() {
        store.write("master_token", token)
        val storeWithNewKey = SecretStore(dir, SoftwareAesGcm())
        val result = storeWithNewKey.read("master_token")
        assertTrue(result is SecretStore.Read.Unreadable)
        assertFalse(result.toString().contains("aas_et"))
    }

    @Test
    fun `delete removes the secret`() {
        store.write("master_token", token)
        store.delete("master_token")
        assertEquals(SecretStore.Read.Missing, store.read("master_token"))
        store.delete("master_token") // deleting twice is fine
    }

    @Test
    fun `Present toString hides the secret`() {
        assertEquals("Present(secret=Secret(***))", SecretStore.Read.Present(token).toString())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `names cannot escape the directory`() {
        store.write("../evil", token)
    }

    @Test
    fun `utf8 round trip`() {
        val pw = Secret("pässwörd-€-🛒")
        store.write("bring_password", pw)
        val read = store.read("bring_password") as SecretStore.Read.Present
        assertArrayEquals(pw.expose().toByteArray(), read.secret.expose().toByteArray())
    }
}
