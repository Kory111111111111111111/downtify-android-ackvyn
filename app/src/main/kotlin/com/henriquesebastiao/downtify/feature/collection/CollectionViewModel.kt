package com.henriquesebastiao.downtify.feature.collection

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.data.catalog.ServerQueueRepository
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.monitor.MonitorRepository
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.data.similar.SimilarRepository
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.ServerJobStatus
import com.henriquesebastiao.downtify.core.model.StreamVideo
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.network.session.cacheOwner
import com.henriquesebastiao.downtify.core.player.PlayerController
import com.henriquesebastiao.downtify.core.player.RemotePlayback
import com.henriquesebastiao.downtify.ui.common.LoadError
import com.henriquesebastiao.downtify.ui.common.loadError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CollectionKind { Album, Playlist, Liked }

data class CollectionUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val kind: CollectionKind = CollectionKind.Album,
    val title: String = "",
    val artist: String = "",
    val artistId: String = "",
    val year: String = "",
    val tracks: List<Track> = emptyList(),
    val coverTrackId: String? = null,
    /** For a playlist with its own cover on the server. */
    val playlist: Playlist? = null,
    val currentTrackId: String? = null,
    val isPlaying: Boolean = false,
    /** This album/playlist is what's loaded in the player. */
    val isCurrentContext: Boolean = false,
    val likedIds: Set<String> = emptySet(),
    val offline: CollectionOffline = CollectionOffline(),
    val favoriteBusy: Boolean = false,
    val favoriteError: Boolean = false,
    val isTracked: Boolean = false,
    val isEditable: Boolean = false,
    val canDuplicateEditable: Boolean = false,
    val duplicating: Boolean = false,
    val pendingTracks: List<RemoteSong> = emptyList(),
    val suggestions: List<RemoteSong> = emptyList(),
    val suggestionsLoading: Boolean = false,
    val suggestionsError: LoadError? = null,
    val addingSuggestionIds: Set<String> = emptySet(),
    val playingStreamId: String? = null,
) {
    val durationSeconds: Double get() = tracks.sumOf { it.duration }
}

/** Whether this collection is kept on the phone, and how far its download got. */
data class CollectionOffline(
    val kept: Boolean = false,
    val downloaded: Int = 0,
    val total: Int = 0,
    val allDownloaded: Boolean = false,
    /** Tracks of this collection with a copy on the phone (kept here or by another collection). */
    val downloadedIds: Set<String> = emptySet(),
) {
    val isComplete: Boolean get() = (kept && total > 0 && downloaded == total) || allDownloaded
}

sealed interface CollectionEvent {
    data class Duplicated(val playlistName: String) : CollectionEvent
    data object DuplicateFailed : CollectionEvent
    data object RemoveTrackFailed : CollectionEvent
    data class SuggestionAdded(val playlistName: String) : CollectionEvent
    data class SuggestionQueued(val playlistName: String) : CollectionEvent
    data object SuggestionFailed : CollectionEvent
    data object NoStream : CollectionEvent
}

private data class PlaylistExtrasState(
    val favoriteOverride: Boolean? = null,
    val trackedNames: Set<String>? = null,
    val duplicating: Boolean = false,
    val suggestions: List<RemoteSong> = emptyList(),
    val suggestionsLoading: Boolean = false,
    val suggestionsError: LoadError? = null,
    val addingSuggestionIds: Set<String> = emptySet(),
    val removingTrackIds: Set<String> = emptySet(),
)

