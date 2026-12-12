package io.github.kimlca.assistanttobring.alexa.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

/*
 * Amazon login as the Alexa app does it, ported from alexa-cookie2
 * (https://github.com/Apollon77/alexa-cookie, MIT licence, Apollon77):
 * OpenID/OAuth sign-in with PKCE, then device registration.
 */

/**
 * The "device" this app registers as with Amazon. Created once and reused on
 * every login, so Amazon's device list does not fill up with copies.
 */
data class AmazonDevice(
    /** OAuth client ID: hex of a hex string, plus the hex of "#A2IVLV5VM2W81". */
    val deviceId: String,
    val deviceSerial: String,
    /** Cookies Amazon expects from the Alexa app. */
    val frc: String,
    val mapMd: String,
) {
    fun toJson(): String = buildJsonObject {
        put("deviceId", deviceId)
        put("deviceSerial", deviceSerial)
        put("frc", frc)
        put("mapMd", mapMd)
    }.toString()

    companion object {
        fun fromJson(text: String): AmazonDevice {
            val json = Json.parseToJsonElement(text) as JsonObject
            fun s(key: String) = (json[key] as JsonPrimitive).content
            return AmazonDevice(s("deviceId"), s("deviceSerial"), s("frc"), s("mapMd"))
        }

        fun create(random: SecureRandom = SecureRandom()): AmazonDevice {
            val idHex = bytes(random, 16).toHex().uppercase()
            val deviceId = idHex.toByteArray(Charsets.US_ASCII).toHex() + DEVICE_TYPE_SUFFIX
            val mapMd = """{"device_user_dictionary":[],"device_registration_data":{"software_version":"1"},""" +
                """"app_identifier":{"app_version":"${AmazonLogin.APP_VERSION}","bundle_id":"com.amazon.echo"}}"""
            return AmazonDevice(
                deviceId = deviceId,
                deviceSerial = bytes(random, 16).toHex(),
                frc = Base64.getEncoder().encodeToString(bytes(random, 313)),
                mapMd = Base64.getEncoder().encodeToString(mapMd.toByteArray(Charsets.UTF_8)),
            )
        }

        /** Hex of "#A2IVLV5VM2W81", the Alexa iOS app's device type. */
        private const val DEVICE_TYPE_SUFFIX = "23413249564c5635564d32573831"
    }
}

/** PKCE pair (RFC 7636, S256). The verifier stays in memory until the code is redeemed. */
class Pkce(val verifier: String, val challenge: String) {
    override fun toString() = "Pkce(***)"

    companion object {
        fun create(random: SecureRandom = SecureRandom()): Pkce {
            val verifier = base64Url(bytes(random, 32))
            return Pkce(verifier, challengeFor(verifier))
        }

        fun challengeFor(verifier: String): String =
            base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
    }
}

object AmazonLogin {
    /** Login and registration run on amazon.com, as in alexa-cookie2; the country site is found afterwards. */
    const val BASE = "amazon.com"
    const val DEFAULT_PAGE = "amazon.de"
    const val APP_VERSION = "2.2.651540.0"
    const val API_USER_AGENT = "AmazonWebView/Amazon Alexa/$APP_VERSION/iOS/18.3.1/iPhone"
    const val APP_NAME = "AssistantToBring"
    const val DEVICE_TYPE = "A2IVLV5VM2W81"

    /** Amazon's sign-in page in German on a German phone, otherwise in English. */
    fun languageFor(locale: Locale): String = if (locale.language == "de") "de_DE" else "en_US"

    fun signInUrl(device: AmazonDevice, pkce: Pkce, base: String = BASE, language: String = "de_DE"): String {
        val handle = "amzn_dp_project_dee_ios" + handleSuffix(base)
        val params = listOf(
            "openid.return_to" to "https://www.$base/ap/maplanding",
            "openid.assoc_handle" to handle,
            "openid.identity" to "http://specs.openid.net/auth/2.0/identifier_select",
            "pageId" to handle,
            "accountStatusPolicy" to "P1",
            "openid.claimed_id" to "http://specs.openid.net/auth/2.0/identifier_select",
            "openid.mode" to "checkid_setup",
            "openid.ns.oa2" to "http://www.$base/ap/ext/oauth/2",
            "openid.oa2.client_id" to "device:${device.deviceId}",
            "openid.ns.pape" to "http://specs.openid.net/extensions/pape/1.0",
            "openid.oa2.response_type" to "code",
            "openid.ns" to "http://specs.openid.net/auth/2.0",
            "openid.pape.max_auth_age" to "0",
            "openid.oa2.scope" to "device_auth_access",
            "openid.oa2.code_challenge_method" to "S256",
            "openid.oa2.code_challenge" to pkce.challenge,
            "language" to language,
        )
        return "https://www.$base/ap/signin?" + params.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
    }

    /** The authorization code, if [url] is Amazon's landing page after a successful login. */
    fun authorizationCode(url: String?, base: String = BASE): String? {
        val uri = runCatching { URI(url ?: return null) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host != "www.$base" || uri.path != "/ap/maplanding") return null
        return uri.rawQuery.orEmpty().split('&')
            .map { it.split('=', limit = 2) }
            .firstOrNull { it[0] == "openid.oa2.authorization_code" && it.size == 2 }
            ?.let { URLDecoder.decode(it[1], "UTF-8") }
            ?.takeIf { it.isNotEmpty() }
    }

    /** Amazon's own pages (country sites, image and captcha hosts); anything else opens in the browser. */
    fun isAmazonHost(host: String?): Boolean = host != null && AMAZON_HOST.matches(host.lowercase())

    private fun handleSuffix(base: String): String {
        val tld = base.substringAfterLast('.')
        return if (tld == "com") "" else "_$tld"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private val AMAZON_HOST = Regex(
        "(.+\\.)?(amazon\\.(com|de|co\\.uk|fr|it|es|nl|at|ch|com\\.be|pl|se|ca|com\\.au|co\\.jp|in|com\\.br|com\\.mx)" +
            "|media-amazon\\.com|ssl-images-amazon\\.com|images-amazon\\.com|amazontrust\\.com|a2z\\.com)",
    )
}

private fun bytes(random: SecureRandom, n: Int) = ByteArray(n).also(random::nextBytes)
private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
private fun base64Url(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
