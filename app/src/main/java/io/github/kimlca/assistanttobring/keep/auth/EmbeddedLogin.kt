package io.github.kimlca.assistanttobring.keep.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Pure helpers for the in-app Google login (EmbeddedSetup page in a WebView).
 * After a successful login Google sets the cookie `oauth_token=oauth2_4/…`,
 * the same one you would otherwise copy from a desktop browser.
 */
object EmbeddedLogin {
    const val URL = "https://accounts.google.com/EmbeddedSetup"
    const val COOKIE_URL = "https://accounts.google.com"

    /** JavaScript that returns the signed-in account's e-mail address, or null. */
    const val EMAIL_SCRIPT =
        "(function(){var e=document.getElementById('profileIdentifier');" +
            "if(e)return e.textContent;" +
            "var d=document.querySelector('[data-email]');" +
            "return d?d.getAttribute('data-email'):null;})()"

    /** The `oauth_token` value from a `Cookie` header string as `CookieManager.getCookie` returns it. */
    fun oauthToken(cookieHeader: String?): String? =
        cookieHeader.orEmpty().split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("oauth_token=") }
            ?.substringAfter('=')
            ?.takeIf { it.startsWith("oauth2_4/") }

    /** Decodes the JSON value `evaluateJavascript` hands back and keeps it only if it looks like an address. */
    fun emailFromScript(result: String?): String? {
        val text = runCatching { (Json.parseToJsonElement(result ?: "null") as? JsonPrimitive)?.contentOrNull }
            .getOrNull()?.trim() ?: return null
        return text.takeIf { EMAIL.matches(it) }
    }

    /** Pages the login may move through; anything else opens in the normal browser. */
    fun isGoogleLoginHost(host: String?): Boolean =
        host != null && LOGIN_HOST.matches(host.lowercase())

    private val EMAIL = Regex("[^\\s@<>]+@[^\\s@<>]+\\.[^\\s@<>]+")
    private val LOGIN_HOST = Regex("(.+\\.)?(google\\.[a-z]{2,3}(\\.[a-z]{2})?|youtube\\.com|gstatic\\.com)")
}
