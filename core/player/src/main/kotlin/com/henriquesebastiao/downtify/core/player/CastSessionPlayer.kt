package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.model.SavedPlaybackItem
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Wraps [Player] for [androidx.media3.session.MediaLibrarySession] so queue mutations while
 * casting never hand unsigned app-internal URIs (`downtify://`) or unbatched large queues
 * directly to `RemoteCastPlayer`.
 */
// ForwardingPlayer overrides track Media3's Player mutation surface directly.
@Suppress("TooManyFunctions")
@UnstableApi
internal class CastSessionPlayer(
    player: Player,
    isRemoteActive: () -> Boolean,
    private val isLoading: () -> Boolean,
    private val currentLogicalState: () -> CastPlaybackState?,
    private val remoteIndexIfLoaded: (List<String>, Int) -> Int?,
    private val onPendingQueue: (CastPlaybackState) -> Unit,
    private val logicalIndexOf: (Int) -> Int? = { it },
    private val localShuffleState: (CastPlaybackState) -> CastPlaybackState = { it },
    private val onShuffleModeChanged: (Boolean) -> Boolean = { false },
    private val onLocalReshuffle: () -> Unit = {},
) : CastPendingPlayer(player, isRemoteActive) {

    // Controllers address the receiver window even while a logical edit is awaiting signed URLs.
    private var pendingWindowStart = 0
    private val listeners = CopyOnWriteArrayList<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        listeners.addIfAbsent(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)
        super.removeListener(listener)
    }

    override fun getAvailableCommands(): Player.Commands {
        val base = super.getAvailableCommands()
        return if (isRemoteActive() && !base.contains(COMMAND_SET_SHUFFLE_MODE)) {
            base.buildUpon().add(COMMAND_SET_SHUFFLE_MODE).build()
        } else {
            base
        }
    }

    override fun isCommandAvailable(command: Int): Boolean =
        (command == COMMAND_SET_SHUFFLE_MODE && isRemoteActive()) || super.isCommandAvailable(command)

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
        val base = pendingState ?: currentLogicalState()
        val startIndex = if (resetPosition || mediaItems.isEmpty()) {
            0
        } else {
            (base?.snapshot?.index ?: currentMediaItemIndex).coerceIn(0, mediaItems.lastIndex)
        }
        val startPositionMs = if (resetPosition) {
            0L
        } else {
            (base?.snapshot?.positionMs ?: currentPosition).coerceAtLeast(0L)
        }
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
        val size = (pendingState ?: currentLogicalState())?.snapshot?.items?.size ?: 0
        interceptAddMediaItems(mappedIndex(index, size), mediaItems)
    }

    override fun removeMediaItem(index: Int) = removeMediaItems(index, index + 1)

    override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
        if (!isRemoteActive()) {
            super.removeMediaItems(fromIndex, toIndex)
            return
        }
        mutateQueue { entries ->
            entries.subList(mappedIndex(fromIndex, entries.size), mappedIndex(toIndex, entries.size)).clear()
        }
    }

    override fun moveMediaItem(currentIndex: Int, newIndex: Int) =
        moveMediaItems(currentIndex, currentIndex + 1, newIndex)

    override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {
        if (!isRemoteActive()) {
            super.moveMediaItems(fromIndex, toIndex, newIndex)
            return
        }
        mutateQueue { entries ->
            val from = mappedIndex(fromIndex, entries.size)
            val to = mappedIndex(toIndex, entries.size)
            val destination = mappedIndex(newIndex, entries.size)
            val moved = entries.subList(from, to).toList()
            entries.subList(from, to).clear()
            entries.addAll(destination.coerceAtMost(entries.size), moved)
        }
    }

    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) =
        replaceMediaItems(index, index + 1, mutableListOf(mediaItem))

    override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>) {
        if (!isRemoteActive()) {
            super.replaceMediaItems(fromIndex, toIndex, mediaItems)
            return
        }
        mutateQueue { entries ->
            val from = mappedIndex(fromIndex, entries.size)
            val to = mappedIndex(toIndex, entries.size)
            entries.subList(from, to).clear()
            entries.addAll(from, mediaItems.map { IndexedValue(-1, MediaItems.saved(it)) })
        }
    }

    override fun clearMediaItems() {
        if (!isRemoteActive()) {
            super.clearMediaItems()
            return
        }
        mutateQueue { it.clear() }
    }

    override fun getShuffleModeEnabled(): Boolean = if (isRemoteActive()) {
        (pendingState ?: currentLogicalState())?.snapshot?.shuffle ?: super.getShuffleModeEnabled()
    } else {
        super.getShuffleModeEnabled()
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (!isRemoteActive()) {
            if (shuffleModeEnabled && !super.getShuffleModeEnabled()) {
                onLocalReshuffle()
            }
            super.setShuffleModeEnabled(shuffleModeEnabled)
            return
        }
        val wasPending = pendingState != null
        val current = pendingState ?: currentLogicalState() ?: return
        if (current.snapshot.shuffle == shuffleModeEnabled) return
        val base = localShuffleState(current)
        val order = if (shuffleModeEnabled) {
            val currentIdx = base.snapshot.index.coerceIn(0, (base.snapshot.items.size - 1).coerceAtLeast(0))
            if (base.snapshot.items.isEmpty()) {
                emptyList()
            } else {
                listOf(currentIdx) + (base.snapshot.items.indices - currentIdx).shuffled()
            }
        } else {
            base.snapshot.items.indices.toList()
        }
        val next = base.copy(snapshot = base.snapshot.copy(shuffle = shuffleModeEnabled, shuffleOrder = order))
        // The new receiver window is addressed in its canonical full-queue coordinates after signing.
        pendingWindowStart = 0
        pendingState = next
        if (!onShuffleModeChanged(shuffleModeEnabled)) {
            val events = Player.Events(FlagSet.Builder().add(EVENT_SHUFFLE_MODE_ENABLED_CHANGED).build())
            for (listener in listeners) {
                listener.onShuffleModeEnabledChanged(shuffleModeEnabled)
                listener.onEvents(this, events)
            }
        }
        if (!wasPending) onPendingQueue(next)
    }

    private fun mappedIndex(index: Int, size: Int): Int = when {
        pendingState != null -> (pendingWindowStart + index).coerceIn(0, size)
        index == mediaItemCount && index > 0 -> ((logicalIndexOf(index - 1) ?: (index - 1)) + 1).coerceIn(0, size)
        else -> (logicalIndexOf(index) ?: index).coerceIn(0, size)
    }

    private fun mutateQueue(mutate: (MutableList<IndexedValue<SavedPlaybackItem>>) -> Unit) {
        val base = pendingState ?: currentLogicalState() ?: return
        if (pendingState == null) pendingWindowStart = logicalIndexOf(0) ?: 0
        val entries = base.snapshot.items.withIndex().toMutableList()
        mutate(entries)
        val retained = entries.indexOfFirst { it.index == base.snapshot.index }
        val successor = entries.indexOfFirst { it.index == -1 || it.index >= base.snapshot.index }
        val index = if (retained >= 0) retained else successor.takeIf { it >= 0 } ?: entries.lastIndex.coerceAtLeast(0)
        val snapshot = base.snapshot.copy(
            items = entries.map { it.value },
            index = index,
            positionMs = if (retained >= 0) base.snapshot.positionMs else 0L,
            shuffleOrder = emptyList(),
        )
        val next = base.copy(snapshot = snapshot, playWhenReady = entries.isNotEmpty() && base.playWhenReady)
        pendingState = next
        onPendingQueue(next)
    }

    private fun interceptSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (mediaItems.isEmpty()) {
            clearMediaItems()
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
        val base = queueSnapshot()
        val snapshot = base.copy(
            items = mediaItems.map(MediaItems::saved),
            index = targetIndex,
            positionMs = targetPosition,
            shuffleOrder = emptyList(),
            context = MediaItems.contextOf(playlistMetadata) ?: base.context,
        )
        val next = CastPlaybackState(snapshot = snapshot, playWhenReady = pendingState?.playWhenReady ?: playWhenReady)
        pendingWindowStart = 0
        pendingState = next
        onPendingQueue(next)
    }

    private fun interceptAddMediaItems(index: Int, mediaItems: List<MediaItem>) {
        if (mediaItems.isEmpty()) return
        val base = queueSnapshot()
        val existing = base.items
        val insertAt = index.coerceIn(0, existing.size)
        val added = mediaItems.map(MediaItems::saved)
        val merged = existing.toMutableList().apply { addAll(insertAt, added) }
        val newIndex = when {
            existing.isEmpty() -> 0
            insertAt <= base.index -> base.index + added.size
            else -> base.index
        }
        val snapshot = base.copy(
            items = merged,
            index = newIndex.coerceIn(0, merged.lastIndex),
            shuffleOrder = emptyList(),
        )
        val next = CastPlaybackState(snapshot = snapshot, playWhenReady = pendingState?.playWhenReady ?: playWhenReady)
        if (pendingState == null) pendingWindowStart = logicalIndexOf(0) ?: 0
        pendingState = next
        onPendingQueue(next)
    }
    private fun queueSnapshot(): PlaybackSnapshot = (pendingState ?: currentLogicalState())?.snapshot
        ?: PlaybackSnapshot(
            items = emptyList(),
            index = 0,
            positionMs = 0L,
            shuffle = shuffleModeEnabled,
            repeatMode = repeatMode,
            speed = playbackParameters.speed,
            context = MediaItems.contextOf(playlistMetadata),
        )
}
