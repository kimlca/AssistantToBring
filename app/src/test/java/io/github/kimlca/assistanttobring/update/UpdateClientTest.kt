package io.github.kimlca.assistanttobring.update

import io.github.kimlca.assistanttobring.ui.update.releaseNotes
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class UpdateClientTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var client: UpdateClient

    @Before
    fun setUp() {
        server.start()
        client = UpdateClient(OkHttpClient(), "owner/app", server.url("/"))
    }

    @After
    fun tearDown() = server.close()

    private fun reply(code: Int, body: String = "", vararg headers: Pair<String, String>) {
        val builder = MockResponse.Builder().code(code).body(body)
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        server.enqueue(builder.build())
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val hash = "a".repeat(64)

    private fun release(
        tag: String,
        prerelease: Boolean = false,
        draft: Boolean = false,
        apk: String? = "AssistantToBring-${tag.removePrefix("v")}.apk",
        digest: String? = "sha256:$hash",
        size: Long = 1234,
    ): String {
        val asset = if (apk == null) "" else buildString {
            append("""{"name":"$apk","size":$size,"browser_download_url":"https://github.com/owner/app/releases/download/$tag/$apk"""")
            if (digest != null) append(""","digest":"$digest"""")
            append("}")
        }
        return """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"body":"## [x]\n- notes for $tag","assets":[$asset]}"""
    }

    @Test
    fun `version parses tags and compares numerically`() {
        assertEquals(Version(0, 4, 0), Version.parse("v0.4.0"))
        assertEquals(Version(1, 10, 2), Version.parse("1.10.2-rc1"))
        assertNull(Version.parse("latest"))
        assertNull(Version.parse(null))
        assertTrue(Version(0, 10, 0) > Version(0, 9, 9))
    }

    @Test
    fun `latest picks the highest version and asks the right endpoint`() {
        reply(200, "[${release("v0.3.0", prerelease = true)},${release("v0.10.0", prerelease = true)},${release("v0.4.0")}]")

        val latest = client.latest(includePrereleases = true)!!

        assertEquals(Version(0, 10, 0), latest.version)
        assertTrue(latest.prerelease)
        assertEquals(1234L, latest.apkSize)
        assertEquals(hash, latest.sha256)
        assertEquals("https://github.com/owner/app/releases/download/v0.10.0/AssistantToBring-0.10.0.apk", latest.apkUrl)
        val request = server.takeRequest()
        assertEquals("/repos/owner/app/releases?per_page=20", request.target)
        assertEquals("application/vnd.github+json", request.headers["Accept"])
        assertNull(request.headers["Authorization"])
    }

    @Test
    fun `prereleases are skipped unless wanted`() {
        reply(200, "[${release("v0.5.0", prerelease = true)},${release("v0.4.0")}]")
        assertEquals(Version(0, 4, 0), client.latest(includePrereleases = false)!!.version)
    }

    @Test
    fun `drafts, releases without the APK and without a checksum are skipped`() {
        reply(
            200,
            "[${release("v0.9.0", draft = true)},${release("v0.8.0", apk = null)},${release("v0.7.0", apk = "other.apk")}," +
                "${release("v0.6.0", digest = null)},${release("v0.5.5", digest = "sha256:xyz")},${release("v0.5.0")}]",
        )
        assertEquals(Version(0, 5, 0), client.latest(includePrereleases = true)!!.version)
    }

    @Test
    fun `no usable release gives null`() {
        reply(200, "[]")
        assertNull(client.latest(includePrereleases = true))
    }

    @Test
    fun `404 means not found (private repository)`() {
        reply(404, """{"message":"Not Found"}""")
        try {
            client.latest(true)
            fail()
        } catch (_: UpdateException.NotFound) {
        }
    }

    @Test
    fun `rate limit and other errors are told apart`() {
        reply(403, "{}", "x-ratelimit-remaining" to "0")
        assertThrows<UpdateException.RateLimited> { client.latest(true) }
        reply(500, "oops")
        assertThrows<UpdateException.Http> { client.latest(true) }
        reply(200, """{"not":"a list"}""")
        assertThrows<UpdateException.UnexpectedResponse> { client.latest(true) }
    }

    @Test
    fun `download stores the file when size and checksum match`() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
        val target = tmp.root.resolve("updates/app.apk")

        val file = client.download(Release(Version(0, 4, 0), false, server.url("/app.apk").toString(), bytes.size.toLong(), sha256(bytes), ""), target)

        assertEquals(target, file)
        assertTrue(bytes.contentEquals(file.readBytes()))
        assertFalse(tmp.root.resolve("updates/app.apk.part").exists())
    }

    @Test
    fun `download with a wrong checksum is deleted`() {
        val bytes = "not the real apk".toByteArray()
        server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
        val target = tmp.root.resolve("app.apk")

        assertThrows<UpdateException.Mismatch> {
            client.download(Release(Version(0, 4, 0), false, server.url("/app.apk").toString(), bytes.size.toLong(), hash, ""), target)
        }
        assertFalse(target.exists())
        assertFalse(tmp.root.resolve("app.apk.part").exists())
    }

    @Test
    fun `download with another size is deleted`() {
        val bytes = "0123456789".toByteArray()
        server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
        val target = tmp.root.resolve("app.apk")

        assertThrows<UpdateException.Mismatch> {
            client.download(Release(Version(0, 4, 0), false, server.url("/app.apk").toString(), 5, sha256(bytes), ""), target)
        }
        assertFalse(target.exists())
        assertFalse(tmp.root.resolve("app.apk.part").exists())
    }

    @Test
    fun `release notes lose headings and link syntax`() {
        val notes = "## [0.4.0] - 2026-12-13\n\n### Added\n- **Check off** in [Keep](https://keep.google.com)\n- `code`\n"
        assertEquals("• Check off in Keep\n• code", releaseNotes(notes))
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return
            throw AssertionError("expected ${T::class.simpleName}, got ${e.javaClass.simpleName}", e)
        }
        throw AssertionError("expected ${T::class.simpleName}, nothing thrown")
    }
}
