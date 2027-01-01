package com.henriquesebastiao.downtify.core.player

import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.model.SavedPlaybackItem

/**
 * Maps an unbounded logical queue (277, 1,000+ tracks) onto a small rolling window loaded on the
 * Cast receiver. Keeps handoffs fast, binder payloads small, and total signed URLs (streams +
 * covers) well below `SignedUrlRepository.MAX_ITEMS`, while preserving the full queue on disconnect.
 */
internal class CastQueueWindow(
    private val windowBefore: Int = DEFAULT_BEFORE,
    private val windowAfter: Int = DEFAULT_AFTER,
    private val refillThreshold: Int = DEFAULT_REFILL_THRESHOLD,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
) {
    data class WindowSlice(val startIndex: Int, val endIndexExclusive: Int, val snapshot: PlaybackSnapshot)

    data class RefillBatch(val prepend: Boolean, val startIndex: Int, val items: List<SavedPlaybackItem>)

    var fullSnapshot: PlaybackSnapshot? = null
        private set
    var windowStart: Int = 0
        private set
    var windowEndExclusive: Int = 0
        private set

    private var localOrder: PlaybackSnapshot? = null

    fun clear(keepLocalOrder: Boolean = false) {
        if (!keepLocalOrder) localOrder = null
        fullSnapshot = null
        windowStart = 0
        windowEndExclusive = 0
    }

    /** Retain the phone's playlist order while the receiver uses its materialized shuffle order. */
    fun rememberLocalOrder(snapshot: PlaybackSnapshot) {
        if (localOrder?.inCastOrder()?.items != snapshot.inCastOrder().items) localOrder = snapshot
    }

    fun forLocal(snapshot: PlaybackSnapshot): PlaybackSnapshot {
        val original = localOrder?.takeIf { it.inCastOrder().items == snapshot.items } ?: return snapshot
        val index = if (original.shuffle) original.shuffleOrder[snapshot.index] else snapshot.index
        return snapshot.copy(items = original.items, index = index, shuffleOrder = original.shuffleOrder)
    }

    fun localSnapshotAt(remoteIndex: Int, positionMs: Long, repeatMode: Int, speed: Float): PlaybackSnapshot? =
        fullSnapshotAt(remoteIndex, positionMs, repeatMode, speed)?.let(::forLocal)

    /** Compute the initial receiver window centered around [snapshot.index] without mutating state. */
    fun sliceFor(snapshot: PlaybackSnapshot): WindowSlice {
        val size = snapshot.items.size
        require(size > 0) { "Cannot window an empty queue" }
        val current = snapshot.index.coerceIn(0, size - 1)
        val start = (current - windowBefore).coerceAtLeast(0)
        val end = (current + windowAfter + 1).coerceAtMost(size)
        return WindowSlice(
            startIndex = start,
            endIndexExclusive = end,
            snapshot = snapshot.copy(
                items = snapshot.items.subList(start, end),
                index = current - start,
                shuffleOrder = emptyList(),
            ),
        )
    }

    /** Record the active full queue and loaded window after a successful Cast load. */
    fun attach(full: PlaybackSnapshot, startIndex: Int, endIndexExclusive: Int) {
        fullSnapshot = full
        windowStart = startIndex
        windowEndExclusive = endIndexExclusive
    }

    /** Map a receiver queue index back into the full logical queue. */
    fun logicalIndex(remoteIndex: Int): Int? {
        val full = fullSnapshot ?: return null
        if (remoteIndex !in 0 until (windowEndExclusive - windowStart)) return null
        val mapped = windowStart + remoteIndex
        return mapped.takeIf { it in full.items.indices }
    }

    /**
     * If [newIds] matches the full logical queue and [targetLogicalIndex] is already loaded inside
     * the receiver window, returns the corresponding remote index for an instant seek fast-path.
     */
    fun remoteIndexIfLoaded(newIds: List<String>, targetLogicalIndex: Int): Int? {
        val full = fullSnapshot ?: return null
        if (full.items.size != newIds.size) return null
        if (full.items.indices.any { full.items[it].mediaId != newIds[it] }) return null
        if (targetLogicalIndex !in windowStart until windowEndExclusive) return null
        return targetLogicalIndex - windowStart
    }

    /** Returns the next refill batch if [remoteIndex] is close to an unexhausted window edge. */
    fun nextRefill(remoteIndex: Int): RefillBatch? {
        val full = fullSnapshot ?: return null
        val windowSize = windowEndExclusive - windowStart
        if (remoteIndex !in 0 until windowSize) return null
        if (windowEndExclusive < full.items.size && (windowSize - 1 - remoteIndex) <= refillThreshold) {
            val end = (windowEndExclusive + batchSize).coerceAtMost(full.items.size)
            return RefillBatch(
                prepend = false,
                startIndex = windowEndExclusive,
                items = full.items.subList(windowEndExclusive, end),
            )
        }
        if (windowStart > 0 && remoteIndex <= refillThreshold) {
            val start = (windowStart - batchSize).coerceAtLeast(0)
            return RefillBatch(
                prepend = true,
                startIndex = start,
                items = full.items.subList(start, windowStart),
            )
        }
        return null
    }

    /** Commit a refill batch after `RemoteMediaClient.queueInsertItems` succeeds. */
    fun commitRefill(batch: RefillBatch) {
        if (batch.prepend) {
            windowStart = batch.startIndex
        } else {
            windowEndExclusive = batch.startIndex + batch.items.size
        }
    }

    /** Rebuild the full logical [PlaybackSnapshot] positioned at the receiver's live playback state. */
    fun fullSnapshotAt(remoteIndex: Int, positionMs: Long, repeatMode: Int, speed: Float): PlaybackSnapshot? {
        val full = fullSnapshot ?: return null
        val mapped = logicalIndex(remoteIndex) ?: full.index.coerceIn(0, full.items.lastIndex)
        return full.copy(
            index = mapped,
            positionMs = positionMs.coerceAtLeast(0L),
            repeatMode = repeatMode,
            speed = speed,
        )
    }

    companion object {
        const val DEFAULT_BEFORE = 5
        const val DEFAULT_AFTER = 15
        const val DEFAULT_REFILL_THRESHOLD = 4
        const val DEFAULT_BATCH_SIZE = 10
    }
}
