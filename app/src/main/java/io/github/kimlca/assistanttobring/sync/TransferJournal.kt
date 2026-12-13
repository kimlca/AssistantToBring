package io.github.kimlca.assistanttobring.sync

import io.github.kimlca.assistanttobring.core.writeAtomically
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant

/**
 * What the transfer knows about each source item, and a short log of the last
 * runs. One JSON file, written atomically, so a crash leaves the old or the new
 * state, never half.
 *
 * An entry is written as [Entry.State.PENDING] with its Bring! uuid **before**
 * the item is sent. If the app dies before Bring! confirms, the next run sends
 * the same uuid again and so hits the same entry in Bring! instead of adding a
 * second one.
 */
class TransferJournal(private val file: File) {

    data class Key(val source: String, val itemId: String)

    data class Entry(
        val source: String,
        val itemId: String,
        /** Source list the item was read from. */
        val listId: String,
        /** Text and details as read; a change makes the item a new candidate. */
        val text: String,
        val spec: String,
        val bringItemId: String,
        val bringSpec: String,
        val bringUuid: String,
        val bringListUuid: String,
        val state: State,
        val updatedAt: Instant,
        /**
         * False if Bring! already had the article with another specification:
         * then the item stays in the source, so its quantity or note is not lost.
         */
        val clearable: Boolean = true,
        /** When the item was first seen with this text on this Bring! list; for spotting items that hang. */
        val createdAt: Instant = updatedAt,
    ) {
        val key get() = Key(source, itemId)

        enum class State {
            /** uuid chosen and stored; not yet confirmed by Bring!. */
            PENDING,

            /** Bring! has the item on the target list. Only these may be checked off or deleted in the source. */
            IN_BRING,

            /** In Bring!, and the source confirmed it as checked off or deleted. Forgotten once it is no longer open there. */
            CLEARED,
        }
    }

    /** Outcome of one run, kept for the log in the app. */
    data class Run(
        val at: Instant,
        val sources: List<SourceResult>,
        /** Set if nothing could be sent to Bring!. */
        val bringFailure: Failure?,
        /** What was done in the sources, null if nothing (off, or Bring! not reached). */
        val clearMode: ClearMode? = null,
        /** Started by the 15-minute background work, not by "Transfer now". */
        val automatic: Boolean = false,
        /** False if nothing needed Bring! and it was not contacted. */
        val bringContacted: Boolean = true,
    )

    data class SourceResult(
        val source: String,
        /** Read from the source and sent to Bring!, confirmed. */
        val sent: Int = 0,
        /** The same article was already on the Bring! list: counted as transferred, not sent again. */
        val alreadyOnList: Int = 0,
        /** Transferred in an earlier run; nothing to do. */
        val earlier: Int = 0,
        /** Sent, but not found on the list when read back: stays pending, tried again next run. */
        val unconfirmed: Int = 0,
        /** Not set up or no list chosen: skipped. */
        val skipped: Boolean = false,
        val failure: Failure? = null,
        /** Checked off or deleted in the source, confirmed. */
        val cleared: Int = 0,
        /** In Bring!, but not (yet) checked off or deleted: changed meanwhile or the source refused; tried again. */
        val notCleared: Int = 0,
        /** In Bring! with another specification: left in the source on purpose. */
        val keptInSource: Int = 0,
        /** The source could not be reached for checking off or deleting. */
        val clearFailure: Failure? = null,
    )

    data class State(
        val entries: Map<Key, Entry> = emptyMap(),
        val runs: List<Run> = emptyList(),
        /** Last automatic run, also one that did nothing and was not added to [runs]. */
        val lastAutomatic: Instant? = null,
    )

    @Synchronized
    fun load(): State {
        if (!file.exists()) return State()
        return runCatching { decode(Json.parseToJsonElement(file.readText()) as JsonObject) }.getOrElse { State() }
    }

