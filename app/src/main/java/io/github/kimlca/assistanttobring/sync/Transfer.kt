package io.github.kimlca.assistanttobring.sync

import io.github.kimlca.assistanttobring.alexa.api.AlexaApiException
import io.github.kimlca.assistanttobring.alexa.auth.AmazonAuthException
import io.github.kimlca.assistanttobring.bring.BringDestination
import io.github.kimlca.assistanttobring.bring.BringItemMapper
import io.github.kimlca.assistanttobring.bring.BringNodes
import io.github.kimlca.assistanttobring.bring.api.BringApiException
import io.github.kimlca.assistanttobring.bring.api.BringChange
import io.github.kimlca.assistanttobring.bring.auth.BringAuthException
import io.github.kimlca.assistanttobring.keep.api.KeepApiException
import io.github.kimlca.assistanttobring.keep.auth.KeepAuthException
import io.github.kimlca.assistanttobring.sync.TransferJournal.Entry
import io.github.kimlca.assistanttobring.sync.TransferJournal.Key
import io.github.kimlca.assistanttobring.sync.TransferJournal.Run
import io.github.kimlca.assistanttobring.sync.TransferJournal.SourceResult
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Why a source or Bring! could not take part in a run. [detail] never holds secrets. */
data class Failure(val kind: Kind, val detail: String? = null) {

    enum class Kind { NETWORK, SIGN_IN, RATE_LIMITED, HTTP, CHANGED, NOT_READY, INTERNAL }

    companion object {
        fun of(e: Throwable): Failure = when (e) {
            is KeepAuthException.Network, is KeepApiException.Network, is AmazonAuthException.Network,
            is AlexaApiException.Network, is BringAuthException.Network, is BringApiException.Network,
            is IOException,
            -> Failure(Kind.NETWORK)
            is KeepAuthException.BadAuthentication, is KeepAuthException.NeedsBrowser, is KeepAuthException.Refused,
            is KeepApiException.Unauthorized, is AmazonAuthException.Refused, is AlexaApiException.Unauthorized,
            is BringAuthException.RefreshRefused, is BringAuthException.WrongCredentials, is BringApiException.Unauthorized,
            -> Failure(Kind.SIGN_IN)
            is KeepApiException.RateLimited, is AlexaApiException.RateLimited, is BringApiException.RateLimited,
            -> Failure(Kind.RATE_LIMITED)
            is KeepApiException.Http -> Failure(Kind.HTTP, e.code.toString())
            is AlexaApiException.Http -> Failure(Kind.HTTP, e.code.toString())
            is BringApiException.Http -> Failure(Kind.HTTP, e.code.toString())
            is BringAuthException.Http -> Failure(Kind.HTTP, e.code.toString())
            // Our own UnexpectedResponse messages only name fields, never values.
            is KeepApiException.UnexpectedResponse, is KeepAuthException.UnexpectedResponse,
            is AlexaApiException.UnexpectedResponse, is AmazonAuthException.UnexpectedResponse,
            is AmazonAuthException.NoCsrf, is BringApiException.UnexpectedResponse, is BringAuthException.UnexpectedResponse,
            -> Failure(Kind.CHANGED, e.message)
            // Class name only: other exceptions' messages are not vetted for secrets.
            else -> Failure(Kind.INTERNAL, e.javaClass.simpleName)
        }
    }
}

/** One item in a source's inbox list. */
data class SourceItem(val id: String, val text: String, val spec: String? = null)

/** What happens in Keep or Alexa once Bring! has confirmed an item. */
enum class ClearMode {
    /** Leave it as it is. */
    OFF,

    /** Check it off (Keep: checked, Alexa: completed). Can be undone in the source. */
    CHECK,

    /** Delete it. */
    DELETE,
}

/** The open items of a source's chosen list. [complete]: the source returned all of them. */
data class Snapshot(val listId: String, val items: List<SourceItem>, val complete: Boolean = true)

/** Keep or Alexa, as the transfer sees it. */
interface TransferSource {
    /** "keep" or "alexa"; part of the journal key, never change it. */
    val name: String

    /** The local copy, without network. Null if not set up or no list chosen. */
    fun cached(): Snapshot?

    /** Reads the source afresh. Null if not set up or no list chosen; throws if the source fails. */
    fun fetch(): Snapshot?

