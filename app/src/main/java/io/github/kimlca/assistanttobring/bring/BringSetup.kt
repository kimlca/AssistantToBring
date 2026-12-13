package io.github.kimlca.assistanttobring.bring

import io.github.kimlca.assistanttobring.bring.api.BringApi
import io.github.kimlca.assistanttobring.bring.api.BringApiException
import io.github.kimlca.assistanttobring.bring.api.BringChange
import io.github.kimlca.assistanttobring.bring.auth.BringAccount
import io.github.kimlca.assistanttobring.bring.auth.BringAccountStore
import io.github.kimlca.assistanttobring.bring.auth.BringAuthClient
import io.github.kimlca.assistanttobring.bring.auth.BringTokenProvider
import io.github.kimlca.assistanttobring.core.AccessTokenSource
import io.github.kimlca.assistanttobring.core.Secret
import kotlinx.serialization.json.JsonObject
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

/** The chosen Bring! list, as the transfer sees it. Calls block. */
interface BringDestination {
    val listUuid: String
    val listName: String

    /** Dictionary of the list's article language; empty if it could not be loaded. */
    val dictionary: BringCatalog.Dictionary

    /** What is on the list to buy right now (raw items). */
    fun purchase(): List<JsonObject>

    fun add(changes: List<BringChange>)
}

/**
 * Bring! sign-in, choice of the target list and a manual test item (step B).
 * Calls block; run them off the main thread.
 */
