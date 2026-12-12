package io.github.kimlca.assistanttobring.keep.auth

import io.github.kimlca.assistanttobring.core.Secret
import java.time.Clock
import java.time.Duration

/** Hands out a valid access token, fetching a new one when needed. */
interface AccessTokenSource {
    fun token(): Secret

    /** The API refused [token] (HTTP 401): drop it so the next [token] call fetches a fresh one. */
    fun invalidate(token: Secret)
}

/**
 * Caches the Keep access token (about an hour) so a sync run every 15 minutes
 * does not log in each time. With [store], the cache survives process death.
 */
class KeepTokenProvider(
    private val auth: GoogleAuthClient,
    private val account: KeepAccount,
    private val store: KeepAccountStore? = null,
    private val clock: Clock = Clock.systemUTC(),
) : AccessTokenSource {

    private var cached: AccessToken? = null

    @Synchronized
    override fun token(): Secret {
        val current = cached ?: store?.loadAccessToken()
        if (current != null && current.expiresAt.isAfter(clock.instant().plus(MARGIN))) {
            cached = current
            return current.token
        }
        val fresh = auth.keepAccessToken(account.email, account.masterToken, account.androidId)
        cached = fresh
        store?.saveAccessToken(fresh)
        return fresh.token
    }

    @Synchronized
    override fun invalidate(token: Secret) {
        if (cached == null || cached?.token == token) {
            cached = null
            store?.clearAccessToken()
        }
    }

    private companion object {
        val MARGIN: Duration = Duration.ofMinutes(5)
    }
}
