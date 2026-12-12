package io.github.kimlca.assistanttobring.bring

import io.github.kimlca.assistanttobring.core.writeAtomically
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant

/** Field access for the raw Bring! list and item objects. */
object BringNodes {
    fun listUuid(list: JsonObject) = list.str("listUuid")
    fun listName(list: JsonObject) = list.str("name").orEmpty().trim()

    fun purchase(list: JsonObject?): List<JsonObject> =
        ((list?.get("items") as? JsonObject)?.get("purchase") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    fun itemUuid(item: JsonObject) = item.str("uuid")
    fun itemId(item: JsonObject) = item.str("itemId").orEmpty()
    fun spec(item: JsonObject) = item.str("specification").orEmpty().trim()

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
}

/**
 * Local copy of what the app knows about the Bring! side: the lists, the
 * chosen target list, its article language and its current items (raw JSON).
 */
class BringTarget(private val file: File) {

    data class State(
        val selectedListUuid: String? = null,
        val fetchedAt: Instant? = null,
        val lists: List<JsonObject> = emptyList(),
        /** Article language per list UUID. */
        val locales: Map<String, String> = emptyMap(),
        /** The target list as Bring! last returned it. */
        val selectedList: JsonObject? = null,
    )

    @Synchronized
    fun load(): State {
        if (!file.exists()) return State()
        return runCatching {
            val json = Json.parseToJsonElement(file.readText()) as JsonObject
            require((json["format"] as JsonPrimitive).intOrNull == FORMAT)
            State(
                selectedListUuid = (json["selectedListUuid"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull,
                fetchedAt = (json["fetchedAt"] as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli),
                lists = (json["lists"] as JsonArray).map { it as JsonObject },
                locales = (json["locales"] as JsonObject).mapValues { (_, v) -> (v as JsonPrimitive).content },
                selectedList = json["selectedList"] as? JsonObject,
            )
        }.getOrElse { State() }
    }

    @Synchronized
    fun save(state: State) {
        val json = buildJsonObject {
            put("format", FORMAT)
            put("selectedListUuid", state.selectedListUuid)
            put("fetchedAt", state.fetchedAt?.toEpochMilli())
            put("lists", JsonArray(state.lists))
            put("locales", JsonObject(state.locales.mapValues { JsonPrimitive(it.value) }))
            put("selectedList", state.selectedList ?: JsonNull)
        }
        writeAtomically(file, json.toString().toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun update(change: (State) -> State): State = change(load()).also(::save)

    @Synchronized
    fun reset() {
        file.delete()
    }

    private companion object {
        const val FORMAT = 1
    }
}
