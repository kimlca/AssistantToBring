package io.github.kimlca.assistanttobring.bring.auth

import io.github.kimlca.assistanttobring.core.AccessToken
import io.github.kimlca.assistanttobring.core.AccessTokenSource
import io.github.kimlca.assistanttobring.core.Secret
import java.time.Clock
import java.time.Duration

/**
 * Hands out the Bring! access token, refreshing it with the stored refresh
 * token shortly before it runs out. If Bring! refuses the refresh token, the
 * login is marked as expired in [store] and [BringAuthException.RefreshRefused] is thrown.
 */
class BringTokenProvider(
    private val auth: BringAuthClient,
    private val account: BringAccount,
    private val store: BringAccountStore,
    private val clock: Clock = Clock.systemUTC(),
) : AccessTokenSource {

    private var cached: AccessToken? = null

    @Synchronized
    override fun token(): Secret {
        val current = cached ?: store.loadAccessToken()
        if (current != null && current.expiresAt.isAfter(clock.instant().plus(MARGIN))) {
            cached = current
            return current.token
        }
        val refreshToken = (store.load() as? BringAccountStore.State.Ready)?.refreshToken
            ?: throw BringAuthException.RefreshRefused()
        val fresh = try {
            auth.refresh(account, refreshToken)
        } catch (e: BringAuthException.RefreshRefused) {
            cached = null
            store.expire()
            throw e
        }
        fresh.refreshToken?.takeIf { it != refreshToken }?.let(store::saveRefreshToken)
        store.saveAccessToken(fresh.accessToken)
        cached = fresh.accessToken
        return fresh.accessToken.token
    }

    @Synchronized
    override fun invalidate(token: Secret) {
        if (cached == null || cached?.token == token) {
            cached = null
            store.clearAccessToken()
        }
    }

    private companion object {
        val MARGIN: Duration = Duration.ofMinutes(5)
    }
}
