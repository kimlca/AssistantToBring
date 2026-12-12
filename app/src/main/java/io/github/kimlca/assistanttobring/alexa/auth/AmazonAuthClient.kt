package io.github.kimlca.assistanttobring.alexa.auth

import io.github.kimlca.assistanttobring.core.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Instant

/** Result of the login: the long-lived refresh token and the user's country site. */
class AmazonRegistration(val refreshToken: Secret, val amazonPage: String) {
    override fun toString() = "AmazonRegistration(refreshToken=$refreshToken, amazonPage=$amazonPage)"
}

/** Cookies and CSRF token for the Alexa web API on [amazonPage]. Valid for days. */
data class AlexaSession(val cookies: Secret, val csrf: Secret, val amazonPage: String, val createdAt: Instant)

/**
 * The Amazon calls of alexa-cookie2 (https://github.com/Apollon77/alexa-cookie,
 * MIT licence): device registration, marketplace lookup, refresh token →
 * cookies, CSRF. Calls block.
 *
 * [client] must not follow redirects and must not keep cookies itself.
 * [urlFor] maps a host to its base URL (replaced in tests).
 */
class AmazonAuthClient(
    private val client: OkHttpClient,
    private val urlFor: (host: String) -> HttpUrl = { host -> "https://$host/".toHttpUrl() },
    private val now: () -> Instant = Instant::now,
) {

    /** Redeems the code from the login page; [loginCookies] are the WebView's amazon.com cookies. */
    fun register(device: AmazonDevice, pkce: Pkce, authorizationCode: String, loginCookies: CookieJar): AmazonRegistration {
        val base = AmazonLogin.BASE
        val cookies = CookieJar().apply {
            put("frc", device.frc)
            put("map-md", device.mapMd)
            addAll(loginCookies)
        }
        val body = buildJsonObject {
            putJsonArray("requested_extensions") { add("device_info"); add("customer_info") }
            putJsonObject("cookies") {
                putJsonArray("website_cookies") {
                    cookies.names().forEach { name ->
                        addJsonObject { put("Value", cookies[name]); put("Name", name) }
                    }
                }
                put("domain", ".$base")
            }
            putJsonObject("registration_data") {
                put("domain", "Device")
                put("app_version", AmazonLogin.APP_VERSION)
                put("device_type", AmazonLogin.DEVICE_TYPE)
                put("device_name", "%FIRST_NAME%'s%DUPE_STRATEGY_1ST%${AmazonLogin.APP_NAME}")
                put("os_version", "18.3.1")
                put("device_serial", device.deviceSerial)
                put("device_model", "iPhone")
                put("app_name", AmazonLogin.APP_NAME)
                put("software_version", "1")
            }
            putJsonObject("auth_data") {
                put("client_id", device.deviceId)
                put("authorization_code", authorizationCode)
                put("code_verifier", pkce.verifier)
                put("code_algorithm", "SHA-256")
                put("client_domain", "DeviceLegacy")
            }
            putJsonObject("user_context_map") { put("frc", device.frc) }
            putJsonArray("requested_token_type") { add("bearer"); add("mac_dms"); add("website_cookies") }
        }
        val request = Request.Builder()
            .url(url("api.$base", "auth/register"))
            .header("User-Agent", AmazonLogin.API_USER_AGENT)
            .header("Accept-Language", "de-DE")
            .header("Accept-Charset", "utf-8")
            .header("Accept", "application/json")
            .header("Cookie", cookies.header())
            .header("x-amzn-identity-auth-domain", "api.$base")
            .post(body.toString().toRequestBody(JSON))
            .build()
        val (json, setCookies) = call(request) { response, text -> parseJson(response, text) to response.headers("Set-Cookie") }
        val success = json.obj("response")?.obj("success")
        val refreshToken = success?.obj("tokens")?.obj("bearer")?.str("refresh_token")
            ?: throw refusedOrUnexpected(json, 200, "no refresh token")
        cookies.addSetCookies(setCookies)
        (success.obj("tokens")?.get("website_cookies") as? JsonArray)?.forEach { c ->
            val o = c as? JsonObject ?: return@forEach
            val name = o.str("Name"); val value = o.str("Value")
            if (name != null && value != null) cookies.put(name, value)
        }
        return AmazonRegistration(Secret(refreshToken), marketplace(cookies))
    }

    /** Country site from the account (e.g. "amazon.de"); [AmazonLogin.DEFAULT_PAGE] if Amazon does not say. */
    private fun marketplace(cookies: CookieJar): String {
        val request = Request.Builder()
            .url(url("alexa.${AmazonLogin.BASE}", "api/users/me").newBuilder()
                .addQueryParameter("platform", "ios")
                .addQueryParameter("version", AmazonLogin.APP_VERSION)
                .build())
            .header("User-Agent", AmazonLogin.API_USER_AGENT)
            .header("Accept-Language", "de-DE")
            .header("Accept", "application/json")
            .header("Cookie", cookies.header())
            .build()
        val domain = runCatching {
            call(request) { response, text -> if (response.isSuccessful) Json.parseToJsonElement(text) as? JsonObject else null }
                ?.str("marketPlaceDomainName")
        }.getOrNull()
        // "www.amazon.de" → "amazon.de"
        return domain?.substringAfter('.', "")?.takeIf { AmazonLogin.isAmazonHost(it) } ?: AmazonLogin.DEFAULT_PAGE
    }

    /** Fresh session cookies and CSRF token for [amazonPage], from the refresh token. */
    fun session(refreshToken: Secret, amazonPage: String): AlexaSession {
        val form = FormBody.Builder()
            .add("di.os.name", "iOS")
            .add("app_version", AmazonLogin.APP_VERSION)
            .add("domain", ".$amazonPage")
            .add("source_token", refreshToken.expose())
            .add("requested_token_type", "auth_cookies")
            .add("source_token_type", "refresh_token")
            .add("di.hw.version", "iPhone")
            .add("di.sdk.version", "6.12.4")
            .add("app_name", AmazonLogin.APP_NAME)
            .add("di.os.version", "16.6")
            .build()
        val request = Request.Builder()
            .url(url("www.$amazonPage", "ap/exchangetoken/cookies"))
            .header("User-Agent", AmazonLogin.API_USER_AGENT)
            .header("Accept-Language", "de-DE")
            .header("Accept-Charset", "utf-8")
            .header("Accept", "*/*")
            .header("x-amzn-identity-auth-domain", "api.$amazonPage")
            .post(form)
            .build()
        val cookies = CookieJar()
        val json = call(request) { response, text ->
            cookies.addSetCookies(response.headers("Set-Cookie"))
            parseJson(response, text)
        }
        val list = json.obj("response")?.obj("tokens")?.obj("cookies")?.get(".$amazonPage") as? JsonArray
            ?: throw refusedOrUnexpected(json, 200, "no cookies for .$amazonPage")
        list.forEach { c ->
            val o = c as? JsonObject ?: return@forEach
            val name = o.str("Name"); val value = o.str("Value")
            if (name != null && value != null) cookies.put(name, value)
        }
        val csrf = fetchCsrf(cookies, amazonPage)
        return AlexaSession(Secret(cookies.header()), Secret(csrf), amazonPage, now())
    }

    /** The Alexa web app sets a `csrf` cookie on one of these pages; try them in turn, as alexa-cookie2 does. */
    private fun fetchCsrf(cookies: CookieJar, amazonPage: String): String {
        for (path in CSRF_PATHS) {
            val request = Request.Builder()
                .url(url("alexa.$amazonPage", path))
                .header("User-Agent", AmazonLogin.API_USER_AGENT)
                .header("DNT", "1")
                .header("Referer", "https://alexa.$amazonPage/spa/index.html")
                .header("Origin", "https://alexa.$amazonPage")
                .header("Accept", "*/*")
                .header("Cookie", cookies.header())
                .build()
            runCatching { call(request) { response, _ -> cookies.addSetCookies(response.headers("Set-Cookie")) } }
            cookies["csrf"]?.let { return it }
        }
        throw AmazonAuthException.NoCsrf()
    }

    private fun url(host: String, path: String): HttpUrl = urlFor(host).resolve(path) ?: error("bad path $path")

    private fun <T> call(request: Request, read: (Response, String) -> T): T = try {
        client.newCall(request).execute().use { response -> read(response, response.body.string()) }
    } catch (e: IOException) {
        throw AmazonAuthException.Network(e)
    }

    private fun parseJson(response: Response, text: String): JsonObject {
        val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        if (!response.isSuccessful) throw refusedOrUnexpected(json, response.code, "HTTP ${response.code}")
        return json ?: throw AmazonAuthException.UnexpectedResponse("not JSON (HTTP ${response.code})")
    }

    private fun refusedOrUnexpected(json: JsonObject?, code: Int, what: String): AmazonAuthException {
        val error = json?.obj("response")?.obj("error")
        return when {
            error != null || code in 400..499 ->
                AmazonAuthException.Refused(code, error?.str("code")?.take(64))
            else -> AmazonAuthException.UnexpectedResponse(what)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val CSRF_PATHS = listOf(
            "api/language",
            "spa/index.html",
            "api/devices-v2/device?cached=false",
            "templates/oobe/d-device-pick.handlebars",
            "api/strings",
        )

        fun JsonObject.obj(key: String) = this[key] as? JsonObject
        fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}
