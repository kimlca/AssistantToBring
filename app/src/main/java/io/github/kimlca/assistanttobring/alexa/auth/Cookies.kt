package io.github.kimlca.assistanttobring.alexa.auth

/** A `Cookie:` header kept as name → value, in insertion order. */
class CookieJar private constructor(private val values: LinkedHashMap<String, String>) {

    constructor() : this(LinkedHashMap())

    operator fun get(name: String): String? = values[name]

    fun put(name: String, value: String) {
        if (name.isBlank()) return
        // Amazon "deletes" cookies by setting an empty or quoted-empty value.
        if (value.isEmpty() || value == "\"\"") values.remove(name) else values[name] = value
    }

    /** Takes over `Set-Cookie` header values (only name and value, attributes are ignored). */
    fun addSetCookies(headers: List<String>) {
        for (header in headers) {
            val pair = header.substringBefore(';')
            val i = pair.indexOf('=')
            if (i > 0) put(pair.substring(0, i).trim(), pair.substring(i + 1).trim())
        }
    }

    fun addAll(other: CookieJar) = other.values.forEach { (k, v) -> put(k, v) }

    fun header(): String = values.entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun names(): Set<String> = values.keys

    fun isEmpty() = values.isEmpty()

    override fun toString() = "CookieJar(${values.size} cookies)"

    companion object {
        /** Parses a `Cookie:` header or what `CookieManager.getCookie` returns. */
        fun parse(header: String?): CookieJar {
            val jar = CookieJar()
            header.orEmpty().split(';').forEach { part ->
                val i = part.indexOf('=')
                if (i > 0) jar.put(part.substring(0, i).trim(), part.substring(i + 1).trim())
            }
            return jar
        }
    }
}
