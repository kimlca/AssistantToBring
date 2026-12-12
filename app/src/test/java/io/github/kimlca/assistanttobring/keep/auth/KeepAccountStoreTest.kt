package io.github.kimlca.assistanttobring.keep.auth

import io.github.kimlca.assistanttobring.core.AccessToken
import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.core.SoftwareAesGcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class KeepAccountStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val cipher = SoftwareAesGcm()
    private val dir by lazy { File(tmp.root, "s") }
    private val store by lazy { KeepAccountStore(SecretStore(dir, cipher)) }

    @Test
    fun `fresh install is not set up`() {
        assertEquals(KeepAccountStore.State.NotSetUp, store.load())
    }

    @Test
    fun `android id is 16 hex digits and stable`() {
        val id = store.androidId()
        assertTrue(id, Regex("[0-9a-f]{16}").matches(id))
        assertEquals(id, KeepAccountStore(SecretStore(dir, cipher)).androidId())
    }

    @Test
    fun `saved account loads back`() {
        val account = KeepAccount("me@example.com", store.androidId(), Secret("aas_et/M"))
        store.save(account)
        assertEquals(KeepAccountStore.State.Ready(account), store.load())
    }

    @Test
    fun `sign out keeps e-mail and device id`() {
        val id = store.androidId()
        store.save(KeepAccount("me@example.com", id, Secret("aas_et/M")))
        store.signOut()
        assertEquals(KeepAccountStore.State.NeedsLogin("me@example.com"), store.load())
        assertEquals(id, store.androidId())
    }

    @Test
    fun `unreadable master token asks for a new login`() {
        store.save(KeepAccount("me@example.com", store.androidId(), Secret("aas_et/M")))
        File(dir, "keep_master_token.bin").writeBytes(ByteArray(40))
        assertEquals(KeepAccountStore.State.NeedsLogin("me@example.com"), store.load())
    }

    @Test
    fun `access token round trip and clear`() {
        val token = AccessToken(Secret("ya29.a:b"), Instant.ofEpochSecond(1_800_000_000))
        store.saveAccessToken(token)
        assertEquals(token, store.loadAccessToken())
        store.clearAccessToken()
        assertNull(store.loadAccessToken())
    }

    @Test
    fun `saving a new login drops the old access token`() {
        store.saveAccessToken(AccessToken(Secret("ya29.old"), Instant.ofEpochSecond(1_800_000_000)))
        store.save(KeepAccount("me@example.com", store.androidId(), Secret("aas_et/M")))
        assertNull(store.loadAccessToken())
    }
}
