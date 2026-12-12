package io.github.kimlca.assistanttobring.keep.auth

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Just enough HTTP/1.1 for one request per connection (`Connection: close`).
 * Used for the Google auth host only, where the TLS handshake has to be under
 * our control (see [TlsSocketAuthTransport]).
 */
internal object Http11 {

    const val MAX_BODY_BYTES = 256 * 1024
    private const val MAX_LINE = 8 * 1024

    fun writeRequest(
        out: OutputStream,
        method: String,
        host: String,
        path: String,
        headers: List<Pair<String, String>>,
        body: ByteArray,
    ) {
        val head = buildString {
            append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            append("Host: ").append(host).append("\r\n")
            for ((name, value) in headers) append(name).append(": ").append(value).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    /** Reads status and body; the connection is closed afterwards, so reading to EOF is allowed. */
    fun readResponse(input: InputStream): AuthHttpResponse {
        val status = readLine(input) ?: throw EOFException("No response")
        val parts = status.split(' ', limit = 3)
        if (parts.size < 2 || !parts[0].startsWith("HTTP/1.")) throw IOException("Malformed status line")
        val code = parts[1].toIntOrNull() ?: throw IOException("Malformed status code")

        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: throw EOFException("Headers cut off")
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }

        val body = when {
            headers["transfer-encoding"]?.lowercase()?.contains("chunked") == true -> readChunked(input)
            headers["content-length"] != null -> {
                val length = headers["content-length"]!!.toIntOrNull()
                    ?: throw IOException("Malformed Content-Length")
                if (length > MAX_BODY_BYTES) throw IOException("Response too large")
                readExactly(input, length)
            }
            else -> readToEnd(input)
        }
        return AuthHttpResponse(code, body.toString(Charsets.UTF_8))
    }

    private fun readChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLine(input) ?: throw EOFException("Chunk cut off")
            val size = sizeLine.substringBefore(';').trim().toIntOrNull(16)
                ?: throw IOException("Malformed chunk size")
            if (size == 0) {
                // Trailer headers, then a blank line.
                while (!readLine(input).isNullOrEmpty()) Unit
                return out.toByteArray()
            }
            if (out.size() + size > MAX_BODY_BYTES) throw IOException("Response too large")
            out.write(readExactly(input, size))
            readLine(input) // CRLF after the chunk data
        }
    }

    private fun readExactly(input: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = input.read(buf, read, n - read)
            if (r < 0) throw EOFException("Body cut off")
            read += r
        }
        return buf
    }

    private fun readToEnd(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val r = input.read(buf)
            if (r < 0) return out.toByteArray()
            if (out.size() + r > MAX_BODY_BYTES) throw IOException("Response too large")
            out.write(buf, 0, r)
        }
    }

    /** One CRLF- (or LF-) terminated line, or null at EOF before any byte. */
    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else throw EOFException("Line cut off")
            if (b == '\n'.code) break
            if (out.size() >= MAX_LINE) throw IOException("Line too long")
            out.write(b)
        }
        val bytes = out.toByteArray()
        val end = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
        return String(bytes, 0, end, Charsets.ISO_8859_1)
    }
}
