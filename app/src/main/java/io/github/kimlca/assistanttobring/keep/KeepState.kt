package io.github.kimlca.assistanttobring.keep

import io.github.kimlca.assistanttobring.core.writeAtomically
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant

/**
 * What the app knows about Keep between runs: the sync position and the raw
 * JSON of every list and list item (notes and other node types are not kept).
 */
data class KeepState(
    /** Account the nodes belong to; a different login starts from scratch. */
    val accountEmail: String? = null,
    /** `toVersion` of the last complete sync; null means "fetch everything". */
    val version: String? = null,
    val nodes: Map<String, JsonObject> = emptyMap(),
    /** The inbox list Gemini writes to. Survives a full resync. */
    val selectedListId: String? = null,
    val fetchedAt: Instant? = null,
)

/**
 * Stores [KeepState] as JSON in app-private storage (never backed up). It holds
 * shopping list contents, not credentials, so it is not encrypted.
 */
class KeepStateStore(private val file: File) {

    /** The stored state; an empty one if there is none or it cannot be read (Keep has the full data anyway). */
    @Synchronized
    fun load(): KeepState {
        if (!file.exists()) return KeepState()
        return runCatching { decode(file.readText()) }.getOrElse { KeepState() }
    }

    @Synchronized
    fun save(state: KeepState) {
        writeAtomically(file, encode(state).toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    private fun encode(state: KeepState): String = buildJsonObject {
        put("format", FORMAT)
        put("accountEmail", state.accountEmail)
        put("version", state.version)
        put("selectedListId", state.selectedListId)
        put("fetchedAt", state.fetchedAt?.toEpochMilli())
        put("nodes", JsonArray(state.nodes.values.toList()))
    }.toString()

    private fun decode(text: String): KeepState {
        val json = Json.parseToJsonElement(text) as JsonObject
        require((json["format"] as? JsonPrimitive)?.longOrNull == FORMAT.toLong()) { "Unknown format" }
        fun str(key: String) = (json[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
        val nodes = (json["nodes"] as JsonArray).map { it as JsonObject }
        return KeepState(
            accountEmail = str("accountEmail"),
            version = str("version"),
            nodes = nodes.associateBy { (it["id"] as JsonPrimitive).content },
            selectedListId = str("selectedListId"),
            fetchedAt = (json["fetchedAt"] as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli),
        )
    }

    private companion object {
        const val FORMAT = 1
    }
}
