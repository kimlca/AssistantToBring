package io.github.kimlca.assistanttobring.alexa.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.Locale

class AmazonLoginTest {

    @Test
    fun `PKCE challenge matches the RFC 7636 example`() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challengeFor("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
        val pkce = Pkce.create()
        assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(pkce.verifier))
        assertEquals("Pkce(***)", pkce.toString())
    }

    @Test
    fun `device identity has the Alexa app's shape`() {
        val device = AmazonDevice.create()
        assertTrue(device.deviceId, Regex("(3[0-9]|4[1-6]){32}23413249564c5635564d32573831").matches(device.deviceId))
        assertTrue(Regex("[0-9a-f]{32}").matches(device.deviceSerial))
        assertEquals(313, Base64.getDecoder().decode(device.frc).size)
        val mapMd = String(Base64.getDecoder().decode(device.mapMd))
        assertTrue(mapMd, mapMd.contains("\"app_version\":\"${AmazonLogin.APP_VERSION}\"") && mapMd.contains("com.amazon.echo"))
        assertEquals(device, AmazonDevice.fromJson(device.toJson()))
    }

    @Test
    fun `sign-in URL carries the OAuth parameters`() {
        val device = AmazonDevice.create()
        val pkce = Pkce.create()
        val uri = URI(AmazonLogin.signInUrl(device, pkce))
        assertEquals("www.amazon.com", uri.host)
        assertEquals("/ap/signin", uri.path)
        val params = uri.rawQuery.split('&').associate {
            val (k, v) = it.split('=', limit = 2); k to URLDecoder.decode(v, "UTF-8")
        }
        assertEquals("device:${device.deviceId}", params["openid.oa2.client_id"])
        assertEquals(pkce.challenge, params["openid.oa2.code_challenge"])
        assertEquals("S256", params["openid.oa2.code_challenge_method"])
        assertEquals("device_auth_access", params["openid.oa2.scope"])
        assertEquals("amzn_dp_project_dee_ios", params["openid.assoc_handle"])
        assertEquals("https://www.amazon.com/ap/maplanding", params["openid.return_to"])
        assertEquals("de_DE", params["language"])
    }

    @Test
    fun `country sites get a handle suffix`() {
        val url = AmazonLogin.signInUrl(AmazonDevice.create(), Pkce.create(), base = "amazon.de")
        assertTrue(url.contains("openid.assoc_handle=amzn_dp_project_dee_ios_de&"))
    }

    @Test
    fun `authorization code is taken only from the landing page`() {
        assertEquals(
            "ANabc+/=",
            AmazonLogin.authorizationCode(
                "https://www.amazon.com/ap/maplanding?openid.mode=id_res&openid.oa2.authorization_code=ANabc%2B%2F%3D&x=1",
            ),
        )
        assertNull(AmazonLogin.authorizationCode(null))
        assertNull(AmazonLogin.authorizationCode("https://www.amazon.com/ap/signin?openid.oa2.authorization_code=x"))
        assertNull(AmazonLogin.authorizationCode("https://evil.example/ap/maplanding?openid.oa2.authorization_code=x"))
        assertNull(AmazonLogin.authorizationCode("http://www.amazon.com/ap/maplanding?openid.oa2.authorization_code=x"))
        assertNull(AmazonLogin.authorizationCode("https://www.amazon.com/ap/maplanding?openid.mode=cancel"))
        assertNull(AmazonLogin.authorizationCode("not a url at all ::"))
    }

    @Test
    fun `only Amazon hosts stay in the login page`() {
        listOf("www.amazon.com", "www.amazon.de", "m.media-amazon.com", "opfcaptcha.amazon.de", "images-na.ssl-images-amazon.com", "AMAZON.DE")
            .forEach { assertTrue(it, AmazonLogin.isAmazonHost(it)) }
        listOf(null, "amazon.evil.com", "www.amazon.de.evil.com", "notamazon.com", "example.com")
            .forEach { assertFalse(it.toString(), AmazonLogin.isAmazonHost(it)) }
    }

    @Test
    fun `sign-in page language follows the phone language`() {
        assertEquals("de_DE", AmazonLogin.languageFor(Locale.GERMANY))
        assertEquals("de_DE", AmazonLogin.languageFor(Locale.forLanguageTag("de-AT")))
        assertEquals("en_US", AmazonLogin.languageFor(Locale.US))
        assertEquals("en_US", AmazonLogin.languageFor(Locale.FRANCE))
        val url = AmazonLogin.signInUrl(AmazonDevice.create(), Pkce.create(), language = "en_US")
        assertTrue(url.endsWith("&language=en_US"))
    }
}