class BringSetup(
    private val accounts: BringAccountStore,
    private val auth: BringAuthClient,
    private val target: BringTarget,
    private val catalog: BringCatalog,
    private val apiFactory: (BringAccount, AccessTokenSource) -> BringApi,
    private val fallbackLocale: () -> String = { BringLocales.of(Locale.getDefault()) },
    private val newUuid: () -> String = { UUID.randomUUID().toString() },
    private val clock: Clock = Clock.systemUTC(),
) {

    data class ListSummary(val uuid: String, val name: String, val isDefault: Boolean)

    data class Item(val name: String, val spec: String)

    data class Overview(
        val lists: List<ListSummary>,
        val selected: ListSummary?,
        val selectedMissing: Boolean,
        /** Article language of the target list, e.g. "de-DE". */
        val locale: String?,
        /** For showing how a text would be mapped; empty if the download failed. */
        val dictionary: BringCatalog.Dictionary,
        /** What is on the target list now, in its language. */
        val purchase: List<Item>,
        val fetchedAt: Instant?,
    )

    data class TestResult(
        val mapped: BringItemMapper.Mapped,
        val shownAs: String,
        val listName: String,
        /** The item was found on the list when it was read again right after adding. */
        val confirmed: Boolean,
        val overview: Overview,
    )

    fun overview(): Overview = overviewOf(target.load(), cachedOnly = true)

    /** Signs in with [password], which is used for this call only and not stored. */
    fun signIn(email: String, password: Secret): Overview {
        val login = auth.login(email, password)
        accounts.save(login)
        target.reset()
        return refresh()
    }

    fun refresh(): Overview {
        val api = api()
        val lists = api.lists().filter { BringNodes.listUuid(it) != null }
        val settings = optional { api.userSettings() }
        val user = optional { api.user() }
        val fallback = fallbackLocale()
        val locales = lists.associate { list ->
            val uuid = BringNodes.listUuid(list)!!
            uuid to BringLocales.forList(uuid, settings, user, fallback)
        }
        val selectedUuid = target.load().selectedListUuid
        val selectedList = selectedUuid?.takeIf { it in locales }?.let(api::list)
        val state = target.update {
            it.copy(fetchedAt = now(), lists = lists, locales = locales, selectedList = selectedList)
        }
        return overviewOf(state, cachedOnly = false)
    }

    fun select(listUuid: String): Overview {
        target.update { it.copy(selectedListUuid = listUuid, selectedList = null) }
        return refresh()
    }

    /** Adds [text] to the target list as the sync will later do, then reads the list again. */
    fun addTestItem(text: String): TestResult {
        require(text.isNotBlank()) { "empty text" }
        val state = target.load()
        val listUuid = state.selectedListUuid?.takeIf { uuid -> state.lists.any { BringNodes.listUuid(it) == uuid } }
            ?: throw IllegalStateException("No target list")
        val locale = state.locales[listUuid] ?: fallbackLocale()
        val dictionary = catalog.dictionary(locale)
        val mapped = BringItemMapper.map(text, null, dictionary)
        val uuid = newUuid()
        val api = api()
        api.add(listUuid, listOf(BringChange(mapped.itemId, mapped.spec, uuid)))
        val list = api.list(listUuid)
        val confirmed = BringNodes.purchase(list).any { BringNodes.itemUuid(it) == uuid || BringNodes.itemId(it) == mapped.itemId }
        val saved = target.update { it.copy(selectedList = list, fetchedAt = now()) }
        val listName = state.lists.first { BringNodes.listUuid(it) == listUuid }.let(BringNodes::listName)
        return TestResult(mapped, dictionary.display(mapped.itemId), listName, confirmed, overviewOf(saved, cachedOnly = true))
    }

    fun signOut() {
        accounts.signOut()
        target.reset()
    }

    /**
     * The target list for a transfer. Throws [IllegalStateException] if Bring! is
     * not signed in or no (existing) target list is chosen; then nothing may be sent.
     */
    fun destination(): BringDestination {
        val api = api()
        val state = target.load()
        val list = state.selectedListUuid?.let { uuid -> state.lists.firstOrNull { BringNodes.listUuid(it) == uuid } }
            ?: throw IllegalStateException("No target list")
        val uuid = BringNodes.listUuid(list)!!
        val dictionary = catalog.dictionary(state.locales[uuid] ?: fallbackLocale())
        return object : BringDestination {
            override val listUuid = uuid
            override val listName = BringNodes.listName(list)
            override val dictionary = dictionary

            override fun purchase(): List<JsonObject> {
                val fresh = api.list(uuid)
                target.update { it.copy(selectedList = fresh, fetchedAt = now()) }
                return BringNodes.purchase(fresh)
            }

            override fun add(changes: List<BringChange>) = api.add(uuid, changes)
        }
    }

    /** Stored as milliseconds; the same precision in memory keeps overviews comparable. */
    private fun now() = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    private fun api(): BringApi {
        val account = (accounts.load() as? BringAccountStore.State.Ready)?.account
            ?: throw IllegalStateException("Not set up")
        return apiFactory(account, BringTokenProvider(auth, account, accounts))
    }

    /** Settings that only refine the article language: a changed answer must not stop the rest. */
    private fun optional(call: () -> JsonObject): JsonObject? = try {
        call()
    } catch (e: BringApiException.Http) {
        null
    } catch (e: BringApiException.UnexpectedResponse) {
        null
    }

    private fun overviewOf(state: BringTarget.State, cachedOnly: Boolean): Overview {
        val defaultUuid = (accounts.load() as? BringAccountStore.State.Ready)?.account?.defaultListUuid
        val lists = state.lists.map { list ->
            val uuid = BringNodes.listUuid(list)!!
            ListSummary(uuid, BringNodes.listName(list), uuid == defaultUuid)
        }.sortedWith(compareBy<ListSummary> { !it.isDefault }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        val selected = lists.firstOrNull { it.uuid == state.selectedListUuid }
        val locale = selected?.let { state.locales[it.uuid] }
        val dictionary = locale?.let { if (cachedOnly) catalog.cached(it) else catalog.dictionary(it) }
            ?: BringCatalog.Dictionary.EMPTY
        val purchase = if (selected == null) emptyList() else BringNodes.purchase(state.selectedList).map {
            Item(dictionary.display(BringNodes.itemId(it)), BringNodes.spec(it))
        }
        return Overview(
            lists = lists,
            selected = selected,
            selectedMissing = state.selectedListUuid != null && selected == null && state.fetchedAt != null,
            locale = locale,
            dictionary = dictionary,
            purchase = purchase,
            fetchedAt = state.fetchedAt,
        )
    }
}
