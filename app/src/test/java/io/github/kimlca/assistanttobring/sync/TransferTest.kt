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
import org.junit.Assert.assertFalse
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
        var clearFailure: Exception? = null
        /** Ids the source refuses to clear (e.g. edited meanwhile). */
        val refuse = mutableSetOf<String>()
        /** Confirmed, but the next read still shows them open (a source that did not apply it). */
        var keepOpen = false
        val cleared = mutableListOf<Pair<ClearMode, List<String>>>()

        override fun cached() = snapshot
        override fun fetch(): Snapshot? {
            failure?.let { throw it }
            return snapshot
        }

        override fun clear(listId: String, items: List<SourceItem>, mode: ClearMode): Set<String> {
            clearFailure?.let { throw it }
            val done = items.map { it.id }.filterNot { it in refuse }
            cleared += mode to done
            if (!keepOpen) snapshot = snapshot?.let { s -> s.copy(items = s.items.filterNot { it.id in done }) }
            return done.toSet()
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

        var reads = 0

        override fun purchase() = also { reads++ }.items.map { (id, v) ->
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
    private var mode = ClearMode.OFF
    private var now = Instant.parse("2026-12-13T10:00:00Z")
    /** The Bring! list as the app knows it locally; null: unknown, Bring! is always asked. */
    private var localTarget: String? = null
    private var destinations = 0
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }
    private val transfer by lazy {
        Transfer(
            sources = listOf(keep, alexa),
            destination = { destinations++; if (bringReady) bring else throw IllegalStateException("No target list") },
            journal = journal,
            clock = clock,
            newUuid = { "u${++uuids}" },
            clearMode = { mode },
            targetListUuid = { localTarget },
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

    // --- K3 / A3: checking off or deleting in the source ---

    @Test
    fun `confirmed items are checked off in the source and then forgotten`() {
        mode = ClearMode.CHECK
        val run = transfer.run()
        assertEquals(listOf(ClearMode.CHECK to listOf("k1", "k2")), keep.cleared)
        assertEquals(2, run.sources.first { it.source == "keep" }.cleared)
        assertEquals(ClearMode.CHECK, run.clearMode)
        assertEquals(Entry.State.CLEARED, entry("keep", "k1")?.state)

        val next = transfer.run()
        assertNull("gone from the source, so forgotten", entry("keep", "k1"))
        assertEquals(1, bring.sent.size)
        assertEquals(0, next.sources.first { it.source == "keep" }.cleared)
    }

    @Test
    fun `delete mode is passed to the source`() {
        mode = ClearMode.DELETE
        val run = transfer.run()
        assertEquals(listOf(ClearMode.DELETE to listOf("k1", "k2")), keep.cleared)
        assertEquals(ClearMode.DELETE, run.clearMode)
    }

    @Test
    fun `items transferred while clearing was off are cleared once it is on, without sending again`() {
        transfer.run()
        assertTrue(keep.cleared.isEmpty())
        mode = ClearMode.CHECK
        val run = transfer.run()
        assertEquals(1, bring.sent.size)
        assertEquals(2, run.sources.first { it.source == "keep" }.earlier)
        assertEquals(listOf(ClearMode.CHECK to listOf("k1", "k2")), keep.cleared)
    }

    @Test
    fun `nothing is cleared when Bring fails or does not confirm`() {
        mode = ClearMode.CHECK
        bring.failAdd = BringApiException.Http(503)
        transfer.run()
        assertTrue(keep.cleared.isEmpty())

        bring.failAdd = null
        bring.dropOnAdd = true
        val run = transfer.run()
        assertEquals(2, run.sources.first { it.source == "keep" }.unconfirmed)
        assertTrue(keep.cleared.isEmpty())
        assertEquals(Entry.State.PENDING, entry("keep", "k1")?.state)
    }

    @Test
    fun `nothing is cleared when Bring is not ready`() {
        mode = ClearMode.CHECK
        transfer.run()
        keep.cleared.clear()
        keep.snapshot = Snapshot("K", listOf(SourceItem("k3", "Brot")))
        bringReady = false
        transfer.run()
        assertTrue(keep.cleared.isEmpty())
    }

    @Test
    fun `a refused item stays in Bring state and is tried again, never sent twice`() {
        mode = ClearMode.CHECK
        keep.refuse += "k2"
        val run = transfer.run()
        val result = run.sources.first { it.source == "keep" }
        assertEquals(1, result.cleared)
        assertEquals(1, result.notCleared)
        assertEquals(Entry.State.IN_BRING, entry("keep", "k2")?.state)

        keep.refuse.clear()
        transfer.run()
        assertEquals(listOf("k2"), keep.cleared.last().second)
        assertEquals(1, bring.sent.size)
    }

    @Test
    fun `a source that cannot be reached for clearing keeps its items for the next run`() {
        mode = ClearMode.CHECK
        keep.clearFailure = IOException("offline")
        val run = transfer.run()
        val result = run.sources.first { it.source == "keep" }
        assertEquals(Failure(Failure.Kind.NETWORK), result.clearFailure)
        assertEquals(2, result.notCleared)
        assertEquals(2, result.sent)
        assertEquals(Entry.State.IN_BRING, entry("keep", "k1")?.state)

        keep.clearFailure = null
        transfer.run()
        assertEquals(listOf("k1", "k2"), keep.cleared.single().second)
        assertEquals(1, bring.sent.size)
    }

    @Test
    fun `a cleared item that still shows open is cleared again, not sent again`() {
        mode = ClearMode.CHECK
        keep.keepOpen = true
        transfer.run()
        transfer.run()
        assertEquals(2, keep.cleared.size)
        assertEquals(1, bring.sent.size)
        assertEquals(mapOf("keep" to 0), transfer.status().waiting)
    }

    @Test
    fun `an item edited after sending is sent as new, and only the new text is cleared`() {
        mode = ClearMode.OFF
        transfer.run()
        keep.snapshot = Snapshot("K", listOf(SourceItem("k1", "Milch"), SourceItem("k2", "sahne")))
        mode = ClearMode.CHECK
        transfer.run()
        assertEquals(listOf("Wurst", "Rahm", "Milch"), bring.items.keys.toList())
        assertEquals(listOf("k1", "k2"), keep.cleared.single().second)
        assertEquals("Milch", entry("keep", "k1")?.text)
    }

    @Test
    fun `an article Bring already has with another note stays in the source`() {
        mode = ClearMode.CHECK
        bring.items["Milch"] = "1 Liter" to "x"
        bring.items["Wurst"] = "" to "y"
        keep.snapshot = Snapshot("K", listOf(SourceItem("k1", "2 Liter Milch"), SourceItem("k2", "Wurst")))
        val run = transfer.run()
        val result = run.sources.first { it.source == "keep" }
        assertEquals(2, result.alreadyOnList)
        assertEquals(1, result.keptInSource)
        assertEquals(listOf("k2"), keep.cleared.single().second)
        assertEquals("1 Liter", bring.items["Milch"]?.first)
        assertEquals(false, entry("keep", "k1")?.clearable)
    }

    @Test
    fun `the new journal fields survive a restart`() {
        mode = ClearMode.CHECK
        keep.refuse += "k2"
        transfer.run()
        val reloaded = TransferJournal(File(tmp.root, "journal.json")).load()
        assertEquals(Entry.State.CLEARED, reloaded.entries[Key("keep", "k1")]?.state)
        val result = reloaded.runs.first().sources.first { it.source == "keep" }
        assertEquals(1, result.cleared)
        assertEquals(1, result.notCleared)
        assertEquals(ClearMode.CHECK, reloaded.runs.first().clearMode)
    }

    @Test
    fun `a run with nothing to do does not ask Bring`() {
        localTarget = "BRING"
        transfer.run()
        val reads = bring.reads
        val calls = destinations

        val idle = transfer.run()
        assertEquals(reads, bring.reads)
        assertEquals(calls, destinations)
        assertFalse(idle.bringContacted)
        assertEquals(2, idle.sources.first { it.source == "keep" }.earlier)

        // Something new: Bring! is asked again.
        keep.snapshot = keep.snapshot!!.copy(items = keep.snapshot!!.items + SourceItem("k3", "Milch"))
        val busy = transfer.run()
        assertTrue(busy.bringContacted)
        assertEquals(1, busy.sources.first { it.source == "keep" }.sent)
    }

    @Test
    fun `pending items, items to clear and another target list are not idle`() {
        localTarget = "BRING"
        bring.failAdd = BringApiException.Http(503)
        transfer.run()
        bring.failAdd = null
        assertTrue(transfer.run().bringContacted) // pending items are retried
        assertFalse(transfer.run().bringContacted)

        localTarget = "OTHER" // another list chosen meanwhile: the items are new for it
        assertTrue(transfer.run().bringContacted)
        localTarget = "BRING"

        mode = ClearMode.CHECK
        keep.refuse += "k1"
        transfer.run()
        assertTrue(transfer.run().bringContacted) // k1 still to be checked off
        keep.refuse.clear()
        transfer.run()
        assertFalse(transfer.run().bringContacted)
    }

    @Test
    fun `quiet automatic runs are not logged but leave a sign of life`() {
        localTarget = "BRING"
        transfer.run()
        assertEquals(1, journal.load().runs.size)
        assertNull(transfer.status().lastAutomatic)

        now = now.plusSeconds(900)
        val auto = transfer.run(automatic = true)
        assertTrue(auto.automatic)
        assertEquals(1, journal.load().runs.size)
        assertEquals(now, transfer.status().lastAutomatic)

        // A manual run is always logged, an automatic one that did something too.
        transfer.run()
        assertEquals(2, journal.load().runs.size)
        keep.snapshot = keep.snapshot!!.copy(items = keep.snapshot!!.items + SourceItem("k3", "Milch"))
        transfer.run(automatic = true)
        assertEquals(3, journal.load().runs.size)
        assertTrue(journal.load().runs.first().automatic)
    }

    @Test
    fun `after a failed automatic run the next quiet one is logged once`() {
        localTarget = "BRING"
        transfer.run()
        keep.failure = IOException("offline")
        transfer.run(automatic = true)
        assertEquals(2, journal.load().runs.size)
        assertEquals(Failure(Failure.Kind.NETWORK), journal.load().runs.first().sources.first().failure)

        keep.failure = null
        transfer.run(automatic = true)
        assertEquals(3, journal.load().runs.size)
        assertNull(journal.load().runs.first().sources.first().failure)
        transfer.run(automatic = true)
        assertEquals(3, journal.load().runs.size)
    }

    @Test
    fun `items hanging for a day are reported as stuck`() {
        mode = ClearMode.CHECK
        bring.failAdd = BringApiException.Http(503)
        transfer.run()
        assertEquals(emptyMap<String, Transfer.Stuck>(), transfer.status().stuck)

        now = now.plus(Transfer.STUCK_AFTER).plusSeconds(60)
        transfer.run() // still failing: the retry keeps the first time
        assertEquals(mapOf("keep" to Transfer.Stuck(unconfirmed = 2, notCleared = 0)), transfer.status().stuck)

        bring.failAdd = null
        keep.refuse += "k1"
        transfer.run()
        assertEquals(mapOf("keep" to Transfer.Stuck(unconfirmed = 0, notCleared = 1)), transfer.status().stuck)

        keep.refuse.clear()
        transfer.run()
        assertEquals(emptyMap<String, Transfer.Stuck>(), transfer.status().stuck)
    }

    @Test
    fun `items kept in the source on purpose or with clearing off are not stuck`() {
        bring.items["Wurst"] = "1 kg" to "x"
        keep.snapshot = Snapshot("K", listOf(SourceItem("k1", "Wurst, 2 kg")))
        mode = ClearMode.CHECK
        transfer.run()
        now = now.plus(Transfer.STUCK_AFTER).plusSeconds(60)
        transfer.run()
        assertEquals(emptyMap<String, Transfer.Stuck>(), transfer.status().stuck)
    }

    @Test
    fun `journals of earlier versions still load`() {
        File(tmp.root, "journal.json").writeText(
            """{"format":1,"entries":[{"source":"keep","itemId":"k1","listId":"K","text":"Wurst","spec":"",""" +
                """"bringItemId":"Wurst","bringSpec":"","bringUuid":"u1","bringListUuid":"BRING","state":"IN_BRING",""" +
                """"updatedAt":1765620000000}],"runs":[{"at":1765620000000,"bringFailure":null,"sources":[{"source":"keep",""" +
                """"sent":1,"alreadyOnList":0,"earlier":0,"unconfirmed":0,"skipped":false,"failure":null}]}]}""",
        )
        val state = journal.load()
        val e = state.entries.getValue(Key("keep", "k1"))
        assertEquals(e.updatedAt, e.createdAt)
        assertTrue(e.clearable)
        assertNull(state.lastAutomatic)
        assertTrue(state.runs.single().bringContacted)
        assertFalse(state.runs.single().automatic)
    }
}
