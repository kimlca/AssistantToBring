package io.github.kimlca.assistanttobring.keep.auth

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * POSTs to Google's auth endpoint over a TLS socket we set up ourselves.
 *
 * Why not OkHttp: gpsoauth documents that Google answers `BadAuthentication`
 * (HTTP 403) when the client offers ALPN, or when TLS session tickets are off.
 * OkHttp always offers ALPN. Here the socket offers none, keeps the platform's
 * default cipher suites (Conscrypt/BoringSSL on Android, the same stack Google
 * Play services runs on), and [configureSocket] can turn on session tickets
 * (see [AndroidTls]).
 */
class TlsSocketAuthTransport(
    private val host: String = HOST,
    private val port: Int = 443,
    private val path: String = "/auth",
    private val socketFactory: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
    private val hostnameVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier(),
    private val timeoutMillis: Int = 30_000,
    private val configureSocket: (SSLSocket) -> Unit = {},
) : AuthTransport {

    override fun post(formBody: String): AuthHttpResponse {
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(host, port), timeoutMillis)
            raw.soTimeout = timeoutMillis
            // Layering over a connected socket passes the host name on, so SNI is sent.
            val tls = socketFactory.createSocket(raw, host, port, true) as SSLSocket
            tls.use { socket ->
                socket.sslParameters = socket.sslParameters.apply {
                    // Host name check inside the handshake (JDK and Conscrypt), and again below.
                    endpointIdentificationAlgorithm = "HTTPS"
                    // SNI, set explicitly rather than left to the platform's defaults.
                    if (!IP_LITERAL.matches(host)) serverNames = listOf(SNIHostName(host))
                }
                configureSocket(socket)
                socket.startHandshake()
                if (!hostnameVerifier.verify(host, socket.session)) {
                    throw SSLPeerUnverifiedException("Certificate does not match $host")
                }
                val out = BufferedOutputStream(socket.outputStream)
                Http11.writeRequest(out, "POST", host, path, HEADERS, formBody.toByteArray(Charsets.UTF_8))
                return Http11.readResponse(BufferedInputStream(socket.inputStream))
            }
        } finally {
            raw.close()
        }
    }

    companion object {
        const val HOST = "android.clients.google.com"

        private val IP_LITERAL = Regex("[0-9.]+|.*:.*")

        /** The headers gpsoauth sends (build_auth_headers), plus what requests adds. */
        private val HEADERS = listOf(
            "User-Agent" to "GoogleAuth/1.4",
            "Accept-Encoding" to "identity",
            "Accept" to "*/*",
            "Content-Type" to "application/x-www-form-urlencoded",
        )
    }
}
