package io.github.kimlca.assistanttobring.keep.auth

import java.io.IOException
import java.net.URLDecoder

/** Records the forms sent and answers from a queue. */
class FakeAuthTransport : AuthTransport {
    val sent = mutableListOf<Map<String, String>>()
    val sentRaw = mutableListOf<String>()
    private val answers = ArrayDeque<() -> AuthHttpResponse>()

    fun reply(code: Int, body: String) = answers.addLast { AuthHttpResponse(code, body) }
    fun fail(e: IOException = IOException("boom")) = answers.addLast { throw e }

    override fun post(formBody: String): AuthHttpResponse {
        sentRaw += formBody
        sent += formBody.split('&').associate {
            val (k, v) = it.split('=', limit = 2)
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }
        return (answers.removeFirstOrNull() ?: error("Unexpected auth request")).invoke()
    }
}
