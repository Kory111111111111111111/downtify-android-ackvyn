package com.henriquesebastiao.downtify.feature.charts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.data.charts.ChartsRepository
import com.henriquesebastiao.downtify.core.model.DiscoverChart
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.player.RemotePlayback
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ChartsTab { Tracks, Albums, Artists, Playlists }

sealed interface ChartsMessage {
    data class Queued(val title: String) : ChartsMessage
    data object NoStream : ChartsMessage
    data object Failed : ChartsMessage
}

data class ChartsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val failed: Boolean = false,
    val tab: ChartsTab = ChartsTab.Tracks,
    val chart: DiscoverChart = DiscoverChart(),
)

@HiltViewModel
class ChartsViewModel @Inject constructor(
    private val charts: ChartsRepository,
    private val catalog: CatalogRepository,
    private val remotePlayback: RemotePlayback,
) : ViewModel() {
    private val _state = MutableStateFlow(ChartsUiState())
    val state: StateFlow<ChartsUiState> = _state.asStateFlow()

    private val _messages = Channel<ChartsMessage>(Channel.BUFFERED)
    val messages: Flow<ChartsMessage> = _messages.receiveAsFlow()

    init {
        load(forceRefresh = false, initial = true)
    }

    fun selectTab(tab: ChartsTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun refresh() {
        load(forceRefresh = true, initial = false)
    }

    fun playTrack(index: Int) {
        val tracks = _state.value.chart.tracks
        if (index !in tracks.indices) return
        viewModelScope.launch {
            val played = remotePlayback.play(tracks, index, PlaybackContext(PlaybackContextType.Songs, "", ""))
            if (!played) {
                _messages.send(ChartsMessage.NoStream)
            }
        }
    }

    fun downloadTrack(song: RemoteSong) {
        viewModelScope.launch {
            when (catalog.download(listOf(song))) {
                is ServerResult.Ok -> _messages.send(ChartsMessage.Queued(song.title))

                is ServerResult.Failed,
                ServerResult.Unreachable,
                -> _messages.send(ChartsMessage.Failed)
            }
        }
    }

    private fun load(forceRefresh: Boolean, initial: Boolean) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = initial && it.chart.isEmpty,
                    refreshing = !initial,
                    failed = false,
                )
            }
            when (val result = charts.load(forceRefresh = forceRefresh)) {
                is ServerResult.Ok -> _state.update {
                    it.copy(loading = false, refreshing = false, failed = false, chart = result.value)
                }

                is ServerResult.Failed,
                ServerResult.Unreachable,
                -> _state.update {
                    it.copy(loading = false, refreshing = false, failed = it.chart.isEmpty)
                }
            }
        }
    }
}
