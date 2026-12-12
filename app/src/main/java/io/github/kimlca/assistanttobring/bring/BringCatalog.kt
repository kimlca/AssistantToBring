package io.github.kimlca.assistanttobring.bring

import io.github.kimlca.assistanttobring.core.writeAtomically
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.util.Locale

/** Which article language a Bring! list uses, as bring-api works it out. */
object BringLocales {
    /** Bring!'s catalog keys are in this language: no dictionary needed. */
    const val CATALOG = "de-CH"

    val SUPPORTED = setOf(
        "de-AT", "de-CH", "de-DE", "en-AU", "en-CA", "en-GB", "en-US", "es-ES", "fr-CH", "fr-FR",
        "hu-HU", "it-CH", "it-IT", "nb-NO", "nl-NL", "pl-PL", "pt-BR", "ru-RU", "sv-SE", "tr-TR",
    )

    private val BY_LANGUAGE = mapOf(
        "de" to "de-DE", "en" to "en-US", "es" to "es-ES", "fr" to "fr-FR", "hu" to "hu-HU",
        "it" to "it-IT", "nb" to "nb-NO", "nl" to "nl-NL", "pl" to "pl-PL", "pt" to "pt-BR",
        "ru" to "ru-RU", "sv" to "sv-SE", "tr" to "tr-TR",
    )

    /** A supported locale for [language] and [country], else the usual one for the language. */
    fun of(language: String?, country: String?): String {
        val lang = language?.lowercase().orEmpty()
        val tag = "$lang-${country?.uppercase().orEmpty()}"
        return if (tag in SUPPORTED) tag else BY_LANGUAGE[lang] ?: CATALOG
    }

    fun of(locale: Locale): String = of(locale.language, locale.country)

    /**
     * The article language of [listUuid]: the list's own setting (`listArticleLanguage`
     * in bringusersettings), else the account's `userLocale`, else [fallback].
     */
    fun forList(listUuid: String, userSettings: JsonObject?, user: JsonObject?, fallback: String): String {
        val listSetting = (userSettings?.get("userlistsettings") as? List<*>).orEmpty()
            .filterIsInstance<JsonObject>()
            .firstOrNull { it.str("listUuid") == listUuid }
            ?.let { list -> (list["usersettings"] as? List<*>).orEmpty().filterIsInstance<JsonObject>() }
            ?.firstOrNull { it.str("key") == "listArticleLanguage" }
            ?.str("value")
        if (listSetting in SUPPORTED) return listSetting!!
        val userLocale = user?.get("userLocale") as? JsonObject
        if (userLocale != null) return of(userLocale.str("language"), userLocale.str("country"))
        return fallback
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
}

/**
 * Bring!'s article dictionaries (catalog key → name in the list's language),
 * downloaded once per locale and kept in [directory]. Best effort: without a
 * dictionary, item names go to Bring! unchanged and only lose their icon.
 */
class BringCatalog(
    private val directory: File,
    private val download: (locale: String) -> String,
    private val clock: Clock = Clock.systemUTC(),
) {

    /** One locale's articles. Lookups ignore case and surrounding spaces. */
    class Dictionary(val locale: String, private val names: Map<String, String>) {
        private val keysByName: Map<String, String> = buildMap {
            // Catalog keys last, so a localized name wins over a key of the same spelling.
            names.forEach { (key, name) -> putIfAbsent(norm(name), key) }
            names.keys.forEach { key -> putIfAbsent(norm(key), key) }
        }

        val size get() = names.size

        /** The catalog key for [text] (a localized name or a key), or null if it is no catalog article. */
        fun catalogKey(text: String): String? = keysByName[norm(text)]

        /** How Bring! shows [itemId] in this locale. */
        fun display(itemId: String): String = names[itemId] ?: itemId

        private fun norm(s: String) = s.trim().replace(SPACES, " ").lowercase(Locale.ROOT)

        companion object {
            private val SPACES = Regex("\\s+")
            val EMPTY = Dictionary(BringLocales.CATALOG, emptyMap())
        }
    }

    /** The stored dictionary, without network; null if none is stored yet. */
    @Synchronized
    fun cached(locale: String): Dictionary? {
        val file = fileFor(locale) ?: return null
        if (!file.exists()) return null
        return parse(file.readText())?.let { Dictionary(locale, forLocale(locale, it)) }
    }

    /** The dictionary for [locale], downloaded if missing or older than [MAX_AGE]. Never throws. */
    @Synchronized
    fun dictionary(locale: String): Dictionary {
        val file = fileFor(locale) ?: return Dictionary.EMPTY
        val age = Duration.ofMillis(clock.millis() - file.lastModified())
        if (!file.exists() || age > MAX_AGE) {
            try {
                val text = download(sourceLocale(locale))
                if (parse(text).isNullOrEmpty()) throw IOException("empty dictionary")
                writeAtomically(file, text.toByteArray(Charsets.UTF_8))
                file.setLastModified(clock.millis())
            } catch (e: Exception) {
                // Keep the stored dictionary, if any; without one, names go over unchanged.
            }
        }
        return cached(locale) ?: Dictionary.EMPTY
    }

    private fun fileFor(locale: String): File? =
        if (locale in BringLocales.SUPPORTED) File(directory, "articles.$locale.json") else null

    /** Bring! publishes no file for its key language; any file lists the keys, de-DE is closest. */
    private fun sourceLocale(locale: String) = if (locale == BringLocales.CATALOG) "de-DE" else locale

    private fun forLocale(locale: String, names: Map<String, String>) =
        if (locale == BringLocales.CATALOG) names.keys.associateWith { it } else names

    private fun parse(text: String): Map<String, String>? = runCatching {
        (Json.parseToJsonElement(text) as JsonObject).mapNotNull { (key, value) ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { key to it }
        }.toMap()
    }.getOrNull()

    companion object {
        val MAX_AGE: Duration = Duration.ofDays(30)
        val SOURCE: HttpUrl = "https://web.getbring.com/locale/".toHttpUrl()

        /** Downloads `articles.<locale>.json` from Bring!'s web app, as bring-api does. */
        fun downloader(client: OkHttpClient, base: HttpUrl = SOURCE): (String) -> String = { locale ->
            val request = Request.Builder().url(base.resolve("articles.$locale.json")!!).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body.string()
            }
        }
    }
}
