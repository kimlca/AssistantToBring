package io.github.kimlca.assistanttobring.keep.auth

import android.net.ssl.SSLSockets
import javax.net.ssl.SSLSocket

/** Android-only socket set-up for [TlsSocketAuthTransport]. */
object AndroidTls {
    /** Turns TLS session tickets on (Conscrypt leaves them off); Google refuses the login without. */
    fun enableSessionTickets(socket: SSLSocket) {
        if (SSLSockets.isSupportedSocket(socket)) SSLSockets.setUseSessionTickets(socket, true)
    }
}
