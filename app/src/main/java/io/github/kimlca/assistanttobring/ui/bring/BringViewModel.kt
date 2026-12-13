package io.github.kimlca.assistanttobring.ui.bring

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kimlca.assistanttobring.AssistantToBringApp
import io.github.kimlca.assistanttobring.R
import io.github.kimlca.assistanttobring.bring.BringSetup
import io.github.kimlca.assistanttobring.bring.api.BringApiException
import io.github.kimlca.assistanttobring.bring.auth.BringAccountStore
import io.github.kimlca.assistanttobring.bring.auth.BringAuthException
import io.github.kimlca.assistanttobring.core.Secret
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

data class BringUiState(
    val account: BringAccountStore.State? = null,
    val busy: Boolean = false,
    val overview: BringSetup.Overview? = null,
    val error: UiText? = null,
    /** Result of the last test item, shown until the next action. */
    val testResult: BringSetup.TestResult? = null,
)

class BringViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as AssistantToBringApp).container
    private val _state = MutableStateFlow(BringUiState())
    val state: StateFlow<BringUiState> = _state.asStateFlow()

    init {
        run { null }
    }

    /** The password is wrapped right away and only lives for this one call. */
    fun signIn(email: String, password: String) {
        if (email.isBlank() || password.isEmpty()) return
        val secret = Secret(password)
        run { container.bringSetup.signIn(email, secret).also { working() } }
    }

    /** Shows the stored state again, e.g. after a transfer refreshed it. */
    fun reload() = run { null }

    fun refresh() = run { container.bringSetup.refresh().also { working() } }

    fun selectList(listUuid: String) = run { container.bringSetup.select(listUuid) }

    fun addTestItem(text: String) {
        if (text.isBlank()) return
        run {
            val result = container.bringSetup.addTestItem(text)
            working()
            _state.update { it.copy(testResult = result) }
            result.overview
        }
    }

    fun signOut() = run {
        container.bringSetup.signOut()
        working(Health.NotSetUp)
        null
    }

    /** This connection just worked: clears its alert and notification. Never fails the action. */
    private fun working(health: Health = Health.Ok) {
        runCatching { container.connectionCheck.working(Service.BRING, health) }
    }

    private fun run(block: () -> BringSetup.Overview?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, testResult = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            val (account, overview) = withContext(Dispatchers.IO) {
                runCatching { container.bringAccounts.load() }.getOrNull() to
                    (result.getOrNull() ?: runCatching { container.bringSetup.overview() }.getOrNull())
            }
            _state.update {
                it.copy(account = account, busy = false, overview = overview, error = result.exceptionOrNull()?.let(::describe))
            }
        }
    }

    private fun describe(e: Throwable): UiText = when (e) {
        is BringAuthException.WrongCredentials -> UiText(R.string.bring_error_credentials)
        is BringAuthException.InvalidEmail -> UiText(R.string.bring_error_email)
        is BringAuthException.RefreshRefused -> UiText(R.string.bring_error_expired)
        is BringAuthException.Network, is BringApiException.Network -> UiText(R.string.error_network)
        is BringAuthException.Http -> UiText(R.string.bring_error_http, listOf(e.code))
        is BringAuthException.UnexpectedResponse -> UiText(R.string.bring_error_unexpected, listOf(e.message.orEmpty()))
        is BringApiException.Unauthorized -> UiText(R.string.bring_error_unauthorized)
        is BringApiException.RateLimited -> UiText(R.string.bring_error_rate_limited)
        is BringApiException.Http -> UiText(R.string.bring_error_http, listOf(e.code))
        is BringApiException.UnexpectedResponse -> UiText(R.string.bring_error_unexpected, listOf(e.message.orEmpty()))
        else -> UiText(R.string.error_internal, listOf(e.javaClass.simpleName))
    }
}
