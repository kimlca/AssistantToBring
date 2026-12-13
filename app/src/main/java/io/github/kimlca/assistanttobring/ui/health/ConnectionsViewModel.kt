package io.github.kimlca.assistanttobring.ui.health

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kimlca.assistanttobring.AssistantToBringApp
import io.github.kimlca.assistanttobring.health.ConnectionAlerts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ConnectionsUiState(
    val busy: Boolean = false,
    val alerts: ConnectionAlerts.State? = null,
    /** Whether the app may show notifications; re-read whenever the app comes back. */
    val notificationsEnabled: Boolean = true,
)

class ConnectionsViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as AssistantToBringApp).container
    private val _state = MutableStateFlow(ConnectionsUiState())
    val state: StateFlow<ConnectionsUiState> = _state.asStateFlow()

    init {
        reload()
    }

    /** Re-reads the last check and the notification permission. */
    fun reload() {
        viewModelScope.launch {
            val alerts = withContext(Dispatchers.IO) { runCatching { container.connectionCheck.state() }.getOrNull() }
            _state.update { it.copy(alerts = alerts, notificationsEnabled = container.notifier.enabled()) }
        }
    }

    /** Runs the background check now, notifications included. [onDone] lets the cards pick up refreshed data. */
    fun checkNow(onDone: () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val alerts = withContext(Dispatchers.IO) {
                runCatching { container.connectionCheck.run() }
                runCatching { container.connectionCheck.state() }.getOrNull()
            }
            _state.update { it.copy(busy = false, alerts = alerts, notificationsEnabled = container.notifier.enabled()) }
            onDone()
        }
    }

    fun sendTest() = container.notifier.showTest()
}
