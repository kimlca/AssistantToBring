package io.github.kimlca.assistanttobring.keep.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedLoginTest {

    @Test
    fun `finds the oauth token among other cookies`() {
        assertEquals(
            "oauth2_4/abc-DEF_123",
            EmbeddedLogin.oauthToken("NID=1; oauth_token=oauth2_4/abc-DEF_123; SID=x=y"),
        )
    }

    @Test
    fun `ignores missing or foreign tokens`() {
        assertNull(EmbeddedLogin.oauthToken(null))
        assertNull(EmbeddedLogin.oauthToken("NID=1; SID=2"))
        assertNull(EmbeddedLogin.oauthToken("oauth_token=something-else"))
        assertNull(EmbeddedLogin.oauthToken("my_oauth_token=oauth2_4/x"))
    }

    @Test
    fun `reads the e-mail address from the script result`() {
        assertEquals("me@example.com", EmbeddedLogin.emailFromScript("\" me@example.com \""))
        assertNull(EmbeddedLogin.emailFromScript("null"))
        assertNull(EmbeddedLogin.emailFromScript(null))
        assertNull(EmbeddedLogin.emailFromScript("\"Kim\""))
        assertNull(EmbeddedLogin.emailFromScript("\"<b>me@example.com</b>\""))
        assertNull(EmbeddedLogin.emailFromScript("not json"))
    }

    @Test
    fun `only Google login hosts stay in the WebView`() {
        listOf("accounts.google.com", "accounts.google.de", "accounts.google.co.uk", "ssl.gstatic.com",
            "accounts.youtube.com", "google.com", "ACCOUNTS.GOOGLE.COM").forEach {
            assertTrue(it, EmbeddedLogin.isGoogleLoginHost(it))
        }
        listOf(null, "evil.com", "google.com.evil.com", "notgoogle.com", "accounts.google.com.attacker.de").forEach {
            assertFalse(it.toString(), EmbeddedLogin.isGoogleLoginHost(it))
        }
    }
}
