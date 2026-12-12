package io.github.kimlca.assistanttobring.bring.auth

import io.github.kimlca.assistanttobring.bring.api.BringApi
import io.github.kimlca.assistanttobring.bring.api.BringApi.Companion.bringHeaders
import io.github.kimlca.assistanttobring.core.AccessToken
import io.github.kimlca.assistanttobring.core.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Clock
import java.time.Duration

/** The Bring! account the app writes to. Holds no credential. */
data class BringAccount(
    val email: String,
    val uuid: String,
    val publicUuid: String,
    /** The list Bring! opens by default; only a hint for the list choice. */
    val defaultListUuid: String?,
)

data class BringLogin(val account: BringAccount, val refreshToken: Secret, val accessToken: AccessToken)

/** A refreshed access token, and the refresh token to keep using (Bring! may hand out a new one). */
data class BringRefresh(val accessToken: AccessToken, val refreshToken: Secret?)

sealed class BringAuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** HTTP 401 at sign-in: e-mail or password wrong. */
    class WrongCredentials : BringAuthException("Wrong e-mail or password")

    /** HTTP 400 at sign-in: Bring! did not accept the e-mail address. */
    class InvalidEmail : BringAuthException("E-mail rejected")

    /** The refresh token no longer works: sign in again. */
    class RefreshRefused : BringAuthException("Refresh token refused")
    class Network(cause: IOException) : BringAuthException("Network: ${cause.javaClass.simpleName}", cause)
    class Http(val code: Int) : BringAuthException("HTTP $code")
    class UnexpectedResponse(what: String) : BringAuthException("Unexpected response: $what")
}

/**
 * Sign-in and token refresh (bring-api `login`, `retrieve_new_access_token`).
 * The password is only sent, never kept. Calls block.
 */
class BringAuthClient(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl = BringApi.BASE_URL,
    private val clock: Clock = Clock.systemUTC(),
) {

    fun login(email: String, password: Secret): BringLogin {
        val form = FormBody.Builder()
            .add("email", email.trim())
            .add("password", password.expose())
            .build()
        val (code, json) = post("v2/bringauth", form, account = null)
        when (code) {
            401 -> throw BringAuthException.WrongCredentials()
            400 -> throw BringAuthException.InvalidEmail()
        }
        check(code, json)
        val account = BringAccount(
            email = json.str("email") ?: email.trim(),
            uuid = json.required("uuid"),
            publicUuid = json.required("publicUuid"),
            defaultListUuid = json.str("bringListUUID"),
        )
        return BringLogin(account, Secret(json.required("refresh_token")), accessToken(json))
    }

    fun refresh(account: BringAccount, refreshToken: Secret): BringRefresh {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken.expose())
            .build()
        val (code, json) = post("v2/bringauth/token", form, account)
        // bring-api only knows 401; an OAuth server answers a dead refresh token with 400 invalid_grant.
        if (code == 401 || (code == 400 && json?.str("error") == "invalid_grant")) {
            throw BringAuthException.RefreshRefused()
        }
        check(code, json)
        return BringRefresh(accessToken(json), json.str("refresh_token")?.let(::Secret))
    }

    private fun post(path: String, form: FormBody, account: BringAccount?): Pair<Int, JsonObject?> {
        val request = Request.Builder()
            .url(baseUrl.resolve(path) ?: error("bad path"))
            .bringHeaders(account, token = null)
            .post(form)
            .build()
        val (code, text) = try {
            client.newCall(request).execute().use { it.code to it.body.string() }
        } catch (e: IOException) {
            throw BringAuthException.Network(e)
        }
        return code to runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    }

    private fun check(code: Int, json: JsonObject?) {
        if (code !in 200..299) throw BringAuthException.Http(code)
        if (json == null) throw BringAuthException.UnexpectedResponse("not a JSON object")
    }

    private fun accessToken(json: JsonObject?): AccessToken {
        json ?: throw BringAuthException.UnexpectedResponse("not a JSON object")
        val type = json.str("token_type")
        if (type != null && !type.equals("Bearer", ignoreCase = true)) {
            throw BringAuthException.UnexpectedResponse("token_type")
        }
        val seconds = (json["expires_in"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
            ?: throw BringAuthException.UnexpectedResponse("expires_in")
        return AccessToken(Secret(json.required("access_token")), clock.instant().plus(Duration.ofSeconds(seconds)))
    }

    private fun JsonObject?.str(key: String): String? =
        (this?.get(key) as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.ifBlank { null }

    /** Names the missing field only, never its value. */
    private fun JsonObject?.required(key: String): String =
        str(key) ?: throw BringAuthException.UnexpectedResponse("$key missing")
}
