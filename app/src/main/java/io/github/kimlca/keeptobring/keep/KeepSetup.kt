package io.github.kimlca.keeptobring.keep

import io.github.kimlca.keeptobring.core.Secret
import io.github.kimlca.keeptobring.keep.api.KeepApi
import io.github.kimlca.keeptobring.keep.api.KeepApiException
import io.github.kimlca.keeptobring.keep.api.KeepNodes
import io.github.kimlca.keeptobring.keep.auth.AccessTokenSource
import io.github.kimlca.keeptobring.keep.auth.GoogleAuthClient
import io.github.kimlca.keeptobring.keep.auth.KeepAccount
import io.github.kimlca.keeptobring.keep.auth.KeepAccountStore
import io.github.kimlca.keeptobring.keep.auth.KeepAuthException
import io.github.kimlca.keeptobring.keep.auth.KeepTokenProvider
import kotlinx.serialization.json.JsonObject

/**
 * Sets up and checks the Keep login ("Verbindung testen"): logs in, reads all
 * notes once and reports the lists found. Nothing in Keep is changed.
 * Calls block; run them off the main thread.
 */
class KeepSetup(
    private val accounts: KeepAccountStore,
    private val auth: GoogleAuthClient,
    private val apiFactory: (AccessTokenSource) -> KeepApi,
) {

    /** Outcome of a successful test. */
    data class Connected(val email: String, val listTitles: List<String>)

    /**
     * [token] is either the one-time `oauth2_4/…` cookie (swapped for a master
     * token right away) or an existing `aas_et/…` master token.
     *
     * The master token is stored once Google has accepted it. If only the Keep
     * part fails afterwards, the login stays stored and can be re-tested
     * without fetching a new cookie, which is only valid for a few minutes.
     */
    fun connect(email: String, token: Secret): Connected {
        val trimmedEmail = email.trim()
        val raw = token.expose().trim()
        val androidId = accounts.androidId()
        val fromCookie = raw.startsWith(OAUTH_PREFIX)
        val master = when {
            fromCookie -> auth.exchangeToken(trimmedEmail, Secret(raw), androidId)
            raw.startsWith(MASTER_PREFIX) -> Secret(raw)
            else -> throw KeepAuthException.UnknownTokenFormat()
        }
        val account = KeepAccount(trimmedEmail, androidId, master)
        val accessToken = try {
            auth.keepAccessToken(account.email, account.masterToken, account.androidId)
        } catch (e: KeepAuthException) {
            // A freshly exchanged master token is valid even if this step only
            // failed for lack of network: keep it, the cookie is used up.
            if (fromCookie && e !is KeepAuthException.BadAuthentication) accounts.save(account)
            throw e
        }
        // save() drops any cached access token of an earlier login; store the new one after it.
        accounts.save(account)
        accounts.saveAccessToken(accessToken)
        return Connected(trimmedEmail, listTitles(apiFactory(KeepTokenProvider(auth, account, accounts))))
    }

    /** Re-tests the stored login. */
    fun testStored(): Connected {
        val account = (accounts.load() as? KeepAccountStore.State.Ready)?.account
            ?: throw IllegalStateException("Not set up")
        val tokens = KeepTokenProvider(auth, account, accounts)
        return Connected(account.email, listTitles(apiFactory(tokens)))
    }

    private fun listTitles(api: KeepApi): List<String> {
        val nodes = fetchAll(api)
        return KeepNodes.liveLists(nodes.values).map { KeepNodes.title(it).ifBlank { "(ohne Titel)" } }.sorted()
    }

    /** All nodes, by ID; a later page's version of a node replaces an earlier one. */
    private fun fetchAll(api: KeepApi): Map<String, JsonObject> {
        val nodes = LinkedHashMap<String, JsonObject>()
        var version: String? = null
        var restarted = false
        repeat(MAX_PAGES) {
            val page = api.changes(version)
            if (page.forceFullResync) {
                if (restarted) throw KeepApiException.UnexpectedResponse("forceFullResync twice")
                restarted = true
                nodes.clear()
                version = null
                return@repeat
            }
            page.nodes.forEach { node -> KeepNodes.id(node)?.let { nodes[it] = node } }
            version = page.toVersion
            if (!page.truncated) return nodes
        }
        throw KeepApiException.UnexpectedResponse("more than $MAX_PAGES pages")
    }

    companion object {
        const val OAUTH_PREFIX = "oauth2_4/"
        const val MASTER_PREFIX = "aas_et/"
        private const val MAX_PAGES = 200
    }
}
