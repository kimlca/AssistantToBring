package io.github.kimlca.assistanttobring.bring.auth

import io.github.kimlca.assistanttobring.bring.api.BringApi
import io.github.kimlca.assistanttobring.core.Secret
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class BringAuthClientTest {

    private val server = MockWebServer()
    private val clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC)
    private lateinit var auth: BringAuthClient

    private val account = BringAccount("me@example.org", "user-uuid", "public-uuid", "list-1")

    @Before
    fun setUp() {
        server.start()
        auth = BringAuthClient(OkHttpClient(), server.url("/rest/"), clock)
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String = "") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun form(request: RecordedRequest) = request.body!!.utf8().split('&').associate {
        val (k, v) = it.split('=', limit = 2); URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
    }

    private val loginOk = """{"uuid":"user-uuid","publicUuid":"public-uuid","email":"me@example.org","name":"Me",
        "bringListUUID":"list-1","access_token":"acc+1/=","refresh_token":"ref-1","token_type":"Bearer","expires_in":604799}"""

    @Test
    fun `login posts the form with the app headers and keeps the tokens`() {
        reply(200, loginOk)
        val login = auth.login(" me@example.org ", Secret("p+w/d=&x"))
        val r = server.takeRequest()
        assertEquals("/rest/v2/bringauth", r.url.encodedPath)
        assertEquals("POST", r.method)
        assertEquals(mapOf("email" to "me@example.org", "password" to "p+w/d=&x"), form(r))
        assertEquals(BringApi.API_KEY, r.headers["X-BRING-API-KEY"])
        assertEquals("android", r.headers["X-BRING-CLIENT"])
        assertEquals("bring", r.headers["X-BRING-APPLICATION"])
        assertNull(r.headers["Authorization"])
        assertNull(r.headers["X-BRING-USER-UUID"])

        assertEquals(account, login.account)
        assertEquals("ref-1", login.refreshToken.expose())
        assertEquals("acc+1/=", login.accessToken.token.expose())
        assertEquals(Instant.parse("2026-12-12T10:00:00Z").plusSeconds(604799), login.accessToken.expiresAt)
    }

    @Test
    fun `wrong password and rejected e-mail are told apart`() {
        reply(401, """{"message":"bad","error":"unauthorized","error_description":"x","errorcode":401}""")
        assertThrows(BringAuthException.WrongCredentials::class.java) { auth.login("me@example.org", Secret("nope")) }
        reply(400, "")
        assertThrows(BringAuthException.InvalidEmail::class.java) { auth.login("nope", Secret("nope")) }
        reply(503, "")
        assertEquals(503, assertThrows(BringAuthException.Http::class.java) { auth.login("a@b.c", Secret("x")) }.code)
    }

    @Test
    fun `a missing field is named, never a token value`() {
        reply(200, """{"uuid":"user-uuid","publicUuid":"p","access_token":"SECRET-ACCESS","token_type":"Bearer","expires_in":10}""")
        val e = assertThrows(BringAuthException.UnexpectedResponse::class.java) { auth.login("a@b.c", Secret("pw")) }
        assertEquals("Unexpected response: refresh_token missing", e.message)
        assertFalse(e.toString().contains("SECRET"))
    }

    @Test
    fun `refresh sends the refresh token with the account headers`() {
        reply(200, """{"access_token":"acc-2","refresh_token":"ref-2","token_type":"Bearer","expires_in":3600}""")
        val fresh = auth.refresh(account, Secret("ref-1"))
        val r = server.takeRequest()
        assertEquals("/rest/v2/bringauth/token", r.url.encodedPath)
        assertEquals(mapOf("grant_type" to "refresh_token", "refresh_token" to "ref-1"), form(r))
        assertEquals("user-uuid", r.headers["X-BRING-USER-UUID"])
        assertEquals("public-uuid", r.headers["X-BRING-PUBLIC-USER-UUID"])
        assertEquals("acc-2", fresh.accessToken.token.expose())
        assertEquals("ref-2", fresh.refreshToken?.expose())
    }

    @Test
    fun `a refused refresh token means signing in again`() {
        reply(401, "{}")
        assertThrows(BringAuthException.RefreshRefused::class.java) { auth.refresh(account, Secret("old")) }
        reply(400, """{"error":"invalid_grant"}""")
        assertThrows(BringAuthException.RefreshRefused::class.java) { auth.refresh(account, Secret("old")) }
    }
}
