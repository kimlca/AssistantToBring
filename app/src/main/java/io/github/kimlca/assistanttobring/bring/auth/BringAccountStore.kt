package io.github.kimlca.assistanttobring.bring.auth

import io.github.kimlca.assistanttobring.core.AccessToken
import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * The Bring! login in [SecretStore]: account IDs and e-mail (personal data,
 * so encrypted too), refresh token and the current access token. Never the password.
 */
class BringAccountStore(private val secrets: SecretStore) {

    sealed interface State {
        data object NotSetUp : State
        data class Ready(val account: BringAccount, val refreshToken: Secret) : State

        /** Stored login unreadable, or Bring! refused it: enter the password again. */
        data class NeedsLogin(val email: String?) : State
    }

    @Synchronized
    fun load(): State {
        val account = loadAccount()
        return when (val token = secrets.read(REFRESH_TOKEN)) {
            SecretStore.Read.Missing -> if (account == null) State.NotSetUp else State.NeedsLogin(account.email)
            is SecretStore.Read.Unreadable -> State.NeedsLogin(account?.email)
            is SecretStore.Read.Present ->
                if (account == null) State.NeedsLogin(null) else State.Ready(account, token.secret)
        }
    }

    @Synchronized
    fun save(login: BringLogin) {
        val json = buildJsonObject {
            put("email", login.account.email)
            put("uuid", login.account.uuid)
            put("publicUuid", login.account.publicUuid)
            put("defaultListUuid", login.account.defaultListUuid)
        }
        secrets.write(ACCOUNT, Secret(json.toString()))
        secrets.write(REFRESH_TOKEN, login.refreshToken)
        saveAccessToken(login.accessToken)
    }

    @Synchronized
    fun saveRefreshToken(token: Secret) = secrets.write(REFRESH_TOKEN, token)

    /** Bring! refused the refresh token: keep the e-mail to prefill the form, drop the tokens. */
    @Synchronized
    fun expire() {
        secrets.delete(REFRESH_TOKEN)
        secrets.delete(ACCESS_TOKEN)
    }

    @Synchronized
    fun signOut() {
        expire()
        secrets.delete(ACCOUNT)
    }

    @Synchronized
    fun loadAccessToken(): AccessToken? {
        val text = (secrets.read(ACCESS_TOKEN) as? SecretStore.Read.Present)?.secret?.expose() ?: return null
        return runCatching {
            val json = Json.parseToJsonElement(text) as JsonObject
            AccessToken(Secret((json["token"] as JsonPrimitive).content), Instant.ofEpochMilli((json["expiresAt"] as JsonPrimitive).long))
        }.getOrNull()
    }

    @Synchronized
    fun saveAccessToken(token: AccessToken) {
        val json = buildJsonObject {
            put("token", token.token.expose())
            put("expiresAt", token.expiresAt.toEpochMilli())
        }
        secrets.write(ACCESS_TOKEN, Secret(json.toString()))
    }

    @Synchronized
    fun clearAccessToken() = secrets.delete(ACCESS_TOKEN)

    private fun loadAccount(): BringAccount? {
        val text = (secrets.read(ACCOUNT) as? SecretStore.Read.Present)?.secret?.expose() ?: return null
        return runCatching {
            val json = Json.parseToJsonElement(text) as JsonObject
            fun s(key: String) = (json[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
            BringAccount(s("email")!!, s("uuid")!!, s("publicUuid")!!, s("defaultListUuid"))
        }.getOrNull()
    }

    private companion object {
        const val ACCOUNT = "bring_account"
        const val REFRESH_TOKEN = "bring_refresh_token"
        const val ACCESS_TOKEN = "bring_access_token"
    }
}
