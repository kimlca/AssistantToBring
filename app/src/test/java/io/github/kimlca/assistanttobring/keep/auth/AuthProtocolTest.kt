package io.github.kimlca.assistanttobring.keep.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class AuthProtocolTest {

    @Test
    fun `form encoding escapes plus slash and equals like Python urlencode`() {
        assertEquals(
            "Token=oauth2_4%2Fab%2Bc%3D%3D&service=oauth2%3Ahttps%3A%2F%2Fx+y&n=1",
            encodeForm(listOf("Token" to "oauth2_4/ab+c==", "service" to "oauth2:https://x y", "n" to "1")),
        )
    }

    @Test
    fun `form encoding handles non-ASCII e-mail addresses`() {
        assertEquals("Email=j%C3%BCrgen%40example.com", encodeForm(listOf("Email" to "jürgen@example.com")))
    }

    @Test
    fun `response keeps everything after the first equals sign`() {
        val parsed = parseAuthResponse("Token=aas_et/abc==\nExpiry=1700000000\n")
        assertEquals(mapOf("Token" to "aas_et/abc==", "Expiry" to "1700000000"), parsed)
    }

    @Test
    fun `response tolerates CRLF, blank lines and keys without value`() {
        val parsed = parseAuthResponse("Error=BadAuthentication\r\n\r\nflag\r\n")
        assertEquals(mapOf("Error" to "BadAuthentication", "flag" to ""), parsed)
    }
}
