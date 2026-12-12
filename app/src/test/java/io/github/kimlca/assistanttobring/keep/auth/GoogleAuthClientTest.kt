package io.github.kimlca.assistanttobring.keep.auth

import io.github.kimlca.assistanttobring.core.Secret
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class GoogleAuthClientTest {

    private val transport = FakeAuthTransport()
    private val clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC)
    private val client = GoogleAuthClient(transport, clock)

    private val cookie = Secret("oauth2_4/COOKIE+/=")
    private val master = Secret("aas_et/MASTER+/==")

    @Test
    fun `exchange sends the gpsoauth fields`() {
        transport.reply(200, "Token=aas_et/NEW==\nAuth=ignored\n")
        val result = client.exchangeToken("me@example.com", cookie, "0123456789abcdef")
        assertEquals("aas_et/NEW==", result.expose())
        val form = transport.sent.single()
        assertEquals("oauth2_4/COOKIE+/=", form["Token"])
        assertEquals("1", form["ACCESS_TOKEN"])
        assertEquals("1", form["add_account"])
        assertEquals("ac2dm", form["service"])
        assertEquals("me@example.com", form["Email"])
        assertEquals("0123456789abcdef", form["androidId"])
        assertEquals(GoogleAuthClient.CLIENT_SIG, form["client_sig"])
        assertEquals(GoogleAuthClient.CLIENT_SIG, form["callerSig"])
        assertEquals("HOSTED_OR_GOOGLE", form["accountType"])
        // The token is in the body, percent-encoded, never raw.
        assertTrue(transport.sentRaw.single().contains("Token=oauth2_4%2FCOOKIE%2B%2F%3D"))
    }

    @Test
    fun `access token request uses the Keep app and scopes`() {
        transport.reply(200, "Auth=ya29.ACCESS\nExpiry=1781258400\nissueAdvice=auto\n")
        val token = client.keepAccessToken("me@example.com", master, "0123456789abcdef")
        assertEquals("ya29.ACCESS", token.token.expose())
        assertEquals(Instant.ofEpochSecond(1781258400), token.expiresAt)
        val form = transport.sent.single()
        assertEquals("aas_et/MASTER+/==", form["EncryptedPasswd"])
        assertEquals("com.google.android.keep", form["app"])
        assertEquals(GoogleAuthClient.KEEP_SCOPES, form["service"])
        assertFalse(form.containsKey("Token"))
    }

    @Test
    fun `missing expiry falls back to fifty minutes`() {
        transport.reply(200, "Auth=ya29.X\n")
        val token = client.keepAccessToken("me@example.com", master, "id")
        assertEquals(clock.instant().plusSeconds(3000), token.expiresAt)
    }

    @Test
    fun `BadAuthentication is recognised`() {
        transport.reply(403, "Error=BadAuthentication\n")
        expect<KeepAuthException.BadAuthentication> { client.exchangeToken("me@example.com", cookie, "id") }
    }

    @Test
    fun `NeedsBrowser is recognised`() {
        transport.reply(403, "Error=NeedsBrowser\nUrl=https://accounts.google.com/x\n")
        expect<KeepAuthException.NeedsBrowser> { client.keepAccessToken("me@example.com", master, "id") }
    }

    @Test
    fun `other errors carry Google's code`() {
        transport.reply(403, "Error=ServiceDisabled\n")
        val e = expect<KeepAuthException.Refused> { client.keepAccessToken("me@example.com", master, "id") }
        assertEquals("ServiceDisabled", e.error)
    }

    @Test
    fun `answer without token and without error is unexpected`() {
        transport.reply(500, "<html>oops</html>")
        expect<KeepAuthException.UnexpectedResponse> { client.exchangeToken("me@example.com", cookie, "id") }
    }

    @Test
    fun `network failure is wrapped`() {
        transport.fail()
        expect<KeepAuthException.Network> { client.keepAccessToken("me@example.com", master, "id") }
    }

    @Test
    fun `no error message contains a token`() {
        val answers = listOf(
            403 to "Error=BadAuthentication\nToken=\n",
            403 to "Error=NeedsBrowser\n",
            403 to "Error=Other\n",
            200 to "Something=aas_et/MASTER\n",
        )
        for ((code, body) in answers) {
            transport.reply(code, body)
            try {
                client.keepAccessToken("me@example.com", master, "id")
                fail()
            } catch (e: KeepAuthException) {
                assertFalse(e.toString(), e.toString().contains("MASTER"))
                assertFalse(e.toString(), e.toString().contains("aas_et"))
            }
        }
    }

    private inline fun <reified E : Throwable> expect(block: () -> Unit): E {
        try {
            block()
        } catch (e: Throwable) {
            if (e is E) return e
            throw AssertionError("Expected ${E::class.simpleName}, got $e", e)
        }
        throw AssertionError("Expected ${E::class.simpleName}, nothing thrown")
    }
}
