package com.henriquesebastiao.downtify.core.player

import android.net.Uri
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.cast.SignableUrl
import com.henriquesebastiao.downtify.core.data.cast.SignedUrls
import com.henriquesebastiao.downtify.core.model.EpisodeIds
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.model.SavedPlaybackItem
import com.henriquesebastiao.downtify.core.model.StreamIds
import com.henriquesebastiao.downtify.core.network.ServerUrls

/** Prepares receiver URLs without changing either player. Confine calls to the player thread. */
internal class CastPreparation(
    private val sign: suspend (List<SignableUrl>) -> ServerResult<SignedUrls>,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    private var generation = 0L

    /** Call on route changes, queue edits, sign-out, or service shutdown. */
    fun invalidate() {
        generation++
    }

    /** A later call supersedes any earlier in-flight preparation, including a refresh. */
    suspend fun prepare(snapshot: PlaybackSnapshot): Result {
        val request = ++generation
        val valid = snapshot.validated() ?: return Result.Unsupported
        return signItems(valid.items, request)
    }

    /** Signs a refill slice without invalidating an active Cast session's main generation. */
    suspend fun prepareSlice(items: List<SavedPlaybackItem>): Result {
        if (items.isEmpty()) return Result.Unsupported
        val request = generation
        return signItems(items, request)
    }

    private suspend fun signItems(items: List<SavedPlaybackItem>, request: Long): Result {
        val streams = items.map { signableStream(it) ?: return Result.Unsupported }
        val coverRequests = mutableListOf<SignableUrl>()
        val coverSlotForItem = IntArray(items.size) { -1 }
        items.forEachIndexed { index, item ->
            signableCover(item)?.let { cover ->
                coverSlotForItem[index] = streams.size + coverRequests.size
                coverRequests += cover
            }
        }
        val response = sign(streams + coverRequests)
        if (generation != request) return Result.Stale
        return ready(streams.size, coverSlotForItem, response)
    }

    private fun ready(
        streamCount: Int,
        coverSlotForItem: IntArray,
        response: ServerResult<SignedUrls>,
    ): Result {
        val signed = (response as? ServerResult.Ok)?.value ?: return Result.Failed
        val expected = streamCount + coverSlotForItem.count { it >= 0 }
        if (signed.urls.size != expected) return Result.Failed
        // The response-wide expiry can be later than an individual URL's expiry.
        val expiry = signed.urls.map { Uri.parse(it).getQueryParameter("exp")?.toLongOrNull() ?: return Result.Failed }
            .minOrNull()?.coerceAtMost(signed.expiresAt) ?: return Result.Failed
        if (expiry <= nowSeconds()) return Result.Failed
        val streamUrls = signed.urls.subList(0, streamCount).toList()
        val coverUrls = coverSlotForItem.map { slot -> if (slot >= 0) signed.urls[slot] else null }
        return Result.Ready(streamUrls, coverUrls, expiry)
    }

    sealed interface Result {
        data object Unsupported : Result
        data object Failed : Result
        data object Stale : Result

        /** Bearer URLs stay in memory and must never be persisted or logged. */
        class Ready(
            val urls: List<String>,
            val coverUrls: List<String?> = List(urls.size) { null },
            val expiresAt: Long,
        ) : Result {
            override fun toString(): String = "Ready(urls=***, expiresAt=$expiresAt)"
        }
    }

    private fun signableStream(item: SavedPlaybackItem): SignableUrl? = when {
        item.videoId != null || StreamIds.isStream(item.mediaId) -> null
        item.episodeId != null || EpisodeIds.isEpisode(item.mediaId) -> {
            val file = item.episodeFile
            val matchingId = item.episodeId != null && EpisodeIds.episodeIdOf(item.mediaId) == item.episodeId
            if (matchingId && file != null && safePath(file)) SignableUrl("/downloads/$file") else null
        }
        safeSegment(item.mediaId) -> SignableUrl("/api/v1/tracks/${item.mediaId}/stream")
        else -> null
    }

    private fun signableCover(item: SavedPlaybackItem): SignableUrl? {
        if (!item.hasCover) return null
        if (item.videoId != null || StreamIds.isStream(item.mediaId)) return null
        if (item.episodeId != null || EpisodeIds.isEpisode(item.mediaId)) return null
        if (!safeSegment(item.mediaId)) return null
        return SignableUrl(
            "/api/v1/tracks/${item.mediaId}/cover",
            mapOf("size" to ServerUrls.COVER_LARGE.toString()),
        )
    }

    private fun safePath(path: String): Boolean = path.split('/').all(::safeSegment)

    private fun safeSegment(value: String): Boolean = value.isNotBlank() && !value.contains("..") &&
        value.none { it == '/' || it == '\\' || it.isISOControl() }
}
