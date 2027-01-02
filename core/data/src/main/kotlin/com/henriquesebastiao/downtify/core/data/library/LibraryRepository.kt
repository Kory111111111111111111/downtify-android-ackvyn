package com.henriquesebastiao.downtify.core.data.library

import android.util.Log
import android.util.LruCache
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.withTransaction
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.db.LikeEntity
import com.henriquesebastiao.downtify.core.data.db.LyricsOffsetEntity
import com.henriquesebastiao.downtify.core.data.db.PlaylistEntity
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.data.sync.LibraryLocalStore
import com.henriquesebastiao.downtify.core.data.sync.LibraryRemote
import com.henriquesebastiao.downtify.core.data.sync.LibrarySyncer
import com.henriquesebastiao.downtify.core.data.sync.SyncOutcome
import com.henriquesebastiao.downtify.core.model.Lyrics
import com.henriquesebastiao.downtify.core.model.LyricsTiming
import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.DowntifyApi
import com.henriquesebastiao.downtify.core.network.dto.CreatePlaylistRequest
import com.henriquesebastiao.downtify.core.network.dto.LikeRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistFavoriteRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistTracksRequest
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.cacheOwner
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import retrofit2.HttpException

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Syncing : SyncStatus
    data class Failed(val offline: Boolean) : SyncStatus
}

