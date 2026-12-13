package io.github.kimlca.assistanttobring.keep.api

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.format.DateTimeParseException

/** View of the node fields the app needs, and the one change it makes. */
object KeepNodes {
    const val TYPE_LIST = "LIST"
    const val TYPE_LIST_ITEM = "LIST_ITEM"

    fun type(node: JsonObject): String? = node.string("type")
    fun id(node: JsonObject): String? = node.string("id")
    fun parentId(node: JsonObject): String? = node.string("parentId")
    fun title(node: JsonObject): String = node.string("title").orEmpty()
    fun text(node: JsonObject): String = node.string("text").orEmpty()
    fun superListItemId(node: JsonObject): String? = node.string("superListItemId")?.takeIf { it.isNotEmpty() }
    fun isChecked(node: JsonObject): Boolean = (node["checked"] as? JsonPrimitive)?.booleanOrNull ?: false
    fun isArchived(node: JsonObject): Boolean = (node["isArchived"] as? JsonPrimitive)?.booleanOrNull ?: false

    /** Position in the list; sent as a number or a numeric string. Higher is further up. */
    fun sortValue(node: JsonObject): Long = node.string("sortValue")?.toLongOrNull() ?: 0L

    /**
     * Trashed or deleted. Keep marks "not set" with the epoch
     * (1970-01-01T00:00:00.000Z), so only a later time counts, as in gkeepapi.
     */
    fun isGone(node: JsonObject): Boolean {
        val timestamps = node["timestamps"] as? JsonObject ?: return false
        return isSet(timestamps.string("trashed")) || isSet(timestamps.string("deleted"))
    }

    /**
     * [node] as it is sent back to check it off (as gkeepapi's `checked = True`:
     * `checked`, `timestamps.updated` and `userEdited`) or delete it (as
     * gkeepapi's `delete()`: `timestamps.deleted`). [now] in Keep's format.
     * Every other field is kept, `baseVersion` included.
     */
    fun cleared(node: JsonObject, now: String, delete: Boolean): JsonObject {
        val timestamps = (node["timestamps"] as? JsonObject).orEmpty()
        val stamp = JsonPrimitive(now)
        return if (delete) {
            JsonObject(node + ("timestamps" to JsonObject(timestamps + ("deleted" to stamp))))
        } else {
            JsonObject(
                node + ("checked" to JsonPrimitive(true)) +
                    ("timestamps" to JsonObject(timestamps + ("updated" to stamp) + ("userEdited" to stamp))),
            )
        }
    }

    /** Lists that are neither in the trash nor deleted, archived ones included. */
    fun liveLists(nodes: Collection<JsonObject>): List<JsonObject> =
        nodes.filter { type(it) == TYPE_LIST && !isGone(it) }

    private fun isSet(timestamp: String?): Boolean {
        if (timestamp.isNullOrEmpty()) return false
        return try {
            Instant.parse(timestamp).isAfter(Instant.EPOCH)
        } catch (_: DateTimeParseException) {
            // Unknown format: treat as set, so we rather skip a list than act on a deleted one.
            true
        }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
