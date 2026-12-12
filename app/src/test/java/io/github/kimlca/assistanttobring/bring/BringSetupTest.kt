package io.github.kimlca.assistanttobring.bring

import io.github.kimlca.assistanttobring.bring.api.BringApi
import io.github.kimlca.assistanttobring.bring.auth.BringAccountStore
import io.github.kimlca.assistanttobring.bring.auth.BringAuthClient
import io.github.kimlca.assistanttobring.bring.auth.BringAuthException
import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import io.github.kimlca.assistanttobring.core.SoftwareAesGcm
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class BringSetupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val puts = CopyOnWriteArrayList<String>()
    private val purchase = CopyOnWriteArrayList<String>()
    private var settingsCode = 200
    private var loginCode = 200
    private lateinit var setup: BringSetup
    private lateinit var accounts: BringAccountStore

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath.removePrefix("/rest/")
                return when {
                    path == "v2/bringauth" -> MockResponse.Builder().code(loginCode).body(
                        """{"uuid":"U","publicUuid":"P","email":"me@example.org","bringListUUID":"HOME",
                        "access_token":"acc","refresh_token":"ref","token_type":"Bearer","expires_in":3600}""",
                    ).build()
                    path == "bringusers/U/lists" -> ok(
                        """{"lists":[{"listUuid":"TEST","name":"Test","theme":"t"},{"listUuid":"HOME","name":"Zuhause","theme":"t"}]}""",
                    )
                    path == "bringusersettings/U" -> MockResponse.Builder().code(settingsCode).body(
                        """{"usersettings":[],"userlistsettings":[
                        {"listUuid":"TEST","usersettings":[{"key":"listArticleLanguage","value":"de-DE"}]}]}""",
                    ).build()
                    path == "v2/bringusers/U" -> ok("""{"userLocale":{"language":"de","country":"CH"}}""")
                    path.startsWith("v2/bringlists/") && path.endsWith("/items") && request.method == "PUT" -> {
                        val body = request.body!!.utf8()
                        puts += body
                        Json.parseToJsonElement(body).jsonObject["changes"]!!.jsonArray.forEach { c ->
                            val o = c.jsonObject
                            purchase += """{"uuid":"${o["uuid"]!!.jsonPrimitive.content}","itemId":"${o["itemId"]!!.jsonPrimitive.content}","specification":"${o["spec"]!!.jsonPrimitive.content}"}"""
                        }
                        MockResponse.Builder().code(204).build()
                    }
                    path.startsWith("v2/bringlists/") -> ok(
                        """{"uuid":"x","status":"SHARED","items":{"purchase":[${purchase.joinToString(",")}],"recently":[]}}""",
                    )
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        val client = OkHttpClient()
        accounts = BringAccountStore(SecretStore(File(tmp.root, "secrets"), SoftwareAesGcm()))
        val auth = BringAuthClient(client, server.url("/rest/"))
        val catalog = BringCatalog(File(tmp.root, "articles"), { """{"Rahm":"Sahne","Milch":"Milch"}""" })
        setup = BringSetup(
            accounts = accounts,
            auth = auth,
            target = BringTarget(File(tmp.root, "bring_state.json")),
            catalog = catalog,
            apiFactory = { account, tokens -> BringApi(client, account, tokens, server.url("/rest/")) },
            fallbackLocale = { "de-DE" },
            newUuid = { "uuid-${puts.size + 1}" },
        )
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `sign in reads the lists, nothing chosen yet, default list first`() {
        val overview = setup.signIn("me@example.org", Secret("pw"))
        assertEquals(listOf("HOME", "TEST"), overview.lists.map { it.uuid })
        assertTrue(overview.lists.first().isDefault)
        assertNull(overview.selected)
        assertTrue(accounts.load() is BringAccountStore.State.Ready)
        assertEquals(0, puts.size)
    }

    @Test
    fun `choosing a list loads its items in the list's language`() {
        purchase += """{"uuid":"a","itemId":"Rahm","specification":"1 Becher"}"""
        setup.signIn("me@example.org", Secret("pw"))
        val overview = setup.select("TEST")
        assertEquals("TEST", overview.selected?.uuid)
        assertEquals("de-DE", overview.locale)
        assertEquals(listOf(BringSetup.Item("Sahne", "1 Becher")), overview.purchase)
        val again = setup.overview()
        assertEquals(overview.copy(dictionary = again.dictionary), again)
        assertEquals("Rahm", again.dictionary.catalogKey("Sahne"))
    }

    @Test
    fun `test item is mapped, added with a fresh uuid and confirmed`() {
        setup.signIn("me@example.org", Secret("pw"))
        setup.select("TEST")
        val result = setup.addTestItem("2 Liter Milch")
        assertEquals(BringItemMapper.Mapped("Milch", "2 Liter", true), result.mapped)
        assertEquals("Test", result.listName)
        assertTrue(result.confirmed)
        val change = Json.parseToJsonElement(puts.single()).jsonObject["changes"]!!.jsonArray.single().jsonObject
        assertEquals("uuid-1", change["uuid"]!!.jsonPrimitive.content)
        assertEquals(listOf(BringSetup.Item("Milch", "2 Liter")), result.overview.purchase)

        val sahne = setup.addTestItem("sahne")
        assertEquals("Rahm", sahne.mapped.itemId)
        assertEquals("Sahne", sahne.shownAs)
    }

    @Test
    fun `settings that fail do not stop the refresh`() {
        settingsCode = 500
        setup.signIn("me@example.org", Secret("pw"))
        // Falls back to the account's userLocale (de-CH): catalog keys, no translation.
        assertEquals("de-CH", setup.select("TEST").locale)
    }

    @Test
    fun `no target list, no test item`() {
        setup.signIn("me@example.org", Secret("pw"))
        assertThrows(IllegalStateException::class.java) { setup.addTestItem("Milch") }
        assertEquals(0, puts.size)
    }

    @Test
    fun `wrong password stores nothing, sign out forgets everything`() {
        loginCode = 401
        assertThrows(BringAuthException.WrongCredentials::class.java) { setup.signIn("me@example.org", Secret("bad")) }
        assertEquals(BringAccountStore.State.NotSetUp, accounts.load())
        loginCode = 200
        setup.signIn("me@example.org", Secret("pw"))
        setup.select("TEST")
        setup.signOut()
        assertEquals(BringAccountStore.State.NotSetUp, accounts.load())
        assertFalse(setup.overview().lists.isNotEmpty())
    }
}