/** An album, a playlist or Liked songs: a header and its tracks. */
@Suppress("TooManyFunctions", "LongParameterList")
@HiltViewModel
class CollectionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val library: LibraryRepository,
    private val player: PlayerController,
    private val offline: OfflineRepository,
    private val monitor: MonitorRepository,
    private val similar: SimilarRepository,
    private val catalog: CatalogRepository,
    private val queue: ServerQueueRepository,
    private val remotePlayback: RemotePlayback,
    private val server: ServerRepository,
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {
    private val albumId: String? = savedState["albumId"]
    private val playlistName: String? = savedState["name"]
    private val kind = when {
        albumId != null -> CollectionKind.Album
        playlistName != null -> CollectionKind.Playlist
        else -> CollectionKind.Liked
    }

    private val contextType = when (kind) {
        CollectionKind.Album -> PlaybackContextType.Album
        CollectionKind.Playlist -> PlaybackContextType.Playlist
        CollectionKind.Liked -> PlaybackContextType.Liked
    }

    private val refId: String = albumId ?: playlistName.orEmpty()
    private val mutableFavoriteBusy = MutableStateFlow(false)
    val favoriteBusy = mutableFavoriteBusy.asStateFlow()
    private val mutableFavoriteError = MutableStateFlow(false)
    val favoriteError = mutableFavoriteError.asStateFlow()

    private val extras = MutableStateFlow(PlaylistExtrasState())
    private val eventChannel = Channel<CollectionEvent>(Channel.BUFFERED)
    val events: Flow<CollectionEvent> = eventChannel.receiveAsFlow()

    private var suggestionSeedOffset = 0
    private var initialSuggestionsLoaded = false

    private val baseUiState = combine(
        library.library,
        library.playlists,
        library.likedIds,
        player.nowPlaying,
        offline.state,
    ) { snapshot, playlists, liked, playing, offlineState ->
        if (snapshot == null) return@combine CollectionUiState(kind = kind)
        val base = CollectionUiState(
            loading = false,
            kind = kind,
            currentTrackId = playing.trackId,
            isPlaying = playing.isPlaying,
            likedIds = liked.toSet(),
            playingStreamId = playing.streamVideoId,
        )
        val state = when (kind) {
            CollectionKind.Album -> snapshot.albumsById[albumId]?.let { album ->
                base.copy(
                    title = album.title,
                    artist = album.artist,
                    artistId = album.artistId,
                    year = album.year,
                    tracks = album.tracks,
                    coverTrackId = album.coverTrackId,
                )
            }

            CollectionKind.Playlist -> playlists.firstOrNull { it.name == playlistName }?.let { p ->
                val tracks = snapshot.tracks(p.trackIds)
                base.copy(
                    title = p.title,
                    tracks = tracks,
                    playlist = p,
                    coverTrackId = tracks.firstOrNull { it.hasCover }?.id,
                )
            }

            CollectionKind.Liked -> {
                val tracks = snapshot.tracks(liked)
                base.copy(tracks = tracks, coverTrackId = tracks.firstOrNull { it.hasCover }?.id)
            }
        } ?: base.copy(notFound = true)
        val kept = offlineState?.kept(contextType, refId)
        val downloadedIds = offlineState?.files?.keys?.let { ids ->
            state.tracks.map { it.id }.filterTo(mutableSetOf()) { it in ids }
        } ?: emptySet()
        val allDownloaded = state.tracks.isNotEmpty() && downloadedIds.size == state.tracks.size
        state.copy(
            isCurrentContext = playing.context == context(state.title),
            offline = CollectionOffline(
                kept = kept != null,
                downloaded = kept?.progress?.downloaded ?: 0,
                total = kept?.progress?.total ?: 0,
                allDownloaded = allDownloaded,
                downloadedIds = downloadedIds,
            ),
        )
    }

    val uiState: StateFlow<CollectionUiState> = combine(
        baseUiState,
        extras,
        server.serverInfo,
        library.observePendingSuggestions(playlistName.orEmpty()),
    ) { state, extra, info, pending ->
        val playlist = state.playlist?.let { p ->
            extra.favoriteOverride?.let { p.copy(favorite = it) } ?: p
        }
        val canEdit = info?.capabilities?.playlistEditing == true &&
            kind == CollectionKind.Playlist &&
            playlist != null &&
            !playlist.liked
        val trackedNames = extra.trackedNames
        val isTracked = canEdit && trackedNames != null &&
            playlist.name.trim().lowercase() in trackedNames
        val isEditable = canEdit && trackedNames != null && !isTracked
        val visibleTracks = if (extra.removingTrackIds.isEmpty()) {
            state.tracks
        } else {
            state.tracks.filterNot { it.id in extra.removingTrackIds }
        }
        val existingKeys = visibleTracks.mapTo(mutableSetOf()) { songKey(it.displayTitle, it.displayArtist) }
        val visiblePending = if (isEditable) {
            pending.filterNot { songKey(it.title, it.artist) in existingKeys }
        } else {
            emptyList()
        }
        state.copy(
            tracks = visibleTracks,
            playlist = playlist,
            isTracked = isTracked,
            isEditable = isEditable,
            canDuplicateEditable = canEdit,
            duplicating = extra.duplicating,
            pendingTracks = visiblePending,
            suggestions = extra.suggestions,
            suggestionsLoading = extra.suggestionsLoading,
            suggestionsError = extra.suggestionsError,
            addingSuggestionIds = extra.addingSuggestionIds,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CollectionUiState(kind = kind))

    init {
        if (kind == CollectionKind.Playlist) {
            viewModelScope.launch { loadTrackedStatus() }
            viewModelScope.launch {
                library.successfulSync.collect {
                    if (extras.value.trackedNames == null) loadTrackedStatus()
                }
            }
            viewModelScope.launch {
                uiState
                    .map { it.isEditable to it.tracks.isNotEmpty() }
                    .distinctUntilChanged()
                    .collect { (editable, hasTracks) ->
                        if (editable && hasTracks && !initialSuggestionsLoaded) {
                            initialSuggestionsLoaded = true
                            refreshSuggestions()
                        }
                    }
            }
        }
    }

    private suspend fun loadTrackedStatus() {
        repeat(TRACKED_RETRY_COUNT) { attempt ->
            when (val watches = monitor.watches()) {
                is ServerResult.Ok -> {
                    val names = watches.value.mapTo(mutableSetOf()) { it.watch.name.trim().lowercase() }
                    extras.update { it.copy(trackedNames = names) }
                    return
                }

                else -> if (attempt == 0) delay(TRACKED_RETRY_DELAY_MS)
            }
        }
    }

    fun play(index: Int, shuffle: Boolean = false) {
        val state = uiState.value
        player.play(state.tracks, index, context(state.title), shuffle)
    }

    /** The big play button: pause/resume when this is what's playing, else play from the top. */
    fun playOrPause() {
        if (uiState.value.isCurrentContext) player.togglePlayPause() else play(0)
    }

    fun shuffle() = play(0, shuffle = true)

    fun addToQueue(track: Track) = player.addToQueue(track)

    fun toggleLike(track: Track) {
        viewModelScope.launch { library.setLiked(track.id, track.id !in uiState.value.likedIds) }
    }

    fun toggleFavorite() {
        val playlist = uiState.value.playlist ?: return
        if (!playlist.favoriteSupported || mutableFavoriteBusy.value) return
        val target = !(extras.value.favoriteOverride ?: playlist.favorite)
        extras.update { it.copy(favoriteOverride = target) }
        mutableFavoriteBusy.value = true
        mutableFavoriteError.value = false
        viewModelScope.launch {
            try {
                if (!library.setPlaylistFavorite(playlist.name, target)) {
                    mutableFavoriteError.value = true
                }
            } finally {
                extras.update { it.copy(favoriteOverride = null) }
                mutableFavoriteBusy.value = false
            }
        }
    }

    /** Keeps this collection on the phone, or removes its copies. */
    fun toggleOffline() {
        val keep = !uiState.value.offline.kept
        viewModelScope.launch { offline.setKept(contextType, refId, keep) }
    }

    fun makeEditable() {
        val state = uiState.value
        val playlist = state.playlist ?: return
        if (extras.value.duplicating) return
        val wasKept = state.offline.kept
        extras.update { it.copy(duplicating = true) }
        viewModelScope.launch {
            try {
                val result = library.convertTrackedToEditable(playlist)
                result.onSuccess { created ->
                    if (wasKept) {
                        offline.setKept(PlaybackContextType.Playlist, created, true)
                        offline.setKept(PlaybackContextType.Playlist, playlist.name, false)
                    }
                    eventChannel.send(CollectionEvent.Duplicated(created))
                }.onFailure {
                    eventChannel.send(CollectionEvent.DuplicateFailed)
                }
            } finally {
                extras.update { it.copy(duplicating = false) }
            }
        }
    }

    fun removeFromPlaylist(track: Track) {
        val playlist = uiState.value.playlist ?: return
        if (!uiState.value.isEditable || track.id in extras.value.removingTrackIds) return
        extras.update { it.copy(removingTrackIds = it.removingTrackIds + track.id) }
        viewModelScope.launch {
            try {
                if (library.removeTrackFromPlaylist(playlist.name, track.id).isFailure) {
                    eventChannel.send(CollectionEvent.RemoveTrackFailed)
                }
            } finally {
                extras.update { it.copy(removingTrackIds = it.removingTrackIds - track.id) }
            }
        }
    }

    fun refreshSuggestions() {
        val tracks = uiState.value.tracks
        if (tracks.isEmpty() || extras.value.suggestionsLoading) return
        viewModelScope.launch {
            extras.update { it.copy(suggestionsLoading = true, suggestionsError = null) }
            val seeds = pickSeeds(tracks)
            val existingKeys = tracks.mapTo(mutableSetOf()) { songKey(it.displayTitle, it.displayArtist) }
            val queuedIds = queue.jobs.value.values
                .filter { it.status != ServerJobStatus.Error }
                .mapTo(mutableSetOf()) { it.songId }
            val excludedIds = tracks.mapTo(mutableSetOf()) { it.id } +
                library.pendingSuggestionIds(playlistName.orEmpty()) +
                queuedIds
            val collected = LinkedHashMap<String, RemoteSong>()
            var lastError: LoadError? = null
            for (seed in seeds) {
                when (val result = similar.similar(seed.displayArtist, seed.displayTitle)) {
                    is ServerResult.Ok -> collectSuggestions(result.value, excludedIds, existingKeys, collected)
                    else -> lastError = result.loadError()
                }
                if (collected.size >= SUGGESTION_LIMIT) break
            }
            extras.update {
                it.copy(
                    suggestionsLoading = false,
                    suggestions = collected.values.toList(),
                    suggestionsError = if (collected.isEmpty()) lastError else null,
                )
            }
        }
    }

    private fun collectSuggestions(
        songs: List<RemoteSong>,
        excludedIds: Set<String>,
        existingKeys: Set<String>,
        collected: MutableMap<String, RemoteSong>,
    ) {
        val snapshot = library.library.value
        for (song in songs) {
            if (collected.size >= SUGGESTION_LIMIT) break
            val key = songKey(song.title, song.artist)
            val matchedId = snapshot?.findSong(song)?.id
            val isNew = key !in existingKeys && key !in collected
            if (isNew && song.id !in excludedIds && matchedId !in excludedIds) {
                collected[key] = song
            }
        }
    }

    fun playSuggestion(song: RemoteSong) {
        val currentSuggestions = extras.value.suggestions
        val playing = uiState.value.playingStreamId
        if (playing != null && StreamVideo.videoIdOf(song) == playing && uiState.value.isPlaying) {
            player.pause()
            return
        }
        val at = currentSuggestions.indexOf(song).coerceAtLeast(0)
        viewModelScope.launch {
            val played = remotePlayback.play(currentSuggestions, at, context(uiState.value.title))
            if (!played) eventChannel.send(CollectionEvent.NoStream)
        }
    }

    fun addSuggestion(song: RemoteSong) {
        val playlist = uiState.value.playlist ?: return
        if (!uiState.value.isEditable || song.id in extras.value.addingSuggestionIds) return
        extras.update { it.copy(addingSuggestionIds = it.addingSuggestionIds + song.id) }
        viewModelScope.launch {
            try {
                val existing = library.library.value?.findSong(song)
                if (existing != null) {
                    appendSuggestedTrack(playlist.name, playlist.title, song, existing.id)
                    return@launch
                }
                when (catalog.download(listOf(song))) {
                    is ServerResult.Ok -> {
                        val owner = server.session.value?.cacheOwner
                        library.markSuggestionPending(playlist.name, song)
                        extras.update { state ->
                            state.copy(suggestions = state.suggestions.filterNot { it.id == song.id })
                        }
                        eventChannel.send(CollectionEvent.SuggestionQueued(playlist.title))
                        appScope.launch { awaitDownloadAndAppend(owner, playlist.name, song) }
                    }

                    else -> eventChannel.send(CollectionEvent.SuggestionFailed)
                }
            } finally {
                extras.update { it.copy(addingSuggestionIds = it.addingSuggestionIds - song.id) }
            }
        }
    }

    private suspend fun awaitDownloadAndAppend(owner: String?, playlistName: String, song: RemoteSong) {
        try {
            repeat(DOWNLOAD_POLL_PASSES) { pass ->
                delay(DOWNLOAD_POLL_MS)
                if (server.session.value?.cacheOwner != owner) return
                val job = queue.jobs.value[song.id]
                if (job?.status == ServerJobStatus.Error) return
                val readyToCheck = job?.status == ServerJobStatus.Done || (job == null && pass >= MIN_UNSEEN_PASSES)
                if (readyToCheck) {
                    library.sync()
                    if (server.session.value?.cacheOwner != owner) return
                    val landed = library.library.value?.findSong(song)
                    if (landed != null) {
                        library.addTrackToPlaylist(playlistName, landed.id)
                        return
                    }
                }
            }
        } finally {
            library.clearSuggestionPending(playlistName, song.id)
        }
    }

    private suspend fun appendSuggestedTrack(
        playlistName: String,
        playlistTitle: String,
        song: RemoteSong,
        trackId: String,
    ) {
        if (library.addTrackToPlaylist(playlistName, trackId).isSuccess) {
            extras.update { state -> state.copy(suggestions = state.suggestions.filterNot { it.id == song.id }) }
            eventChannel.send(CollectionEvent.SuggestionAdded(playlistTitle))
        } else {
            eventChannel.send(CollectionEvent.SuggestionFailed)
        }
    }

    private fun pickSeeds(tracks: List<Track>): List<Track> {
        val count = minOf(SEED_COUNT, tracks.size)
        val step = (tracks.size / count).coerceAtLeast(1)
        val seeds = (0 until count).map { idx ->
            tracks[(suggestionSeedOffset + idx * step) % tracks.size]
        }.distinctBy { it.id }
        suggestionSeedOffset = (suggestionSeedOffset + 1) % tracks.size
        return seeds
    }

    private fun songKey(title: String, artist: String): String =
        "${title.trim().lowercase()}\u0000${artist.trim().lowercase()}"

    private fun context(title: String) = when (kind) {
        CollectionKind.Album -> PlaybackContext(PlaybackContextType.Album, albumId.orEmpty(), title)
        CollectionKind.Playlist -> PlaybackContext(PlaybackContextType.Playlist, playlistName.orEmpty(), title)
        CollectionKind.Liked -> PlaybackContext(PlaybackContextType.Liked, "", title)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val SEED_COUNT = 3
        const val SUGGESTION_LIMIT = 10
        const val DOWNLOAD_POLL_PASSES = 30
        const val DOWNLOAD_POLL_MS = 3_000L
        const val MIN_UNSEEN_PASSES = 3
        const val TRACKED_RETRY_COUNT = 2
        const val TRACKED_RETRY_DELAY_MS = 1_500L
    }
}
