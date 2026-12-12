package io.github.kimlca.keeptobring.ui.setup

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kimlca.keeptobring.KeepToBringApp
import io.github.kimlca.keeptobring.R
import io.github.kimlca.keeptobring.core.Secret
import io.github.kimlca.keeptobring.keep.KeepSetup
import io.github.kimlca.keeptobring.keep.api.KeepApiException
import io.github.kimlca.keeptobring.keep.auth.KeepAccountStore
import io.github.kimlca.keeptobring.keep.auth.KeepAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A message to show: a string resource and its arguments. */
data class UiText(@param:StringRes val res: Int, val args: List<Any> = emptyList())

data class KeepSetupUiState(
    val account: KeepAccountStore.State? = null,
    val busy: Boolean = false,
    val connected: KeepSetup.Connected? = null,
    val error: UiText? = null,
    /** The Google login page is showing. */
    val loginOpen: Boolean = false,
    /** Login worked but the page did not reveal the e-mail address: ask for it. */
    val askEmail: Boolean = false,
)

class KeepSetupViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as KeepToBringApp).container
    private val _state = MutableStateFlow(KeepSetupUiState())
    val state: StateFlow<KeepSetupUiState> = _state.asStateFlow()

    init {
        run { container.keepAccounts.load() }
    }

    /** Token from the in-app login, held only until the e-mail address is known. */
    private var pendingToken: Secret? = null

    fun connect(email: String, token: String) = connect(email, Secret(token))

    private fun connect(email: String, token: Secret) {
        run { container.keepSetup.connect(email, token) }
    }

    fun openLogin() {
        if (_state.value.busy) return
        _state.update { it.copy(loginOpen = true, error = null, connected = null) }
    }

    fun closeLogin() {
        _state.update { it.copy(loginOpen = false) }
    }

    /** The login page produced a token; [email] is null if the page did not show it. */
    fun onLoginToken(email: String?, token: String) {
        _state.update { it.copy(loginOpen = false) }
        val known = email ?: (_state.value.account as? KeepAccountStore.State.NeedsLogin)?.email
        if (known != null) {
            connect(known, Secret(token))
        } else {
            pendingToken = Secret(token)
            _state.update { it.copy(askEmail = true) }
        }
    }

    fun submitEmail(email: String) {
        val token = pendingToken ?: return
        pendingToken = null
        _state.update { it.copy(askEmail = false) }
        connect(email, token)
    }

    fun testStored() {
        run { container.keepSetup.testStored() }
    }

    fun signOut() {
        run { container.keepAccounts.signOut() }
    }

    private fun run(block: () -> Any) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, connected = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            val account = withContext(Dispatchers.IO) { runCatching { container.keepAccounts.load() }.getOrNull() }
            _state.update {
                it.copy(
                    account = account,
                    busy = false,
                    connected = result.getOrNull() as? KeepSetup.Connected,
                    error = result.exceptionOrNull()?.let(::describe),
                )
            }
        }
    }

    private fun describe(e: Throwable): UiText = when (e) {
        is KeepAuthException.UnknownTokenFormat -> UiText(R.string.error_token_format)
        is KeepAuthException.BadAuthentication -> UiText(R.string.error_bad_authentication)
        is KeepAuthException.NeedsBrowser -> UiText(R.string.error_needs_browser)
        is KeepAuthException.Refused -> UiText(R.string.error_google_refused, listOf(e.error))
        is KeepAuthException.UnexpectedResponse -> UiText(R.string.error_google_unexpected, listOf(e.message.orEmpty()))
        is KeepAuthException.Network, is KeepApiException.Network -> UiText(R.string.error_network)
        is KeepApiException.Unauthorized -> UiText(R.string.error_keep_unauthorized)
        is KeepApiException.RateLimited -> UiText(R.string.error_keep_rate_limited)
        is KeepApiException.Http -> UiText(R.string.error_keep_http, listOf(e.code))
        is KeepApiException.UnexpectedResponse -> UiText(R.string.error_keep_unexpected)
        // Class name only: other exceptions' messages are not vetted for secrets.
        else -> UiText(R.string.error_internal, listOf(e.javaClass.simpleName))
    }
}
