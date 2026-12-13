package io.github.kimlca.assistanttobring.keep

import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.keep.api.KeepApi
import io.github.kimlca.assistanttobring.core.AccessTokenSource
import io.github.kimlca.assistanttobring.keep.auth.GoogleAuthClient
import io.github.kimlca.assistanttobring.keep.auth.KeepAccount
import io.github.kimlca.assistanttobring.keep.auth.KeepAccountStore
import io.github.kimlca.assistanttobring.keep.auth.KeepAuthException
import io.github.kimlca.assistanttobring.keep.auth.KeepTokenProvider

/**
 * Sets up the Keep login and refreshes the local copy of the lists. Changes in
 * Keep only through [clear]. Calls block; run them off the main thread.
 */
class KeepSetup(
    private val accounts: KeepAccountStore,
    private val auth: GoogleAuthClient,
    private val inbox: KeepInbox,
    private val apiFactory: (AccessTokenSource) -> KeepApi,
) {

    /**
     * [token] is either the one-time `oauth2_4/…` cookie (swapped for a master
     * token right away) or an existing `aas_et/…` master token. Ends with a
     * first sync of the lists.
     *
     * The master token is stored once Google has accepted it. If only the Keep
     * part fails afterwards, the login stays stored and [refresh] can be tried
     * again without a new login: the cookie is used up.
     */
    fun connect(email: String, token: Secret): KeepInbox.Overview {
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
        return inbox.refresh(apiFactory(KeepTokenProvider(auth, account, accounts)), account.email)
    }

    /** Fetches what changed in Keep since the last time. */
    fun refresh(): KeepInbox.Overview {
        val account = (accounts.load() as? KeepAccountStore.State.Ready)?.account
            ?: throw IllegalStateException("Not set up")
        return inbox.refresh(apiFactory(KeepTokenProvider(auth, account, accounts)), account.email)
    }

    /** Checks off or deletes entries in Keep, see [KeepInbox.clear]. */
    fun clear(listId: String, items: Map<String, String>, delete: Boolean): Set<String> {
        val account = (accounts.load() as? KeepAccountStore.State.Ready)?.account
            ?: throw IllegalStateException("Not set up")
        return inbox.clear(apiFactory(KeepTokenProvider(auth, account, accounts)), account.email, listId, items, delete)
    }

    /** Forgets the tokens and the local copy of the lists. */
    fun signOut() {
        accounts.signOut()
        inbox.reset()
    }

    companion object {
        const val OAUTH_PREFIX = "oauth2_4/"
        const val MASTER_PREFIX = "aas_et/"
    }
}
