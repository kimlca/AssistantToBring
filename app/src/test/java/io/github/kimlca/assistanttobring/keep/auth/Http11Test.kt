package io.github.kimlca.assistanttobring.keep.auth

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException

class Http11Test {

    private fun read(raw: String) = Http11.readResponse(ByteArrayInputStream(raw.toByteArray(Charsets.ISO_8859_1)))

    @Test
    fun `writes a complete request`() {
        val out = ByteArrayOutputStream()
        Http11.writeRequest(out, "POST", "h.example", "/auth", listOf("User-Agent" to "GoogleAuth/1.4"), "a=1".toByteArray())
        assertEquals(
            "POST /auth HTTP/1.1\r\nHost: h.example\r\nUser-Agent: GoogleAuth/1.4\r\n" +
                "Content-Length: 3\r\nConnection: close\r\n\r\na=1",
            out.toString(Charsets.ISO_8859_1.name()),
        )
    }

    @Test
    fun `reads a body by content length`() {
        val r = read("HTTP/1.1 200 OK\r\nContent-Length: 7\r\nX: y\r\n\r\nToken=xIGNORED")
        assertEquals(200, r.code)
        assertEquals("Token=x", r.body)
    }

    @Test
    fun `reads a chunked body`() {
        val r = read("HTTP/1.1 403 Forbidden\r\nTransfer-Encoding: chunked\r\n\r\n6\r\nError=\r\n11;x=y\r\nBadAuthentication\r\n0\r\n\r\n")
        assertEquals(403, r.code)
        assertEquals("Error=BadAuthentication", r.body)
    }

    @Test
    fun `reads to end of stream without length`() {
        assertEquals("a=b\n", read("HTTP/1.0 200 OK\r\n\r\na=b\n").body)
    }

    @Test
    fun `decodes the body as UTF-8`() {
        val raw = "HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\n".toByteArray(Charsets.ISO_8859_1) + "x=äö".toByteArray()
        assertEquals("x=äö", Http11.readResponse(ByteArrayInputStream(raw)).body)
    }

    @Test(expected = EOFException::class)
    fun `truncated body is an error`() {
        read("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nabc")
    }

    @Test(expected = IOException::class)
    fun `oversized body is refused`() {
        read("HTTP/1.1 200 OK\r\nContent-Length: ${Http11.MAX_BODY_BYTES + 1}\r\n\r\n")
    }

    @Test(expected = IOException::class)
    fun `garbage status line is refused`() {
        read("SSH-2.0-OpenSSH\r\n\r\n")
    }
}
