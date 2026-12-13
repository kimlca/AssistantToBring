package io.github.kimlca.assistanttobring.alexa

import io.github.kimlca.assistanttobring.alexa.api.AlexaListsApi
import io.github.kimlca.assistanttobring.alexa.auth.AlexaSession
import io.github.kimlca.assistanttobring.alexa.auth.AlexaSessionSource
import io.github.kimlca.assistanttobring.core.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class AlexaInboxTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var api: AlexaListsApi
    private lateinit var file: File
    private lateinit var inbox: AlexaInbox

    /** Answers by path: lists/fetch → [lists], items → [items] for that list id. */
    private var lists = "[]"
    private val items = mutableMapOf<String, String>()
    private val changes = mutableListOf<String>()
    private val changeReplies = mutableMapOf<String, MockResponse>()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (request.method == "PUT" || request.method == "DELETE") {
                    changes += request.method + " " + path.substringAfter("/lists/") + "?" + request.url.encodedQuery + " " + request.body?.utf8().orEmpty()
                    val id = path.substringAfterLast("/")
                    return changeReplies[id] ?: MockResponse.Builder().code(200).body(
                        if (request.method == "PUT") """{"itemInfoList":[{"itemId":"$id","itemName":"x","itemStatus":"COMPLETE","version":9}]}""" else "",
                    ).build()
                }
                val body = when {
                    path.endsWith("/lists/fetch") -> """{"listInfoList":$lists}"""
                    path.endsWith("/items/fetch") -> {
                        val id = path.substringAfter("/lists/").substringBefore("/items")
                        """{"itemInfoList":${items[id] ?: "[]"}}"""
                    }
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().code(200).body(body).build()
            }
        }
        server.start()
        val sessions = object : AlexaSessionSource {
            override fun session() = AlexaSession(Secret("c=1"), Secret("x"), "amazon.de", Instant.EPOCH)
            override fun invalidate(session: AlexaSession) = Unit
        }
        api = AlexaListsApi(OkHttpClient(), sessions) { host -> server.url("/$host/") }
        file = File(tmp.root, "alexa_state.json")
        inbox = AlexaInbox(file)
    }

    @After
    fun tearDown() = server.close()

    private fun item(id: String, name: String, status: String = "ACTIVE", extra: String = "") =
        """{"itemId":"$id","itemName":"$name","itemStatus":"$status","version":1$extra}"""

    @Test
    fun `built-in lists first, open entries with details, completed counted`() {
        lists = """[
            {"listId":"C","listName":"Baumarkt","listType":"CUSTOM","totalActiveItemsCount":"{\"count\":0}"},
            {"listId":"T","listName":null,"listType":"TO_DO","totalActiveItemsCount":{"count":0}},
            {"listId":"S","listName":null,"listType":"SHOPPING_LIST","totalActiveItemsCount":3}]"""
        items["S"] = "[" + listOf(
            item("1", "Milch", extra = ""","quantity":"2","note":"laktosefrei""""),
            item("2", "Brot"),
            item("3", "Eier", status = "COMPLETE"),
            item("4", "  "),
        ).joinToString(",") + "]"

        val overview = inbox.refresh(api)
        assertEquals(listOf("S", "T", "C"), overview.lists.map { it.id })
        assertEquals("", overview.lists[0].name)
        assertEquals(listOf("Milch", "Brot"), overview.lists[0].preview)
        assertFalse(overview.lists[0].incomplete) // 3 active fetched (one blank), count 3

        val selected = inbox.select("S")
        assertEquals(listOf("Milch", "Brot"), selected.open.map { it.text })
        assertEquals("2 · laktosefrei", selected.open[0].details)
        assertNull(selected.open[1].details)
        assertEquals(1, selected.completedCount)
    }

    @Test
    fun `the SHOP type seen on amazon_de sorts as the shopping list`() {
        lists = """[
            {"listId":"C","listName":"Baumarkt","listType":"CUSTOM"},
            {"listId":"S","listName":null,"listType":"SHOP"}]"""
        val overview = inbox.refresh(api)
        assertEquals(listOf("S", "C"), overview.lists.map { it.id })
    }

    @Test
    fun `fewer active entries than Alexa counts marks the list incomplete`() {
        lists = """[{"listId":"S","listType":"SHOPPING_LIST","totalActiveItemsCount":"{\"count\":5}"}]"""
        items["S"] = "[" + item("1", "Milch") + "]"
        assertTrue(inbox.refresh(api).lists.single().incomplete)
    }

    @Test
    fun `selection survives restart, vanished list is reported`() {
        lists = """[{"listId":"S","listType":"SHOPPING_LIST"}]"""
        inbox.refresh(api)
        inbox.select("S")
        assertEquals("S", AlexaInbox(file).overview().selected?.id)

        lists = "[]"
        val overview = AlexaInbox(file).refresh(api)
        assertNull(overview.selected)
        assertTrue(overview.selectedMissing)
    }

    @Test
    fun `raw fields are kept in the stored state`() {
        lists = """[{"listId":"S","listType":"SHOPPING_LIST"}]"""
        items["S"] = "[" + item("1", "Milch", extra = ""","futureField":{"a":1}""") + "]"
        inbox.refresh(api)
        val stored = Json.parseToJsonElement(file.readText()).jsonObject
        val first = (stored["items"]!!.jsonObject["S"] as kotlinx.serialization.json.JsonArray)[0] as JsonObject
        assertEquals("{\"a\":1}", first["futureField"].toString())
    }

    @Test
    fun `damaged state reads as empty`() {
        file.writeText("nope")
        assertTrue(inbox.overview().lists.isEmpty())
    }

    // --- A3: checking off or deleting ---

    private fun readList() {
        lists = """[{"listId":"S","listType":"SHOP"}]"""
        items["S"] = "[" + listOf(
            item("1", "Milch", extra = ""","quantity":"2""""),
            item("2", "Brot"),
            item("3", "Eier"),
        ).joinToString(",") + "]"
        inbox.refresh(api)
        inbox.select("S")
    }

    @Test
    fun `clear checks off unchanged items with their version`() {
        readList()
        val done = inbox.clear(api, "S", setOf("1", "2"), unchanged = { it.text != "Brot" }, delete = false)
        assertEquals(setOf("1"), done)
        val change = changes.single()
        assertTrue(change, change.startsWith("PUT S/items/1?version=1 "))
        assertTrue(change, change.contains(""""type":"itemStatus","value":"COMPLETE""""))
        assertTrue(change, change.contains(""""type":"itemName","value":"Milch""""))
        assertEquals(listOf("Brot", "Eier"), inbox.overview().open.map { it.text })
        assertEquals(1, inbox.overview().completedCount)
    }

    @Test
    fun `delete sends DELETE with the version and drops the item`() {
        readList()
        val done = inbox.clear(api, "S", setOf("2"), unchanged = { true }, delete = true)
        assertEquals(setOf("2"), done)
        assertTrue(changes.single().startsWith("DELETE S/items/2?version=1"))
        assertEquals(listOf("Milch", "Eier"), inbox.overview().open.map { it.text })
        assertEquals(0, inbox.overview().completedCount)
    }

    @Test
    fun `an item Amazon refuses (edited meanwhile) is left alone, the others go on`() {
        readList()
        changeReplies["1"] = MockResponse.Builder().code(409).build()
        val done = inbox.clear(api, "S", setOf("1", "3"), unchanged = { true }, delete = false)
        assertEquals(setOf("3"), done)
        assertEquals(listOf("Milch", "Brot"), inbox.overview().open.map { it.text })
    }

    @Test
    fun `an answer that still shows the item active is no confirmation`() {
        readList()
        changeReplies["1"] = MockResponse.Builder().code(200)
            .body("""{"itemInfoList":[{"itemId":"1","itemName":"Milch","itemStatus":"ACTIVE","version":2}]}""").build()
        assertTrue(inbox.clear(api, "S", setOf("1"), unchanged = { true }, delete = false).isEmpty())
    }

    @Test
    fun `a server error stops and keeps what was confirmed before`() {
        readList()
        changeReplies["2"] = MockResponse.Builder().code(503).build()
        val error = runCatching { inbox.clear(api, "S", setOf("1", "2", "3"), unchanged = { true }, delete = false) }.exceptionOrNull()
        assertTrue(error is io.github.kimlca.assistanttobring.alexa.api.AlexaApiException.Http)
        assertEquals(listOf("Brot", "Eier"), inbox.overview().open.map { it.text })
    }
}
