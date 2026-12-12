package io.github.kimlca.assistanttobring.alexa

import io.github.kimlca.assistanttobring.alexa.api.AlexaListsApi
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.assistanttobring.alexa.auth.AmazonAuthClient
import io.github.kimlca.assistanttobring.alexa.auth.AmazonLogin
import io.github.kimlca.assistanttobring.alexa.auth.CookieJar
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.core.SoftwareAesGcm
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AlexaSetupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var accounts: AlexaAccountStore
    private lateinit var setup: AlexaSetup

    @Before
    fun setUp() {
        server.start()
        val http = OkHttpClient.Builder().followRedirects(false).build()
        val urlFor = { host: String -> server.url("/$host/") }
        accounts = AlexaAccountStore(SecretStore(File(tmp.root, "s"), SoftwareAesGcm()))
        setup = AlexaSetup(accounts, AmazonAuthClient(http, urlFor), AlexaInbox(File(tmp.root, "a.json"))) { sessions ->
            AlexaListsApi(http, sessions, urlFor)
        }
    }

    @After
    fun tearDown() = server.close()

    private fun reply(body: String, vararg setCookies: String) {
        val b = MockResponse.Builder().code(200).body(body)
        setCookies.forEach { b.addHeader("Set-Cookie", it) }
        server.enqueue(b.build())
    }

    @Test
    fun `login to first preview, then refresh reuses the session`() {
        val request = setup.startLogin()
        assertTrue(request.url.contains(accounts.device().deviceId))

        reply("""{"response":{"success":{"tokens":{"bearer":{"refresh_token":"Atnr|R"}}}}}""")
        reply("""{"marketPlaceDomainName":"www.amazon.de"}""")
        reply("""{"response":{"tokens":{"cookies":{".amazon.de":[{"Name":"session-id","Value":"1"}]}}}}""")
        reply("", "csrf=99")
        reply("""{"listInfoList":[{"listId":"S","listType":"SHOPPING_LIST"}]}""")
        reply("""{"itemInfoList":[{"itemId":"1","itemName":"Milch","itemStatus":"ACTIVE","version":1}]}""")

        val overview = setup.connect(request, "ANcode", CookieJar.parse("session-id=web"))
        assertEquals(listOf("Milch"), overview.lists.single().preview)
        val ready = accounts.load() as AlexaAccountStore.State.Ready
        assertEquals("amazon.de", ready.account.amazonPage)
        assertEquals("Atnr|R", ready.account.refreshToken.expose())
        repeat(6) { server.takeRequest() }

        // Refresh: cookies from the stored session, no new exchange.
        reply("""{"listInfoList":[]}""")
        setup.refresh()
        val lists = server.takeRequest()
        assertEquals("/www.amazon.de/alexashoppinglists/api/v2/lists/fetch", lists.url.encodedPath)
        assertEquals("99", lists.headers["csrf"])
    }

    @Test
    fun `sign-out forgets token and lists but keeps the device`() {
        val device = accounts.device()
        setup.signOut()
        assertEquals(AlexaAccountStore.State.NotSetUp, accounts.load())
        assertEquals(device, accounts.device())
        assertEquals(AmazonLogin.BASE, "amazon.com")
    }
}
