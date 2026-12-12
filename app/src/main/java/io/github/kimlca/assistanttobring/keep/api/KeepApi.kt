package io.github.kimlca.assistanttobring.keep.api

import io.github.kimlca.assistanttobring.keep.auth.AccessTokenSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/** One page of `notes/v1/changes`. Nodes stay raw JSON so fields we do not model survive a round trip. */
class ChangesPage(
    val nodes: List<JsonObject>,
    val toVersion: String,
    val truncated: Boolean,
    val forceFullResync: Boolean,
    val upgradeRecommended: Boolean,
)

sealed class KeepApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: IOException) : KeepApiException("Network: ${cause.javaClass.simpleName}", cause)
    class Unauthorized : KeepApiException("HTTP 401 after a fresh token")
    class RateLimited : KeepApiException("HTTP 429")
    class Http(val code: Int) : KeepApiException("HTTP $code")

    /** The answer no longer looks like what we know: stop, delete nothing. */
    class UnexpectedResponse(what: String) : KeepApiException("Unexpected response: $what")
}

/**
 * The Keep sync endpoint, as the Android Keep app (and gkeepapi,
 * https://github.com/kiwiz/gkeepapi, MIT licence) uses it. Calls block.
 */
class KeepApi(
    private val client: OkHttpClient,
    private val tokens: AccessTokenSource,
    private val baseUrl: HttpUrl = "https://www.googleapis.com/notes/v1/".toHttpUrl(),
    private val clock: Clock = Clock.systemUTC(),
    random: Random = Random.Default,
) {
    private val sessionId = "s--${clock.millis()}--${random.nextLong(1_000_000_000L, 10_000_000_000L)}"

    /**
     * Sends [nodes] (changed nodes, empty to only read) and returns what changed
     * on the server since [targetVersion] (everything if null).
     */
    fun changes(targetVersion: String?, nodes: List<JsonObject> = emptyList()): ChangesPage {
        val body = buildJsonObject {
            put("nodes", JsonArray(nodes))
            put("clientTimestamp", formatTimestamp(clock.instant()))
            if (targetVersion != null) put("targetVersion", targetVersion)
            putJsonObject("requestHeader") {
                put("clientSessionId", sessionId)
                put("clientPlatform", "ANDROID")
                putJsonObject("clientVersion") {
                    put("major", "9"); put("minor", "9"); put("build", "9"); put("revision", "9")
                }
                put("capabilities", buildJsonArray {
                    CAPABILITIES.forEach { add(buildJsonObject { put("type", it) }) }
                })
            }
        }
        return parseChanges(post("changes", body))
    }

    private fun post(path: String, body: JsonObject): JsonObject {
        val url = baseUrl.resolve(path) ?: error("Bad path $path")
        repeat(2) { attempt ->
            val token = tokens.token()
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "OAuth ${token.expose()}")
                .post(body.toString().toRequestBody(JSON))
                .build()
            val (code, text) = try {
                client.newCall(request).execute().use { it.code to it.body.string() }
            } catch (e: IOException) {
                throw KeepApiException.Network(e)
            }
            // Errors may come as an HTTP status or as {"error": {"code": …}} with 200.
            val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            val errorCode = (json?.get("error") as? JsonObject)?.get("code")?.let { (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
            val effective = errorCode ?: code
            when {
                effective == 401 -> {
                    tokens.invalidate(token)
                    if (attempt == 1) throw KeepApiException.Unauthorized()
                }
                effective == 429 -> throw KeepApiException.RateLimited()
                effective !in 200..299 -> throw KeepApiException.Http(effective)
                json == null -> throw KeepApiException.UnexpectedResponse("not a JSON object")
                else -> return json
            }
        }
        throw KeepApiException.Unauthorized()
    }

    private fun parseChanges(json: JsonObject): ChangesPage {
        val toVersion = (json["toVersion"] as? JsonPrimitive)?.contentOrNull
            ?: throw KeepApiException.UnexpectedResponse("toVersion missing")
        val nodes = when (val n = json["nodes"]) {
            null -> emptyList()
            is JsonArray -> n.map { it as? JsonObject ?: throw KeepApiException.UnexpectedResponse("node is not an object") }
            else -> throw KeepApiException.UnexpectedResponse("nodes is not an array")
        }
        fun flag(name: String) = (json[name] as? JsonPrimitive)?.booleanOrNull ?: false
        return ChangesPage(nodes, toVersion, flag("truncated"), flag("forceFullResync"), flag("upgradeRecommended"))
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val CAPABILITIES = listOf("NC", "PI", "LB", "AN", "SH", "DR", "TR", "IN", "SNB", "MI", "CO")

        private val TIMESTAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC)

        /** Keep's timestamp format: UTC with microseconds. */
        fun formatTimestamp(instant: Instant): String = TIMESTAMP.format(instant)
    }
}