    @Synchronized
    fun save(state: State) {
        writeAtomically(file, encode(state.copy(runs = state.runs.take(MAX_RUNS))).toString().toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun reset() {
        file.delete()
    }

    private fun encode(state: State) = buildJsonObject {
        put("format", FORMAT)
        put("lastAutomatic", state.lastAutomatic?.toEpochMilli())
        put("entries", buildJsonArray {
            state.entries.values.forEach { e ->
                add(buildJsonObject {
                    put("source", e.source)
                    put("itemId", e.itemId)
                    put("listId", e.listId)
                    put("text", e.text)
                    put("spec", e.spec)
                    put("bringItemId", e.bringItemId)
                    put("bringSpec", e.bringSpec)
                    put("bringUuid", e.bringUuid)
                    put("bringListUuid", e.bringListUuid)
                    put("state", e.state.name)
                    put("updatedAt", e.updatedAt.toEpochMilli())
                    put("clearable", e.clearable)
                    put("createdAt", e.createdAt.toEpochMilli())
                })
            }
        })
        put("runs", buildJsonArray {
            state.runs.forEach { run ->
                add(buildJsonObject {
                    put("at", run.at.toEpochMilli())
                    put("bringFailure", run.bringFailure?.let(::encodeFailure) ?: JsonNull)
                    put("clearMode", run.clearMode?.name)
                    put("automatic", run.automatic)
                    put("bringContacted", run.bringContacted)
                    put("sources", buildJsonArray {
                        run.sources.forEach { r ->
                            add(buildJsonObject {
                                put("source", r.source)
                                put("sent", r.sent)
                                put("alreadyOnList", r.alreadyOnList)
                                put("earlier", r.earlier)
                                put("unconfirmed", r.unconfirmed)
                                put("skipped", r.skipped)
                                put("failure", r.failure?.let(::encodeFailure) ?: JsonNull)
                                put("cleared", r.cleared)
                                put("notCleared", r.notCleared)
                                put("keptInSource", r.keptInSource)
                                put("clearFailure", r.clearFailure?.let(::encodeFailure) ?: JsonNull)
                            })
                        }
                    })
                })
            }
        })
    }

    private fun encodeFailure(f: Failure) = buildJsonObject {
        put("kind", f.kind.name)
        put("detail", f.detail)
    }

    private fun decode(json: JsonObject): State {
        require((json["format"] as JsonPrimitive).intOrNull == FORMAT)
        val entries = (json["entries"] as JsonArray).map { it as JsonObject }.map { o ->
            val updatedAt = Instant.ofEpochMilli((o["updatedAt"] as JsonPrimitive).long)
            Entry(
                source = o.str("source"),
                itemId = o.str("itemId"),
                listId = o.str("listId"),
                text = o.str("text"),
                spec = o.str("spec"),
                bringItemId = o.str("bringItemId"),
                bringSpec = o.str("bringSpec"),
                bringUuid = o.str("bringUuid"),
                bringListUuid = o.str("bringListUuid"),
                state = Entry.State.valueOf(o.str("state")),
                updatedAt = updatedAt,
                // Absent in journals written before checking off existed.
                clearable = o.bool("clearable") ?: true,
                // Absent before 0.4.1.
                createdAt = o.instant("createdAt") ?: updatedAt,
            )
        }.associateBy { it.key }
        val runs = (json["runs"] as JsonArray).map { it as JsonObject }.map { o ->
            Run(
                at = Instant.ofEpochMilli((o["at"] as JsonPrimitive).long),
                bringFailure = decodeFailure(o["bringFailure"]),
                clearMode = (o["clearMode"] as? JsonPrimitive)?.contentOrNull?.let { runCatching { ClearMode.valueOf(it) }.getOrNull() },
                automatic = o.bool("automatic") ?: false,
                bringContacted = o.bool("bringContacted") ?: true,
                sources = (o["sources"] as JsonArray).map { it as JsonObject }.map { r ->
                    SourceResult(
                        source = r.str("source"),
                        sent = (r["sent"] as JsonPrimitive).int,
                        alreadyOnList = (r["alreadyOnList"] as JsonPrimitive).int,
                        earlier = (r["earlier"] as JsonPrimitive).int,
                        unconfirmed = (r["unconfirmed"] as JsonPrimitive).int,
                        skipped = (r["skipped"] as JsonPrimitive).content.toBoolean(),
                        failure = decodeFailure(r["failure"]),
                        cleared = r.int("cleared"),
                        notCleared = r.int("notCleared"),
                        keptInSource = r.int("keptInSource"),
                        clearFailure = decodeFailure(r["clearFailure"]),
                    )
                },
            )
        }
        return State(entries, runs, json.instant("lastAutomatic"))
    }

    private fun decodeFailure(e: Any?): Failure? {
        val o = e as? JsonObject ?: return null
        val kind = runCatching { Failure.Kind.valueOf(o.str("kind")) }.getOrDefault(Failure.Kind.INTERNAL)
        return Failure(kind, (o["detail"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull)
    }

    private fun JsonObject.str(key: String) = (this[key] as JsonPrimitive).content

    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

    private fun JsonObject.instant(key: String) = (this[key] as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli)

    /** 0 if absent (written by an earlier version). */
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull ?: 0

    private companion object {
        const val FORMAT = 1
        const val MAX_RUNS = 20
    }
}
