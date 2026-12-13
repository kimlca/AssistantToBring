package io.github.kimlca.assistanttobring.sync

import io.github.kimlca.assistanttobring.alexa.AlexaInbox
import io.github.kimlca.assistanttobring.alexa.AlexaSetup
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.assistanttobring.keep.KeepInbox
import io.github.kimlca.assistanttobring.keep.KeepSetup
import io.github.kimlca.assistanttobring.keep.auth.KeepAccountStore

/** The Keep inbox list: open, non-empty items, text trimmed. */
class KeepTransferSource(
    private val accounts: KeepAccountStore,
    private val setup: KeepSetup,
    private val inbox: KeepInbox,
) : TransferSource {

    override val name = "keep"

    override fun cached(): Snapshot? =
        if (accounts.load() is KeepAccountStore.State.Ready) snapshotOf(inbox.overview()) else null

    override fun fetch(): Snapshot? {
        if (accounts.load() !is KeepAccountStore.State.Ready) return null
        if (inbox.overview().selected == null) return null
        return snapshotOf(setup.refresh())
    }

    override fun clear(listId: String, items: List<SourceItem>, mode: ClearMode): Set<String> {
        if (mode == ClearMode.OFF || items.isEmpty()) return emptySet()
        return setup.clear(listId, items.associate { it.id to it.text }, delete = mode == ClearMode.DELETE)
    }

    private fun snapshotOf(overview: KeepInbox.Overview): Snapshot? {
        val list = overview.selected ?: return null
        if (overview.fetchedAt == null) return null
        return Snapshot(list.id, overview.open.map { SourceItem(it.id, it.text.trim()) })
    }
}

/** The Alexa list: active items, with quantity and note as the Bring! specification. */
class AlexaTransferSource(
    private val accounts: AlexaAccountStore,
    private val setup: AlexaSetup,
    private val inbox: AlexaInbox,
) : TransferSource {

    override val name = "alexa"

    override fun cached(): Snapshot? =
        if (accounts.load() is AlexaAccountStore.State.Ready) snapshotOf(inbox.overview()) else null

    override fun fetch(): Snapshot? {
        if (accounts.load() !is AlexaAccountStore.State.Ready) return null
        if (inbox.overview().selected == null) return null
        return snapshotOf(setup.refresh())
    }

    override fun clear(listId: String, items: List<SourceItem>, mode: ClearMode): Set<String> {
        if (mode == ClearMode.OFF || items.isEmpty()) return emptySet()
        val expected = items.associateBy { it.id }
        return setup.clear(
            listId,
            expected.keys,
            unchanged = { item -> expected[item.id]?.let { it == sourceItem(item) } ?: false },
            delete = mode == ClearMode.DELETE,
        )
    }

    private fun sourceItem(item: AlexaInbox.Item) = SourceItem(item.id, item.text.trim(), item.details?.replace(" · ", ", "))

    private fun snapshotOf(overview: AlexaInbox.Overview): Snapshot? {
        val list = overview.selected ?: return null
        if (overview.fetchedAt == null) return null
        return Snapshot(
            list.id,
            overview.open.map(::sourceItem),
            // More active items than Alexa returned: send what is there, but forget nothing.
            complete = !list.incomplete,
        )
    }
}
