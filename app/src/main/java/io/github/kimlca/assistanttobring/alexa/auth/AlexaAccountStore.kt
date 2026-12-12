package io.github.kimlca.assistanttobring.alexa.auth

import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.time.Instant

data class AlexaAccount(val refreshToken: Secret, val amazonPage: String)

/** Amazon login data in [SecretStore]: device identity, refresh token, current session. */
class AlexaAccountStore(
    private val secrets: SecretStore,
    private val random: SecureRandom = SecureRandom(),
) {

    sealed interface State {
        data object NotSetUp : State
        data class Ready(val account: AlexaAccount) : State

        /** Stored login unreadable: log in again. */
        data object NeedsLogin : State
    }

    @Synchronized
    fun load(): State {
        val page = (secrets.read(PAGE) as? SecretStore.Read.Present)?.secret?.expose()
        return when (val token = secrets.read(REFRESH_TOKEN)) {
            SecretStore.Read.Missing -> State.NotSetUp
            is SecretStore.Read.Unreadable -> State.NeedsLogin
            is SecretStore.Read.Present -> State.Ready(AlexaAccount(token.secret, page ?: AmazonLogin.DEFAULT_PAGE))
        }
    }

    /** The registered device identity; created once and kept across sign-out. */
    @Synchronized
    fun device(): AmazonDevice {
        (secrets.read(DEVICE) as? SecretStore.Read.Present)?.let { stored ->
            runCatching { return AmazonDevice.fromJson(stored.secret.expose()) }
        }
        return AmazonDevice.create(random).also { secrets.write(DEVICE, Secret(it.toJson())) }
    }

    @Synchronized
    fun save(account: AlexaAccount) {
        secrets.write(REFRESH_TOKEN, account.refreshToken)
        secrets.write(PAGE, Secret(account.amazonPage))
        secrets.delete(SESSION)
    }

    @Synchronized
    fun signOut() {
        secrets.delete(REFRESH_TOKEN)
        secrets.delete(SESSION)
    }

    @Synchronized
    fun loadSession(): AlexaSession? {
        val text = (secrets.read(SESSION) as? SecretStore.Read.Present)?.secret?.expose() ?: return null
        return runCatching {
            val json = Json.parseToJsonElement(text) as JsonObject
            fun s(key: String) = (json[key] as JsonPrimitive).content
            AlexaSession(Secret(s("cookies")), Secret(s("csrf")), s("amazonPage"), Instant.ofEpochMilli((json["createdAt"] as JsonPrimitive).long))
        }.getOrNull()
    }

    @Synchronized
    fun saveSession(session: AlexaSession) {
        val json = buildJsonObject {
            put("cookies", session.cookies.expose())
            put("csrf", session.csrf.expose())
            put("amazonPage", session.amazonPage)
            put("createdAt", session.createdAt.toEpochMilli())
        }
        secrets.write(SESSION, Secret(json.toString()))
    }

    @Synchronized
    fun clearSession() = secrets.delete(SESSION)

    private companion object {
        const val DEVICE = "alexa_device"
        const val REFRESH_TOKEN = "alexa_refresh_token"
        const val PAGE = "alexa_amazon_page"
        const val SESSION = "alexa_session"
    }
}
