package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot

/**
 * Wraps [Player] for [androidx.media3.session.MediaLibrarySession] so queue mutations while
 * casting never hand unsigned app-internal URIs (`downtify://`) or unbatched large queues
 * directly to `RemoteCastPlayer`.
 */
@UnstableApi
internal class CastSessionPlayer(
    player: Player,
    private val isRemoteActive: () -> Boolean,
    private val isLoading: () -> Boolean,
    private val currentLogicalState: () -> CastPlaybackState?,
    private val remoteIndexIfLoaded: (List<String>, Int) -> Int?,
    private val onPendingQueue: (CastPlaybackState) -> Unit,
) : ForwardingPlayer(player) {

    var pendingState: CastPlaybackState? = null
        private set

    fun clearPendingState() {
        pendingState = null
    }

    fun clearPendingStateIfMatching(snapshot: PlaybackSnapshot) {
        val current = pendingState?.snapshot ?: return
        if (current.items == snapshot.items && current.index == snapshot.index) {
            pendingState = null
        }
    }

    override fun setMediaItem(mediaItem: MediaItem) = setMediaItems(mutableListOf(mediaItem), true)

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) =
        setMediaItems(mutableListOf(mediaItem), 0, startPositionMs)

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) =
        setMediaItems(mutableListOf(mediaItem), resetPosition)

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) = setMediaItems(mediaItems, true)

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        if (!isRemoteActive()) {
            super.setMediaItems(mediaItems, resetPosition)
            return
        }
        val startIndex = if (resetPosition || mediaItems.isEmpty()) 0 else currentMediaItemIndex.coerceIn(0, mediaItems.lastIndex)
        val startPositionMs = if (resetPosition) 0L else currentPosition.coerceAtLeast(0L)
        interceptSetMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (!isRemoteActive()) {
            super.setMediaItems(mediaItems, startIndex, startPositionMs)
            return
        }
        interceptSetMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun addMediaItem(mediaItem: MediaItem) = addMediaItems(mutableListOf(mediaItem))

    override fun addMediaItem(index: Int, mediaItem: MediaItem) = addMediaItems(index, mutableListOf(mediaItem))

    override fun addMediaItems(mediaItems: MutableList<MediaItem>) {
        if (!isRemoteActive()) {
            super.addMediaItems(mediaItems)
            return
        }
        val existingCount = (pendingState ?: currentLogicalState())?.snapshot?.items?.size ?: 0
        interceptAddMediaItems(existingCount, mediaItems)
    }

    override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) {
        if (!isRemoteActive()) {
            super.addMediaItems(index, mediaItems)
            return
        }
        interceptAddMediaItems(index, mediaItems)
    }

    override fun prepare() {
        if (isRemoteActive() && pendingState != null) return
        super.prepare()
    }

    override fun play() {
        if (isRemoteActive() && pendingState != null) {
            pendingState = pendingState?.copy(playWhenReady = true)
            return
        }
        super.play()
    }

    override fun pause() {
        if (isRemoteActive() && pendingState != null) {
            pendingState = pendingState?.copy(playWhenReady = false)
            return
        }
        super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (isRemoteActive() && pendingState != null) {
            pendingState = pendingState?.copy(playWhenReady = playWhenReady)
            return
        }
        super.setPlayWhenReady(playWhenReady)
    }

    override fun setPlaylistMetadata(mediaMetadata: MediaMetadata) {
        if (isRemoteActive() && pendingState != null) {
            val pending = pendingState ?: return
            pendingState = pending.copy(
                snapshot = pending.snapshot.copy(context = MediaItems.contextOf(mediaMetadata)),
            )
        }
        super.setPlaylistMetadata(mediaMetadata)
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (isRemoteActive() && pendingState != null) {
            val pending = pendingState ?: return
            pendingState = pending.copy(snapshot = pending.snapshot.copy(speed = speed))
            return
        }
        super.setPlaybackSpeed(speed)
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (isRemoteActive() && pendingState != null) {
            val pending = pendingState ?: return
            pendingState = pending.copy(snapshot = pending.snapshot.copy(shuffle = shuffleModeEnabled))
            return
        }
        super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    override fun setRepeatMode(repeatMode: Int) {
        if (isRemoteActive() && pendingState != null) {
            val pending = pendingState ?: return
            pendingState = pending.copy(snapshot = pending.snapshot.copy(repeatMode = repeatMode))
            return
        }
        super.setRepeatMode(repeatMode)
    }

    private fun interceptSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (mediaItems.isEmpty()) {
            pendingState = null
            super.clearMediaItems()
            return
        }
        val targetIndex = if (startIndex == C.INDEX_UNSET) 0 else startIndex.coerceIn(0, mediaItems.lastIndex)
        val targetPosition = if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs.coerceAtLeast(0L)
        val newIds = mediaItems.map(MediaItem::mediaId)
        // Fast-path: tapping another song in the same logical queue that is already inside the
        // receiver's active window seeks immediately without re-signing or reloading.
        val loadedRemoteIndex = if (pendingState == null && !isLoading()) {
            remoteIndexIfLoaded(newIds, targetIndex)
        } else {
            null
        }
        if (loadedRemoteIndex != null && loadedRemoteIndex in 0 until mediaItemCount) {
            if (startPositionMs == C.TIME_UNSET) {
                super.seekToDefaultPosition(loadedRemoteIndex)
            } else {
                super.seekTo(loadedRemoteIndex, targetPosition)
            }
            return
        }
        val base = pendingState ?: currentLogicalState()
        val snapshot = PlaybackSnapshot(
            items = mediaItems.map(MediaItems::saved),
            index = targetIndex,
            positionMs = targetPosition,
            shuffle = base?.snapshot?.shuffle ?: shuffleModeEnabled,
            shuffleOrder = emptyList(),
            repeatMode = base?.snapshot?.repeatMode ?: repeatMode,
            speed = base?.snapshot?.speed ?: playbackParameters.speed,
            context = MediaItems.contextOf(playlistMetadata) ?: base?.snapshot?.context,
        )
        val next = CastPlaybackState(snapshot = snapshot, playWhenReady = pendingState?.playWhenReady ?: playWhenReady)
        pendingState = next
        onPendingQueue(next)
    }

    private fun interceptAddMediaItems(index: Int, mediaItems: List<MediaItem>) {
        if (mediaItems.isEmpty()) return
        val base = pendingState ?: currentLogicalState()
        val existing = base?.snapshot?.items.orEmpty()
        val insertAt = index.coerceIn(0, existing.size)
        val added = mediaItems.map(MediaItems::saved)
        val merged = existing.toMutableList().apply { addAll(insertAt, added) }
        val newIndex = when {
            existing.isEmpty() -> 0
            insertAt <= (base?.snapshot?.index ?: 0) -> (base?.snapshot?.index ?: 0) + added.size
            else -> base?.snapshot?.index ?: 0
        }
        val snapshot = PlaybackSnapshot(
            items = merged,
            index = newIndex.coerceIn(0, merged.lastIndex),
            positionMs = base?.snapshot?.positionMs ?: 0L,
            shuffle = base?.snapshot?.shuffle ?: shuffleModeEnabled,
            shuffleOrder = emptyList(),
            repeatMode = base?.snapshot?.repeatMode ?: repeatMode,
            speed = base?.snapshot?.speed ?: playbackParameters.speed,
            context = base?.snapshot?.context ?: MediaItems.contextOf(playlistMetadata),
        )
        val next = CastPlaybackState(snapshot = snapshot, playWhenReady = pendingState?.playWhenReady ?: playWhenReady)
        pendingState = next
        onPendingQueue(next)
    }
}
