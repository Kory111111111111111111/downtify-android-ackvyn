package com.henriquesebastiao.downtify.feature.mixes

import android.database.sqlite.SQLiteException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.mixes.MixSaveRepository
import com.henriquesebastiao.downtify.core.data.mixes.SavedMix
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.data.similar.SimilarRepository
import com.henriquesebastiao.downtify.core.data.stats.StatsRepository
import com.henriquesebastiao.downtify.core.model.MixRecommendations
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.StatsPeriod
import com.henriquesebastiao.downtify.core.network.session.cacheOwner
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MixSeedMode { Liked, Library, Song }
enum class MixProblem { EmptySeeds, EmptyResults, Failed, Partial }

data class MixPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val seeds: List<Pair<String, String>>,
    val coverTrackId: String? = null,
)

data class MixesUiState(
    val mode: MixSeedMode = MixSeedMode.Liked,
    val size: Int = 20,
    val generating: Boolean = false,
    val saving: Boolean = false,
    val songs: List<RemoteSong> = emptyList(),
    val excluded: Set<Int> = emptySet(),
    val problem: MixProblem? = null,
    val supported: Boolean = false,
    val libraryOnly: Boolean = false,
    val saves: List<SavedMix> = emptyList(),
    val presets: List<MixPreset> = emptyList(),
    val presetsLoading: Boolean = false,
    val activePresetId: String? = null,
) {
    val busy: Boolean get() = generating || saving
}

