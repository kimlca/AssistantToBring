package io.github.kimlca.assistanttobring.keep.auth

import java.io.IOException

/**
 * Why a Google login step failed. Messages never contain tokens or response
 * bodies, only Google's error code and the HTTP status.
 */
sealed class KeepAuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** The token was refused: expired, already used, revoked, or the TLS fingerprint was rejected. */
    class BadAuthentication(httpCode: Int) : KeepAuthException("BadAuthentication (HTTP $httpCode)")

    /** Google wants an interactive login in a browser first. */
    class NeedsBrowser : KeepAuthException("NeedsBrowser")

    /** Any other `Error=` code from Google. */
    class Refused(val error: String, httpCode: Int) : KeepAuthException("$error (HTTP $httpCode)")

    /** Answer without the expected field and without an error code. */
    class UnexpectedResponse(httpCode: Int) : KeepAuthException("Unexpected response (HTTP $httpCode)")

    /** No connection, timeout, TLS failure. Worth retrying later. */
    class Network(cause: IOException) : KeepAuthException("Network: ${cause.javaClass.simpleName}", cause)

    /** The text entered is neither an `oauth2_4/` nor an `aas_et/` token. */
    class UnknownTokenFormat : KeepAuthException("Unknown token format")
}
