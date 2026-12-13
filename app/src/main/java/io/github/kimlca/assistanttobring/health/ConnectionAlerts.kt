package io.github.kimlca.assistanttobring.health

import io.github.kimlca.assistanttobring.core.writeAtomically
import io.github.kimlca.assistanttobring.sync.Failure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Duration
import java.time.Instant

/** A connection the app watches. [key] is stored; never change it. */
enum class Service(val key: String) {
    KEEP("keep"),
    ALEXA("alexa"),
    BRING("bring"),
    ;

    companion object {
        fun of(key: String): Service? = entries.firstOrNull { it.key == key }
    }
}

/** Result of checking one connection. */
sealed interface Health {
    data object Ok : Health
    data object NotSetUp : Health
    data class Broken(val failure: Failure) : Health
}

/** A connection that is not working, as long as it stays that way. Never holds secrets. */
data class Alert(
    val service: Service,
    val failure: Failure,
    /** First check that found the connection broken. */
    val since: Instant,
    /** Last time a notification was shown, null if none yet. */
    val notifiedAt: Instant? = null,
    /** Whether that notification was about the sign-in (rather than another problem). */
    val notifiedSignIn: Boolean = false,
) {
    val signIn get() = failure.kind == Failure.Kind.SIGN_IN
}

/**
 * Decides when a broken connection is worth a notification, and remembers it in
 * one JSON file (written atomically).
 *
 * - A sign-in that is no longer accepted needs the user: notify at once.
 * - Any other problem (no network, server error, changed API) may pass by
 *   itself: notify only once it has lasted [PERSIST], i.e. from the second
 *   background check that still finds it.
 * - While the problem lasts, the notification comes back every day ([REPEAT]).
 * - Once the connection works again (or is signed out), the alert is dropped
 *   and its notification removed.
 */
class ConnectionAlerts(private val file: File) {

    data class State(
        val alerts: Map<Service, Alert> = emptyMap(),
        /** Last background check (or "Check now"), null if there was none yet. */
        val lastCheck: Instant? = null,
        /** What the last check found per service. */
        val lastResults: Map<Service, Health> = emptyMap(),
    )

    sealed interface Action {
        data class Notify(val alert: Alert) : Action
        data class Cancel(val service: Service) : Action
        data object Nothing : Action
    }

    @Synchronized
    fun load(): State {
        if (!file.exists()) return State()
        return runCatching { decode(Json.parseToJsonElement(file.readText()) as JsonObject) }.getOrElse { State() }
    }

    /** Records the result of a full check of every service. */
    @Synchronized
    fun checked(results: Map<Service, Health>, now: Instant): List<Action> {
        var state = load()
        val actions = results.map { (service, health) ->
            val (next, action) = decide(state.alerts[service], service, health, now)
            state = state.copy(alerts = if (next == null) state.alerts - service else state.alerts + (service to next))
            action
        }
        save(state.copy(lastCheck = now, lastResults = state.lastResults + results))
        return actions
    }

    /**
     * The connection worked in the app (sign-in, refresh, transfer). Only clears:
     * the app shows its own errors while it is open, so nothing is posted here.
     */
    @Synchronized
    fun working(service: Service, health: Health = Health.Ok): Action {
        require(health !is Health.Broken)
        val state = load()
        val last = state.lastResults[service]
        if (service !in state.alerts && (last == null || last == health)) return Action.Cancel(service)
        save(
            state.copy(
                alerts = state.alerts - service,
                lastResults = if (last == null) state.lastResults else state.lastResults + (service to health),
            ),
        )
        return Action.Cancel(service)
    }

    @Synchronized
    fun reset() {
        file.delete()
    }

    private fun save(state: State) {
        writeAtomically(file, encode(state).toString().toByteArray(Charsets.UTF_8))
    }

    companion object {
        val PERSIST: Duration = Duration.ofHours(4)

        /** A little under a day, so a check that runs a few minutes early still repeats it. */
        val REPEAT: Duration = Duration.ofHours(23)

        private const val FORMAT = 1

        /** The rules, without storage. Returns the new alert (null: none) and what to do. */
        fun decide(current: Alert?, service: Service, health: Health, now: Instant): Pair<Alert?, Action> {
            if (health !is Health.Broken) return null to Action.Cancel(service)
            val alert = (current?.copy(failure = health.failure) ?: Alert(service, health.failure, since = now))
            val due = alert.signIn || !Duration.between(alert.since, now).minus(PERSIST).isNegative
            val notifiedAt = alert.notifiedAt
            val repeat = notifiedAt == null ||
                (alert.signIn && !alert.notifiedSignIn) ||
                !Duration.between(notifiedAt, now).minus(REPEAT).isNegative
            if (!due || !repeat) return alert to Action.Nothing
            val shown = alert.copy(notifiedAt = now, notifiedSignIn = alert.signIn)
            return shown to Action.Notify(shown)
        }

        private fun encode(state: State) = buildJsonObject {
            put("format", FORMAT)
            put("lastCheck", state.lastCheck?.toEpochMilli())
            put("alerts", buildJsonArray {
                state.alerts.values.forEach { a ->
                    add(buildJsonObject {
                        put("service", a.service.key)
                        put("kind", a.failure.kind.name)
                        put("detail", a.failure.detail)
                        put("since", a.since.toEpochMilli())
                        put("notifiedAt", a.notifiedAt?.toEpochMilli())
                        put("notifiedSignIn", a.notifiedSignIn)
                    })
                }
            })
            put("lastResults", buildJsonObject {
                state.lastResults.forEach { (service, health) ->
                    put(service.key, when (health) {
                        Health.Ok -> buildJsonObject { put("status", "OK") }
                        Health.NotSetUp -> buildJsonObject { put("status", "NOT_SET_UP") }
                        is Health.Broken -> buildJsonObject {
                            put("status", "BROKEN")
                            put("kind", health.failure.kind.name)
                            put("detail", health.failure.detail)
                        }
                    })
                }
            })
        }

        private fun decode(json: JsonObject): State {
            require((json["format"] as JsonPrimitive).intOrNull == FORMAT)
            val alerts = (json["alerts"] as JsonArray).mapNotNull { element ->
                val o = element as JsonObject
                val service = Service.of(o.str("service")) ?: return@mapNotNull null
                Alert(
                    service = service,
                    failure = failure(o),
                    since = Instant.ofEpochMilli((o["since"] as JsonPrimitive).longOrNull ?: return@mapNotNull null),
                    notifiedAt = o.long("notifiedAt")?.let(Instant::ofEpochMilli),
                    notifiedSignIn = (o["notifiedSignIn"] as? JsonPrimitive)?.contentOrNull.toBoolean(),
                )
            }.associateBy { it.service }
            val results = (json["lastResults"] as? JsonObject).orEmpty().mapNotNull { (key, value) ->
                val service = Service.of(key) ?: return@mapNotNull null
                val o = value as? JsonObject ?: return@mapNotNull null
                val health = when (o.str("status")) {
                    "OK" -> Health.Ok
                    "NOT_SET_UP" -> Health.NotSetUp
                    else -> Health.Broken(failure(o))
                }
                service to health
            }.toMap()
            return State(alerts, json.long("lastCheck")?.let(Instant::ofEpochMilli), results)
        }

        private fun failure(o: JsonObject): Failure {
            val kind = runCatching { Failure.Kind.valueOf(o.str("kind")) }.getOrDefault(Failure.Kind.INTERNAL)
            return Failure(kind, (o["detail"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull)
        }

        private fun JsonObject.str(key: String) = (this[key] as JsonPrimitive).content

        private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.longOrNull
    }
}
