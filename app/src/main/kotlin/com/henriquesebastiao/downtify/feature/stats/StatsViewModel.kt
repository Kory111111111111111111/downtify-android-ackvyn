package com.henriquesebastiao.downtify.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.data.stats.StatsRepository
import com.henriquesebastiao.downtify.core.model.ListeningStats
import com.henriquesebastiao.downtify.core.model.StatsPeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StatsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val failed: Boolean = false,
    val needsLogin: Boolean = false,
    val signingIn: Boolean = false,
    val loginError: Boolean = false,
    val username: String = "",
    val period: StatsPeriod = StatsPeriod.Month,
    val stats: ListeningStats = ListeningStats(),
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    private val repository: StatsRepository,
    private val server: ServerRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(
        StatsUiState(username = server.session.value?.username.orEmpty()),
    )
    val state: StateFlow<StatsUiState> = _state.asStateFlow()

    init {
        val canRead = server.serverInfo.value?.capabilities?.stats == true || server.webSessionCookie.value != null
        if (canRead) {
            load(period = StatsPeriod.Month, initial = true)
        } else {
            _state.update { it.copy(loading = false, needsLogin = true) }
        }
    }

    fun selectPeriod(period: StatsPeriod) {
        if (period == _state.value.period && !_state.value.failed) return
        load(period = period, initial = false)
    }

    fun refresh() {
        load(period = _state.value.period, initial = false)
    }

    fun signInWebSession(username: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(signingIn = true, loginError = false) }
            val ok = server.signInWebSession(username, password)
            _state.update { it.copy(signingIn = false, loginError = !ok) }
            if (ok) {
                onSuccess()
                load(period = _state.value.period, initial = true)
            }
        }
    }

    fun clearLoginError() {
        _state.update { it.copy(loginError = false) }
    }

    private fun load(period: StatsPeriod, initial: Boolean) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    period = period,
                    loading = initial,
                    refreshing = !initial,
                    failed = false,
                    needsLogin = false,
                )
            }
            when (val result = repository.load(period)) {
                is ServerResult.Ok -> _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        failed = false,
                        needsLogin = false,
                        stats = result.value,
                    )
                }

                is ServerResult.Failed -> {
                    val authBlocked = result.status == 401 || result.status == 403
                    _state.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            failed = !authBlocked,
                            needsLogin = authBlocked,
                        )
                    }
                }

                ServerResult.Unreachable -> _state.update {
                    it.copy(loading = false, refreshing = false, failed = true, needsLogin = false)
                }
            }
        }
    }
}
