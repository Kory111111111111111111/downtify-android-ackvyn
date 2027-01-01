package com.henriquesebastiao.downtify.core.data.mixes

import kotlinx.serialization.Serializable

/** Persist intent before network side effects; each successful append is safe to repeat. */
@Serializable
data class MixSaveState(
    val name: String,
    val songs: List<String>,
    val playlist: String? = null,
    val queued: Boolean = false,
    val added: Set<Int> = emptySet(),
    val error: MixSaveError? = null,
    val complete: Boolean = false,
    val retryToken: String? = null,
) {
    internal fun forRetry(token: String): MixSaveState =
        if (retryToken == token) this else copy(error = null, queued = false, retryToken = token)
}

@Serializable
enum class MixSaveError { NameTaken, Unsupported, Permission, Download, Unavailable, MissingPlaylist }

data class SavedMix(val id: String, val state: MixSaveState)

/** The engine is independent of Android scheduling and storage, so crash/retry paths are testable. */
internal interface MixSaveGateway {
    suspend fun create(name: String): String
    suspend fun lookup(songs: List<String>): Map<Int, String>
    suspend fun fetch(songs: List<String>)
    suspend fun append(name: String, ids: List<String>)
    suspend fun downloadsFailed(songs: List<String>): Boolean = false
}

internal class MixSaveEngine(private val gateway: MixSaveGateway) {
    suspend fun step(initial: MixSaveState, checkpoint: suspend (MixSaveState) -> Unit): MixSaveState {
        var state = initial.copy(error = null)
        if (state.complete) return state
        // Check detailed lookup support before leaving an empty playlist on an older server.
        val matches = gateway.lookup(state.songs)
        if (state.playlist == null) {
            state = state.copy(playlist = gateway.create(state.name))
            checkpoint(state)
        }
        // Append in recommendation order among the tracks available now. Never reorder a
        // server playlist: that could undo a user's later edits in the web player.
        val ready = matches.keys.sorted().filter { it in state.songs.indices && it !in state.added }
        if (ready.isNotEmpty()) {
            gateway.append(requireNotNull(state.playlist), ready.map { matches.getValue(it) }.distinct())
            state = state.copy(added = state.added + ready)
            checkpoint(state)
        }
        if (state.added.size == state.songs.size) {
            state = state.copy(complete = true)
        } else if (!state.queued) {
            gateway.fetch(state.songs.filterIndexed { index, _ -> index !in state.added })
            state = state.copy(queued = true)
        } else if (gateway.downloadsFailed(state.songs.filterIndexed { index, _ -> index !in state.added })) {
            state = state.copy(error = MixSaveError.Download)
        }
        checkpoint(state)
        return state
    }
}
