package io.github.kimlca.assistanttobring.keep.auth

import java.io.IOException

/** Sends one form POST to Google's auth endpoint. */
fun interface AuthTransport {
    /** @throws IOException when the network fails; any HTTP status is returned, not thrown. */
    @Throws(IOException::class)
    fun post(formBody: String): AuthHttpResponse
}

class AuthHttpResponse(val code: Int, val body: String) {
    // The body carries tokens: keep it out of toString.
    override fun toString() = "AuthHttpResponse(code=$code, body=<${body.length} chars>)"
}
