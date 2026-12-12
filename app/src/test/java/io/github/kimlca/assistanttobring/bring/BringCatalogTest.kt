package io.github.kimlca.assistanttobring.bring

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

class BringCatalogTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val deDE = """{"Rahm":"Sahne","Milch":"Milch","Poulet":"Hähnchen","Rüebli":"Karotten"}"""

    private class MovableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant() = now
    }

    private val clock = MovableClock(Instant.parse("2026-12-12T10:00:00Z"))
    private val downloads = mutableListOf<String>()
    private var answer: () -> String = { deDE }

    private val catalog by lazy {
        BringCatalog(tmp.root, { locale -> downloads += locale; answer() }, clock)
    }

    @Test
    fun `dictionary is downloaded once and then read from disk`() {
        val d = catalog.dictionary("de-DE")
        assertEquals("Rahm", d.catalogKey("sahne"))
        assertEquals("Rahm", d.catalogKey("  SAHNE "))
        assertEquals("Rahm", d.catalogKey("Rahm"))
        assertEquals("Hähnchen", d.display("Poulet"))
        assertEquals("Eigener Artikel", d.display("Eigener Artikel"))
        assertNull(d.catalogKey("Avocados"))
        catalog.dictionary("de-DE")
        assertEquals(listOf("de-DE"), downloads)
        assertEquals(4, catalog.cached("de-DE")?.size)
    }

    @Test
    fun `an old dictionary is renewed, and kept if renewing fails`() {
        catalog.dictionary("de-DE")
        clock.now = clock.now.plus(Duration.ofDays(31))
        answer = { throw IOException("offline") }
        assertEquals("Rahm", catalog.dictionary("de-DE").catalogKey("Sahne"))
        assertEquals(listOf("de-DE", "de-DE"), downloads)
    }

    @Test
    fun `no dictionary at all is no error`() {
        answer = { throw IOException("offline") }
        val d = catalog.dictionary("de-DE")
        assertEquals(0, d.size)
        assertEquals("Sahne", d.display("Sahne"))
        answer = { "<html>" }
        assertEquals(0, catalog.dictionary("de-DE").size)
        assertNull(catalog.cached("de-DE"))
        assertEquals(0, catalog.dictionary("xx-YY").size)
    }

    @Test
    fun `the key language uses the keys of the de-DE file`() {
        val d = catalog.dictionary("de-CH")
        assertEquals(listOf("de-DE"), downloads)
        assertEquals("Rahm", d.display("Rahm"))
        assertEquals("Rahm", d.catalogKey("rahm"))
        assertNull(d.catalogKey("Sahne"))
    }

    @Test
    fun `article language of a list`() {
        val settings = Json.parseToJsonElement("""{"usersettings":[],"userlistsettings":[
            {"listUuid":"L1","usersettings":[{"key":"listArticleLanguage","value":"de-AT"}]},
            {"listUuid":"L2","usersettings":[{"key":"listSectionOrder","value":"[]"}]}]}""") as JsonObject
        val user = Json.parseToJsonElement("""{"userLocale":{"language":"de","country":"LU"}}""") as JsonObject
        assertEquals("de-AT", BringLocales.forList("L1", settings, user, "en-US"))
        assertEquals("de-DE", BringLocales.forList("L2", settings, user, "en-US"))
        assertEquals("en-US", BringLocales.forList("L2", settings, null, "en-US"))
        assertEquals("de-CH", BringLocales.of("de", "CH"))
        assertEquals("de-CH", BringLocales.of("xx", null))
        assertEquals("en-GB", BringLocales.of(Locale.UK))
    }
}
