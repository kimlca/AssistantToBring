package io.github.kimlca.assistanttobring.sync

import io.github.kimlca.assistanttobring.core.writeAtomically
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant

/** The user's choices for the transfer, in `transfer_settings.json`. */
class TransferSettings(private val file: File) {

    data class Values(
        /** What happens in Keep and Alexa once Bring! has an item. Checking off can be undone there. */
        val clearMode: ClearMode = ClearMode.CHECK,
        /** Transfer every 15 minutes in the background. Off until the user turns it on. */
        val automatic: Boolean = false,
        /** When [automatic] was last switched on; the reference for "no run since" until the first run. */
        val automaticSince: Instant? = null,
    ) {
        fun withAutomatic(enabled: Boolean, now: Instant) = copy(
            automatic = enabled,
            automaticSince = when {
                !enabled -> null
                automatic -> automaticSince ?: now
                else -> now
            },
        )
    }

    @Synchronized
    fun load(): Values {
        if (!file.exists()) return Values()
        return runCatching {
            val json = Json.parseToJsonElement(file.readText()) as JsonObject
            require((json["format"] as JsonPrimitive).intOrNull == FORMAT)
            Values(
                clearMode = (json["clearMode"] as? JsonPrimitive)?.contentOrNull
                    ?.let { runCatching { ClearMode.valueOf(it) }.getOrNull() } ?: ClearMode.CHECK,
                automatic = (json["automatic"] as? JsonPrimitive)?.booleanOrNull ?: false,
                automaticSince = (json["automaticSince"] as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli),
            )
        }.getOrElse { Values() }
    }

    @Synchronized
    fun update(change: (Values) -> Values): Values {
        val values = change(load())
        val json = buildJsonObject {
            put("format", FORMAT)
            put("clearMode", values.clearMode.name)
            put("automatic", values.automatic)
            put("automaticSince", values.automaticSince?.toEpochMilli())
        }
        writeAtomically(file, json.toString().toByteArray(Charsets.UTF_8))
        return values
    }

    private companion object {
        const val FORMAT = 1
    }
}
