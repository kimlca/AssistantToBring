package io.github.kimlca.assistanttobring.bring.auth

import io.github.kimlca.assistanttobring.core.AccessToken
import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.core.SoftwareAesGcm
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class BringTokenProviderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val now = Instant.parse("2026-12-12T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val cipher = SoftwareAesGcm()
    private val store by lazy { BringAccountStore(SecretStore(tmp.root, cipher)) }
    private lateinit var auth: BringAuthClient

    private val account = BringAccount("me@example.org", "user-uuid", "public-uuid", null)

    @Before
    fun setUp() {
        server.start()
        auth = BringAuthClient(OkHttpClient(), server.url("/rest/"), clock)
    }

    @After
    fun tearDown() = server.close()

    private fun login(accessExpires: Instant) =
        store.save(BringLogin(account, Secret("ref-1"), AccessToken(Secret("acc-1"), accessExpires)))

    @Test
    fun `store round trips the account and never needs the password`() {
        assertEquals(BringAccountStore.State.NotSetUp, store.load())
        login(now.plusSeconds(3600))
        val again = BringAccountStore(SecretStore(tmp.root, cipher))
        assertEquals(BringAccountStore.State.Ready(account, Secret("ref-1")), again.load())
        assertEquals(AccessToken(Secret("acc-1"), now.plusSeconds(3600)), again.loadAccessToken())
        store.expire()
        assertEquals(BringAccountStore.State.NeedsLogin("me@example.org"), store.load())
        store.signOut()
        assertEquals(BringAccountStore.State.NotSetUp, store.load())
    }

    @Test
    fun `a valid stored access token is used without a request`() {
        login(now.plusSeconds(3600))
        assertEquals("acc-1", BringTokenProvider(auth, account, store, clock).token().expose())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an expiring token is refreshed and a new refresh token kept`() {
        login(now.plusSeconds(60))
        server.enqueue(MockResponse.Builder().code(200)
            .body("""{"access_token":"acc-2","refresh_token":"ref-2","token_type":"Bearer","expires_in":3600}""").build())
        val provider = BringTokenProvider(auth, account, store, clock)
        assertEquals("acc-2", provider.token().expose())
        assertEquals("acc-2", provider.token().expose())
        assertEquals(1, server.requestCount)
        assertEquals(BringAccountStore.State.Ready(account, Secret("ref-2")), store.load())
        assertEquals(Secret("acc-2"), store.loadAccessToken()?.token)
    }

    @Test
    fun `invalidate forces a refresh`() {
        login(now.plusSeconds(3600))
        server.enqueue(MockResponse.Builder().code(200)
            .body("""{"access_token":"acc-2","token_type":"Bearer","expires_in":3600}""").build())
        val provider = BringTokenProvider(auth, account, store, clock)
        provider.invalidate(provider.token())
        assertEquals("acc-2", provider.token().expose())
        assertEquals(BringAccountStore.State.Ready(account, Secret("ref-1")), store.load())
    }

    @Test
    fun `a refused refresh token marks the login as expired`() {
        login(now.minusSeconds(1))
        server.enqueue(MockResponse.Builder().code(401).body("{}").build())
        assertThrows(BringAuthException.RefreshRefused::class.java) { BringTokenProvider(auth, account, store, clock).token() }
        assertEquals(BringAccountStore.State.NeedsLogin("me@example.org"), store.load())
        assertNull(store.loadAccessToken())
    }
}
