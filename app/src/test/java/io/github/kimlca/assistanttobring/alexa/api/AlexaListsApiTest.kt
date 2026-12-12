package io.github.kimlca.assistanttobring.alexa.api

import io.github.kimlca.assistanttobring.alexa.auth.AlexaSession
import io.github.kimlca.assistanttobring.alexa.auth.AlexaSessionSource
import io.github.kimlca.assistanttobring.core.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant

class AlexaListsApiTest {

    private class FakeSessions : AlexaSessionSource {
        var n = 1
        val invalidated = mutableListOf<Int>()
        override fun session() = AlexaSession(Secret("session-id=$n"), Secret("csrf$n"), "amazon.de", Instant.EPOCH)
        override fun invalidate(session: AlexaSession) {
            invalidated += n
            n++
        }
    }

    private val server = MockWebServer()
    private val sessions = FakeSessions()
    private lateinit var api: AlexaListsApi

    @Before
    fun setUp() {
        server.start()
        api = AlexaListsApi(OkHttpClient.Builder().followRedirects(false).build(), sessions) { host -> server.url("/$host/") }
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String = "") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `lists are fetched with session cookies, csrf and the app's headers`() {
        reply(200, """{"listInfoList":[{"listId":"L1","listType":"SHOPPING_LIST","listName":null}]}""")
        assertEquals("L1", api.lists().single()["listId"]!!.jsonPrimitive.content)
        val r = server.takeRequest()
        assertEquals("/www.amazon.de/alexashoppinglists/api/v2/lists/fetch", r.url.encodedPath)
        assertEquals("POST", r.method)
        assertEquals("session-id=1", r.headers["Cookie"])
        assertEquals("csrf1", r.headers["csrf"])
        assertEquals("https://alexa.amazon.de/spa/index.html", r.headers["Referer"])
        assertEquals("https://alexa.amazon.de", r.headers["Origin"])
        assertEquals(AlexaListsApi.USER_AGENT, r.headers["User-Agent"])
        val body = Json.parseToJsonElement(r.body!!.utf8()).jsonObject
        assertEquals("totalActiveItemsCount", body["listAttributesToAggregate"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun `items of a list, with the list id escaped`() {
        reply(200, """{"itemInfoList":[{"itemId":"i","itemName":"Milch","itemStatus":"ACTIVE","version":2}]}""")
        assertEquals("Milch", api.items("a/b c")[0]["itemName"]!!.jsonPrimitive.content)
        val r = server.takeRequest()
        assertEquals("/www.amazon.de/alexashoppinglists/api/v2/lists/a%2Fb%20c/items/fetch", r.url.encodedPath)
        assertEquals("100", r.url.queryParameter("limit"))
    }

    @Test
    fun `expired cookies are renewed once, also when shown as a redirect`() {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://www.amazon.de/ap/signin").build())
        reply(200, """{"listInfoList":[]}""")
        api.lists()
        assertEquals("session-id=1", server.takeRequest().headers["Cookie"])
        assertEquals("session-id=2", server.takeRequest().headers["Cookie"])
        assertEquals(listOf(1), sessions.invalidated)
    }

    @Test(expected = AlexaApiException.Unauthorized::class)
    fun `second refusal gives up`() {
        reply(401); reply(403)
        api.lists()
    }

    @Test(expected = AlexaApiException.RateLimited::class)
    fun `rate limit`() {
        reply(429)
        api.lists()
    }

    @Test(expected = AlexaApiException.UnexpectedResponse::class)
    fun `missing list key means the API changed`() {
        reply(200, """{"somethingElse":[]}""")
        api.lists()
    }
}