    /**
     * Checks off or deletes [items] of list [listId], as read in this run. An
     * item that changed in the meantime is left alone. Returns the ids the
     * source confirmed as done; throws if the source cannot be reached.
     */
    fun clear(listId: String, items: List<SourceItem>, mode: ClearMode): Set<String>
}

/**
 * Step S: copies new items from the sources to the chosen Bring! list.
 * Nothing is deleted in a source.
 *
 * Order per run, so that a crash at any point loses nothing and duplicates nothing:
 * 1. read the sources; one failing source does not stop the others
 * 2. read the Bring! list
 * 3. store every item to send as PENDING with a fresh (or its earlier) uuid
 * 4. send them to Bring!
 * 5. read the Bring! list again; what is on it becomes IN_BRING
 * 6. check off or delete IN_BRING items in their source ([clearMode]), only if
 *    they are unchanged since they were sent; confirmed ones become CLEARED and
 *    are forgotten once a later read no longer finds them open
 */
class Transfer(
    private val sources: List<TransferSource>,
    private val destination: () -> BringDestination,
    private val journal: TransferJournal,
    private val clock: Clock = Clock.systemUTC(),
    private val newUuid: () -> String = { UUID.randomUUID().toString() },
    private val clearMode: () -> ClearMode = { ClearMode.OFF },
    /** The chosen Bring! list from the local state, without network; null if unknown (then Bring! is always contacted). */
    private val targetListUuid: () -> String? = { null },
) {

    data class Status(
        val runs: List<Run>,
        /** Per source with a chosen list: open items not yet in Bring!, from the local copy. */
        val waiting: Map<String, Int>,
        /** Last automatic run, also one that did nothing. */
        val lastAutomatic: Instant? = null,
        /** Per source: items that have been hanging for more than [STUCK_AFTER]. Only sources with such items. */
        val stuck: Map<String, Stuck> = emptyMap(),
        /** Per source: journal entries by state, for the diagnostic report. */
        val journal: Map<String, Map<Entry.State, Int>> = emptyMap(),
    )

    /** Items of one source that hang: never confirmed by Bring!, or in Bring! but not checked off or deleted. */
    data class Stuck(val unconfirmed: Int, val notCleared: Int)

    @Synchronized
    fun status(): Status {
        val state = journal.load()
        val waiting = sources.mapNotNull { source ->
            val snapshot = runCatching { source.cached() }.getOrNull() ?: return@mapNotNull null
            source.name to snapshot.items.count { item ->
                val entry = state.entries[Key(source.name, item.id)]
                entry == null || !entry.transferred || !entry.matches(snapshot.listId, item)
            }
        }.toMap()
        val journalCounts = state.entries.values.groupBy { it.source }
            .mapValues { (_, entries) -> entries.groupingBy { it.state }.eachCount() }
        return Status(state.runs, waiting, state.lastAutomatic, stuck(state, clearMode(), clock.instant()), journalCounts)
    }

    /**
     * Entries older than [STUCK_AFTER] that should have moved on: still PENDING (Bring! never
     * confirmed them), or IN_BRING although they should be checked off or deleted.
     * Entries are dropped once their item leaves the source, so all of these are still open there.
     */
    private fun stuck(state: TransferJournal.State, mode: ClearMode, now: Instant): Map<String, Stuck> {
        val limit = now.minus(STUCK_AFTER)
        return state.entries.values.filter { it.createdAt.isBefore(limit) }.groupBy { it.source }
            .mapValues { (_, entries) ->
                Stuck(
                    unconfirmed = entries.count { it.state == Entry.State.PENDING },
                    notCleared = entries.count { it.state == Entry.State.IN_BRING && it.clearable && mode != ClearMode.OFF },
                )
            }
            .filterValues { it.unconfirmed + it.notCleared > 0 }
    }

    /**
     * One transfer. [automatic]: started by the background work; then a run that had
     * nothing to do is not added to the log (it would push the useful runs out), only
     * its time is kept as a sign of life.
     */
    @Synchronized
    fun run(automatic: Boolean = false): Run {
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        var state = journal.load()
        val results = LinkedHashMap<String, SourceResult>()
        val snapshots = LinkedHashMap<String, Snapshot>()
        for (source in sources) {
            try {
                val snapshot = source.fetch()
                if (snapshot == null) results[source.name] = SourceResult(source.name, skipped = true)
                else snapshots[source.name] = snapshot
            } catch (e: Exception) {
                results[source.name] = SourceResult(source.name, failure = Failure.of(e))
            }
        }

        // Forget items that left a source that was read completely (checked off, deleted, other list chosen).
        val entries = state.entries.filterValues { entry ->
            val snapshot = snapshots[entry.source]
            snapshot == null || !snapshot.complete ||
                (entry.listId == snapshot.listId && snapshot.items.any { it.id == entry.itemId })
        }.toMutableMap()
        state = state.copy(entries = entries)

        fun finish(
            bringFailure: Failure?,
            counts: Map<String, SourceResult> = emptyMap(),
            cleared: ClearMode? = null,
            bringContacted: Boolean = true,
        ): Run {
            val run = Run(
                now,
                sources.map { counts[it.name] ?: results.getValue(it.name) },
                bringFailure,
                cleared,
                automatic = automatic,
                bringContacted = bringContacted,
            )
            // A quiet automatic run is logged once after a failed run, so the log shows that it works again.
            val recovered = state.runs.firstOrNull()?.failed == true
            val logged = if (automatic && run.quiet && !recovered) state.runs else listOf(run) + state.runs
            journal.save(
                state.copy(
                    entries = entries,
                    runs = logged,
                    lastAutomatic = if (automatic) now else state.lastAutomatic,
                ),
            )
            return run
        }

        if (snapshots.isEmpty()) return finish(null, bringContacted = false)
        snapshots.keys.forEach { results[it] = SourceResult(it) }
        val mode = clearMode()

        // Nothing new, nothing pending, nothing to check off: Bring! need not be asked.
        val localTarget = targetListUuid()
        if (localTarget != null) {
            val idle = snapshots.all { (source, snapshot) ->
                snapshot.items.all { item ->
                    val e = entries[Key(source, item.id)]
                    e != null && e.transferred && e.matches(snapshot.listId, item) && e.bringListUuid == localTarget &&
                        (mode == ClearMode.OFF || !e.clearable)
                }
            }
            if (idle) {
                val counts = results.toMutableMap()
                for ((source, snapshot) in snapshots) {
                    val kept = if (mode == ClearMode.OFF) 0 else snapshot.items.count { !entries.getValue(Key(source, it.id)).clearable }
                    counts[source] = counts.getValue(source).copy(earlier = snapshot.items.size, keptInSource = kept)
                }
                return finish(null, counts, bringContacted = false)
            }
        }

        val target = try {
            destination()
        } catch (e: IllegalStateException) {
            return finish(Failure(Failure.Kind.NOT_READY))
        } catch (e: Exception) {
            return finish(Failure.of(e))
        }
        val before = try {
            target.purchase()
        } catch (e: Exception) {
            return finish(Failure.of(e))
        }
        val beforeUuids = before.mapNotNull(BringNodes::itemUuid).toSet()
        val beforeIds = before.map(BringNodes::itemId).toSet()
        val beforeSpecs = before.associate { BringNodes.itemId(it) to BringNodes.spec(it) }

        val counts = results.toMutableMap()
        fun count(source: String, change: (SourceResult) -> SourceResult) {
            counts[source] = change(counts.getValue(source))
        }

        val toSend = LinkedHashMap<String, BringChange>()
        val awaiting = mutableListOf<Key>()
        for ((source, snapshot) in snapshots) {
            for (item in snapshot.items) {
                val key = Key(source, item.id)
                val old = entries[key]
                val same = old != null && old.matches(snapshot.listId, item) && old.bringListUuid == target.listUuid
                if (same && old!!.transferred) {
                    count(source) { it.copy(earlier = it.earlier + 1) }
                    continue
                }
                val mapped = BringItemMapper.map(item.text, item.spec, target.dictionary)
                val entry = Entry(
                    source = source,
                    itemId = item.id,
                    listId = snapshot.listId,
                    text = item.text,
                    spec = item.spec.orEmpty(),
                    bringItemId = mapped.itemId,
                    bringSpec = mapped.spec,
                    // A pending item keeps its uuid: if the earlier send arrived, this hits the same entry.
                    bringUuid = if (same) old!!.bringUuid else newUuid(),
                    bringListUuid = target.listUuid,
                    state = Entry.State.PENDING,
                    updatedAt = now,
                    createdAt = if (same) old!!.createdAt else now,
                )
                when {
                    entry.bringUuid in beforeUuids -> {
                        entries[key] = entry.copy(state = Entry.State.IN_BRING)
                        count(source) { it.copy(sent = it.sent + 1) }
                    }
                    entry.bringItemId in beforeIds -> {
                        // Bring! has the article with another specification: never overwrite it there,
                        // and keep the item in the source so its quantity or note is not lost.
                        val bringSpec = beforeSpecs[entry.bringItemId].orEmpty()
                        val clearable = entry.bringSpec.isEmpty() || entry.bringSpec.equals(bringSpec, ignoreCase = true)
                        entries[key] = entry.copy(state = Entry.State.IN_BRING, clearable = clearable)
                        count(source) { it.copy(alreadyOnList = it.alreadyOnList + 1) }
                    }
                    else -> {
                        // Two sources with the same article: send it once, both wait for that one.
                        val change = toSend.getOrPut(entry.bringItemId) { BringChange(entry.bringItemId, entry.bringSpec, entry.bringUuid) }
                        entries[key] = entry.copy(bringUuid = change.uuid)
                        awaiting += key
                    }
                }
            }
        }
        if (toSend.isNotEmpty()) {
            // Stored before sending: the crash-safety of the whole transfer rests on this.
            journal.save(state.copy(entries = entries))
            try {
                toSend.values.chunked(BATCH).forEach(target::add)
            } catch (e: Exception) {
                return finish(Failure.of(e), counts)
            }
            val after = try {
                target.purchase()
            } catch (e: Exception) {
                awaiting.forEach { key -> count(key.source) { it.copy(unconfirmed = it.unconfirmed + 1) } }
                return finish(Failure.of(e), counts)
            }
            val afterUuids = after.mapNotNull(BringNodes::itemUuid).toSet()
            val afterIds = after.map(BringNodes::itemId).toSet()
            for (key in awaiting) {
                val entry = entries.getValue(key)
                if (entry.bringUuid in afterUuids || entry.bringItemId in afterIds) {
                    entries[key] = entry.copy(state = Entry.State.IN_BRING)
                    count(key.source) { it.copy(sent = it.sent + 1) }
                } else {
                    count(key.source) { it.copy(unconfirmed = it.unconfirmed + 1) }
                }
            }
        }

        if (mode == ClearMode.OFF) return finish(null, counts)
        // What Bring! confirmed is stored before anything changes in a source.
        journal.save(state.copy(entries = entries))
        for ((name, snapshot) in snapshots) {
            val source = sources.first { it.name == name }
            val confirmed = snapshot.items.mapNotNull { item ->
                val entry = entries[Key(name, item.id)] ?: return@mapNotNull null
                val ready = entry.transferred && entry.matches(snapshot.listId, item) && entry.bringListUuid == target.listUuid
                if (ready) item to entry else null
            }
            val kept = confirmed.count { (_, entry) -> !entry.clearable }
            if (kept > 0) count(name) { it.copy(keptInSource = it.keptInSource + kept) }
            val candidates = confirmed.filter { (_, entry) -> entry.clearable }.map { it.first }
            if (candidates.isEmpty()) continue
            val done = try {
                source.clear(snapshot.listId, candidates, mode)
            } catch (e: Exception) {
                count(name) { it.copy(notCleared = it.notCleared + candidates.size, clearFailure = Failure.of(e)) }
                continue
            }
            for (item in candidates) {
                val key = Key(name, item.id)
                if (item.id in done) {
                    entries[key] = entries.getValue(key).copy(state = Entry.State.CLEARED, updatedAt = now)
                    count(name) { it.copy(cleared = it.cleared + 1) }
                } else {
                    count(name) { it.copy(notCleared = it.notCleared + 1) }
                }
            }
        }
        return finish(null, counts, mode)
    }

    /** In Bring! (and maybe already done in the source): never sent again. */
    private val Entry.transferred get() = state == Entry.State.IN_BRING || state == Entry.State.CLEARED

    private fun Entry.matches(listId: String, item: SourceItem) =
        this.listId == listId && text == item.text && spec == item.spec.orEmpty()

    private val Run.failed
        get() = bringFailure != null || sources.any { it.failure != null || it.clearFailure != null }

    /** Nothing done and nothing failed: only items transferred earlier or kept on purpose. */
    private val Run.quiet
        get() = !failed && sources.all { it.sent + it.alreadyOnList + it.unconfirmed + it.cleared + it.notCleared == 0 }

    companion object {
        private const val BATCH = 50

        /** An item still pending or not checked off after this long is reported. */
        val STUCK_AFTER: Duration = Duration.ofHours(24)
    }
}
