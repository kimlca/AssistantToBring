package io.github.kimlca.assistanttobring.keep

import io.github.kimlca.assistanttobring.keep.api.KeepApi
import io.github.kimlca.assistanttobring.keep.api.KeepApiException
import io.github.kimlca.assistanttobring.keep.api.KeepNodes
import kotlinx.serialization.json.JsonObject
import java.time.Clock
import java.time.Instant

/**
 * The local copy of the Keep lists, kept current with incremental syncs, and
 * the views the app needs: all lists to choose from, and the entries of the
 * chosen inbox list. The only change it makes in Keep is [clear]. Calls block;
 * never run two at once.
 */
class KeepInbox(
    private val store: KeepStateStore,
    private val clock: Clock = Clock.systemUTC(),
) {

    data class ListSummary(
        val id: String,
        /** Empty if the list has no title. */
        val title: String,
        val archived: Boolean,
        val openCount: Int,
        val checkedCount: Int,
        /** First few open entries, to tell untitled lists apart. */
        val preview: List<String>,
    )

    data class Item(val id: String, val text: String, val checked: Boolean, val indented: Boolean)

    data class Overview(
        val lists: List<ListSummary>,
        val selected: ListSummary?,
        /** A list was chosen but no longer exists (deleted or in the trash). */
        val selectedMissing: Boolean,
        /** Entries that would go to Bring!: not checked, text not blank. In Keep's order. */
        val open: List<Item>,
        /** Checked entries; they stay in Keep. */
        val checked: List<Item>,
        val fetchedAt: Instant?,
    )

    @Synchronized
    fun overview(): Overview = overviewOf(store.load())

    /** Fetches what changed since the last sync (everything the first time) and stores it. */
    @Synchronized
    fun refresh(api: KeepApi, accountEmail: String): Overview {
        val old = store.load()
        val sameAccount = old.accountEmail == accountEmail
        // Without a version Keep sends everything that exists: start empty, so nothing stale survives.
        val nodes = if (sameAccount && old.version != null) old.nodes.toMutableMap() else mutableMapOf()
        var version = if (sameAccount) old.version else null
        var resynced = false

        for (pageNo in 1..MAX_PAGES) {
            val page = api.changes(version)
            if (page.forceFullResync) {
                if (resynced) throw KeepApiException.UnexpectedResponse("forceFullResync twice")
                resynced = true
                nodes.clear()
                version = null
                continue
            }
            merge(nodes, page.nodes)
            version = page.toVersion
            if (!page.truncated) {
                // Only a complete sync is stored, so an interrupted one is simply repeated.
                val state = KeepState(
                    accountEmail = accountEmail,
                    version = version,
                    nodes = nodes,
                    selectedListId = if (sameAccount) old.selectedListId else null,
                    fetchedAt = clock.instant(),
                )
                store.save(state)
                return overviewOf(state)
            }
        }
        throw KeepApiException.UnexpectedResponse("more than $MAX_PAGES pages")
    }

    /**
     * Checks off (or, with [delete], deletes) entries of list [listId]. [items]
     * maps entry id to the trimmed text it had when it was sent to Bring!.
     *
     * Catches up with Keep first, so an edit made a moment ago is seen; an entry
     * that is gone, checked, moved or has another text is left alone. The rest
     * is sent back whole (as gkeepapi does), with `checked` or
     * `timestamps.deleted` set. Returns the ids Keep's answer shows as done.
     */
    @Synchronized
    fun clear(api: KeepApi, accountEmail: String, listId: String, items: Map<String, String>, delete: Boolean): Set<String> {
        refresh(api, accountEmail)
        val state = store.load()
        val now = KeepApi.formatTimestamp(clock.instant())
        val changed = items.mapNotNull { (id, text) ->
            val node = state.nodes[id] ?: return@mapNotNull null
            val unchanged = KeepNodes.type(node) == KeepNodes.TYPE_LIST_ITEM && KeepNodes.parentId(node) == listId &&
                !KeepNodes.isGone(node) && !KeepNodes.isChecked(node) && KeepNodes.text(node).trim() == text
            if (unchanged) KeepNodes.cleared(node, now, delete) else null
        }
        if (changed.isEmpty()) return emptySet()

        val nodes = state.nodes.toMutableMap()
        var version = state.version
        val echoed = mutableSetOf<String>()
        var send = changed
        for (pageNo in 1..MAX_PAGES) {
            val page = api.changes(version, send)
            send = emptyList()
            if (page.forceFullResync) {
                // The write may or may not have arrived: confirm nothing, read everything next time.
                store.save(state.copy(version = null))
                return emptySet()
            }
            merge(nodes, page.nodes)
            page.nodes.mapNotNullTo(echoed, KeepNodes::id)
            version = page.toVersion
            if (!page.truncated) break
            if (pageNo == MAX_PAGES) throw KeepApiException.UnexpectedResponse("more than $MAX_PAGES pages")
        }
        val sent = changed.mapNotNull(KeepNodes::id)
        // If Keep did not answer with our entries, the local copy cannot tell: read everything next time.
        val complete = sent.all { it in echoed }
        store.save(state.copy(nodes = nodes, version = if (complete) version else null, fetchedAt = clock.instant()))
        return sent.filter { id ->
            val node = nodes[id]
            id in echoed && (node == null || KeepNodes.isGone(node) || KeepNodes.isChecked(node))
        }.toSet()
    }

    @Synchronized
    fun select(listId: String?): Overview {
        val state = store.load().copy(selectedListId = listId)
        store.save(state)
        return overviewOf(state)
    }

    /** Forgets everything, e.g. on sign-out. */
    @Synchronized
    fun reset() = store.clear()

    private fun overviewOf(state: KeepState): Overview {
        val live = state.nodes.values.filterNot(KeepNodes::isGone)
        val lists = live.filter { KeepNodes.type(it) == KeepNodes.TYPE_LIST }
        val itemsByList = live
            .filter { KeepNodes.type(it) == KeepNodes.TYPE_LIST_ITEM }
            .groupBy { KeepNodes.parentId(it) }
            .mapValues { (_, items) -> ordered(items) }

        val summaries = lists.map { list ->
            val id = KeepNodes.id(list)!!
            val items = itemsByList[id].orEmpty()
            val open = items.filter(::isCandidate)
            ListSummary(
                id = id,
                title = KeepNodes.title(list).trim(),
                archived = KeepNodes.isArchived(list),
                openCount = open.size,
                checkedCount = items.count { it.checked },
                preview = open.take(PREVIEW).map { it.text.trim() },
            )
        }.sortedWith(
            compareBy<ListSummary> { it.archived }
                .thenBy { it.title.isEmpty() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )

        val selected = summaries.firstOrNull { it.id == state.selectedListId }
        val items = selected?.let { itemsByList[it.id] }.orEmpty()
        return Overview(
            lists = summaries,
            selected = selected,
            selectedMissing = state.selectedListId != null && selected == null && state.fetchedAt != null,
            open = items.filter(::isCandidate),
            checked = items.filter { it.checked },
            fetchedAt = state.fetchedAt,
        )
    }

    private fun isCandidate(item: Item) = !item.checked && item.text.isNotBlank()

    /**
     * Keep's order, as gkeepapi sorts: higher `sortValue` first; an indented
     * entry right below its parent entry, its siblings again by `sortValue`.
     */
    private fun ordered(nodes: List<JsonObject>): List<Item> {
        val byId = nodes.associateBy { KeepNodes.id(it) }
        fun sortOf(node: JsonObject) = KeepNodes.sortValue(node)
        val keyed = nodes.map { node ->
            val parent = KeepNodes.superListItemId(node)?.let(byId::get)
            val key = if (parent != null) listOf(sortOf(parent), sortOf(node)) else listOf(sortOf(node))
            key to Item(
                id = KeepNodes.id(node)!!,
                text = KeepNodes.text(node),
                checked = KeepNodes.isChecked(node),
                indented = parent != null,
            )
        }
        return keyed.sortedWith { (a, _), (b, _) ->
            val first = b[0].compareTo(a[0])
            if (first != 0) first else when {
                a.size != b.size -> a.size - b.size // parent before its children
                a.size == 2 -> b[1].compareTo(a[1])
                else -> 0
            }
        }.map { it.second }
    }

    companion object {
        private const val MAX_PAGES = 200
        private const val PREVIEW = 3

        /**
         * Applies one page of changes to [nodes], as gkeepapi does: a node that
         * comes back without `parentId` was deleted; lists and list items are
         * stored whole (the server always sends complete nodes); other node
         * types are ignored.
         */
        fun merge(nodes: MutableMap<String, JsonObject>, page: List<JsonObject>) {
            for (node in page) {
                val id = KeepNodes.id(node) ?: continue
                val type = KeepNodes.type(node)
                when {
                    KeepNodes.parentId(node) == null -> nodes.remove(id)
                    type == KeepNodes.TYPE_LIST || type == KeepNodes.TYPE_LIST_ITEM -> nodes[id] = node
                    else -> nodes.remove(id)
                }
            }
        }
    }
}
