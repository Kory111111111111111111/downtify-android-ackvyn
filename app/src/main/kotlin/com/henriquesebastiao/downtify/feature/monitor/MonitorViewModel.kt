package com.henriquesebastiao.downtify.feature.monitor

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.dto.MonitorCreateRequest
import com.henriquesebastiao.downtify.core.network.dto.MonitorPatchRequest
import com.henriquesebastiao.downtify.core.network.dto.MonitorWatchDto
import com.henriquesebastiao.downtify.core.network.dto.MonitorWatchProgressDto
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

data class MonitorWatchItem(
    val watch: MonitorWatchDto,
    val progress: MonitorWatchProgressDto? = null,
)

enum class MonitorMessage {
    None,
    WebSessionRequired,
    LoadFailed,
    ActionFailed,
    InvalidUrl,
    CheckTriggered,
    WatchAdded,
    WatchRemoved,
}

data class MonitorUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val busyWatchId: Int? = null,
    val adding: Boolean = false,
    val watches: List<MonitorWatchItem> = emptyList(),
    val message: MonitorMessage = MonitorMessage.None,
    val readOnlyBanner: Boolean = false,
    val baseUrl: String = "",
)

@HiltViewModel
class MonitorViewModel @Inject constructor(
    private val sessions: SessionStore,
    private val apis: ApiFactory,
) : ViewModel() {
    private val _state = MutableStateFlow(MonitorUiState(baseUrl = sessions.current?.baseUrl.orEmpty()))
    val state: StateFlow<MonitorUiState> = _state.asStateFlow()

    init {
        refresh(initial = true)
    }

    fun refresh(initial: Boolean = false) {
        val session = sessions.current ?: run {
            _state.update { it.copy(loading = false, refreshing = false, message = MonitorMessage.LoadFailed) }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = initial,
                    refreshing = !initial,
                    baseUrl = session.baseUrl,
                    message = if (initial) MonitorMessage.None else it.message,
                )
            }
            try {
                val api = apis.create(session.baseUrl)
                val watches = api.monitorWatches()
                val progressById = runCatching { api.monitorProgress().watches.associateBy { it.id } }
                    .getOrDefault(emptyMap())
                val items = watches.map { MonitorWatchItem(it, progressById[it.id]) }
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        watches = items,
                        message = if (it.message == MonitorMessage.LoadFailed) MonitorMessage.None else it.message,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load monitor watches", e)
                _state.update { it.copy(loading = false, refreshing = false, message = MonitorMessage.LoadFailed) }
            }
        }
    }

    fun toggleEnabled(item: MonitorWatchItem) {
        val session = sessions.current ?: return
        viewModelScope.launch {
            _state.update { it.copy(busyWatchId = item.watch.id, message = MonitorMessage.None) }
            try {
                val api = apis.create(session.baseUrl)
                api.updateMonitorWatch(item.watch.id, MonitorPatchRequest(enabled = !item.watch.enabled))
                refresh(initial = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                handleWriteError(e)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to toggle watch", e)
                _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            } finally {
                _state.update { it.copy(busyWatchId = null) }
            }
        }
    }

    fun checkNow(item: MonitorWatchItem) {
        val session = sessions.current ?: return
        viewModelScope.launch {
            _state.update { it.copy(busyWatchId = item.watch.id, message = MonitorMessage.None) }
            try {
                val api = apis.create(session.baseUrl)
                api.checkMonitorWatch(item.watch.id)
                _state.update { it.copy(message = MonitorMessage.CheckTriggered) }
                refresh(initial = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                handleWriteError(e)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to trigger watch check", e)
                _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            } finally {
                _state.update { it.copy(busyWatchId = null) }
            }
        }
    }

    fun deleteWatch(item: MonitorWatchItem) {
        val session = sessions.current ?: return
        viewModelScope.launch {
            _state.update { it.copy(busyWatchId = item.watch.id, message = MonitorMessage.None) }
            try {
                val api = apis.create(session.baseUrl)
                api.deleteMonitorWatch(item.watch.id)
                _state.update { it.copy(message = MonitorMessage.WatchRemoved) }
                refresh(initial = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                handleWriteError(e)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete watch", e)
                _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            } finally {
                _state.update { it.copy(busyWatchId = null) }
            }
        }
    }

    fun addWatch(rawUrl: String, intervalMinutes: Int = 60) {
        val url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            _state.update { it.copy(message = MonitorMessage.InvalidUrl) }
            return
        }
        val session = sessions.current ?: return
        viewModelScope.launch {
            _state.update { it.copy(adding = true, message = MonitorMessage.None) }
            try {
                val api = apis.create(session.baseUrl)
                api.createMonitorWatch(MonitorCreateRequest(url = url, intervalMinutes = intervalMinutes.coerceAtLeast(1)))
                _state.update { it.copy(message = MonitorMessage.WatchAdded) }
                refresh(initial = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                handleWriteError(e)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to add watch", e)
                _state.update { it.copy(message = MonitorMessage.ActionFailed) }
            } finally {
                _state.update { it.copy(adding = false) }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = MonitorMessage.None) }
    }

    private fun handleWriteError(e: HttpException) {
        val authBlocked = e.code() == 401 || e.code() == 403
        Log.w(TAG, "Monitor write failed with HTTP ${e.code()}")
        _state.update {
            it.copy(
                readOnlyBanner = it.readOnlyBanner || authBlocked,
                message = if (authBlocked) MonitorMessage.WebSessionRequired else MonitorMessage.ActionFailed,
            )
        }
    }

    private companion object {
        const val TAG = "MonitorViewModel"
    }
}
