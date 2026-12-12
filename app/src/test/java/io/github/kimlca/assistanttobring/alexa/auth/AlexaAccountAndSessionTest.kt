package io.github.kimlca.assistanttobring.alexa.auth

import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.core.SoftwareAesGcm
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class AlexaAccountAndSessionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val cipher = SoftwareAesGcm()
    private val store by lazy { AlexaAccountStore(SecretStore(tmp.root, cipher)) }

    @Test
    fun `account store round trips and keeps the device across sign-out`() {
        assertEquals(AlexaAccountStore.State.NotSetUp, store.load())
        val device = store.device()
        val account = AlexaAccount(Secret("Atnr|R"), "amazon.de")
        store.save(account)
        assertEquals(AlexaAccountStore.State.Ready(account), store.load())
        val session = AlexaSession(Secret("a=1"), Secret("c"), "amazon.de", Instant.ofEpochMilli(123))
        store.saveSession(session)
        assertEquals(session, AlexaAccountStore(SecretStore(tmp.root, cipher)).loadSession())
        store.signOut()
        assertEquals(AlexaAccountStore.State.NotSetUp, store.load())
        assertNull(store.loadSession())
        assertEquals(device, store.device())
    }

    private var now = Instant.parse("2026-12-13T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant() = now
    }

    /** Any attempt to reach Amazon throws IllegalStateException, which shows a renewal was tried. */
    private fun offlineAuth() = AmazonAuthClient(OkHttpClient(), { error("offline") }, { now })

    @Test
    fun `session is reused for three days, then renewed`() {
        val account = AlexaAccount(Secret("Atnr|R"), "amazon.de")
        store.saveSession(AlexaSession(Secret("old"), Secret("c"), "amazon.de", now))
        val provider = AlexaSessionProvider(offlineAuth(), account, store, clock)
        assertEquals("old", provider.session().cookies.expose())
        now = now.plus(Duration.ofDays(3)).minusSeconds(1)
        assertEquals("old", provider.session().cookies.expose())
        now = now.plusSeconds(2)
        try {
            provider.session()
            throw AssertionError("expected a renewal attempt")
        } catch (_: IllegalStateException) {
        }
    }

    @Test
    fun `invalidate drops the stored session`() {
        val account = AlexaAccount(Secret("Atnr|R"), "amazon.de")
        val session = AlexaSession(Secret("old"), Secret("c"), "amazon.de", now)
        store.saveSession(session)
        val provider = AlexaSessionProvider(offlineAuth(), account, store, clock)
        provider.session()
        provider.invalidate(session)
        assertNull(store.loadSession())
    }

    @Test
    fun `session of another country site is not reused`() {
        store.saveSession(AlexaSession(Secret("old"), Secret("c"), "amazon.com", now))
        val provider = AlexaSessionProvider(offlineAuth(), AlexaAccount(Secret("Atnr|R"), "amazon.de"), store, clock)
        try {
            provider.session()
            throw AssertionError("expected a renewal attempt")
        } catch (_: IllegalStateException) {
        }
    }
}
