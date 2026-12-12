package io.github.kimlca.assistanttobring.core

import java.time.Instant

/** A short-lived access token (Keep, Bring!) with the time it stops working. */
data class AccessToken(val token: Secret, val expiresAt: Instant)

/** Hands out a valid access token, fetching a new one when needed. */
interface AccessTokenSource {
    fun token(): Secret

    /** The API refused [token] (HTTP 401): drop it so the next [token] call fetches a fresh one. */
    fun invalidate(token: Secret)
}
