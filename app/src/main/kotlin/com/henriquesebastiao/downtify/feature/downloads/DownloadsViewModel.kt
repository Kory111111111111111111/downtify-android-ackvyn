package com.henriquesebastiao.downtify.feature.downloads

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.catalog.ServerQueueRepository
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.mixes.MixSaveRepository
import com.henriquesebastiao.downtify.core.data.mixes.SavedMix
import com.henriquesebastiao.downtify.core.data.offline.DownloadActivity
import com.henriquesebastiao.downtify.core.data.offline.DownloadStopReason
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.model.OfflineProgress
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.ServerJob
import com.henriquesebastiao.downtify.core.model.ServerJobStatus
import com.henriquesebastiao.downtify.core.model.ServerQueueSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A kept collection as the Downloads list shows it. */
data class DownloadItem(
    val type: PlaybackContextType,
    val refId: String,
    /** Blank for Liked songs: the screen names it. */
    val title: String,
    val coverTrackId: String?,
    val progress: OfflineProgress,
)

enum class DownloadsTab { Phone, Server }

data class PendingPlaylistAddItem(val playlistName: String, val playlistTitle: String, val song: RemoteSong)

data class DownloadsUiState(
    val loading: Boolean = true,
    val tab: DownloadsTab = DownloadsTab.Phone,
    val usedBytes: Long = 0,
    val limitBytes: Long = 0,
    val freeBytes: Long = 0,
    val songCount: Int = 0,
    val keepLiked: Boolean = false,
    val wifiOnly: Boolean = true,
    val activity: DownloadActivity = DownloadActivity.Idle,
    val stopReason: DownloadStopReason = DownloadStopReason.None,
    val items: List<DownloadItem> = emptyList(),
    /** The server's download queue: what's downloading first, then waiting, failed and done. */
    val serverJobs: List<ServerJob> = emptyList(),
    val serverSummary: ServerQueueSummary = ServerQueueSummary(0, "", 0, 0),
    val mixSaves: List<SavedMix> = emptyList(),
    val pendingPlaylistAdds: List<PendingPlaylistAddItem> = emptyList(),
) {
    val activeAppTasks: Int get() = mixSaves.count { it.state.error == null } + pendingPlaylistAdds.size
    val failedAppTasks: Int get() = mixSaves.count { it.state.error != null }
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val offline: OfflineRepository,
    private val queue: ServerQueueRepository,
    private val library: LibraryRepository,
    private val mixSaveRepo: MixSaveRepository,
) : ViewModel() {
    private val tab = savedState.getStateFlow(KEY_TAB, DownloadsTab.Phone.name)

    private val appTasks = combine(
        mixSaveRepo.saves,
        library.allPendingSuggestions,
        library.playlists,
    ) { saves, pendingByPlaylist, playlists ->
        val titleByName = playlists.associate { it.name to it.title }
        val activeMixes = saves.filter { !it.state.complete }
        val pendingAdds = pendingByPlaylist.flatMap { (name, songs) ->
            val title = titleByName[name] ?: name
            songs.map { song -> PendingPlaylistAddItem(name, title, song) }
        }
        activeMixes to pendingAdds
    }

    val uiState: StateFlow<DownloadsUiState> = combine(
        combine(
            offline.state.filterNotNull(),
            offline.activity.onStart { emit(DownloadActivity.Idle) },
            offline.stopReason,
        ) { state, activity, stopReason -> Triple(state, activity, stopReason) },
        queue.jobs,
        tab,
        appTasks,
    ) { (state, activity, stopReason), jobs, tab, (activeMixes, pendingAdds) ->
        DownloadsUiState(
            loading = false,
            tab = DownloadsTab.entries.firstOrNull { it.name == tab } ?: DownloadsTab.Phone,
            serverJobs = jobs.values.sortedBy { STATUS_ORDER.indexOf(it.status) },
            serverSummary = ServerQueueSummary.of(jobs.values.toList()),
            mixSaves = activeMixes,
            pendingPlaylistAdds = pendingAdds,
            usedBytes = state.usedBytes + offline.partialBytes(),
            limitBytes = state.limitBytes,
            freeBytes = offline.freeBytes(),
            songCount = state.files.size,
            keepLiked = state.isKept(PlaybackContextType.Liked, ""),
            wifiOnly = state.wifiOnly,
            activity = activity,
            stopReason = stopReason,
            // Newest first, like the design; downloads still go oldest first.
            items = state.collections.asReversed().map {
                DownloadItem(it.collection.type, it.collection.refId, it.title, it.coverTrackId, it.progress)
            },
        )
    }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DownloadsUiState())

    init {
        viewModelScope.launch { queue.refresh() }
    }

    fun selectTab(value: DownloadsTab) {
        savedState[KEY_TAB] = value.name
        if (value == DownloadsTab.Server) viewModelScope.launch { queue.refresh() }
    }

    fun retryMixSave(id: String) {
        viewModelScope.launch { mixSaveRepo.retry(id) }
    }

    fun dismissMixSave(id: String) {
        viewModelScope.launch { mixSaveRepo.forget(id) }
    }

    fun setKeepLiked(keep: Boolean) {
        viewModelScope.launch { offline.setKept(PlaybackContextType.Liked, "", keep) }
    }

    fun remove(item: DownloadItem) {
        viewModelScope.launch { offline.setKept(item.type, item.refId, keep = false) }
    }

    fun retry() {
        offline.retryDownloads()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val KEY_TAB = "tab"
        val STATUS_ORDER = listOf(
            ServerJobStatus.Downloading,
            ServerJobStatus.Queued,
            ServerJobStatus.Error,
            ServerJobStatus.Done,
        )
    }
}
