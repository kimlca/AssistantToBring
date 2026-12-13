package io.github.kimlca.assistanttobring.sync

import io.github.kimlca.assistanttobring.bring.BringCatalog
import io.github.kimlca.assistanttobring.bring.BringDestination
import io.github.kimlca.assistanttobring.bring.api.BringApiException
import io.github.kimlca.assistanttobring.bring.api.BringChange
import io.github.kimlca.assistanttobring.keep.api.KeepApiException
import io.github.kimlca.assistanttobring.sync.TransferJournal.Entry
import io.github.kimlca.assistanttobring.sync.TransferJournal.Key
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class TransferTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeSource(override val name: String, var snapshot: Snapshot?) : TransferSource {
        var failure: Exception? = null
        override fun cached() = snapshot
        override fun fetch(): Snapshot? {
            failure?.let { throw it }
            return snapshot
        }
    }

    /** A Bring! list in memory. Adding the same itemId again replaces it, as a sketch of Bring!. */
    private class FakeBring : BringDestination {
        override val listUuid = "BRING"
        override val listName = "Test"
        override val dictionary = BringCatalog.Dictionary("de-DE", mapOf("Rahm" to "Sahne", "Milch" to "Milch"))
        val items = LinkedHashMap<String, Pair<String, String>>() // itemId -> (spec, uuid)
        val sent = mutableListOf<List<BringChange>>()
        var failAdd: Exception? = null
        var dropOnAdd = false
        var crashAfterAdd = false

        override fun purchase() = items.map { (id, v) ->
            JsonObject(mapOf("itemId" to JsonPrimitive(id), "specification" to JsonPrimitive(v.first), "uuid" to JsonPrimitive(v.second)))
        }

        override fun add(changes: List<BringChange>) {
            failAdd?.let { throw it }
            sent += changes
            if (!dropOnAdd) changes.forEach { items[it.itemId] = it.spec to it.uuid }
            if (crashAfterAdd) throw Crash()
        }
    }

    private class Crash : RuntimeException("process died")

    private val keep = FakeSource("keep", Snapshot("K", listOf(SourceItem("k1", "Wurst"), SourceItem("k2", "sahne"))))
    private val alexa = FakeSource("alexa", null)
    private val bring = FakeBring()
    private var bringReady = true
    private val journal by lazy { TransferJournal(File(tmp.root, "journal.json")) }
    private var uuids = 0
    private val transfer by lazy {
        Transfer(
            sources = listOf(keep, alexa),
            destination = { if (bringReady) bring else throw IllegalStateException("No target list") },
            journal = journal,
            clock = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC),
            newUuid = { "u${++uuids}" },
        )
    }

    private fun entry(source: String, id: String) = journal.load().entries[Key(source, id)]

    @Test
    fun `new items go to Bring once, mapped to the catalog, and are remembered`() {
        val run = transfer.run()
        assertEquals(mapOf("Wurst" to ("" to "u1"), "Rahm" to ("" to "u2")), bring.items)
        val keepResult = run.sources.first { it.source == "keep" }
        assertEquals(2, keepResult.sent)
        assertTrue(run.sources.first { it.source == "alexa" }.skipped)
        assertEquals(Entry.State.IN_BRING, entry("keep", "k2")?.state)
        assertEquals("Rahm", entry("keep", "k2")?.bringItemId)

        val again = transfer.run()
        assertEquals(1, bring.sent.size)
        assertEquals(2, again.sources.first { it.source == "keep" }.earlier)
        assertEquals(mapOf("keep" to 0), transfer.status().waiting)
    }

    @Test
    fun `items stay pending with their uuid when Bring fails, and the retry reuses it`() {
        bring.failAdd = BringApiException.Http(503)
        val run = transfer.run()
        assertEquals(Failure(Failure.Kind.HTTP, "503"), run.bringFailure)
        assertEquals(Entry.State.PENDING, entry("keep", "k1")?.state)
        assertEquals(mapOf("keep" to 2), transfer.status().waiting)

        bring.failAdd = null
        transfer.run()
        assertEquals(listOf("u1", "u2"), bring.sent.single().map { it.uuid })
        assertEquals(Entry.State.IN_BRING, entry("keep", "k1")?.state)
    }

    @Test
    fun `a crash after Bring took the items is not sent twice`() {
        bring.crashAfterAdd = true
        runCatching { transfer.run() }
        bring.crashAfterAdd = false
        assertEquals(Entry.State.PENDING, entry("keep", "k1")?.state)

        val run = transfer.run()
        assertEquals(1, bring.sent.size)
        assertEquals(2, run.sources.first { it.source == "keep" }.sent)
        assertEquals(Entry.State.IN_BRING, entry("keep", "k1")?.state)
    }

    @Test
    fun `an article already on the Bring list is not added again`() {
        bring.items["Wurst"] = "1 kg" to "theirs"
        val run = transfer.run()
        assertEquals(listOf("Rahm"), bring.sent.single().map { it.itemId })
        assertEquals("1 kg" to "theirs", bring.items["Wurst"])
        assertEquals(1, run.sources.first { it.source == "keep" }.alreadyOnList)
        assertEquals(Entry.State.IN_BRING, entry("keep", "k1")?.state)
    }

    @Test
    fun `sent but not on the list afterwards stays pending`() {
        bring.dropOnAdd = true
        val run = transfer.run()
        assertEquals(2, run.sources.first { it.source == "keep" }.unconfirmed)
        assertNull(run.bringFailure)
        assertEquals(Entry.State.PENDING, entry("keep", "k2")?.state)
    }

    @Test
    fun `one failing source does not stop the other`() {
        alexa.snapshot = Snapshot("A", listOf(SourceItem("a1", "Milch", "2 Liter")))
        keep.failure = KeepApiException.Network(IOException("offline"))
        val run = transfer.run()
        assertEquals(Failure(Failure.Kind.NETWORK), run.sources.first { it.source == "keep" }.failure)
        assertEquals(1, run.sources.first { it.source == "alexa" }.sent)
        assertEquals("2 Liter" to "u1", bring.items["Milch"])
    }

    @Test
    fun `the same article from both sources is sent once`() {
        keep.snapshot = Snapshot("K", listOf(SourceItem("k1", "Milch")))
        alexa.snapshot = Snapshot("A", listOf(SourceItem("a1", "milch")))
        transfer.run()
        assertEquals(1, bring.sent.single().size)
        assertEquals(Entry.State.IN_BRING, entry("keep", "k1")?.state)
        assertEquals(Entry.State.IN_BRING, entry("alexa", "a1")?.state)
    }

    @Test
    fun `without a Bring target nothing is sent and nothing is remembered`() {
        bringReady = false
        val run = transfer.run()
        assertEquals(Failure(Failure.Kind.NOT_READY), run.bringFailure)
        assertTrue(journal.load().entries.isEmpty())
        assertEquals(1, journal.load().runs.size)
    }

    @Test
    fun `items that left the source are forgotten, an edited item is new`() {
        transfer.run()
        keep.snapshot = Snapshot("K", listOf(SourceItem("k2", "2 Liter Milch")))
        transfer.run()
        assertNull(entry("keep", "k1"))
        assertEquals("Milch", entry("keep", "k2")?.bringItemId)
        assertEquals("2 Liter" to "u3", bring.items["Milch"])
    }

    @Test
    fun `an incomplete source forgets nothing`() {
        transfer.run()
        keep.snapshot = Snapshot("K", emptyList(), complete = false)
        transfer.run()
        assertEquals(Entry.State.IN_BRING, entry("keep", "k1")?.state)
    }

    @Test
    fun `the journal survives a restart and keeps the last runs`() {
        repeat(25) { transfer.run() }
        val reloaded = TransferJournal(File(tmp.root, "journal.json")).load()
        assertEquals(20, reloaded.runs.size)
        assertEquals(journal.load().entries, reloaded.entries)
        assertEquals(transfer.status().runs.first(), reloaded.runs.first())
    }

    @Test
    fun `failures carry no secrets`() {
        assertEquals(Failure(Failure.Kind.INTERNAL, "IllegalArgumentException"), Failure.of(IllegalArgumentException("token=abc")))
        assertEquals(Failure.Kind.SIGN_IN, Failure.of(BringApiException.Unauthorized()).kind)
    }
}
