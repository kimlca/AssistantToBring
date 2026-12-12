package io.github.kimlca.assistanttobring.keep

import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.core.SoftwareAesGcm
import io.github.kimlca.assistanttobring.keep.api.KeepApi
import io.github.kimlca.assistanttobring.keep.api.KeepApiException
import io.github.kimlca.assistanttobring.keep.auth.FakeAuthTransport
import io.github.kimlca.assistanttobring.keep.auth.GoogleAuthClient
import io.github.kimlca.assistanttobring.keep.auth.KeepAccount
import io.github.kimlca.assistanttobring.keep.auth.KeepAccountStore
import io.github.kimlca.assistanttobring.keep.auth.KeepAuthException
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
import java.io.IOException

class KeepSetupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val transport = FakeAuthTransport()
    private lateinit var accounts: KeepAccountStore
    private lateinit var setup: KeepSetup
    private lateinit var inbox: KeepInbox

    @Before
    fun setUp() {
        server.start()
        accounts = KeepAccountStore(SecretStore(tmp.root, SoftwareAesGcm()))
        inbox = KeepInbox(KeepStateStore(File(tmp.root, "state.json")))
        setup = KeepSetup(accounts, GoogleAuthClient(transport), inbox) { tokens ->
            KeepApi(OkHttpClient(), tokens, server.url("/notes/v1/"))
        }
    }

    @After
    fun tearDown() = server.close()

    private fun keep(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())
    private fun accessTokenOk() = transport.reply(200, "Auth=ya29.A\nExpiry=${System.currentTimeMillis() / 1000 + 3600}\n")

    @Test
    fun `cookie is exchanged, account saved, lists counted across pages`() {
        transport.reply(200, "Token=aas_et/MASTER\n")
        accessTokenOk()
        keep("""{"toVersion":"v1","truncated":true,"nodes":[
            {"id":"l1","type":"LIST","parentId":"root","title":"Posteingang"},
            {"id":"l2","type":"LIST","parentId":"root","title":"Alt"},
            {"id":"i1","type":"LIST_ITEM","parentId":"l1","text":"Milch"}]}""")
        keep("""{"toVersion":"v2","truncated":false,"nodes":[
            {"id":"l2","type":"LIST","parentId":"root","title":"Alt","timestamps":{"trashed":"2026-11-01T00:00:00.000Z"}},
            {"id":"l3","type":"LIST","parentId":"root","title":"Baumarkt"}]}""")

        val result = setup.connect(" me@example.com ", Secret(" oauth2_4/COOKIE "))

        assertEquals(listOf("Baumarkt", "Posteingang"), result.lists.map { it.title })
        assertEquals("oauth2_4/COOKIE", transport.sent[0]["Token"])
        assertEquals("aas_et/MASTER", transport.sent[1]["EncryptedPasswd"])
        val ready = accounts.load() as KeepAccountStore.State.Ready
        assertEquals(KeepAccount("me@example.com", accounts.androidId(), Secret("aas_et/MASTER")), ready.account)
        // Second page asked for the version the first one returned.
        server.takeRequest()
        assertTrue(server.takeRequest().body!!.utf8().contains("\"targetVersion\":\"v1\""))
    }

    @Test
    fun `existing master token is used as is`() {
        accessTokenOk()
        keep("""{"toVersion":"v1"}""")
        setup.connect("me@example.com", Secret("aas_et/MINE"))
        assertEquals(1, transport.sent.size)
        assertEquals("aas_et/MINE", transport.sent[0]["EncryptedPasswd"])
    }

    @Test
    fun `unknown token format is refused without any request`() {
        expect<KeepAuthException.UnknownTokenFormat> { setup.connect("me@example.com", Secret("ya29.xyz")) }
        assertEquals(0, transport.sent.size)
        assertEquals(KeepAccountStore.State.NotSetUp, accounts.load())
    }

    @Test
    fun `rejected master token is not saved`() {
        transport.reply(403, "Error=BadAuthentication\n")
        expect<KeepAuthException.BadAuthentication> { setup.connect("me@example.com", Secret("aas_et/BAD")) }
        assertEquals(KeepAccountStore.State.NotSetUp, accounts.load())
    }

    @Test
    fun `exchanged master token is kept when only the network failed afterwards`() {
        transport.reply(200, "Token=aas_et/MASTER\n")
        transport.fail(IOException("offline"))
        expect<KeepAuthException.Network> { setup.connect("me@example.com", Secret("oauth2_4/C")) }
        assertTrue(accounts.load() is KeepAccountStore.State.Ready)
    }

    @Test
    fun `login stays saved when only Keep fails, and can be re-tested`() {
        accessTokenOk()
        server.enqueue(MockResponse.Builder().code(500).build())
        expect<KeepApiException.Http> { setup.connect("me@example.com", Secret("aas_et/M")) }
        assertTrue(accounts.load() is KeepAccountStore.State.Ready)

        keep("""{"toVersion":"v1","nodes":[{"id":"l1","type":"LIST","parentId":"root","title":""}]}""")
        assertEquals(listOf(""), setup.refresh().lists.map { it.title })
        assertEquals(1, transport.sent.size) // cached access token reused
    }

    @Test
    fun `sign out forgets tokens and the local lists`() {
        accessTokenOk()
        keep("""{"toVersion":"v1","nodes":[{"id":"l","type":"LIST","parentId":"root","title":"A"}]}""")
        setup.connect("me@example.com", Secret("aas_et/M"))
        setup.signOut()
        assertEquals(KeepAccountStore.State.NeedsLogin("me@example.com"), accounts.load())
        assertTrue(inbox.overview().lists.isEmpty())
    }

    @Test
    fun `forceFullResync restarts from scratch once`() {
        accessTokenOk()
        keep("""{"toVersion":"v1","truncated":true,"nodes":[{"id":"x","type":"LIST","parentId":"root","title":"Stale"}]}""")
        keep("""{"toVersion":"v2","forceFullResync":true}""")
        keep("""{"toVersion":"v9","nodes":[{"id":"y","type":"LIST","parentId":"root","title":"Fresh"}]}""")
        assertEquals(listOf("Fresh"), setup.connect("me@example.com", Secret("aas_et/M")).lists.map { it.title })
        server.takeRequest(); server.takeRequest()
        assertTrue(!server.takeRequest().body!!.utf8().contains("targetVersion"))
    }

    private inline fun <reified E : Throwable> expect(block: () -> Unit): E {
        try {
            block()
        } catch (e: Throwable) {
            if (e is E) return e
            throw AssertionError("Expected ${E::class.simpleName}, got $e", e)
        }
        throw AssertionError("Expected ${E::class.simpleName}, nothing thrown")
    }
}
