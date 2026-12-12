package io.github.kimlca.assistanttobring.keep.auth

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.ExtendedSSLSession
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory

/**
 * Talks to a local TLS server with a throw-away certificate for "localhost"
 * and checks what the client puts on the wire: SNI yes, ALPN no, the gpsoauth
 * headers, the form body.
 */
class TlsSocketAuthTransportTest {

    /** What the server saw on one connection. */
    private class Seen(val sni: String?, val alpnOffered: List<String>?, val head: String, val body: String)

    private fun serveOnce(response: String): Pair<Int, CompletableFuture<Seen>> {
        val server = serverContext.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        val seen = CompletableFuture<Seen>()
        Thread {
            server.use {
                (it.accept() as SSLSocket).use { socket ->
                    var offered: List<String>? = null
                    socket.setHandshakeApplicationProtocolSelector { _, protocols -> offered = protocols; null }
                    socket.startHandshake()
                    val sni = ((socket.session as ExtendedSSLSession).requestedServerNames
                        .firstOrNull() as? SNIHostName)?.asciiName
                    val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.ISO_8859_1))
                    val head = generateSequence { reader.readLine() }.takeWhile { line -> line.isNotEmpty() }.toList()
                    val length = head.first { line -> line.startsWith("Content-Length:") }.substringAfter(':').trim().toInt()
                    val body = CharArray(length).also { buf -> var n = 0; while (n < length) n += reader.read(buf, n, length - n) }
                    socket.outputStream.write(response.toByteArray(Charsets.ISO_8859_1))
                    socket.outputStream.flush()
                    seen.complete(Seen(sni, offered, head.joinToString("\n"), String(body)))
                }
            }
        }.apply { isDaemon = true }.start()
        return server.localPort to seen
    }

    private fun transport(port: Int, host: String = "localhost") = TlsSocketAuthTransport(
        host = host,
        port = port,
        socketFactory = clientContext.socketFactory,
        // The JDK's default verifier refuses everything outside HttpsURLConnection;
        // this test relies on the endpoint identification inside the handshake instead.
        hostnameVerifier = { _, _ -> true },
        timeoutMillis = 5_000,
    )

    @Test
    fun `posts the form with SNI, without ALPN, and reads the answer`() {
        val (port, seen) = serveOnce("HTTP/1.1 200 OK\r\nContent-Length: 15\r\n\r\nToken=aas_et/X=")
        val response = transport(port).post("Token=oauth2_4%2Fa")
        assertEquals(200, response.code)
        assertEquals("Token=aas_et/X=", response.body)

        val s = seen.get(5, TimeUnit.SECONDS)
        assertEquals("localhost", s.sni)
        assertNull("client must not offer ALPN, offered ${s.alpnOffered}", s.alpnOffered)
        assertTrue(s.head, s.head.startsWith("POST /auth HTTP/1.1\nHost: localhost\n"))
        assertTrue(s.head, s.head.contains("User-Agent: GoogleAuth/1.4"))
        assertTrue(s.head, s.head.contains("Content-Type: application/x-www-form-urlencoded"))
        assertEquals("Token=oauth2_4%2Fa", s.body)
    }

    @Test(expected = IOException::class)
    fun `certificate for another host is refused`() {
        val (port, _) = serveOnce("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n")
        // 127.0.0.1 is not in the certificate, which only names "localhost".
        transport(port, host = "127.0.0.1").post("x=1")
    }

    companion object {
        private lateinit var dir: File
        private lateinit var serverContext: SSLContext
        private lateinit var clientContext: SSLContext

        @JvmStatic
        @BeforeClass
        fun createCertificate() {
            dir = Files.createTempDirectory("tls-test").toFile()
            val keystore = File(dir, "server.p12")
            val keytool = File(System.getProperty("java.home"), "bin/keytool").path
            val process = ProcessBuilder(
                keytool, "-genkeypair", "-keystore", keystore.path, "-storetype", "PKCS12",
                "-storepass", "changeit", "-keypass", "changeit", "-alias", "server",
                "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=localhost",
                "-ext", "SAN=dns:localhost", "-validity", "2",
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { "keytool failed: $output" }

            val ks = KeyStore.getInstance("PKCS12").apply { keystore.inputStream().use { load(it, "changeit".toCharArray()) } }
            serverContext = SSLContext.getInstance("TLS").apply {
                init(KeyManagerFactory.getInstance("PKIX").apply { init(ks, "changeit".toCharArray()) }.keyManagers, null, null)
            }
            clientContext = SSLContext.getInstance("TLS").apply {
                init(null, TrustManagerFactory.getInstance("PKIX").apply { init(ks) }.trustManagers, null)
            }
        }

        @JvmStatic
        @AfterClass
        fun cleanUp() {
            dir.deleteRecursively()
        }
    }
}