/** The synced library, playlists and likes, and keeping them in step with the server. */
// Server calls here fail soft: any error leaves the local library as it was.
@Suppress("TooGenericExceptionCaught", "TooManyFunctions")
@Singleton
class LibraryRepository @Inject constructor(
    private val db: DowntifyDatabase,
    private val store: LibraryLocalStore,
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    @ApplicationScope scope: CoroutineScope,
    private val prefs: DataStore<Preferences>,
) {
    /** Null until the database was read once. */
    val library: StateFlow<LibrarySnapshot?> = db.tracks().observeAll()
        .distinctUntilChanged()
        .map { rows -> LibrarySnapshot(rows.map { it.toModel() }) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val convertedPlaylists = combine(
        prefs.data.catch { emit(emptyPreferences()) },
        sessions.session.map { it?.cacheOwner }.distinctUntilChanged(),
    ) { preferences, owner ->
        if (owner == null) emptyList() else decodeConversions(preferences[conversionKey(owner)])
    }.distinctUntilChanged()

    val playlists: StateFlow<List<Playlist>> = combine(
        db.playlists().observeAll().distinctUntilChanged(),
        convertedPlaylists,
    ) { rows, conversions ->
        applyConversions(rows.map { it.toModel() }, conversions)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Liked track ids, most recently liked first. */
    val likedIds: StateFlow<List<String>> = db.likes().observeIds()
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val syncStatus: StateFlow<SyncStatus> = status.asStateFlow()
    private val successful = MutableStateFlow(0L)
    val successfulSync: StateFlow<Long> = successful.asStateFlow()
    private val pendingSuggestions = MutableStateFlow<Map<String, List<RemoteSong>>>(emptyMap())
    val allPendingSuggestions: Flow<Map<String, List<RemoteSong>>> = pendingSuggestions.asStateFlow()

    private val lyricsCache = LruCache<String, Lyrics>(LYRICS_CACHE_SIZE)
    private val syncLock = Mutex()
    private val likesLock = Mutex()

    /**
     * Pulls the library feed, then playlists and likes. [refresh] asks the server
     * to rescan its folder now (pull to refresh). Returns false when the server
     * couldn't be reached.
     */
    suspend fun sync(refresh: Boolean = false): Boolean = syncLock.withLock { syncLocked(refresh) }

    private suspend fun syncLocked(refresh: Boolean): Boolean {
        val session = sessions.current ?: return false
        val api = apis.create(session.baseUrl)
        status.value = SyncStatus.Syncing
        return try {
            val outcome = LibrarySyncer(store, remoteFor(api)).sync(session.serverId, refresh)
            if (outcome != SyncOutcome.Unchanged) Log.i(TAG, "Library sync: $outcome")
            refreshPlaylists(api, session.cacheOwner)
            refreshLikes(api, session.cacheOwner)
            successful.value += 1
            status.value = SyncStatus.Idle
            true
        } catch (e: CancellationException) {
            status.value = SyncStatus.Idle
            throw e
        } catch (e: HttpException) {
            Log.w(TAG, "Library sync failed", e)
            status.value = SyncStatus.Failed(offline = false)
            false
        } catch (e: java.io.IOException) {
            Log.w(TAG, "Library sync failed", e)
            status.value = SyncStatus.Failed(offline = true)
            false
        } catch (e: Exception) {
            Log.w(TAG, "Library sync failed", e)
            status.value = SyncStatus.Failed(offline = false)
            false
        }
    }

    suspend fun refreshLikes() {
        val session = sessions.current ?: return
        runCatching { refreshLikes(apis.create(session.baseUrl), session.cacheOwner) }
            .onFailure { if (it is CancellationException) throw it }
    }

    suspend fun setPlaylistFavorite(name: String, favorite: Boolean): Boolean {
        val session = sessions.current ?: return false
        val api = apis.create(session.baseUrl)
        // Optimistically update local DB so the heart icon flips immediately without waiting on network.
        db.playlists().setFavorite(name, favorite)
        return try {
            val response = api.setPlaylistFavorite(PlaylistFavoriteRequest(name, favorite))
            if (sessions.current != session) return false
            db.playlists().setFavorite(name, response.favorite)
            runCatching { refreshPlaylists(api, session.cacheOwner) }
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Could not change a playlist favorite", error)
            if (sessions.current == session) {
                db.playlists().setFavorite(name, !favorite)
            }
            false
        }
    }

    /** Adds [trackId] to an existing manual playlist, or creates it first when [createIfMissing] is true. */
    suspend fun addTrackToPlaylist(name: String, trackId: String, createIfMissing: Boolean = false): Result<Boolean> {
        val session = sessions.current ?: return Result.failure(IllegalStateException("Not paired"))
        val api = apis.create(session.baseUrl)
        return try {
            val exists = playlists.value.any {
                it.name.equals(name, ignoreCase = true) ||
                    it.title.equals(name, ignoreCase = true)
            }
            if (!exists && createIfMissing) {
                api.createPlaylist(CreatePlaylistRequest(name))
            }
            api.editPlaylistTracks(PlaylistTracksRequest(name = name, add = listOf(trackId)))
            runCatching { refreshPlaylists(api, session.cacheOwner) }
            Result.success(true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Could not add track to playlist $name", error)
            Result.failure(error)
        }
    }

    /**
     * Converts a tracked [sourcePlaylist] into an editable manual playlist on the server while
     * preserving [sourcePlaylist] as the tracked source playlist, and maps it locally so the user
     * sees the exact same playlist name.
     */
    suspend fun convertTrackedToEditable(sourcePlaylist: Playlist): Result<String> {
        val session = sessions.current ?: return Result.failure(IllegalStateException("Not paired"))
        val api = apis.create(session.baseUrl)
        val existingNames = db.playlists().observeAll().first().mapTo(mutableSetOf()) { it.name.lowercase() }
        val backendName = uniqueEditableName(sourcePlaylist.name, existingNames)
        return try {
            val created = api.createPlaylist(CreatePlaylistRequest(backendName)).name.ifBlank { backendName }
            if (sourcePlaylist.trackIds.isNotEmpty()) {
                api.editPlaylistTracks(PlaylistTracksRequest(name = created, add = sourcePlaylist.trackIds))
            }
            if (sourcePlaylist.favorite) {
                runCatching { api.setPlaylistFavorite(PlaylistFavoriteRequest(created, true)) }
            }
            saveConversion(
                owner = session.cacheOwner,
                conversion = ConvertedPlaylist(
                    sourceName = sourcePlaylist.name,
                    editableName = created,
                    displayTitle = sourcePlaylist.title,
                ),
            )
            runCatching { refreshPlaylists(api, session.cacheOwner) }
            Result.success(created)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Could not convert playlist ${sourcePlaylist.name} to editable", error)
            Result.failure(error)
        }
    }

    private fun uniqueEditableName(baseName: String, existingLower: Set<String>): String {
        val first = "$baseName (Editable)"
        if (first.lowercase() !in existingLower) return first
        var suffix = 2
        while ("$baseName (Editable $suffix)".lowercase() in existingLower) suffix++
        return "$baseName (Editable $suffix)"
    }

    private suspend fun saveConversion(owner: String, conversion: ConvertedPlaylist) {
        prefs.edit { preferences ->
            val key = conversionKey(owner)
            val current = decodeConversions(preferences[key])
                .filterNot { it.sourceName == conversion.sourceName || it.editableName == conversion.editableName }
            preferences[key] = json.encodeToString(current + conversion)
        }
    }

    private fun applyConversions(list: List<Playlist>, conversions: List<ConvertedPlaylist>): List<Playlist> {
        if (conversions.isEmpty()) return list
        val names = list.mapTo(mutableSetOf()) { it.name }
        val active = conversions.filter { it.sourceName in names && it.editableName in names }
        if (active.isEmpty()) return list
        val hiddenSources = active.mapTo(mutableSetOf()) { it.sourceName }
        val displayByEditable = active.associate { it.editableName to it.displayTitle }
        return list.mapNotNull { playlist ->
            when {
                playlist.name in hiddenSources -> null

                playlist.name in displayByEditable ->
                    playlist.copy(displayName = displayByEditable.getValue(playlist.name))

                else -> playlist
            }
        }
    }

    private fun conversionKey(owner: String) = stringPreferencesKey("converted_playlists_$owner")

    private fun decodeConversions(raw: String?): List<ConvertedPlaylist> = if (raw.isNullOrBlank()) {
        emptyList()
    } else {
        runCatching { json.decodeFromString<List<ConvertedPlaylist>>(raw) }.getOrDefault(emptyList())
    }

    /** Removes [trackId] from a manual playlist. */
    suspend fun removeTrackFromPlaylist(name: String, trackId: String): Result<Boolean> {
        val session = sessions.current ?: return Result.failure(IllegalStateException("Not paired"))
        val api = apis.create(session.baseUrl)
        return try {
            api.editPlaylistTracks(PlaylistTracksRequest(name = name, remove = listOf(trackId)))
            runCatching { refreshPlaylists(api, session.cacheOwner) }
            Result.success(true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Could not remove track $trackId from playlist $name", error)
            Result.failure(error)
        }
    }

    /** Tracks suggested songs currently downloading for [playlistName] so the UI shows them pending. */
    fun markSuggestionPending(playlistName: String, song: RemoteSong) {
        pendingSuggestions.update { all ->
            val current = all[playlistName].orEmpty()
            if (current.any { it.id == song.id }) all else all + (playlistName to (current + song))
        }
    }

    fun clearSuggestionPending(playlistName: String, songId: String) {
        pendingSuggestions.update { all ->
            val current = all[playlistName] ?: return@update all
            val updated = current.filterNot { it.id == songId }
            if (updated.isEmpty()) all - playlistName else all + (playlistName to updated)
        }
    }

    fun observePendingSuggestions(playlistName: String): Flow<List<RemoteSong>> =
        pendingSuggestions.map { it[playlistName].orEmpty() }.distinctUntilChanged()

    fun pendingSuggestionIds(playlistName: String): Set<String> =
        pendingSuggestions.value[playlistName].orEmpty().mapTo(mutableSetOf()) { it.id }

    /** Likes or unlikes [trackId] here at once, then on the server; undone if the server says no. */
    suspend fun setLiked(trackId: String, liked: Boolean): Boolean = likesLock.withLock {
        val session = sessions.current ?: return@withLock false
        val likes = db.likes()
        val previous = likes.byId(trackId)
        if (liked) likes.upsert(listOf(LikeEntity(trackId, (likes.minPosition() ?: 0) - 1))) else likes.delete(trackId)
        try {
            apis.create(session.baseUrl).setLike(LikeRequest(trackId, liked))
            sessions.current?.cacheOwner == session.cacheOwner
        } catch (error: CancellationException) {
            restoreLike(session.cacheOwner, trackId, previous)
            throw error
        } catch (error: Exception) {
            restoreLike(session.cacheOwner, trackId, previous)
            Log.w(TAG, "Could not change the like of $trackId", error)
            false
        }
    }

    private suspend fun restoreLike(owner: String, trackId: String, previous: LikeEntity?) {
        // Restore the actual prior value, not the inverse of an assumed toggle.
        withContext(kotlinx.coroutines.NonCancellable) {
            if (sessions.current?.cacheOwner == owner) {
                if (previous == null) db.likes().delete(trackId) else db.likes().upsert(listOf(previous))
            }
        }
    }

    /**
     * `{synced, plain}` lyrics, cached for the session; [Lyrics.Empty] when
     * there are none or the server can't be reached.
     */
    suspend fun lyrics(trackId: String): Lyrics {
        val session = sessions.current ?: return Lyrics.Empty
        val key = "${session.cacheOwner}:$trackId"
        lyricsCache[key]?.let { return it }
        val api = apis.create(session.baseUrl)
        return try {
            withContext(Dispatchers.Default) { api.lyrics(trackId).toModel() }.also { lyricsCache.put(key, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No lyrics for $trackId", e)
            Lyrics.Empty
        }
    }

    /** How much later than its LRC [trackId]'s synced lyrics run (0 until moved). */
    fun lyricsOffset(trackId: String): Flow<Long> =
        db.lyricsOffsets().observe(trackId).map { it ?: 0L }.distinctUntilChanged()

    /** Moves [trackId]'s lyrics [byMs] later (earlier when negative), within [LyricsTiming.MAX_MS]. */
    suspend fun shiftLyrics(trackId: String, byMs: Long) {
        val offsets = db.lyricsOffsets()
        // Read and write in one transaction, so quick presses add up instead of overwriting each other.
        db.withTransaction {
            val offset = LyricsTiming.clamp((offsets.get(trackId) ?: 0L) + byMs)
            if (offset == 0L) offsets.delete(trackId) else offsets.upsert(LyricsOffsetEntity(trackId, offset))
        }
    }

    /** Puts [trackId]'s lyrics back on their LRC's times. */
    suspend fun resetLyricsOffset(trackId: String) = db.lyricsOffsets().delete(trackId)

    private suspend fun refreshPlaylists(api: DowntifyApi, owner: String) {
        val remote = api.playlists().mapIndexed { index, p ->
            PlaylistEntity(
                p.name,
                p.liked,
                p.cover,
                index,
                p.trackIds,
                p.favorite == true,
                p.displayName,
                p.favorite != null,
            )
        }
        if (sessions.current?.cacheOwner != owner) return
        db.withTransaction {
            if (db.playlists().all() != remote) {
                db.playlists().deleteAll()
                db.playlists().upsert(remote)
            }
        }
    }

    private suspend fun refreshLikes(api: DowntifyApi, owner: String) = likesLock.withLock {
        if (sessions.current?.cacheOwner != owner) return@withLock
        val remote = api.likes().trackIds.mapIndexed { index, id -> LikeEntity(id, index) }
        if (sessions.current?.cacheOwner != owner) return@withLock
        db.withTransaction {
            if (db.likes().all() != remote) {
                db.likes().deleteAll()
                db.likes().upsert(remote)
            }
        }
    }

    private fun remoteFor(api: DowntifyApi) = LibraryRemote { since, refresh ->
        val response = api.library(since, if (refresh) true else null)
        when {
            response.code() == HTTP_NOT_MODIFIED -> null
            response.isSuccessful -> response.body()?.toModel() ?: error("Empty library response")
            else -> throw HttpException(response)
        }
    }

    private companion object {
        const val TAG = "LibraryRepository"
        const val HTTP_NOT_MODIFIED = 304
        const val LYRICS_CACHE_SIZE = 32
        private val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private data class ConvertedPlaylist(val sourceName: String, val editableName: String, val displayTitle: String)
