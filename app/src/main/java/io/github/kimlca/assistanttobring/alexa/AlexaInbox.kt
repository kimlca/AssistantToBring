package io.github.kimlca.assistanttobring.alexa

import io.github.kimlca.assistanttobring.alexa.api.AlexaApiException
import io.github.kimlca.assistanttobring.alexa.api.AlexaListsApi
import io.github.kimlca.assistanttobring.core.writeAtomically
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Clock
import java.time.Instant

/** Field access for the raw Alexa list and item objects. */
object AlexaNodes {
    const val SHOPPING_LIST = "SHOPPING_LIST"

    /** What amazon.de returned for the built-in shopping list on the device (v0.2.0). */
    const val SHOP = "SHOP"
    const val TO_DO = "TO_DO"

    fun isShopping(type: String?) = type == SHOPPING_LIST || type == SHOP

    fun listId(list: JsonObject) = list.str("listId")
    fun listName(list: JsonObject) = list.str("listName").orEmpty().trim()
    fun listType(list: JsonObject) = list.str("listType")

    /** Sent as `{"count":n}`, as that object JSON-encoded in a string, or as a plain number. */
    fun activeCount(list: JsonObject): Int? = when (val v = list["totalActiveItemsCount"]) {
        is JsonObject -> (v["count"] as? JsonPrimitive)?.intOrNull
        is JsonPrimitive -> v.intOrNull ?: runCatching {
            ((Json.parseToJsonElement(v.content) as JsonObject)["count"] as JsonPrimitive).intOrNull
        }.getOrNull()
        else -> null
    }

    fun itemId(item: JsonObject) = item.str("itemId")
    fun itemName(item: JsonObject) = item.str("itemName").orEmpty()
    fun isActive(item: JsonObject) = item.str("itemStatus") == "ACTIVE"
    fun isComplete(item: JsonObject) = item.str("itemStatus") == "COMPLETE"

    /** Quantity and note, as far as Alexa fills them in, for display. */
    fun details(item: JsonObject): String? =
        listOf("quantity", "note").mapNotNull { key -> describe(item[key]) }.joinToString(" · ").ifEmpty { null }

    private fun describe(e: JsonElement?): String? = when (e) {
        null, is JsonNull -> null
        is JsonPrimitive -> e.contentOrNull?.trim()?.ifEmpty { null }
        else -> e.toString()
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
}

/**
 * Local copy of the Alexa lists (raw JSON) and the chosen inbox list, as
 * [io.github.kimlca.assistanttobring.keep.KeepInbox] does for Keep. Alexa has no
 * change feed, so each refresh reads the lists afresh. Read-only.
 */
class AlexaInbox(
    private val file: File,
    private val clock: Clock = Clock.systemUTC(),
) {

    data class ListSummary(
        val id: String,
        /** Empty for Alexa's built-in lists, which are named by [type]. */
        val name: String,
        val type: String?,
        val openCount: Int,
        val preview: List<String>,
        /** Alexa counts more active entries than it returned. */
        val incomplete: Boolean,
    )

    data class Item(val id: String, val text: String, val details: String?)

    data class Overview(
        val lists: List<ListSummary>,
        val selected: ListSummary?,
        val selectedMissing: Boolean,
        /** Active entries with a name: what would go to Bring!. */
        val open: List<Item>,
        /** Done entries; they stay in Alexa. */
        val completedCount: Int,
        val fetchedAt: Instant?,
    )

    private data class State(
        val selectedListId: String? = null,
        val fetchedAt: Instant? = null,
        val lists: List<JsonObject> = emptyList(),
        val items: Map<String, List<JsonObject>> = emptyMap(),
    )

    @Synchronized
    fun overview(): Overview = overviewOf(load())

    @Synchronized
    fun refresh(api: AlexaListsApi): Overview {
        val lists = api.lists().filter { AlexaNodes.listId(it) != null }
        if (lists.size > MAX_LISTS) throw AlexaApiException.UnexpectedResponse("more than $MAX_LISTS lists")
        val items = lists.associate { list ->
            val id = AlexaNodes.listId(list)!!
            id to api.items(id)
        }
        val state = load().copy(fetchedAt = clock.instant(), lists = lists, items = items)
        save(state)
        return overviewOf(state)
    }

    @Synchronized
    fun select(listId: String?): Overview {
        val state = load().copy(selectedListId = listId)
        save(state)
        return overviewOf(state)
    }

    @Synchronized
    fun reset() {
        file.delete()
    }

    private fun overviewOf(state: State): Overview {
        val summaries = state.lists.map { list ->
            val id = AlexaNodes.listId(list)!!
            val items = state.items[id].orEmpty()
            val open = items.filter(::isCandidate)
            val activeFetched = items.count(AlexaNodes::isActive)
            val count = AlexaNodes.activeCount(list)
            ListSummary(
                id = id,
                name = AlexaNodes.listName(list),
                type = AlexaNodes.listType(list),
                openCount = open.size,
                preview = open.take(PREVIEW).map { AlexaNodes.itemName(it).trim() },
                incomplete = items.size >= AlexaListsApi.ITEM_LIMIT || (count != null && activeFetched < count),
            )
        }.sortedWith(
            compareBy<ListSummary> { !AlexaNodes.isShopping(it.type) }
                .thenBy { it.type != AlexaNodes.TO_DO }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )
        val selected = summaries.firstOrNull { it.id == state.selectedListId }
        val items = selected?.let { state.items[it.id] }.orEmpty()
        return Overview(
            lists = summaries,
            selected = selected,
            selectedMissing = state.selectedListId != null && selected == null && state.fetchedAt != null,
            open = items.filter(::isCandidate).map {
                Item(AlexaNodes.itemId(it).orEmpty(), AlexaNodes.itemName(it), AlexaNodes.details(it))
            },
            completedCount = items.count(AlexaNodes::isComplete),
            fetchedAt = state.fetchedAt,
        )
    }

    private fun isCandidate(item: JsonObject) =
        AlexaNodes.isActive(item) && AlexaNodes.itemName(item).isNotBlank() && AlexaNodes.itemId(item) != null

    private fun load(): State {
        if (!file.exists()) return State()
        return runCatching {
            val json = Json.parseToJsonElement(file.readText()) as JsonObject
            require((json["format"] as JsonPrimitive).intOrNull == FORMAT)
            State(
                selectedListId = (json["selectedListId"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull,
                fetchedAt = (json["fetchedAt"] as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli),
                lists = (json["lists"] as JsonArray).map { it as JsonObject },
                items = (json["items"] as JsonObject).mapValues { (_, v) -> (v as JsonArray).map { it as JsonObject } },
            )
        }.getOrElse { State() }
    }

    private fun save(state: State) {
        val json = buildJsonObject {
            put("format", FORMAT)
            put("selectedListId", state.selectedListId)
            put("fetchedAt", state.fetchedAt?.toEpochMilli())
            put("lists", JsonArray(state.lists))
            put("items", JsonObject(state.items.mapValues { JsonArray(it.value) }))
        }
        writeAtomically(file, json.toString().toByteArray(Charsets.UTF_8))
    }

    private companion object {
        const val FORMAT = 1
        const val MAX_LISTS = 30
        const val PREVIEW = 3
    }
}
