package io.github.kimlca.assistanttobring.keep

import io.github.kimlca.assistanttobring.keep.api.FakeTokens
import io.github.kimlca.assistanttobring.keep.api.KeepApi
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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

class KeepInboxTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var api: KeepApi
    private lateinit var file: File
    private lateinit var inbox: KeepInbox

    @Before
    fun setUp() {
        server.start()
        api = KeepApi(OkHttpClient(), FakeTokens("t"), server.url("/notes/v1/"))
        file = File(tmp.root, "keep_state.json")
        inbox = KeepInbox(KeepStateStore(file))
    }

    @After
    fun tearDown() = server.close()

    private fun page(version: String, vararg nodes: String, truncated: Boolean = false) =
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"toVersion":"$version","truncated":$truncated,"nodes":[${nodes.joinToString(",")}]}""",
            ).build(),
        )

    private fun list(id: String, title: String, extra: String = "") =
        """{"id":"$id","type":"LIST","parentId":"root","title":"$title"$extra}"""

    private fun item(id: String, list: String, text: String, sort: Long, checked: Boolean = false, extra: String = "") =
        """{"id":"$id","type":"LIST_ITEM","parentId":"$list","text":"$text","sortValue":"$sort","checked":$checked$extra}"""

    private fun sentTargetVersion(): String? =
        Regex("\"targetVersion\":\"([^\"]+)\"").find(server.takeRequest().body!!.utf8())?.groupValues?.get(1)

    @Test
    fun `first sync loads everything, later ones only changes`() {
        page("v1", list("l1", "Einkauf"), item("a", "l1", "Milch", 2))
        inbox.refresh(api, "me@example.com")
        page("v2", item("b", "l1", "Brot", 3))
        val overview = inbox.select("l1").let { inbox.refresh(api, "me@example.com") }

        assertNull(sentTargetVersion())
        assertEquals("v1", sentTargetVersion())
        assertEquals(listOf("Brot", "Milch"), overview.open.map { it.text })
    }

    @Test
    fun `node without parentId is deleted, other types ignored`() {
        page("v1", list("l1", "Einkauf"), item("a", "l1", "Milch", 2), item("b", "l1", "Brot", 1),
            """{"id":"n","type":"NOTE","parentId":"root","title":"Notiz"}""")
        inbox.refresh(api, "me@example.com")
        inbox.select("l1")
        page("v2", """{"id":"a","kind":"notes#node"}""")
        val overview = inbox.refresh(api, "me@example.com")
        assertEquals(listOf("Brot"), overview.open.map { it.text })
        assertEquals(listOf("Einkauf"), overview.lists.map { it.title })
    }

    @Test
    fun `open entries exclude checked, blank, trashed and deleted ones`() {
        page(
            "v1", list("l1", "Einkauf"),
            item("a", "l1", "Milch", 5),
            item("b", "l1", "Brot", 4, checked = true),
            item("c", "l1", "   ", 3),
            item("d", "l1", "Alt", 2, extra = ""","timestamps":{"deleted":"2026-12-01T00:00:00.000Z"}"""),
            item("e", "l1", "2 Liter Milch", 1, extra = ""","timestamps":{"trashed":"1970-01-01T00:00:00.000Z"}"""),
        )
        inbox.refresh(api, "me@example.com")
        val overview = inbox.select("l1")
        assertEquals(listOf("Milch", "2 Liter Milch"), overview.open.map { it.text })
        assertEquals(listOf("Brot"), overview.checked.map { it.text })
        assertEquals(2, overview.selected!!.openCount)
        assertEquals(1, overview.selected!!.checkedCount)
    }

    @Test
    fun `indented entries follow their parent`() {
        page(
            "v1", list("l1", "Einkauf"),
            item("p1", "l1", "Obst", 30),
            item("c1", "l1", "Äpfel", 5, extra = ""","superListItemId":"p1""""),
            item("c2", "l1", "Birnen", 9, extra = ""","superListItemId":"p1""""),
            item("p2", "l1", "Brot", 20),
            item("top", "l1", "Kaffee", 40),
        )
        inbox.refresh(api, "me@example.com")
        val open = inbox.select("l1").open
        assertEquals(listOf("Kaffee", "Obst", "Birnen", "Äpfel", "Brot"), open.map { it.text })
        assertEquals(listOf(false, false, true, true, false), open.map { it.indented })
    }

    @Test
    fun `lists are sorted, untitled after titled, archived last, with previews`() {
        page(
            "v1",
            list("u", ""), list("b", "beta"), list("a", "Alpha"), list("z", "Archiv", ""","isArchived":true"""),
            list("t", "Weg", ""","timestamps":{"trashed":"2026-12-01T00:00:00.000Z"}"""),
            item("1", "u", "Milch", 9), item("2", "u", "Eier", 8), item("3", "u", "Mehl", 7), item("4", "u", "Salz", 6),
        )
        val overview = inbox.refresh(api, "me@example.com")
        assertEquals(listOf("a", "b", "u", "z"), overview.lists.map { it.id })
        val untitled = overview.lists.first { it.id == "u" }
        assertEquals(listOf("Milch", "Eier", "Mehl"), untitled.preview)
        assertEquals(4, untitled.openCount)
        assertTrue(overview.lists.last().archived)
    }

    @Test
    fun `selection survives restart and full resync`() {
        page("v1", list("l1", "Einkauf"))
        inbox.refresh(api, "me@example.com")
        inbox.select("l1")
        page("v2", """{"irrelevant":1}""", truncated = false)
        server.enqueue(MockResponse.Builder().code(200).body("""{"toVersion":"x","forceFullResync":true}""").build())
        page("v9", list("l1", "Einkauf"))
        val reopened = KeepInbox(KeepStateStore(file))
        reopened.refresh(api, "me@example.com") // v2 page
        val overview = reopened.refresh(api, "me@example.com") // resync
        assertEquals("l1", overview.selected?.id)
    }

    @Test
    fun `selected list that disappears is reported`() {
        page("v1", list("l1", "Einkauf"))
        inbox.refresh(api, "me@example.com")
        inbox.select("l1")
        page("v2", list("l1", "Einkauf", ""","timestamps":{"trashed":"2026-12-01T00:00:00.000Z"}"""))
        val overview = inbox.refresh(api, "me@example.com")
        assertNull(overview.selected)
        assertTrue(overview.selectedMissing)
    }

    @Test
    fun `another account starts from scratch`() {
        page("v1", list("l1", "Einkauf"))
        inbox.refresh(api, "me@example.com")
        inbox.select("l1")
        page("w1", list("m1", "Andere"))
        val overview = inbox.refresh(api, "other@example.com")
        server.takeRequest()
        assertNull(sentTargetVersion())
        assertEquals(listOf("m1"), overview.lists.map { it.id })
        assertNull(overview.selected)
        assertFalse(overview.selectedMissing)
    }

    @Test
    fun `interrupted sync stores nothing`() {
        page("v1", list("l1", "Einkauf"))
        inbox.refresh(api, "me@example.com")
        page("v2", list("l2", "Neu"), truncated = true)
        server.enqueue(MockResponse.Builder().code(500).build())
        try {
            inbox.refresh(api, "me@example.com")
            throw AssertionError("expected failure")
        } catch (_: Exception) {
        }
        assertEquals(listOf("l1"), inbox.overview().lists.map { it.id })
        page("v3")
        inbox.refresh(api, "me@example.com")
        server.takeRequest(); server.takeRequest(); server.takeRequest()
        assertEquals("v1", sentTargetVersion())
    }

    @Test
    fun `damaged state file is treated as empty`() {
        file.writeText("{not json")
        assertTrue(inbox.overview().lists.isEmpty())
        assertNull(inbox.overview().fetchedAt)
    }

    @Test
    fun `merge keeps unknown fields of nodes`() {
        val nodes = mutableMapOf<String, kotlinx.serialization.json.JsonObject>()
        val raw = kotlinx.serialization.json.Json.parseToJsonElement(
            item("a", "l1", "Milch", 1, extra = ""","futureField":{"x":[1,2]}"""),
        ) as kotlinx.serialization.json.JsonObject
        KeepInbox.merge(nodes, listOf(raw))
        assertEquals(raw, nodes["a"])
        // Round trip through the file keeps it too.
        page("v1", list("l1", "L"), item("a", "l1", "Milch", 1, extra = ""","futureField":{"x":[1,2]}"""))
        inbox.refresh(api, "me@example.com")
        assertTrue(file.readText().contains("\"futureField\":{\"x\":[1,2]}"))
    }

    // --- K3: checking off or deleting ---

    private fun synced() {
        page("v1", list("l1", "Einkauf"), item("a", "l1", "Milch", 2, extra = ""","baseVersion":"7","timestamps":{"created":"2026-12-01T00:00:00.000000Z","updated":"2026-12-01T00:00:00.000000Z"}"""), item("b", "l1", "Brot", 1))
        inbox.refresh(api, "me@example.com")
        inbox.select("l1")
        server.takeRequest()
    }

    private fun sentNodes(): List<kotlinx.serialization.json.JsonObject> {
        val body = kotlinx.serialization.json.Json.parseToJsonElement(server.takeRequest().body!!.utf8()) as kotlinx.serialization.json.JsonObject
        return (body["nodes"] as kotlinx.serialization.json.JsonArray).map { it as kotlinx.serialization.json.JsonObject }
    }

    @Test
    fun `clear catches up first, checks off unchanged entries and confirms from the answer`() {
        synced()
        page("v2", item("b", "l1", "Brot und Butter", 1)) // edited meanwhile
        page("v3", item("a", "l1", "Milch", 2, checked = true))
        val done = inbox.clear(api, "me@example.com", "l1", mapOf("a" to "Milch", "b" to "Brot"), delete = false)

        assertEquals(setOf("a"), done)
        assertTrue("catch-up sends nothing", sentNodes().isEmpty())
        val sent = sentNodes().single()
        assertEquals("a", (sent["id"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("true", (sent["checked"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("7", (sent["baseVersion"] as kotlinx.serialization.json.JsonPrimitive).content)
        val timestamps = sent["timestamps"] as kotlinx.serialization.json.JsonObject
        assertTrue(timestamps.containsKey("userEdited"))
        assertEquals("2026-12-01T00:00:00.000000Z", (timestamps["created"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals(listOf("Brot und Butter"), inbox.overview().open.map { it.text })
    }

    @Test
    fun `delete sets timestamps deleted`() {
        synced()
        page("v2")
        page("v3", """{"id":"a","kind":"notes#node"}""")
        val done = inbox.clear(api, "me@example.com", "l1", mapOf("a" to "Milch"), delete = true)
        assertEquals(setOf("a"), done)
        sentNodes()
        val sent = sentNodes().single()
        assertTrue((sent["timestamps"] as kotlinx.serialization.json.JsonObject).containsKey("deleted"))
        assertFalse(sent.containsKey("checked") && (sent["checked"] as kotlinx.serialization.json.JsonPrimitive).content == "true")
    }

    @Test
    fun `entries already checked, gone or from another list are not sent`() {
        synced()
        page("v2", item("a", "l1", "Milch", 2, checked = true))
        val done = inbox.clear(api, "me@example.com", "l1", mapOf("a" to "Milch", "x" to "Käse"), delete = false)
        assertTrue(done.isEmpty())
        assertEquals(1, server.requestCount - 1) // only the catch-up after the first sync
    }

    @Test
    fun `an answer without our entry confirms nothing and forces a full read next time`() {
        synced()
        page("v2")
        page("v3")
        val done = inbox.clear(api, "me@example.com", "l1", mapOf("a" to "Milch"), delete = false)
        assertTrue(done.isEmpty())
        sentNodes(); sentNodes()
        page("v4", list("l1", "Einkauf"), item("b", "l1", "Brot", 1))
        val overview = inbox.refresh(api, "me@example.com")
        assertNull(sentTargetVersion())
        assertEquals("a full read starts empty", listOf("Brot"), overview.open.map { it.text })
    }
}
