package io.github.kimlca.assistanttobring.keep.auth

import io.github.kimlca.assistanttobring.core.AccessToken
import io.github.kimlca.assistanttobring.core.Secret
import io.github.kimlca.assistanttobring.core.SecretStore
import java.security.SecureRandom
import java.time.Instant

/** The Google account the app reads Keep with. */
data class KeepAccount(val email: String, val androidId: String, val masterToken: Secret)

/**
 * Persists the Keep login in [SecretStore]: everything encrypted, the e-mail
 * address included, since it is personal data too.
 */
class KeepAccountStore(
    private val secrets: SecretStore,
    private val random: SecureRandom = SecureRandom(),
) {

    sealed interface State {
        data object NotSetUp : State
        data class Ready(val account: KeepAccount) : State

        /** Stored login can no longer be read or is incomplete: enter a token again. */
        data class NeedsLogin(val email: String?) : State
    }

    @Synchronized
    fun load(): State {
        val email = (secrets.read(EMAIL) as? SecretStore.Read.Present)?.secret?.expose()
        return when (val master = secrets.read(MASTER_TOKEN)) {
            SecretStore.Read.Missing -> if (email == null) State.NotSetUp else State.NeedsLogin(email)
            is SecretStore.Read.Unreadable -> State.NeedsLogin(email)
            is SecretStore.Read.Present ->
                if (email == null) State.NeedsLogin(null) else State.Ready(KeepAccount(email, androidId(), master.secret))
        }
    }

    /**
     * The device ID sent to Google: 16 random hex digits, made once and then
     * kept, also across sign-out, so Google keeps seeing the same "device".
     */
    @Synchronized
    fun androidId(): String {
        (secrets.read(ANDROID_ID) as? SecretStore.Read.Present)?.let { return it.secret.expose() }
        val bytes = ByteArray(8).also(random::nextBytes)
        val id = bytes.joinToString("") { "%02x".format(it) }
        secrets.write(ANDROID_ID, Secret(id))
        return id
    }

    @Synchronized
    fun save(account: KeepAccount) {
        secrets.write(EMAIL, Secret(account.email))
        secrets.write(MASTER_TOKEN, account.masterToken)
        secrets.delete(ACCESS_TOKEN)
    }

    /** Forgets the tokens; keeps e-mail (to prefill the form) and device ID. */
    @Synchronized
    fun signOut() {
        secrets.delete(MASTER_TOKEN)
        secrets.delete(ACCESS_TOKEN)
    }

    @Synchronized
    fun loadAccessToken(): AccessToken? {
        val stored = (secrets.read(ACCESS_TOKEN) as? SecretStore.Read.Present)?.secret?.expose() ?: return null
        val seconds = stored.substringBefore(':').toLongOrNull() ?: return null
        return AccessToken(Secret(stored.substringAfter(':')), Instant.ofEpochSecond(seconds))
    }

    @Synchronized
    fun saveAccessToken(token: AccessToken) {
        secrets.write(ACCESS_TOKEN, Secret("${token.expiresAt.epochSecond}:${token.token.expose()}"))
    }

    @Synchronized
    fun clearAccessToken() = secrets.delete(ACCESS_TOKEN)

    private companion object {
        const val EMAIL = "keep_email"
        const val ANDROID_ID = "keep_android_id"
        const val MASTER_TOKEN = "keep_master_token"
        const val ACCESS_TOKEN = "keep_access_token"
    }
}