@HiltViewModel
class MixesViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val server: ServerRepository,
    private val similar: SimilarRepository,
    private val saves: MixSaveRepository,
    private val stats: StatsRepository,
) : ViewModel() {
    var name by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set

    private val draft = MutableStateFlow(MixesUiState())
    private var generation: Job? = null
    val state: StateFlow<MixesUiState> = combine(draft, server.serverInfo, saves.saves) { value, info, saved ->
        value.copy(
            supported = info?.capabilities?.playlistEditing == true,
            libraryOnly = info?.libraryOnly == true,
            saves = saved,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MixesUiState())

    init {
        viewModelScope.launch {
            server.session.map { it?.cacheOwner }.distinctUntilChanged().collect {
                generation?.cancel()
                draft.value = MixesUiState()
                name = ""
                artist = ""
                title = ""
                refreshPresets()
            }
        }
        viewModelScope.launch {
            combine(library.library, server.serverInfo) { snapshot, info -> snapshot to info }
                .collect { (snapshot, info) ->
                    val canMix = info?.capabilities?.playlistEditing == true && !info.libraryOnly
                    val needsPresets = draft.value.presets.isEmpty() && !draft.value.presetsLoading
                    if (snapshot != null && canMix && needsPresets) {
                        refreshPresets()
                    }
                }
        }
    }

    fun onNameChange(value: String) {
        name = value.take(100)
    }
    fun onArtistChange(value: String) {
        artist = value
    }
    fun onTitleChange(value: String) {
        title = value
    }
    fun setMode(value: MixSeedMode) {
        draft.value = draft.value.copy(mode = value)
    }
    fun setSize(value: Int) {
        draft.value = draft.value.copy(size = value)
    }

    fun toggle(index: Int) {
        val excluded = draft.value.excluded
        draft.value = draft.value.copy(excluded = if (index in excluded) excluded - index else excluded + index)
    }

    fun refreshPresets() {
        val owner = server.session.value?.cacheOwner ?: return
        val info = server.serverInfo.value
        if (info?.capabilities?.playlistEditing != true || info.libraryOnly) return
        val snapshot = library.library.value ?: return
        if (draft.value.presetsLoading) return
        draft.value = draft.value.copy(presetsLoading = true)
        viewModelScope.launch {
            try {
                val statsResult = (stats.load(StatsPeriod.Month) as? ServerResult.Ok)?.value
                if (server.session.value?.cacheOwner != owner) return@launch
                val built = buildPresets(snapshot.tracks, library.likedIds.value, statsResult)
                draft.value = draft.value.copy(presets = built, presetsLoading = false)
            } finally {
                if (server.session.value?.cacheOwner == owner) {
                    draft.value = draft.value.copy(presetsLoading = false)
                }
            }
        }
    }

    fun generatePreset(preset: MixPreset) {
        if (draft.value.busy || !state.value.supported || state.value.libraryOnly) return
        runGeneration(preset.seeds, defaultName = preset.title, presetId = preset.id)
    }

    fun generate() {
        if (draft.value.busy || !state.value.supported || state.value.libraryOnly) return
        val value = draft.value
        val tracks = library.library.value?.tracks.orEmpty()
        val seeds = when (value.mode) {
            MixSeedMode.Song -> listOf(artist.trim() to title.trim()).filter {
                it.first.isNotBlank() &&
                    it.second.isNotBlank()
            }

            else -> tracks.filter { value.mode != MixSeedMode.Liked || it.id in library.likedIds.value }
                .shuffled().distinctBy { it.displayArtist }
                .take(MixRecommendations.MAX_SEEDS).map { it.displayArtist to it.displayTitle }
        }
        val defaultName = when (value.mode) {
            MixSeedMode.Song -> "${artist.trim()} Mix"
            MixSeedMode.Liked -> "Liked Mix"
            MixSeedMode.Library -> "Library Mix"
        }
        runGeneration(seeds, defaultName = defaultName, presetId = null)
    }

    private fun runGeneration(seeds: List<Pair<String, String>>, defaultName: String, presetId: String?) {
        val owner = server.session.value?.cacheOwner ?: return
        val value = draft.value
        if (seeds.isEmpty()) {
            draft.value = value.copy(problem = MixProblem.EmptySeeds)
            return
        }
        if (name.isBlank() || presetId != null) {
            name = defaultName.take(100)
        }
        draft.value = value.copy(generating = true, problem = null, activePresetId = presetId)
        generation = viewModelScope.launch {
            try {
                val pages = seeds.map { (artist, title) -> similar.similar(artist, title) }
                if (server.session.value?.cacheOwner != owner) return@launch
                val songs = MixRecommendations.select(
                    pages.filterIsInstance<ServerResult.Ok<List<RemoteSong>>>()
                        .map { it.value },
                    value.size,
                )
                draft.value = draft.value.copy(
                    generating = false,
                    songs = songs,
                    excluded = emptySet(),
                    problem = when {
                        pages.none { it is ServerResult.Ok } -> MixProblem.Failed
                        songs.isEmpty() -> MixProblem.EmptyResults
                        pages.any { it !is ServerResult.Ok } -> MixProblem.Partial
                        else -> null
                    },
                )
            } finally {
                if (server.session.value?.cacheOwner == owner) draft.value = draft.value.copy(generating = false)
            }
        }
    }

    private fun buildPresets(
        tracks: List<com.henriquesebastiao.downtify.core.model.Track>,
        likedIds: List<String>,
        stats: com.henriquesebastiao.downtify.core.model.ListeningStats?,
    ): List<MixPreset> {
        if (tracks.isEmpty()) return emptyList()
        val presets = mutableListOf<MixPreset>()
        val byLowerTitleArtist = tracks.associateBy {
            "${it.displayTitle.lowercase()}\u0000${it.displayArtist.lowercase()}"
        }

        val topTrackSeeds = stats?.topTracks.orEmpty()
            .shuffled()
            .mapNotNull { item ->
                val artist = item.subtitle.trim()
                if (artist.isBlank() || item.name.isBlank()) null else artist to item.name
            }
            .distinctBy { it.first.lowercase() }
            .take(MixRecommendations.MAX_SEEDS)
        if (topTrackSeeds.isNotEmpty()) {
            val cover = topTrackSeeds.firstNotNullOfOrNull { (a, t) ->
                byLowerTitleArtist["${t.lowercase()}\u0000${a.lowercase()}"]?.id
            }
            presets += MixPreset(
                id = "heavy-rotation",
                title = "Heavy Rotation",
                subtitle = "From tracks you play most",
                seeds = topTrackSeeds,
                coverTrackId = cover,
            )
        }

        val topArtist = stats?.topArtists.orEmpty().shuffled().firstOrNull()?.name?.trim().orEmpty()
        if (topArtist.isNotBlank()) {
            val artistTracks = tracks.filter { it.displayArtist.equals(topArtist, ignoreCase = true) }.shuffled()
            val seeds = artistTracks.take(MixRecommendations.MAX_SEEDS)
                .map { it.displayArtist to it.displayTitle }
                .filter { it.second.isNotBlank() }
            if (seeds.isNotEmpty()) {
                presets += MixPreset(
                    id = "artist-$topArtist",
                    title = "$topArtist Mix",
                    subtitle = "Inspired by $topArtist",
                    seeds = seeds,
                    coverTrackId = artistTracks.firstOrNull { it.hasCover }?.id,
                )
            }
        }

        val likedTracks = tracks.filter { it.id in likedIds }.shuffled()
        if (likedTracks.isNotEmpty()) {
            presets += MixPreset(
                id = "liked-similar",
                title = "Liked & Similar",
                subtitle = "Based on songs you've liked",
                seeds = likedTracks.distinctBy { it.displayArtist }
                    .take(MixRecommendations.MAX_SEEDS)
                    .map { it.displayArtist to it.displayTitle },
                coverTrackId = likedTracks.firstOrNull { it.hasCover }?.id,
            )
        }

        val discoveryTracks = tracks.shuffled()
        presets += MixPreset(
            id = "library-discovery",
            title = "Library Discovery",
            subtitle = "Fresh picks from your library",
            seeds = discoveryTracks.distinctBy { it.displayArtist }
                .take(MixRecommendations.MAX_SEEDS)
                .map { it.displayArtist to it.displayTitle },
            coverTrackId = discoveryTracks.firstOrNull { it.hasCover }?.id,
        )
        return presets
    }

    fun save() {
        val value = draft.value
        val selected = value.songs.filterIndexed { index, _ -> index !in value.excluded }
        if (value.busy || name.isBlank() || selected.isEmpty()) return
        if (!state.value.supported || state.value.libraryOnly) return
        val owner = server.session.value?.cacheOwner ?: return
        val playlistName = name
        draft.value = value.copy(saving = true)
        viewModelScope.launch {
            try {
                saves.save(owner, playlistName, selected)
                if (server.session.value?.cacheOwner == owner) {
                    // Keep the reviewed selection available, especially if creating the server
                    // playlist later fails because its name was taken. A new name is required.
                    draft.value = draft.value.copy(problem = null)
                    name = ""
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: SQLiteException) {
                if (server.session.value?.cacheOwner ==
                    owner
                ) {
                    draft.value = draft.value.copy(problem = MixProblem.Failed)
                }
            } catch (_: IllegalStateException) {
                if (server.session.value?.cacheOwner ==
                    owner
                ) {
                    draft.value = draft.value.copy(problem = MixProblem.Failed)
                }
            } finally {
                if (server.session.value?.cacheOwner == owner) draft.value = draft.value.copy(saving = false)
            }
        }
    }

    fun retry(id: String) {
        updateSave { saves.retry(id) }
    }
    fun forget(id: String) {
        updateSave { saves.forget(id) }
    }

    private fun updateSave(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: SQLiteException) {
                draft.value = draft.value.copy(problem = MixProblem.Failed)
            } catch (_: IllegalStateException) {
                draft.value = draft.value.copy(problem = MixProblem.Failed)
            }
        }
    }
}
