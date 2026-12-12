package io.github.kimlca.assistanttobring.keep.auth

import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.core.SoftwareAesGcm
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class KeepTokenProviderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var now = Instant.parse("2026-12-12T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant() = now
    }
    private val transport = FakeAuthTransport()
    private val auth = GoogleAuthClient(transport, clock)
    private val account = KeepAccount("me@example.com", "0123456789abcdef", Secret("aas_et/M"))
    private val cipher = SoftwareAesGcm()
    private val store by lazy { KeepAccountStore(SecretStore(tmp.root, cipher)) }

    private fun answer(token: String, validForSeconds: Long) =
        transport.reply(200, "Auth=$token\nExpiry=${now.epochSecond + validForSeconds}\n")

    @Test
    fun `token is cached until five minutes before expiry`() {
        val provider = KeepTokenProvider(auth, account, store, clock)
        answer("ya29.one", 3600)
        assertEquals("ya29.one", provider.token().expose())
        now = now.plusSeconds(3600 - 301)
        assertEquals("ya29.one", provider.token().expose())
        assertEquals(1, transport.sent.size)

        now = now.plusSeconds(2)
        answer("ya29.two", 3600)
        assertEquals("ya29.two", provider.token().expose())
        assertEquals(2, transport.sent.size)
    }

    @Test
    fun `cached token survives a new process`() {
        answer("ya29.one", 3600)
        KeepTokenProvider(auth, account, store, clock).token()
        val again = KeepTokenProvider(auth, account, KeepAccountStore(SecretStore(tmp.root, cipher)), clock)
        assertEquals("ya29.one", again.token().expose())
        assertEquals(1, transport.sent.size)
    }

    @Test
    fun `invalidate forces a fresh token`() {
        val provider = KeepTokenProvider(auth, account, store, clock)
        answer("ya29.one", 3600)
        val first = provider.token()
        provider.invalidate(first)
        answer("ya29.two", 3600)
        assertEquals("ya29.two", provider.token().expose())
    }

    @Test
    fun `invalidating an older token keeps the newer one`() {
        val provider = KeepTokenProvider(auth, account, store, clock)
        answer("ya29.one", 3600)
        provider.token()
        provider.invalidate(Secret("ya29.stale"))
        assertEquals("ya29.one", provider.token().expose())
        assertEquals(1, transport.sent.size)
    }
}
