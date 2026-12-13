package io.github.kimlca.assistanttobring.ui.alexa

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kimlca.assistanttobring.AssistantToBringApp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.alexa.AlexaInbox
import io.github.kimlca.assistanttobring.alexa.AlexaSetup
import io.github.kimlca.assistanttobring.alexa.api.AlexaApiException
import io.github.kimlca.assistanttobring.alexa.auth.AlexaAccountStore
import io.github.kimlca.assistanttobring.alexa.auth.AmazonAuthException
import io.github.kimlca.assistanttobring.alexa.auth.AmazonDevice
import io.github.kimlca.assistanttobring.alexa.auth.CookieJar
import io.github.kimlca.assistanttobring.ui.setup.UiText
import io.github.kimlca.assistanttobring.health.Health
import io.github.kimlca.assistanttobring.health.Service
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Amazon login page to show, if any. */
class AmazonLoginPage(val request: AlexaSetup.LoginRequest, val device: AmazonDevice)

data class AlexaUiState(
    val account: AlexaAccountStore.State? = null,
    val busy: Boolean = false,
    val overview: AlexaInbox.Overview? = null,
    val error: UiText? = null,
    val login: AmazonLoginPage? = null,
)

class AlexaViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as AssistantToBringApp).container
    private val _state = MutableStateFlow(AlexaUiState())
    val state: StateFlow<AlexaUiState> = _state.asStateFlow()

    init {
        run { null }
    }

    fun openLogin() {
        if (_state.value.busy) return
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                runCatching { AmazonLoginPage(container.alexaSetup.startLogin(), container.alexaAccounts.device()) }
            }
            _state.update {
                it.copy(login = page.getOrNull(), error = page.exceptionOrNull()?.let(::describe))
            }
        }
    }

    fun closeLogin() = _state.update { it.copy(login = null) }

    fun onCode(code: String, cookies: CookieJar) {
        val page = _state.value.login ?: return
        _state.update { it.copy(login = null) }
        run { container.alexaSetup.connect(page.request, code, cookies).also { working() } }
    }

    /** Shows the stored state again, e.g. after a transfer refreshed it. */
    fun reload() = run { null }

    fun refresh() = run { container.alexaSetup.refresh().also { working() } }

    fun selectList(listId: String?) = run { container.alexaInbox.select(listId) }

    fun signOut() = run {
        container.alexaSetup.signOut()
        working(Health.NotSetUp)
        null
    }

    /** This connection just worked: clears its alert and notification. Never fails the action. */
    private fun working(health: Health = Health.Ok) {
        runCatching { container.connectionCheck.working(Service.ALEXA, health) }
    }

    private fun run(block: () -> AlexaInbox.Overview?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            val (account, overview) = withContext(Dispatchers.IO) {
                runCatching { container.alexaAccounts.load() }.getOrNull() to
                    (result.getOrNull() ?: runCatching { container.alexaInbox.overview() }.getOrNull())
            }
            _state.update {
                it.copy(account = account, busy = false, overview = overview, error = result.exceptionOrNull()?.let(::describe))
            }
        }
    }

    private fun describe(e: Throwable): UiText = when (e) {
        is AmazonAuthException.Refused -> UiText(R.string.alexa_error_refused, listOf(e.message.orEmpty()))
        is AmazonAuthException.NoCsrf -> UiText(R.string.alexa_error_csrf)
        is AmazonAuthException.UnexpectedResponse -> UiText(R.string.alexa_error_unexpected, listOf(e.message.orEmpty()))
        is AmazonAuthException.Network, is AlexaApiException.Network -> UiText(R.string.error_network)
        is AlexaApiException.Unauthorized -> UiText(R.string.alexa_error_unauthorized)
        is AlexaApiException.RateLimited -> UiText(R.string.alexa_error_rate_limited)
        is AlexaApiException.Http -> UiText(R.string.alexa_error_http, listOf(e.code))
        is AlexaApiException.UnexpectedResponse -> UiText(R.string.alexa_error_unexpected, listOf(e.message.orEmpty()))
        else -> UiText(R.string.error_internal, listOf(e.javaClass.simpleName))
    }
}
