package com.henriquesebastiao.downtify.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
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
    val period: StatsPeriod = StatsPeriod.Month,
    val stats: ListeningStats = ListeningStats(),
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    private val repository: StatsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(StatsUiState())
    val state: StateFlow<StatsUiState> = _state.asStateFlow()

    init {
        load(period = StatsPeriod.Month, initial = true)
    }

    fun selectPeriod(period: StatsPeriod) {
        if (period == _state.value.period && !_state.value.failed) return
        load(period = period, initial = false)
    }

    fun refresh() {
        load(period = _state.value.period, initial = false)
    }

    private fun load(period: StatsPeriod, initial: Boolean) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    period = period,
                    loading = initial,
                    refreshing = !initial,
                    failed = false,
                )
            }
            when (val result = repository.load(period)) {
                is ServerResult.Ok -> _state.update {
                    it.copy(loading = false, refreshing = false, failed = false, stats = result.value)
                }

                is ServerResult.Failed,
                ServerResult.Unreachable,
                -> _state.update {
                    it.copy(loading = false, refreshing = false, failed = true)
                }
            }
        }
    }
}
