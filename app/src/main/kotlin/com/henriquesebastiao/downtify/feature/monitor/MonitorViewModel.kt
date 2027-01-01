package com.henriquesebastiao.downtify.feature.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.monitor.MonitorRepository
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.model.MonitorWatchItem
import com.henriquesebastiao.downtify.core.model.MonitorWatchKind
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MonitorTab { Playlists, Artists }

enum class MonitorMessage {
    None,
    WebSessionRequired,
    LoadFailed,
    ActionFailed,
    InvalidUrl,
    CheckTriggered,
    WatchAdded,
    WatchUpdated,
    WatchRemoved,
}

data class MonitorUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val busyWatchId: Int? = null,
    val adding: Boolean = false,
    val tab: MonitorTab = MonitorTab.Playlists,
    val watches: List<MonitorWatchItem> = emptyList(),
    val message: MonitorMessage = MonitorMessage.None,
    val capabilityEnabled: Boolean = false,
    val hasWebSession: Boolean = false,
    val writeBlockedByServer: Boolean = false,
    val signingIn: Boolean = false,
    val loginError: Boolean = false,
    val username: String = "",
    val baseUrl: String = "",
) {
    /** Write controls light up when the server allows CLIENT writes OR a valid web session cookie is saved. */
    val canWrite: Boolean get() = (capabilityEnabled || hasWebSession) && !writeBlockedByServer

    val filteredWatches: List<MonitorWatchItem>
        get() = when (tab) {
            MonitorTab.Playlists -> watches.filter { it.watch.kind != MonitorWatchKind.Artist }
            MonitorTab.Artists -> watches.filter { it.watch.kind == MonitorWatchKind.Artist }
        }
}

@HiltViewModel
class MonitorViewModel @Inject constructor(
    private val repository: MonitorRepository,
    private val server: ServerRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(
        MonitorUiState(
            capabilityEnabled = server.serverInfo.value?.capabilities?.monitor == true,
            hasWebSession = server.webSessionCookie.value != null,
            username = server.session.value?.username.orEmpty(),
            baseUrl = server.session.value?.baseUrl.orEmpty(),
        ),
    )
    val state: StateFlow<MonitorUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            server.serverInfo.collect { info ->
                _state.update { it.copy(capabilityEnabled = info?.capabilities?.monitor == true) }
            }
        }
        viewModelScope.launch {
            server.webSessionCookie.collect { cookie ->
                _state.update {
                    it.copy(
                        hasWebSession = cookie != null,
                        writeBlockedByServer = if (cookie != null) false else it.writeBlockedByServer,
                    )
                }
            }
        }
        refresh(initial = true)
    }

    fun signInWebSession(username: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(signingIn = true, loginError = false) }
            val ok = server.signInWebSession(username, password)
            _state.update {
                it.copy(
                    signingIn = false,
                    loginError = !ok,
                    hasWebSession = ok || it.hasWebSession,
                    writeBlockedByServer = if (ok) false else it.writeBlockedByServer,
                    message = if (ok) MonitorMessage.None else it.message,
                )
            }
            if (ok) {
                onSuccess()
                refresh(initial = false)
            }
        }
    }

    fun clearLoginError() {
        _state.update { it.copy(loginError = false) }
    }

    fun selectTab(tab: MonitorTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun refresh(initial: Boolean = false) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = initial,
                    refreshing = !initial,
                    baseUrl = server.session.value?.baseUrl.orEmpty(),
                    message = if (initial) MonitorMessage.None else it.message,
                )
            }
            when (val result = repository.watches()) {
                is ServerResult.Ok -> _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        watches = result.value,
                        message = if (it.message == MonitorMessage.LoadFailed) MonitorMessage.None else it.message,
                    )
                }

                is ServerResult.Failed,
                ServerResult.Unreachable,
                -> _state.update {
                    it.copy(loading = false, refreshing = false, message = MonitorMessage.LoadFailed)
                }
            }
        }
    }

    fun toggleEnabled(item: MonitorWatchItem) {
        if (!_state.value.canWrite) return
        viewModelScope.launch {
            _state.update { it.copy(busyWatchId = item.watch.id, message = MonitorMessage.None) }
            when (val result = repository.setEnabled(item.watch.id, !item.watch.enabled)) {
                is ServerResult.Ok -> refresh(initial = false)
                is ServerResult.Failed -> handleWriteFailure(result.status)
                ServerResult.Unreachable -> _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            }
            _state.update { it.copy(busyWatchId = null) }
        }
    }

    fun updateInterval(item: MonitorWatchItem, intervalMinutes: Int) {
        if (!_state.value.canWrite) return
        viewModelScope.launch {
            _state.update { it.copy(busyWatchId = item.watch.id, message = MonitorMessage.None) }
            when (val result = repository.setInterval(item.watch.id, intervalMinutes)) {
                is ServerResult.Ok -> {
                    _state.update { it.copy(message = MonitorMessage.WatchUpdated) }
                    refresh(initial = false)
                }

                is ServerResult.Failed -> handleWriteFailure(result.status)

                ServerResult.Unreachable -> _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            }
            _state.update { it.copy(busyWatchId = null) }
        }
    }

    fun checkNow(item: MonitorWatchItem) {
        if (!_state.value.canWrite) return
        viewModelScope.launch {
            _state.update { it.copy(busyWatchId = item.watch.id, message = MonitorMessage.None) }
            when (val result = repository.checkNow(item.watch.id)) {
                is ServerResult.Ok -> {
                    _state.update { it.copy(message = MonitorMessage.CheckTriggered) }
                    refresh(initial = false)
                }

                is ServerResult.Failed -> handleWriteFailure(result.status)

                ServerResult.Unreachable -> _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            }
            _state.update { it.copy(busyWatchId = null) }
        }
    }

    fun deleteWatch(item: MonitorWatchItem) {
        if (!_state.value.canWrite) return
        viewModelScope.launch {
            _state.update { it.copy(busyWatchId = item.watch.id, message = MonitorMessage.None) }
            when (val result = repository.delete(item.watch.id)) {
                is ServerResult.Ok -> {
                    _state.update { it.copy(message = MonitorMessage.WatchRemoved) }
                    refresh(initial = false)
                }

                is ServerResult.Failed -> handleWriteFailure(result.status)

                ServerResult.Unreachable -> _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            }
            _state.update { it.copy(busyWatchId = null) }
        }
    }

    fun addWatch(rawUrl: String, intervalMinutes: Int = 60) {
        if (!_state.value.canWrite) return
        val url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            _state.update { it.copy(message = MonitorMessage.InvalidUrl) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(adding = true, message = MonitorMessage.None) }
            when (val result = repository.create(url, intervalMinutes)) {
                is ServerResult.Ok -> {
                    _state.update { it.copy(message = MonitorMessage.WatchAdded) }
                    refresh(initial = false)
                }

                is ServerResult.Failed -> handleWriteFailure(result.status)

                ServerResult.Unreachable -> _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            }
            _state.update { it.copy(adding = false) }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = MonitorMessage.None) }
    }

    private fun handleWriteFailure(status: Int?) {
        val authBlocked = status == 401 || status == 403
        _state.update {
            it.copy(
                writeBlockedByServer = it.writeBlockedByServer || authBlocked,
                message = if (authBlocked) MonitorMessage.WebSessionRequired else MonitorMessage.ActionFailed,
            )
        }
    }
}
