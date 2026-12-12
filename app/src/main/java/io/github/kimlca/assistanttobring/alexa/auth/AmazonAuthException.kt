package io.github.kimlca.assistanttobring.alexa.auth

import java.io.IOException

/** Why an Amazon login step failed. Messages never contain tokens, cookies or bodies. */
sealed class AmazonAuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** Amazon refused the code or token (e.g. device removed in the Amazon account). Log in again. */
    class Refused(val httpCode: Int, val amazonCode: String?) :
        AmazonAuthException("Refused (HTTP $httpCode${amazonCode?.let { ", $it" } ?: ""})")

    /** No `csrf` cookie from any of the known pages. */
    class NoCsrf : AmazonAuthException("No csrf cookie")

    class UnexpectedResponse(what: String) : AmazonAuthException("Unexpected response: $what")

    class Network(cause: IOException) : AmazonAuthException("Network: ${cause.javaClass.simpleName}", cause)
}
