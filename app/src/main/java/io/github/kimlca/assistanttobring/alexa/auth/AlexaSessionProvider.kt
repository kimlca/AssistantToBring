package io.github.kimlca.assistanttobring.alexa.auth

import java.time.Clock
import java.time.Duration

/** Hands out session cookies; renews them from the refresh token when old or refused. */
interface AlexaSessionSource {
    fun session(): AlexaSession

    /** The API refused [session]: the next [session] call fetches new cookies. */
    fun invalidate(session: AlexaSession)
}

class AlexaSessionProvider(
    private val auth: AmazonAuthClient,
    private val account: AlexaAccount,
    private val store: AlexaAccountStore? = null,
    private val clock: Clock = Clock.systemUTC(),
) : AlexaSessionSource {

    private var cached: AlexaSession? = null

    @Synchronized
    override fun session(): AlexaSession {
        val current = cached ?: store?.loadSession()
        if (current != null && current.amazonPage == account.amazonPage &&
            current.createdAt.plus(MAX_AGE).isAfter(clock.instant())
        ) {
            cached = current
            return current
        }
        val fresh = auth.session(account.refreshToken, account.amazonPage)
        cached = fresh
        store?.saveSession(fresh)
        return fresh
    }

    @Synchronized
    override fun invalidate(session: AlexaSession) {
        if (cached == null || cached == session) {
            cached = null
            store?.clearSession()
        }
    }

    private companion object {
        /** alexa-remote renews every few days; cookies last longer, so this is on the safe side. */
        val MAX_AGE: Duration = Duration.ofDays(3)
    }
}
