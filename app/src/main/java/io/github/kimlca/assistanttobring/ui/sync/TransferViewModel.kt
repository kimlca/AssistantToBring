package io.github.kimlca.assistanttobring.ui.sync

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kimlca.assistanttobring.AssistantToBringApp
import io.github.kimlca.assistanttobring.sync.Failure
import io.github.kimlca.assistanttobring.sync.Transfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TransferUiState(
    val busy: Boolean = false,
    val status: Transfer.Status? = null,
    /** A run that did not even finish (should not happen; class name only). */
    val crash: Failure? = null,
)

class TransferViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as AssistantToBringApp).container
    private val _state = MutableStateFlow(TransferUiState())
    val state: StateFlow<TransferUiState> = _state.asStateFlow()

    init {
        reload()
    }

    /** Re-reads the counts, e.g. after a source or the Bring! list changed. */
    fun reload() {
        if (_state.value.busy) return
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) { runCatching { container.transfer.status() }.getOrNull() }
            _state.update { it.copy(status = status) }
        }
    }

    /** Runs a transfer; [onDone] lets the other cards pick up the refreshed lists. */
    fun transferNow(onDone: () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, crash = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { container.transfer.run() } }
            val status = withContext(Dispatchers.IO) { runCatching { container.transfer.status() }.getOrNull() }
            _state.update {
                it.copy(busy = false, status = status, crash = result.exceptionOrNull()?.let(Failure::of))
            }
            onDone()
        }
    }
}
