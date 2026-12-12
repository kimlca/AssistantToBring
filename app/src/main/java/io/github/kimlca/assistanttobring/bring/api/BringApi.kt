package io.github.kimlca.assistanttobring.bring.api

import io.github.kimlca.assistanttobring.bring.auth.BringAccount
import io.github.kimlca.assistanttobring.core.AccessTokenSource
import io.github.kimlca.assistanttobring.core.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

sealed class BringApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: IOException) : BringApiException("Network: ${cause.javaClass.simpleName}", cause)
    class Unauthorized : BringApiException("Refused after a fresh access token")
    class RateLimited : BringApiException("HTTP 429")
    class Http(val code: Int) : BringApiException("HTTP $code")

    /** The answer no longer looks as expected: stop, delete nothing. */
    class UnexpectedResponse(what: String) : BringApiException("Unexpected response: $what")
}

/** One item to put on a list. [uuid] is chosen by the app, so repeating the call hits the same entry. */
data class BringChange(val itemId: String, val spec: String, val uuid: String)

/**
 * Bring! REST API as bring-api 1.1.2 (https://github.com/miaucl/bring-api,
 * MIT licence) uses it. Lists and items stay raw JSON. Calls block.
 */
class BringApi(
    private val client: OkHttpClient,
    private val account: BringAccount,
    private val tokens: AccessTokenSource,
    private val baseUrl: HttpUrl = BASE_URL,
) {

    /** `lists[]` with `listUuid`, `name`, `theme`. */
    fun lists(): List<JsonObject> = array(get("bringusers/${path(account.uuid)}/lists"), "lists")

    /** The list with `items.purchase[]` and `items.recently[]` (`uuid`, `itemId`, `specification`). */
    fun list(listUuid: String): JsonObject {
        val json = get("v2/bringlists/${path(listUuid)}")
        val items = json["items"] as? JsonObject ?: throw BringApiException.UnexpectedResponse("items missing")
        if (items["purchase"] !is JsonArray) throw BringApiException.UnexpectedResponse("purchase missing")
        return json
    }

    /** Per-list settings, among them the article language (`listArticleLanguage`). */
    fun userSettings(): JsonObject = get("bringusersettings/${path(account.uuid)}")

    /** The account, among them `userLocale` (`language`, `country`). */
    fun user(): JsonObject = get("v2/bringusers/${path(account.uuid)}")

    fun add(listUuid: String, changes: List<BringChange>) {
        if (changes.isEmpty()) return
        val body = buildJsonObject {
            putJsonArray("changes") {
                changes.forEach { change ->
                    addJsonObject {
                        put("accuracy", "0.0")
                        put("altitude", "0.0")
                        put("latitude", "0.0")
                        put("longitude", "0.0")
                        put("itemId", change.itemId)
                        put("spec", change.spec)
                        put("uuid", change.uuid)
                        put("operation", "TO_PURCHASE")
                    }
                }
            }
            put("sender", "")
        }
        send("v2/bringlists/${path(listUuid)}/items", "PUT", body.toString().toRequestBody(JSON))
    }

    private fun get(path: String): JsonObject {
        val text = send(path, "GET", null)
        return runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw BringApiException.UnexpectedResponse("not a JSON object")
    }

    private fun send(path: String, method: String, body: RequestBody?): String {
        repeat(2) { attempt ->
            val token = tokens.token()
            val request = Request.Builder()
                .url(baseUrl.resolve(path) ?: error("bad path"))
                .bringHeaders(account, token)
                .method(method, body)
                .build()
            val (code, text) = try {
                client.newCall(request).execute().use { it.code to it.body.string() }
            } catch (e: IOException) {
                throw BringApiException.Network(e)
            }
            when {
                code == 401 -> {
                    tokens.invalidate(token)
                    if (attempt == 1) throw BringApiException.Unauthorized()
                }
                code == 429 -> throw BringApiException.RateLimited()
                code !in 200..299 -> throw BringApiException.Http(code)
                else -> return text
            }
        }
        throw BringApiException.Unauthorized()
    }

    private fun array(json: JsonObject, key: String): List<JsonObject> {
        val array = json[key] as? JsonArray ?: throw BringApiException.UnexpectedResponse("$key missing")
        return array.map { it as? JsonObject ?: throw BringApiException.UnexpectedResponse("$key entry") }
    }

    private fun path(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        val BASE_URL: HttpUrl = "https://api.getbring.com/rest/".toHttpUrl()

        /** The public key built into the Bring! apps; not a secret of the user. */
        const val API_KEY = "cof4Nc6D8saplXjE3h3HXqHH8m7VU2i1Gs0g85Sp"

        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** The headers of the Bring! Android app; [account] and [token] once signed in. */
        internal fun Request.Builder.bringHeaders(account: BringAccount?, token: Secret?): Request.Builder = apply {
            header("X-BRING-API-KEY", API_KEY)
            header("X-BRING-CLIENT", "android")
            header("X-BRING-APPLICATION", "bring")
            header("X-BRING-COUNTRY", "DE")
            header("Accept", "application/json")
            if (account != null) {
                header("X-BRING-USER-UUID", account.uuid)
                header("X-BRING-PUBLIC-USER-UUID", account.publicUuid)
            }
            if (token != null) header("Authorization", "Bearer ${token.expose()}")
        }
    }
}
