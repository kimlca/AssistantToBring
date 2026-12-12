package io.github.kimlca.assistanttobring.alexa.auth

import io.github.kimlca.assistanttobring.core.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder
import java.time.Instant

class AmazonAuthClientTest {

    private val server = MockWebServer()
    private lateinit var client: AmazonAuthClient
    private val now = Instant.parse("2026-12-13T10:00:00Z")
    private val device = AmazonDevice.create()
    private val pkce = Pkce.create()

    @Before
    fun setUp() {
        server.start()
        val http = OkHttpClient.Builder().followRedirects(false).build()
        client = AmazonAuthClient(http, { host -> server.url("/$host/") }, { now })
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String = "", vararg setCookies: String) {
        val builder = MockResponse.Builder().code(code).body(body)
        setCookies.forEach { builder.addHeader("Set-Cookie", it) }
        server.enqueue(builder.build())
    }

    private fun json(request: RecordedRequest) = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
    private fun form(request: RecordedRequest) = request.body!!.utf8().split('&').associate {
        val (k, v) = it.split('=', limit = 2); URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
    }

    private val registerOk = """{"response":{"success":{"tokens":{
        "bearer":{"access_token":"Atna|A","refresh_token":"Atnr|REFRESH","expires_in":"3600"},
        "mac_dms":{"device_private_key":"x"},
        "website_cookies":[{"Name":"at-main","Value":"Atza|W"},{"Name":"sess-at-main","Value":"S"}]}}}}"""

    @Test
    fun `register sends code, verifier and device, then finds the country site`() {
        reply(200, registerOk, "x-main=X; Path=/")
        reply(200, """{"marketPlaceDomainName":"www.amazon.de","marketPlaceId":"A1PA6795UKMFR9"}""")

        val result = client.register(device, pkce, "ANcode", CookieJar.parse("session-id=1; ubid-main=2"))

        assertEquals("Atnr|REFRESH", result.refreshToken.expose())
        assertEquals("amazon.de", result.amazonPage)

        val register = server.takeRequest()
        assertEquals("/api.amazon.com/auth/register", register.url.encodedPath)
        assertEquals("api.amazon.com", register.headers["x-amzn-identity-auth-domain"])
        assertEquals(AmazonLogin.API_USER_AGENT, register.headers["User-Agent"])
        val body = json(register)
        val auth = body["auth_data"]!!.jsonObject
        assertEquals("ANcode", auth["authorization_code"]!!.jsonPrimitive.content)
        assertEquals(pkce.verifier, auth["code_verifier"]!!.jsonPrimitive.content)
        assertEquals(device.deviceId, auth["client_id"]!!.jsonPrimitive.content)
        val reg = body["registration_data"]!!.jsonObject
        assertEquals(device.deviceSerial, reg["device_serial"]!!.jsonPrimitive.content)
        assertEquals("A2IVLV5VM2W81", reg["device_type"]!!.jsonPrimitive.content)
        assertEquals("AssistantToBring", reg["app_name"]!!.jsonPrimitive.content)
        val names = (body["cookies"]!!.jsonObject["website_cookies"] as JsonArray).map { it.jsonObject["Name"]!!.jsonPrimitive.content }
        assertEquals(listOf("frc", "map-md", "session-id", "ubid-main"), names)
        assertTrue(register.headers["Cookie"]!!.startsWith("frc=${device.frc}; map-md="))

        val me = server.takeRequest()
        assertEquals("/alexa.amazon.com/api/users/me", me.url.encodedPath)
        val cookie = me.headers["Cookie"]!!
        assertTrue(cookie, cookie.contains("at-main=Atza|W") && cookie.contains("x-main=X"))
    }

    @Test
    fun `country site defaults to amazon_de when Amazon does not say`() {
        reply(200, registerOk)
        reply(500)
        assertEquals("amazon.de", client.register(device, pkce, "c", CookieJar()).amazonPage)
    }

    @Test
    fun `refused code is reported with Amazon's error code`() {
        reply(400, """{"response":{"error":{"code":"InvalidValue","message":"bad code"}}}""")
        try {
            client.register(device, pkce, "c", CookieJar())
            throw AssertionError("expected failure")
        } catch (e: AmazonAuthException.Refused) {
            assertEquals(400, e.httpCode)
            assertEquals("InvalidValue", e.amazonCode)
        }
    }

    @Test
    fun `session exchanges the refresh token and finds the csrf cookie`() {
        reply(200, """{"response":{"tokens":{"cookies":{".amazon.de":[
            {"Name":"session-id","Value":"262-1"},{"Name":"at-acbde","Value":"Atza|D"}]}}}}""", "ubid-acbde=U; Path=/")
        reply(404) // api/language: nothing
        reply(200, "<html/>", "csrf=-123456; Path=/")

        val session = client.session(Secret("Atnr|REFRESH"), "amazon.de")

        assertEquals("-123456", session.csrf.expose())
        assertEquals("ubid-acbde=U; session-id=262-1; at-acbde=Atza|D; csrf=-123456", session.cookies.expose())
        assertEquals("amazon.de", session.amazonPage)
        assertEquals(now, session.createdAt)

        val exchange = server.takeRequest()
        assertEquals("/www.amazon.de/ap/exchangetoken/cookies", exchange.url.encodedPath)
        val f = form(exchange)
        assertEquals("Atnr|REFRESH", f["source_token"])
        assertEquals("refresh_token", f["source_token_type"])
        assertEquals("auth_cookies", f["requested_token_type"])
        assertEquals(".amazon.de", f["domain"])
        assertEquals("/alexa.amazon.de/api/language", server.takeRequest().url.encodedPath)
        val spa = server.takeRequest()
        assertEquals("/alexa.amazon.de/spa/index.html", spa.url.encodedPath)
        assertEquals("https://alexa.amazon.de/spa/index.html", spa.headers["Referer"])
    }

    @Test(expected = AmazonAuthException.NoCsrf::class)
    fun `no csrf anywhere is an error`() {
        reply(200, """{"response":{"tokens":{"cookies":{".amazon.de":[]}}}}""")
        repeat(5) { reply(200, "") }
        client.session(Secret("Atnr|R"), "amazon.de")
    }

    @Test(expected = AmazonAuthException.Refused::class)
    fun `revoked refresh token is refused`() {
        reply(400, """{"response":{"error":{"code":"InvalidToken"}}}""")
        client.session(Secret("Atnr|R"), "amazon.de")
    }

    @Test
    fun `nothing secret in exception messages`() {
        reply(401, """{"response":{"error":{"code":"Unauthorized","message":"Atnr|SECRET"}}}""")
        try {
            client.session(Secret("Atnr|SECRET"), "amazon.de")
        } catch (e: AmazonAuthException) {
            assertTrue(!e.toString().contains("SECRET"))
        }
        assertTrue(!AmazonRegistration(Secret("Atnr|SECRET"), "amazon.de").toString().contains("SECRET"))
        assertTrue(!AlexaSession(Secret("a=SECRET"), Secret("SECRET"), "amazon.de", now).toString().contains("SECRET"))
    }
}
