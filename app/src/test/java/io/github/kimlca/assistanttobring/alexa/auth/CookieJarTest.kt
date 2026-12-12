package io.github.kimlca.assistanttobring.alexa.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CookieJarTest {

    @Test
    fun `parses, merges Set-Cookie and drops deleted cookies`() {
        val jar = CookieJar.parse("session-id=1; frc=a+b/c==; ubid-acbde=2")
        jar.addSetCookies(listOf(
            "session-id=9; Domain=.amazon.de; Path=/; Secure; HttpOnly",
            "csrf=12345; Path=/",
            "ubid-acbde=; Expires=Thu, 01 Jan 1970 00:00:00 GMT",
            "garbage",
        ))
        assertEquals("session-id=9; frc=a+b/c==; csrf=12345", jar.header())
        assertNull(jar["ubid-acbde"])
        assertEquals("CookieJar(3 cookies)", jar.toString())
    }
}
