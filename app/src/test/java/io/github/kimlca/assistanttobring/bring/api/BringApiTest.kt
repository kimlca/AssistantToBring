package io.github.kimlca.assistanttobring.bring.api

import io.github.kimlca.assistanttobring.bring.auth.BringAccount
import io.github.kimlca.assistanttobring.keep.api.FakeTokens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class BringApiTest {

    private val server = MockWebServer()
    private val tokens = FakeTokens("t1", "t2", "t3")
    private lateinit var api: BringApi

    @Before
    fun setUp() {
        server.start()
        val account = BringAccount("me@example.org", "user-uuid", "public-uuid", null)
        api = BringApi(OkHttpClient(), account, tokens, server.url("/rest/"))
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String = "") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `lists are read with token and account headers`() {
        reply(200, """{"lists":[{"listUuid":"L1","name":"Zuhause","theme":"ch.publisheria.bring.theme.home"}]}""")
        assertEquals("L1", api.lists().single()["listUuid"]!!.jsonPrimitive.content)
        val r = server.takeRequest()
        assertEquals("/rest/bringusers/user-uuid/lists", r.url.encodedPath)
        assertEquals("GET", r.method)
        assertEquals("Bearer t1", r.headers["Authorization"])
        assertEquals("user-uuid", r.headers["X-BRING-USER-UUID"])
        assertEquals("public-uuid", r.headers["X-BRING-PUBLIC-USER-UUID"])
        assertEquals(BringApi.API_KEY, r.headers["X-BRING-API-KEY"])
    }

    @Test
    fun `add puts the changes with the app's uuid`() {
        reply(204)
        api.add("a/b", listOf(BringChange("Rahm", "2 Becher", "u-1")))
        val r = server.takeRequest()
        assertEquals("PUT", r.method)
        assertEquals("/rest/v2/bringlists/a%2Fb/items", r.url.encodedPath)
        val body = Json.parseToJsonElement(r.body!!.utf8()).jsonObject
        val change = body["changes"]!!.jsonArray.single().jsonObject
        assertEquals("Rahm", change["itemId"]!!.jsonPrimitive.content)
        assertEquals("2 Becher", change["spec"]!!.jsonPrimitive.content)
        assertEquals("u-1", change["uuid"]!!.jsonPrimitive.content)
        assertEquals("TO_PURCHASE", change["operation"]!!.jsonPrimitive.content)
        assertEquals("", body["sender"]!!.jsonPrimitive.content)
    }

    @Test
    fun `nothing to add sends nothing`() {
        api.add("L1", emptyList())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an expired token is replaced once`() {
        reply(401, "{}")
        reply(200, """{"uuid":"L1","status":"REGISTERED","items":{"purchase":[],"recently":[]}}""")
        api.list("L1")
        assertEquals("Bearer t1", server.takeRequest().headers["Authorization"])
        assertEquals("Bearer t2", server.takeRequest().headers["Authorization"])
        assertEquals(listOf("t1"), tokens.invalidated)
    }

    @Test
    fun `refused twice, rate limit, errors and changed answers`() {
        reply(401); reply(401)
        assertThrows(BringApiException.Unauthorized::class.java) { api.lists() }
        reply(429)
        assertThrows(BringApiException.RateLimited::class.java) { api.lists() }
        reply(500)
        assertEquals(500, assertThrows(BringApiException.Http::class.java) { api.lists() }.code)
        reply(200, """{"uuid":"L1","purchase":[]}""")
        assertThrows(BringApiException.UnexpectedResponse::class.java) { api.list("L1") }
        reply(200, "<html>")
        assertThrows(BringApiException.UnexpectedResponse::class.java) { api.lists() }
    }
}
