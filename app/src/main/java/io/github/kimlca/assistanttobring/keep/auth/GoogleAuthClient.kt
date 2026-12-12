package io.github.kimlca.assistanttobring.keep.auth

import io.github.kimlca.assistanttobring.core.Secret
import java.io.IOException
import java.time.Clock
import java.time.Instant

/** A short-lived OAuth access token for the Keep API. */
data class AccessToken(val token: Secret, val expiresAt: Instant)

/**
 * Google Play services login, ported from gpsoauth
 * (https://github.com/simon-weber/gpsoauth, MIT licence, Simon Weber):
 * `exchange_token` and `perform_oauth`, with the parameters gkeepapi
 * (https://github.com/kiwiz/gkeepapi, MIT licence, Kai) uses for Keep.
 *
 * Calls block; run them off the main thread.
 */
class GoogleAuthClient(
    private val transport: AuthTransport,
    private val clock: Clock = Clock.systemUTC(),
) {

    /**
     * Swaps the one-time `oauth2_4/…` cookie from accounts.google.com/EmbeddedSetup
     * for a long-lived `aas_et/…` master token.
     */
    fun exchangeToken(email: String, oauthToken: Secret, androidId: String): Secret {
        val response = send(
            listOf(
                "accountType" to "HOSTED_OR_GOOGLE",
                "Email" to email,
                "has_permission" to "1",
                "add_account" to "1",
                "ACCESS_TOKEN" to "1",
                "Token" to oauthToken.expose(),
                "service" to "ac2dm",
                "source" to "android",
                "androidId" to androidId,
                "device_country" to DEVICE_COUNTRY,
                "operatorCountry" to DEVICE_COUNTRY,
                "lang" to LANG,
                "sdk_version" to SDK_VERSION,
                "google_play_services_version" to PLAY_SERVICES_VERSION,
                "client_sig" to CLIENT_SIG,
                "callerSig" to CLIENT_SIG,
                "droidguard_results" to "dummy123",
            ),
        )
        val token = response.fields["Token"]
        if (token.isNullOrEmpty()) throw response.failure()
        return Secret(token)
    }

    /** Gets an access token for Keep with the master token. */
    fun keepAccessToken(email: String, masterToken: Secret, androidId: String): AccessToken {
        val response = send(
            listOf(
                "accountType" to "HOSTED_OR_GOOGLE",
                "Email" to email,
                "has_permission" to "1",
                "EncryptedPasswd" to masterToken.expose(),
                "service" to KEEP_SCOPES,
                "source" to "android",
                "androidId" to androidId,
                "app" to KEEP_APP,
                "client_sig" to CLIENT_SIG,
                "device_country" to DEVICE_COUNTRY,
                "operatorCountry" to DEVICE_COUNTRY,
                "lang" to LANG,
                "sdk_version" to SDK_VERSION,
                "google_play_services_version" to PLAY_SERVICES_VERSION,
            ),
        )
        val auth = response.fields["Auth"]
        if (auth.isNullOrEmpty()) throw response.failure()
        val expiresAt = response.fields["Expiry"]?.toLongOrNull()?.let(Instant::ofEpochSecond)
            ?: clock.instant().plusSeconds(DEFAULT_LIFETIME_SECONDS)
        return AccessToken(Secret(auth), expiresAt)
    }

    private class Parsed(val code: Int, val fields: Map<String, String>) {
        fun failure(): KeepAuthException = when (val error = fields["Error"]) {
            null, "" -> KeepAuthException.UnexpectedResponse(code)
            "BadAuthentication" -> KeepAuthException.BadAuthentication(code)
            "NeedsBrowser" -> KeepAuthException.NeedsBrowser()
            // Google's error codes are short identifiers; cap the length in case
            // something else ever lands here.
            else -> KeepAuthException.Refused(error.take(64), code)
        }
    }

    private fun send(fields: List<Pair<String, String>>): Parsed {
        val response = try {
            transport.post(encodeForm(fields))
        } catch (e: IOException) {
            throw KeepAuthException.Network(e)
        }
        return Parsed(response.code, parseAuthResponse(response.body))
    }

    companion object {
        const val KEEP_APP = "com.google.android.keep"
        const val KEEP_SCOPES =
            "oauth2:https://www.googleapis.com/auth/memento https://www.googleapis.com/auth/reminders"

        /** Signing-certificate SHA-1 of Google's apps, as gpsoauth and gkeepapi send it. */
        const val CLIENT_SIG = "38918a453d07199354f8b19af05ec6562ced5788"
        private const val DEVICE_COUNTRY = "us"
        private const val LANG = "en"
        private const val SDK_VERSION = "17"
        private const val PLAY_SERVICES_VERSION = "240913000"
        private const val DEFAULT_LIFETIME_SECONDS = 50L * 60
    }
}
