package io.github.kimlca.assistanttobring.alexa.api

import io.github.kimlca.assistanttobring.alexa.auth.AlexaSessionSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

sealed class AlexaApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: IOException) : AlexaApiException("Network: ${cause.javaClass.simpleName}", cause)
    class Unauthorized : AlexaApiException("Refused after fresh cookies")
    class RateLimited : AlexaApiException("HTTP 429")
    class Http(val code: Int) : AlexaApiException("HTTP $code")

    /** The answer no longer looks as expected: stop, delete nothing. */
    class UnexpectedResponse(what: String) : AlexaApiException("Unexpected response: $what")
}

/**
 * Alexa shopping lists, API v2 as alexa-remote 8.2
 * (https://github.com/Apollon77/alexa-remote, MIT licence) uses it.
 * Lists and items stay raw JSON. The only changes are [complete] and [delete],
 * both bound to the item's `version`, so Amazon refuses them for an item
 * edited in the meantime. Calls block.
 */
class AlexaListsApi(
    private val client: OkHttpClient,
    private val sessions: AlexaSessionSource,
    private val urlFor: (host: String) -> HttpUrl = { host -> "https://$host/".toHttpUrl() },
) {

    fun lists(): List<JsonObject> {
        val body = buildJsonObject {
            putJsonArray("listAttributesToAggregate") { addJsonObject { put("type", "totalActiveItemsCount") } }
            put("listOwnershipType", null as String?)
        }
        return array(post("alexashoppinglists/api/v2/lists/fetch", body), "listInfoList")
    }

    fun items(listId: String, limit: Int = ITEM_LIMIT): List<JsonObject> {
        val body = buildJsonObject {
            putJsonArray("itemAttributesToProject") { add("quantity"); add("note") }
        }
        val path = "alexashoppinglists/api/v2/lists/${encodePath(listId)}/items/fetch?limit=$limit"
        return array(post(path, body), "itemInfoList")
    }

    /**
     * Checks an item off (`itemStatus` COMPLETE), as alexa-remote's
     * `updateListItem`, which always sends the name along. Returns the item
     * from the answer, if it has one.
     */
    fun complete(listId: String, itemId: String, version: String, name: String): JsonObject? {
        val body = buildJsonObject {
            putJsonArray("itemAttributesToUpdate") {
                addJsonObject { put("type", "itemName"); put("value", name) }
                addJsonObject { put("type", "itemStatus"); put("value", "COMPLETE") }
            }
            putJsonArray("itemAttributesToRemove") {}
        }
        val answer = send("PUT", itemPath(listId, itemId, version), body) ?: return null
        return (answer["itemInfoList"] as? JsonArray)?.firstNotNullOfOrNull { it as? JsonObject }
    }

    /** Deletes an item, as alexa-remote's `deleteListItem`. */
    fun delete(listId: String, itemId: String, version: String) {
        send("DELETE", itemPath(listId, itemId, version), null)
    }

    private fun itemPath(listId: String, itemId: String, version: String) =
        "alexashoppinglists/api/v2/lists/${encodePath(listId)}/items/${encodePath(itemId)}?version=${encodePath(version)}"

    private fun post(path: String, body: JsonObject): JsonObject =
        send("POST", path, body) ?: throw AlexaApiException.UnexpectedResponse("not a JSON object")

    /** The answer as a JSON object; null if it has none (allowed for PUT and DELETE only). */
    private fun send(method: String, path: String, body: JsonObject?): JsonObject? {
        repeat(2) { attempt ->
            val session = sessions.session()
            val page = session.amazonPage
            val request = Request.Builder()
                .url(urlFor("www.$page").resolve(path) ?: error("bad path"))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json; charset=utf-8")
                .header("Accept-Language", "de-DE")
                .header("Referer", "https://alexa.$page/spa/index.html")
                .header("Origin", "https://alexa.$page")
                .header("csrf", session.csrf.expose())
                .header("Cookie", session.cookies.expose())
                .method(method, body?.toString()?.toRequestBody(JSON))
                .build()
            val (code, text) = try {
                client.newCall(request).execute().use { it.code to it.body.string() }
            } catch (e: IOException) {
                throw AlexaApiException.Network(e)
            }
            when {
                // Expired cookies show as 401/403, or as a redirect to the login page.
                code == 401 || code == 403 || code in 300..399 -> {
                    sessions.invalidate(session)
                    if (attempt == 1) throw AlexaApiException.Unauthorized()
                }
                code == 429 -> throw AlexaApiException.RateLimited()
                code !in 200..299 -> throw AlexaApiException.Http(code)
                else -> {
                    val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    if (json == null && method == "POST") throw AlexaApiException.UnexpectedResponse("not a JSON object")
                    return json
                }
            }
        }
        throw AlexaApiException.Unauthorized()
    }

    private fun array(json: JsonObject, key: String): List<JsonObject> {
        val array = json[key] as? JsonArray ?: throw AlexaApiException.UnexpectedResponse("$key missing")
        return array.map { it as? JsonObject ?: throw AlexaApiException.UnexpectedResponse("$key entry") }
    }

    private fun encodePath(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        const val ITEM_LIMIT = 100
        const val USER_AGENT = "AppleWebKit PitanguiBridge/2.2.595606.0-[HARDWARE=iPhone14_7][SOFTWARE=17.4.1][DEVICE=iPhone]"
        private val JSON = "application/json; charset=utf-8".toMediaType()

    }
}
