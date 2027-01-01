package com.henriquesebastiao.downtify.core.player

import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.model.SavedPlaybackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastQueueWindowTest {
    private fun playlist(count: Int, index: Int): PlaybackSnapshot = PlaybackSnapshot(
        items = List(count) { SavedPlaybackItem("track-$it", "Song $it", "Artist", hasCover = true) },
        index = index,
        positionMs = 12_345L,
        repeatMode = 0,
        speed = 1f,
        context = PlaybackContext(PlaybackContextType.Playlist, "pl", "CHILLIN"),
    )

    @Test fun `windows a 1000-track playlist around current index and maps back on restore`() {
        val window = CastQueueWindow(windowBefore = 5, windowAfter = 15, refillThreshold = 4, batchSize = 10)
        val full = playlist(1_000, index = 250)
        val slice = window.sliceFor(full)

        assertEquals(245, slice.startIndex)
        assertEquals(266, slice.endIndexExclusive)
        assertEquals(21, slice.snapshot.items.size)
        assertEquals(5, slice.snapshot.index)
        assertEquals("track-250", slice.snapshot.items[slice.snapshot.index].mediaId)

        window.attach(full, slice.startIndex, slice.endIndexExclusive)
        assertEquals(250, window.logicalIndex(5))
        assertEquals(252, window.logicalIndex(7))

        val restored =
            checkNotNull(window.fullSnapshotAt(remoteIndex = 7, positionMs = 99_000L, repeatMode = 2, speed = 1f))
        assertEquals(1_000, restored.items.size)
        assertEquals(252, restored.index)
        assertEquals(99_000L, restored.positionMs)
        assertEquals("CHILLIN", restored.context?.title)
    }

    @Test fun `in-window seek fast-path returns remote index while out-of-window returns null`() {
        val window = CastQueueWindow(windowBefore = 5, windowAfter = 15)
        val full = playlist(277, index = 0)
        val ids = full.items.map { it.mediaId }
        val slice = window.sliceFor(full)
        window.attach(full, slice.startIndex, slice.endIndexExclusive)

        assertEquals(0, window.remoteIndexIfLoaded(ids, 0))
        assertEquals(15, window.remoteIndexIfLoaded(ids, 15))
        assertNull(window.remoteIndexIfLoaded(ids, 16))
        assertNull(window.remoteIndexIfLoaded(ids, 200))
    }

    @Test fun `triggers append and prepend refills near unexhausted edges`() {
        val window = CastQueueWindow(windowBefore = 5, windowAfter = 15, refillThreshold = 4, batchSize = 10)
        val full = playlist(100, index = 30)
        val slice = window.sliceFor(full)
        window.attach(full, slice.startIndex, slice.endIndexExclusive) // [25, 46)

        assertNull(window.nextRefill(remoteIndex = 10))

        val append = checkNotNull(window.nextRefill(remoteIndex = 17))
        assertFalse(append.prepend)
        assertEquals(46, append.startIndex)
        assertEquals(10, append.items.size)
        window.commitRefill(append)
        assertEquals(56, window.windowEndExclusive)

        val prepend = checkNotNull(window.nextRefill(remoteIndex = 3))
        assertTrue(prepend.prepend)
        assertEquals(15, prepend.startIndex)
        assertEquals(10, prepend.items.size)
        window.commitRefill(prepend)
        assertEquals(15, window.windowStart)
    }

    @Test fun `cast order tracks duplicate occurrences by original index and is idempotent`() {
        val duplicate = SavedPlaybackItem("same", "Song", "Artist")
        val snapshot = PlaybackSnapshot(
            items = listOf(duplicate, SavedPlaybackItem("other", "Other", "Artist"), duplicate),
            index = 2,
            positionMs = 10L,
            shuffle = true,
            shuffleOrder = listOf(2, 0, 1),
        )
        val ordered = snapshot.inCastOrder()
        assertEquals(listOf("same", "same", "other"), ordered.items.map { it.mediaId })
        assertEquals(0, ordered.index)
        assertEquals(listOf(0, 1, 2), ordered.shuffleOrder)
        assertEquals(ordered, ordered.inCastOrder())
        assertEquals(snapshot.copy(shuffle = false), snapshot.copy(shuffle = false).inCastOrder())
    }

    @Test fun `local restoration inverts shuffle while edited queues invalidate the original order`() {
        val original = playlist(5, 2).copy(shuffle = true, shuffleOrder = listOf(3, 1, 2, 4, 0))
        val canonical = original.inCastOrder()
        val window = CastQueueWindow()
        window.rememberLocalOrder(original)
        window.clear(keepLocalOrder = true)
        window.attach(canonical, 0, 5)
        val restored = checkNotNull(window.localSnapshotAt(3, 50L, 0, 1f))
        assertEquals(original.items, restored.items)
        assertEquals(4, restored.index)
        assertEquals(original.shuffleOrder, restored.shuffleOrder)
        val edited = canonical.copy(items = canonical.items.dropLast(1), index = 1, shuffleOrder = listOf(0, 1, 2, 3))
        window.rememberLocalOrder(edited)
        window.attach(edited, 0, 4)
        assertEquals(edited.items, window.localSnapshotAt(1, 0L, 0, 1f)?.items)
    }
}
