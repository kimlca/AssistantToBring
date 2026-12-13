package io.github.kimlca.assistanttobring.ui.update

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kimlca.assistanttobring.AssistantToBringApp
import io.github.kimlca.assistanttobring.update.Release
import io.github.kimlca.assistanttobring.update.UpdateManager
import io.github.kimlca.assistanttobring.update.Version
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UpdatesUiState(
    val installed: Version? = null,
    val settings: UpdateManager.Settings? = null,
    val checking: Boolean = false,
    val downloading: Boolean = false,
    /** A newer release, once a check found one. */
    val available: Release? = null,
    /** A check ran and found nothing newer. */
    val upToDate: Boolean = false,
    val error: Throwable? = null,
    /** "Install unknown apps" is not allowed for this app yet. */
    val needsPermission: Boolean = false,
    val installResult: UpdateManager.InstallResult? = null,
)

class UpdatesViewModel(application: Application) : AndroidViewModel(application) {

    private val updates = (application as AssistantToBringApp).container.updates
    private val _state = MutableStateFlow(UpdatesUiState())
    val state: StateFlow<UpdatesUiState> = _state.asStateFlow()

    init {
        reload()
        viewModelScope.launch {
            updates.installResult.collect { result ->
                _state.update { it.copy(installResult = result, downloading = if (result != null) false else it.downloading) }
            }
        }
    }

    /** Settings and permission, e.g. after coming back from Android's settings. */
    fun reload() {
        viewModelScope.launch {
            val settings = withContext(Dispatchers.IO) { runCatching { updates.settings() }.getOrNull() }
            _state.update {
                it.copy(
                    installed = runCatching { updates.installedVersion }.getOrNull(),
                    settings = settings,
                    needsPermission = it.needsPermission && !updates.canInstall(),
                )
            }
        }
    }

    fun check() {
        if (_state.value.checking || _state.value.downloading) return
        _state.update { it.copy(checking = true, error = null, upToDate = false, installResult = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { updates.check() } }
            val settings = withContext(Dispatchers.IO) { runCatching { updates.settings() }.getOrNull() }
            _state.update {
                it.copy(
                    checking = false,
                    settings = settings,
                    available = result.getOrNull(),
                    upToDate = result.isSuccess && result.getOrNull() == null,
                    error = result.exceptionOrNull(),
                )
            }
        }
    }

    fun setIncludePrereleases(include: Boolean) {
        viewModelScope.launch {
            val settings = withContext(Dispatchers.IO) {
                runCatching { updates.update { it.copy(includePrereleases = include) } }.getOrNull()
            }
            _state.update { it.copy(settings = settings ?: it.settings, available = null, upToDate = false) }
            check()
        }
    }

    /** Downloads, verifies and hands the APK to Android, which asks for confirmation. */
    fun install() {
        val release = _state.value.available ?: return
        if (_state.value.downloading) return
        if (!updates.canInstall()) {
            _state.update { it.copy(needsPermission = true) }
            return
        }
        _state.update { it.copy(downloading = true, error = null, needsPermission = false, installResult = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { updates.install(updates.download(release)) }
            }
            // On success the installer's answer arrives through installResult.
            result.exceptionOrNull()?.let { e -> _state.update { it.copy(downloading = false, error = e) } }
        }
    }
}
