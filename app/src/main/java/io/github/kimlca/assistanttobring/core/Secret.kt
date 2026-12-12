package io.github.kimlca.assistanttobring.core

/**
 * A credential (Google master token, access token, Bring! password).
 *
 * [toString] never shows the value, so a secret that slips into a string
 * template, a log line, an exception message or a data class's `toString`
 * prints as `Secret(***)`. Read the value only where it is sent, with [expose].
 */
@JvmInline
value class Secret(private val value: String) {

    /** The plain value. Call this only at the point it goes on the wire or into [SecretStore]. */
    fun expose(): String = value

    override fun toString(): String = "Secret(***)"
}
