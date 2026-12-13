package io.github.kimlca.assistanttobring.health

import io.github.kimlca.assistanttobring.core.writeAtomically
import io.github.kimlca.assistanttobring.sync.Transfer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Shows and removes the notifications of [TransferWatch]. */
interface WatchNotifier {
    fun showStalled(since: Instant)
    fun cancelStalled()
    fun showStuck(stuck: Map<String, Transfer.Stuck>)
    fun cancelStuck()
}

/**
 * Watches the transfer itself, so a silent failure does not go unnoticed:
 *
 * - **Stalled:** the automatic transfer is on, but no automatic run came for
 *   [STALLED_AFTER] (Android stopped the app, e.g. to save battery).
 * - **Stuck:** items that Bring! never confirmed or that were not checked off
 *   for a day ([Transfer.STUCK_AFTER]).
 *
 * Each is notified once and again after [REPEAT] while it lasts, and its
 * notification is removed once it is over. State in one JSON file.
 * Called after background runs and background checks, never from the app's screens.
 */
class TransferWatch(
    private val file: File,
    private val notifier: WatchNotifier,
    private val clock: Clock = Clock.systemUTC(),
) {

    data class State(
        /** First check that saw the automatic transfer on without any other reference time. */
        val watchingSince: Instant? = null,
        val stalledNotifiedAt: Instant? = null,
        val stuckNotifiedAt: Instant? = null,
    )

    @Synchronized
    fun check(automatic: Boolean, automaticSince: Instant?, status: Transfer.Status) {
        val now = clock.instant()
        var state = load()

        if (!automatic) {
            if (state.stalledNotifiedAt != null) notifier.cancelStalled()
            state = state.copy(watchingSince = null, stalledNotifiedAt = null)
        } else {
            val reference = reference(automaticSince, status.lastAutomatic) ?: state.watchingSince ?: now
            if (state.watchingSince == null) state = state.copy(watchingSince = now)
            if (stalled(now, reference)) {
                if (due(state.stalledNotifiedAt, now)) {
                    notifier.showStalled(reference)
                    state = state.copy(stalledNotifiedAt = now)
                }
            } else if (state.stalledNotifiedAt != null) {
                notifier.cancelStalled()
                state = state.copy(stalledNotifiedAt = null)
            }
        }

        if (status.stuck.isNotEmpty()) {
            if (due(state.stuckNotifiedAt, now)) {
                notifier.showStuck(status.stuck)
                state = state.copy(stuckNotifiedAt = now)
            }
        } else if (state.stuckNotifiedAt != null) {
            notifier.cancelStuck()
            state = state.copy(stuckNotifiedAt = null)
        }
        save(state)
    }

    private fun due(notifiedAt: Instant?, now: Instant) = notifiedAt == null || !now.isBefore(notifiedAt.plus(REPEAT))

    fun load(): State {
        if (!file.exists()) return State()
        return runCatching {
            val json = Json.parseToJsonElement(file.readText()) as JsonObject
            require((json["format"] as JsonPrimitive).intOrNull == FORMAT)
            State(json.instant("watchingSince"), json.instant("stalledNotifiedAt"), json.instant("stuckNotifiedAt"))
        }.getOrElse { State() }
    }

    private fun save(state: State) {
        val json = buildJsonObject {
            put("format", FORMAT)
            put("watchingSince", state.watchingSince?.toEpochMilli())
            put("stalledNotifiedAt", state.stalledNotifiedAt?.toEpochMilli())
            put("stuckNotifiedAt", state.stuckNotifiedAt?.toEpochMilli())
        }
        writeAtomically(file, json.toString().toByteArray(Charsets.UTF_8))
    }

    private fun JsonObject.instant(key: String) = (this[key] as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli)

    companion object {
        /** Several missed 15-minute runs, but not a single delayed one. */
        val STALLED_AFTER: Duration = Duration.ofHours(4)
        val REPEAT: Duration = Duration.ofHours(23)
        private const val FORMAT = 1

        /** The later of the last automatic run and the time the switch was turned on. */
        fun reference(automaticSince: Instant?, lastAutomatic: Instant?): Instant? =
            listOfNotNull(automaticSince, lastAutomatic).maxOrNull()

        fun stalled(now: Instant, reference: Instant?): Boolean =
            reference != null && !now.isBefore(reference.plus(STALLED_AFTER))
    }
}
