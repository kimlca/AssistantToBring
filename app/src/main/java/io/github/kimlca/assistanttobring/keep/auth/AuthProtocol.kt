package io.github.kimlca.assistanttobring.keep.auth

import java.net.URLEncoder

/*
 * Wire format of https://android.clients.google.com/auth, ported from gpsoauth
 * (https://github.com/simon-weber/gpsoauth, MIT licence, Simon Weber).
 */

/**
 * `application/x-www-form-urlencoded`, as Python's `urlencode` writes it:
 * space becomes `+`; `+`, `/` and `=` are percent-encoded. Tokens contain all
 * three, so this must not be done by hand.
 */
internal fun encodeForm(fields: List<Pair<String, String>>): String =
    fields.joinToString("&") { (key, value) -> "${enc(key)}=${enc(value)}" }

private fun enc(s: String): String = URLEncoder.encode(s, Charsets.UTF_8.name())

/**
 * The response is lines of `key=value`. Only the first `=` separates; a value
 * may contain more (base64 padding). Blank lines and a trailing `\r` are ignored.
 */
internal fun parseAuthResponse(text: String): Map<String, String> =
    text.lineSequence()
        .map { it.removeSuffix("\r") }
        .filter { it.isNotEmpty() }
        .associate { line ->
            val i = line.indexOf('=')
            if (i < 0) line to "" else line.substring(0, i) to line.substring(i + 1)
        }
