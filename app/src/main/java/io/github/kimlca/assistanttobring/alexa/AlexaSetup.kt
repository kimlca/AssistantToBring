package io.github.kimlca.assistanttobring.alexa

import io.github.kimlca.assistanttobring.alexa.api.AlexaListsApi
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccount
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.assistanttobring.alexa.auth.AlexaSessionProvider
import io.github.kimlca.assistanttobring.alexa.auth.AlexaSessionSource
import io.github.kimlca.assistanttobring.alexa.auth.AmazonAuthClient
import io.github.kimlca.assistanttobring.alexa.auth.AmazonLogin
import io.github.kimlca.assistanttobring.alexa.auth.CookieJar
import io.github.kimlca.assistanttobring.alexa.auth.Pkce
import java.util.Locale

/**
 * Amazon login and reading of the Alexa lists. Changes in Alexa only through [clear].
 * Calls block; run them off the main thread.
 */
class AlexaSetup(
    private val accounts: AlexaAccountStore,
    private val auth: AmazonAuthClient,
    private val inbox: AlexaInbox,
    private val apiFactory: (AlexaSessionSource) -> AlexaListsApi,
) {

    /** What the login page needs; [pkce] stays in memory until [connect]. */
    class LoginRequest(val url: String, internal val pkce: Pkce) {
        override fun toString() = "LoginRequest(***)"
    }

    /** [language] is the language of Amazon's sign-in page, e.g. "de_DE" (see [AmazonLogin.languageFor]). */
    fun startLogin(language: String = AmazonLogin.languageFor(Locale.getDefault())): LoginRequest {
        val pkce = Pkce.create()
        return LoginRequest(AmazonLogin.signInUrl(accounts.device(), pkce, language = language), pkce)
    }

    /** Redeems the login page's result, stores the login and reads the lists once. */
    fun connect(request: LoginRequest, authorizationCode: String, loginCookies: CookieJar): AlexaInbox.Overview {
        val registration = auth.register(accounts.device(), request.pkce, authorizationCode, loginCookies)
        val account = AlexaAccount(registration.refreshToken, registration.amazonPage)
        accounts.save(account)
        inbox.reset()
        return inbox.refresh(apiFactory(AlexaSessionProvider(auth, account, accounts)))
    }

    fun refresh(): AlexaInbox.Overview {
        val account = (accounts.load() as? AlexaAccountStore.State.Ready)?.account
            ?: throw IllegalStateException("Not set up")
        return inbox.refresh(apiFactory(AlexaSessionProvider(auth, account, accounts)))
    }

    /** Checks off or deletes items in Alexa, see [AlexaInbox.clear]. */
    fun clear(listId: String, ids: Set<String>, unchanged: (AlexaInbox.Item) -> Boolean, delete: Boolean): Set<String> {
        val account = (accounts.load() as? AlexaAccountStore.State.Ready)?.account
            ?: throw IllegalStateException("Not set up")
        return inbox.clear(apiFactory(AlexaSessionProvider(auth, account, accounts)), listId, ids, unchanged, delete)
    }

    fun signOut() {
        accounts.signOut()
        inbox.reset()
    }
}
