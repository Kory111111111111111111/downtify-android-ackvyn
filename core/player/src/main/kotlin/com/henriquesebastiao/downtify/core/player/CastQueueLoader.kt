package com.henriquesebastiao.downtify.core.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.cast.Cast
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaQueueData
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.api.PendingResult
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.player.castv2.CastV2Client
import com.henriquesebastiao.downtify.core.player.castv2.CastV2QueueItem
import com.henriquesebastiao.downtify.core.player.castv2.NativeCastProxyPlayer
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

internal data class CastReceivers(
    val remote: () -> Player?,
    val nativeProxy: () -> NativeCastProxyPlayer?,
    val nativeClient: () -> CastV2Client?,
)

@UnstableApi
internal class CastQueueLoader(
    private val context: Context,
    private val sessions: SessionStore,
    private val castWindow: CastQueueWindow,
    private val scope: CoroutineScope,
    private val receivers: CastReceivers,
    private val preparation: () -> CastPreparation?,
    private val onLoaded: (PlaybackSnapshot) -> Unit,
    private val onLoading: (Boolean) -> Unit,
) {
    private var castRefillJob: Job? = null

    fun cancelRefill() { castRefillJob?.cancel() }

    private fun buildCastReceiverItem(
        saved: com.henriquesebastiao.downtify.core.model.SavedPlaybackItem,
        baseUrl: String,
        streamUrl: String,
        coverUrl: String?,
    ): MediaItem {
        val base = MediaItems.restored(saved, baseUrl)
        val metadata = if (coverUrl != null) {
            base.mediaMetadata.buildUpon().setArtworkUri(Uri.parse(coverUrl)).build()
        } else {
            base.mediaMetadata
        }
        return base.buildUpon().setUri(streamUrl).setMediaMetadata(metadata).build()
    }

    /** Signed bearer URLs are put only on the remote player's transient MediaItems. */
    suspend fun load(result: CastPreparation.Result.Ready, state: CastPlaybackState) {
        if (receivers.nativeProxy()?.nativeActive == true) {
            loadNativeCastQueue(result, state)
            return
        }
        val target = receivers.remote() ?: return
        val client = Cast.getSingletonInstance(context).currentCastSession?.remoteMediaClient
            ?: error("Cast session unavailable")
        val baseUrl = sessions.current?.baseUrl ?: return
        val fullSnapshot = state.snapshot
        val slice = castWindow.sliceFor(fullSnapshot)
        check(slice.snapshot.items.size == result.urls.size) { "Cast window size mismatch" }
        val items = slice.snapshot.items.mapIndexed { index, saved ->
            buildCastReceiverItem(saved, baseUrl, result.urls[index], result.coverUrls.getOrNull(index))
        }
        castRefillJob?.cancel()
        castWindow.clear(keepLocalOrder = true)
        val converter = DefaultMediaItemConverter()
        val receiverItems = items.map(converter::toMediaQueueItem)
        val first = (slice.snapshot.index / CAST_BATCH_SIZE) * CAST_BATCH_SIZE
        val end = (first + CAST_BATCH_SIZE).coerceAtMost(items.size)
        val queueBuilder = MediaQueueData.Builder()
            .setItems(receiverItems.subList(first, end))
            .setStartIndex(slice.snapshot.index - first)
            .setStartTime(slice.snapshot.positionMs)
        fullSnapshot.context?.title?.takeIf { it.isNotBlank() }?.let(queueBuilder::setName)
        val load = MediaLoadRequestData.Builder().setQueueData(queueBuilder.build())
            .setAutoplay(state.playWhenReady).setCurrentTime(slice.snapshot.positionMs).build()
        onLoading(true)
        try {
            client.load(load).awaitCastResult()
            waitForCastItems(client, end - first)
            var count = end - first
            for (batch in receiverItems.subList(0, first).chunked(CAST_BATCH_SIZE).asReversed()) {
                val before = client.mediaQueue.itemIdAtIndex(0)
                check(before != MediaQueueItem.INVALID_ITEM_ID) { "Cast queue not ready" }
                client.queueInsertItems(batch.toTypedArray(), before, null).awaitCastResult()
                count += batch.size
                waitForCastItems(client, count)
            }
            for (batch in receiverItems.subList(end, receiverItems.size).chunked(CAST_BATCH_SIZE)) {
                client.queueInsertItems(batch.toTypedArray(), MediaQueueItem.INVALID_ITEM_ID, null).awaitCastResult()
                count += batch.size
                waitForCastItems(client, count)
            }
            target.repeatMode = fullSnapshot.repeatMode
            if (fullSnapshot.speed != 1f && target.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
                target.setPlaybackSpeed(fullSnapshot.speed)
            }
            castWindow.attach(fullSnapshot, slice.startIndex, slice.endIndexExclusive)
            onLoaded(fullSnapshot)
        } finally {
            onLoading(false)
        }
    }

    private suspend fun loadNativeCastQueue(result: CastPreparation.Result.Ready, state: CastPlaybackState) {
        val proxy = receivers.nativeProxy() ?: return
        val client = receivers.nativeClient() ?: return
        val baseUrl = sessions.current?.baseUrl ?: return
        val fullSnapshot = state.snapshot
        val slice = castWindow.sliceFor(fullSnapshot)
        check(slice.snapshot.items.size == result.urls.size) { "Cast window size mismatch" }
        val mediaItems = slice.snapshot.items.mapIndexed { index, saved ->
            buildCastReceiverItem(saved, baseUrl, result.urls[index], result.coverUrls.getOrNull(index))
        }
        val castV2Items = slice.snapshot.items.mapIndexed { index, saved ->
            toCastV2Item(saved, result.urls[index], result.coverUrls.getOrNull(index))
        }
        castRefillJob?.cancel()
        castWindow.clear(keepLocalOrder = true)
        onLoading(true)
        try {
            proxy.updateRemoteQueue(
                items = mediaItems,
                startIndex = slice.snapshot.index,
                startPositionMs = slice.snapshot.positionMs,
                playWhenReady = state.playWhenReady,
                playlistMetadata = fullSnapshot.context?.let(MediaItems::contextMetadata) ?: MediaMetadata.EMPTY,
                repeatMode = fullSnapshot.repeatMode,
                shuffleModeEnabled = fullSnapshot.shuffle,
            )
            client.queueLoad(
                items = castV2Items,
                startIndex = slice.snapshot.index,
                startPositionSec = slice.snapshot.positionMs / 1_000.0,
                repeatMode = castV2RepeatMode(fullSnapshot.repeatMode),
                queueTitle = fullSnapshot.context?.title,
            )
            if (!state.playWhenReady) {
                delay(250)
                client.pause()
            }
            castWindow.attach(fullSnapshot, slice.startIndex, slice.endIndexExclusive)
            onLoaded(fullSnapshot)
        } finally {
            onLoading(false)
        }
    }

    private fun toCastV2Item(
        saved: com.henriquesebastiao.downtify.core.model.SavedPlaybackItem,
        streamUrl: String,
        coverUrl: String?,
    ): CastV2QueueItem {
        val lower = (saved.episodeFile ?: saved.title).lowercase()
        val mime = when {
            lower.endsWith(".flac") -> "audio/flac"
            lower.endsWith(".m4a") || lower.endsWith(".aac") || lower.endsWith(".mp4") -> "audio/mp4"
            lower.endsWith(".ogg") || lower.endsWith(".opus") -> "audio/ogg"
            lower.endsWith(".wav") -> "audio/wav"
            else -> "audio/mpeg"
        }
        return CastV2QueueItem(
            streamUrl = streamUrl,
            contentType = mime,
            title = saved.title,
            artist = saved.artist,
            album = saved.album,
            coverUrl = coverUrl,
        )
    }

    fun refill(remote: Player) {
        if (castRefillJob?.isActive == true) return
        val batch = castWindow.nextRefill(remote.currentMediaItemIndex) ?: return
        val preparation = preparation() ?: return
        val baseUrl = sessions.current?.baseUrl ?: return
        castRefillJob = scope.launch {
            try {
                val signed = preparation.prepareSlice(batch.items) as? CastPreparation.Result.Ready ?: return@launch
                val inserted = if (receivers.nativeProxy()?.nativeActive == true) {
                    refillNative(batch, signed, baseUrl)
                } else {
                    refillGms(batch, signed, baseUrl)
                }
                if (inserted) castWindow.commitRefill(batch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: java.io.IOException) {
                refillFailed(error)
            } catch (error: IllegalStateException) {
                refillFailed(error)
            } catch (error: com.google.android.gms.common.api.ApiException) {
                refillFailed(error)
            }
        }
    }

    private suspend fun refillNative(
        batch: CastQueueWindow.RefillBatch, signed: CastPreparation.Result.Ready, baseUrl: String,
    ): Boolean {
                    val client = receivers.nativeClient() ?: return false
                    val state = client.state.value
                    if (state.mediaSessionId == null || state.itemIds.isEmpty()) return false
                    val castV2Items = batch.items.mapIndexed { index, saved ->
                        toCastV2Item(saved, signed.urls[index], signed.coverUrls.getOrNull(index))
                    }
                    val mediaItems = batch.items.mapIndexed { index, saved ->
                        buildCastReceiverItem(saved, baseUrl, signed.urls[index], signed.coverUrls.getOrNull(index))
                    }
                    val insertBefore = if (batch.prepend) state.itemIds.firstOrNull() else null
                    client.queueInsert(castV2Items, insertBefore)
                    receivers.nativeProxy()?.insertRemoteItems(mediaItems, batch.prepend)
        return true
    }

    private suspend fun refillGms(
        batch: CastQueueWindow.RefillBatch, signed: CastPreparation.Result.Ready, baseUrl: String,
    ): Boolean {
                val client = Cast.getSingletonInstance(context).currentCastSession?.remoteMediaClient
                    ?: return false
                val converter = DefaultMediaItemConverter()
                val receiverItems = batch.items.mapIndexed { index, saved ->
                    converter.toMediaQueueItem(
                        buildCastReceiverItem(saved, baseUrl, signed.urls[index], signed.coverUrls.getOrNull(index)),
                    )
                }
                val expected = client.mediaQueue.itemCount + receiverItems.size
                val insertBefore = if (batch.prepend) {
                    client.mediaQueue.itemIdAtIndex(0).takeIf { it != MediaQueueItem.INVALID_ITEM_ID } ?: return false
                } else {
                    MediaQueueItem.INVALID_ITEM_ID
                }
                client.queueInsertItems(receiverItems.toTypedArray(), insertBefore, null).awaitCastResult()
                waitForCastItems(client, expected)
        return true
    }

    private suspend fun waitForCastItems(client: RemoteMediaClient, count: Int) = withTimeout(10_000) {
        while (client.mediaQueue.itemCount != count) delay(50)
    }

    private suspend fun PendingResult<RemoteMediaClient.MediaChannelResult>.awaitCastResult() = withTimeout(10_000) {
        val result = suspendCancellableCoroutine { continuation ->
            setResultCallback { if (continuation.isActive) continuation.resume(it) }
            continuation.invokeOnCancellation { cancel() }
        }
        check(result.status.isSuccess) { "Cast queue request failed (${result.status.statusCode})" }
    }

    private fun refillFailed(error: Exception) {
        Log.w("CastTransfer", "Cast window refill skipped: ${error.javaClass.simpleName}")
    }

    private companion object { const val CAST_BATCH_SIZE = 10 }
}

internal fun castV2RepeatMode(repeatMode: Int): String = when (repeatMode) {
        Player.REPEAT_MODE_ONE -> "REPEAT_SINGLE"
        Player.REPEAT_MODE_ALL -> "REPEAT_ALL"
        else -> "REPEAT_OFF"
    }

