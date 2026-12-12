package io.github.kimlca.assistanttobring.keep.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random

class KeepApiTest {

    private val server = MockWebServer()
    private val clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00.123456Z"), ZoneOffset.UTC)
    private lateinit var tokens: FakeTokens
    private lateinit var api: KeepApi

    @Before
    fun setUp() {
        server.start()
        tokens = FakeTokens("ya29.one", "ya29.two")
        api = KeepApi(OkHttpClient(), tokens, server.url("/notes/v1/"), clock, Random(1))
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun sentJson(): Pair<String?, JsonObject> {
        val request = server.takeRequest()
        assertEquals("/notes/v1/changes", request.url.encodedPath)
        return request.headers["Authorization"] to Json.parseToJsonElement(request.body!!.utf8()).jsonObject
    }

    @Test
    fun `first sync sends no targetVersion and the Android request header`() {
        reply(200, """{"kind":"notes#downSync","toVersion":"v1","truncated":false}""")
        val page = api.changes(null)
        assertEquals("v1", page.toVersion)
        assertTrue(page.nodes.isEmpty())

        val (auth, body) = sentJson()
        assertEquals("OAuth ya29.one", auth)
        assertNull(body["targetVersion"])
        assertEquals("2026-12-12T10:00:00.123456Z", body["clientTimestamp"]!!.jsonPrimitive.content)
        assertEquals(JsonArray(emptyList()), body["nodes"])
        val header = body["requestHeader"]!!.jsonObject
        assertEquals("ANDROID", header["clientPlatform"]!!.jsonPrimitive.content)
        assertTrue(Regex("s--\\d+--\\d{10}").matches(header["clientSessionId"]!!.jsonPrimitive.content))
        assertEquals(11, header["capabilities"]!!.jsonArray.size)
    }

    @Test
    fun `later sync sends targetVersion and parses nodes and flags`() {
        reply(200, """{"toVersion":"v3","truncated":true,"forceFullResync":false,"upgradeRecommended":true,
            "nodes":[{"id":"a","type":"LIST","title":"Einkauf","unknownField":{"x":1}}]}""")
        val page = api.changes("v2")
        assertEquals("v2", sentJson().second["targetVersion"]!!.jsonPrimitive.content)
        assertTrue(page.truncated)
        assertFalse(page.forceFullResync)
        assertTrue(page.upgradeRecommended)
        // Unknown fields are kept for the round trip.
        assertEquals(JsonPrimitive(1), page.nodes.single()["unknownField"]!!.jsonObject["x"])
    }

    @Test
    fun `401 fetches a fresh token and retries once`() {
        reply(401, """{"error":{"code":401}}""")
        reply(200, """{"toVersion":"v1"}""")
        assertEquals("v1", api.changes(null).toVersion)
        assertEquals("OAuth ya29.one", sentJson().first)
        assertEquals("OAuth ya29.two", sentJson().first)
        assertEquals(listOf("ya29.one"), tokens.invalidated)
    }

    @Test(expected = KeepApiException.Unauthorized::class)
    fun `second 401 gives up`() {
        reply(401, "")
        reply(401, "")
        api.changes(null)
    }

    @Test
    fun `error object inside a 200 is honoured`() {
        reply(200, """{"error":{"code":429,"message":"slow down"}}""")
        try {
            api.changes(null)
            throw AssertionError("no exception")
        } catch (_: KeepApiException.RateLimited) {
        }
    }

    @Test
    fun `other status codes surface as Http`() {
        reply(503, "unavailable")
        try {
            api.changes(null)
            throw AssertionError("no exception")
        } catch (e: KeepApiException.Http) {
            assertEquals(503, e.code)
        }
    }

    @Test(expected = KeepApiException.UnexpectedResponse::class)
    fun `missing toVersion means the API changed`() {
        reply(200, """{"nodes":[]}""")
        api.changes(null)
    }

    @Test(expected = KeepApiException.UnexpectedResponse::class)
    fun `non-JSON answer is unexpected`() {
        reply(200, "<html></html>")
        api.changes(null)
    }

    @Test
    fun `timestamps use microseconds in UTC`() {
        assertEquals("1970-01-01T00:00:00.000000Z", KeepApi.formatTimestamp(Instant.EPOCH))
    }
}
