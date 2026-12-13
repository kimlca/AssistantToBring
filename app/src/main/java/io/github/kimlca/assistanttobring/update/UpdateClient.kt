package io.github.kimlca.assistanttobring.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A version like 0.4.0; anything after the third number (e.g. "-rc1") is ignored. */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version) = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val PATTERN = Regex("""^v?(\d+)\.(\d+)\.(\d+)""")

        fun parse(text: String?): Version? {
            val m = PATTERN.find(text?.trim() ?: return null) ?: return null
            return Version(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
    }
}

/** A published release with its APK. */
data class Release(
    val version: Version,
    val prerelease: Boolean,
    val apkUrl: String,
    val apkSize: Long,
    /** Lower-case hex SHA-256 of the APK as GitHub computed it. */
    val sha256: String,
    /** The release notes (the CHANGELOG section), plain Markdown. */
    val notes: String,
)

sealed class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: IOException) : UpdateException("Network: ${cause.javaClass.simpleName}", cause)

    /** 404: the repository is private (or gone). */
    class NotFound : UpdateException("HTTP 404")
    class RateLimited : UpdateException("Rate limited")
    class Http(val code: Int) : UpdateException("HTTP $code")
    class UnexpectedResponse(what: String) : UpdateException("Unexpected response: $what")

    /** The download is not the file GitHub announced. Never installed. */
    class Mismatch(what: String) : UpdateException("Download does not match: $what")
}

/**
 * Looks for new releases of this app on GitHub and downloads their APK.
 * Only public data, no account. Calls block.
 */
class UpdateClient(
    private val client: OkHttpClient,
    private val repository: String = REPOSITORY,
    private val apiUrl: HttpUrl = "https://api.github.com/".toHttpUrl(),
) {

    /** The newest release with an APK, or null if there is none. */
    fun latest(includePrereleases: Boolean): Release? {
        val url = apiUrl.resolve("repos/$repository/releases?per_page=20") ?: error("bad url")
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "AssistantToBring")
            .build()
        val (code, remaining, text) = try {
            client.newCall(request).execute().use { Triple(it.code, it.header("x-ratelimit-remaining"), it.body.string()) }
        } catch (e: IOException) {
            throw UpdateException.Network(e)
        }
        when {
            code == 404 -> throw UpdateException.NotFound()
            code == 429 || (code == 403 && remaining == "0") -> throw UpdateException.RateLimited()
            code !in 200..299 -> throw UpdateException.Http(code)
        }
        val releases = runCatching { Json.parseToJsonElement(text) as JsonArray }.getOrNull()
            ?: throw UpdateException.UnexpectedResponse("not a list")
        return releases.mapNotNull { (it as? JsonObject)?.let(::parse) }
            .filter { includePrereleases || !it.prerelease }
            .maxByOrNull { it.version }
    }

    /**
     * Downloads the APK of [release] to [target] and checks size and SHA-256.
     * A file that does not match is deleted and never returned.
     */
    fun download(release: Release, target: File): File {
        target.parentFile?.mkdirs()
        val partial = File(target.path + ".part")
        val request = Request.Builder().url(release.apkUrl).header("User-Agent", "AssistantToBring").build()
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            client.newCall(request).execute().use { response ->
                if (response.code == 404) throw UpdateException.NotFound()
                if (!response.isSuccessful) throw UpdateException.Http(response.code)
                var size = 0L
                response.body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            size += n
                            if (size > release.apkSize) throw UpdateException.Mismatch("size")
                            digest.update(buffer, 0, n)
                            output.write(buffer, 0, n)
                        }
                    }
                }
                if (size != release.apkSize) throw UpdateException.Mismatch("size")
            }
        } catch (e: IOException) {
            partial.delete()
            throw UpdateException.Network(e)
        } catch (e: Exception) {
            partial.delete()
            throw e
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (hash != release.sha256) {
            partial.delete()
            throw UpdateException.Mismatch("SHA-256")
        }
        if (!partial.renameTo(target)) {
            partial.delete()
            throw UpdateException.UnexpectedResponse("cannot store the download")
        }
        return target
    }

    private fun parse(json: JsonObject): Release? {
        if (json.bool("draft")) return null
        val version = Version.parse(json.str("tag_name")) ?: return null
        val asset = (json["assets"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("name") == "AssistantToBring-$version.apk" } ?: return null
        val url = asset.str("browser_download_url")?.takeIf { it.startsWith("https://") } ?: return null
        val size = (asset["size"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: return null
        // Without GitHub's checksum the download could not be checked: skip the release.
        val sha256 = asset.str("digest")?.removePrefix("sha256:")?.lowercase()?.takeIf { it.matches(HEX64) } ?: return null
        return Release(version, json.bool("prerelease"), url, size, sha256, json.str("body").orEmpty())
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    companion object {
        const val REPOSITORY = "kimlca/AssistantToBring"
        const val RELEASES_PAGE = "https://github.com/$REPOSITORY/releases"
        private val HEX64 = Regex("[0-9a-f]{64}")
    }
}
