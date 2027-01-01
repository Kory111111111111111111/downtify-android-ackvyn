package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastSessionPlayerTest {
    private fun item(id: String): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri(MediaItems.uriFor(id))
        .setMediaMetadata(MediaMetadata.Builder().setTitle("Song $id").setArtist("Artist").build())
        .build()

    private fun delegate(count: Int = 0, playWhenReady: Boolean = false): Player = mockk(relaxed = true) {
        every { mediaItemCount } returns count
        every { this@mockk.playWhenReady } returns playWhenReady
        every { playbackParameters } returns PlaybackParameters.DEFAULT
        every { shuffleModeEnabled } returns false
        every { repeatMode } returns Player.REPEAT_MODE_OFF
        every { playlistMetadata } returns MediaMetadata.EMPTY
    }

    @Test fun `local playback passes setMediaItems straight through`() {
        val backing = delegate()
        var pendingCalls = 0
        val player = CastSessionPlayer(
            player = backing,
            isRemoteActive = { false },
            isLoading = { false },
            currentLogicalState = { null },
            remoteIndexIfLoaded = { _, _ -> null },
            onPendingQueue = { pendingCalls++ },
        )
        val items = mutableListOf(item("a"), item("b"))
        player.setMediaItems(items, 1, 500L)
        verify(exactly = 1) { backing.setMediaItems(items, 1, 500L) }
        assertEquals(0, pendingCalls)
        assertNull(player.pendingState)
    }

    @Test fun `remote playback intercepts setMediaItems and captures follow-up play and metadata`() {
        val backing = delegate(playWhenReady = false)
        val queued = mutableListOf<CastPlaybackState>()
        val player = CastSessionPlayer(
            player = backing,
            isRemoteActive = { true },
            isLoading = { false },
            currentLogicalState = { null },
            remoteIndexIfLoaded = { _, _ -> null },
            onPendingQueue = { queued += it },
        )
        val items = mutableListOf(item("a"), item("b"), item("c"))
        val context = PlaybackContext(PlaybackContextType.Playlist, "pl1", "CHILLIN")
        player.setMediaItems(items, 1, C.TIME_UNSET)
        player.setPlaybackSpeed(1.25f)
        player.shuffleModeEnabled = true
        player.playlistMetadata = MediaItems.contextMetadata(context)
        player.prepare()
        player.play()

        verify(exactly = 0) { backing.setMediaItems(any<MutableList<MediaItem>>(), any<Int>(), any<Long>()) }
        verify(exactly = 0) { backing.prepare() }
        verify(exactly = 0) { backing.play() }
        assertEquals(1, queued.size)
        val pending = checkNotNull(player.pendingState)
        assertEquals(listOf("a", "b", "c"), pending.snapshot.items.map { it.mediaId })
        assertEquals(1, pending.snapshot.index)
        assertEquals(0L, pending.snapshot.positionMs)
        assertEquals(true, pending.playWhenReady)
        assertEquals(1.25f, pending.snapshot.speed, 0.001f)
        assertEquals(true, pending.snapshot.shuffle)
        assertEquals(context, pending.snapshot.context)
    }

    @Test fun `tapping another song in the already-loaded remote queue seeks without reloading`() {
        val backing = delegate(count = 3, playWhenReady = false)
        var pendingCalls = 0
        val player = CastSessionPlayer(
            player = backing,
            isRemoteActive = { true },
            isLoading = { false },
            currentLogicalState = { null },
            remoteIndexIfLoaded = { ids, index -> if (ids == listOf("a", "b", "c")) index else null },
            onPendingQueue = { pendingCalls++ },
        )
        player.setMediaItems(mutableListOf(item("a"), item("b"), item("c")), 2, C.TIME_UNSET)
        player.play()

        verify(exactly = 0) { backing.setMediaItems(any<MutableList<MediaItem>>(), any<Int>(), any<Long>()) }
        verify(exactly = 1) { backing.seekToDefaultPosition(2) }
        verify(exactly = 1) { backing.play() }
        assertEquals(0, pendingCalls)
        assertNull(player.pendingState)
    }

    @Test fun `remote addMediaItem never sends downtify uri to delegate`() {
        val backing = delegate(count = 1, playWhenReady = true)
        val queued = mutableListOf<CastPlaybackState>()
        val existing = CastPlaybackState(
            snapshot = com.henriquesebastiao.downtify.core.model.PlaybackSnapshot(
                items = listOf(MediaItems.saved(item("a"))),
                index = 0,
                positionMs = 12_000L,
            ),
            playWhenReady = true,
        )
        val player = CastSessionPlayer(
            player = backing,
            isRemoteActive = { true },
            isLoading = { false },
            currentLogicalState = { existing },
            remoteIndexIfLoaded = { _, _ -> null },
            onPendingQueue = { queued += it },
        )
        player.addMediaItem(1, item("b"))

        verify(exactly = 0) { backing.addMediaItem(any<Int>(), any()) }
        verify(exactly = 0) { backing.addMediaItems(any<Int>(), any<MutableList<MediaItem>>()) }
        assertEquals(1, queued.size)
        assertEquals(listOf("a", "b"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(0, player.pendingState?.snapshot?.index)
        assertEquals(12_000L, player.pendingState?.snapshot?.positionMs)
    }

    private fun remoteQueue(
        index: Int = 1,
        logicalIndexOf: (Int) -> Int? = { it },
        ids: List<String> = listOf("a", "b", "c", "d"),
    ): Pair<CastSessionPlayer, Player> {
        val backing = delegate(count = 4, playWhenReady = true)
        val existing = CastPlaybackState(
            com.henriquesebastiao.downtify.core.model.PlaybackSnapshot(
                items = ids.map { MediaItems.saved(item(it)) },
                index = index,
                positionMs = 12_000L,
            ),
            playWhenReady = true,
        )
        return CastSessionPlayer(
            backing,
            { true },
            { false },
            { existing },
            { _, _ -> null },
            {},
            logicalIndexOf,
        ) to backing
    }

    @Test fun `remote queue mutations retain the playing entry and never reach receiver directly`() {
        val (player, backing) = remoteQueue()
        player.moveMediaItem(0, 3)
        assertEquals(listOf("b", "c", "d", "a"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(0, player.pendingState?.snapshot?.index)
        assertEquals(12_000L, player.pendingState?.snapshot?.positionMs)
        player.removeMediaItems(1, 3)
        assertEquals(listOf("b", "a"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(12_000L, player.pendingState?.snapshot?.positionMs)
        verify(exactly = 0) { backing.moveMediaItems(any(), any(), any()) }
        verify(exactly = 0) { backing.removeMediaItems(any(), any()) }
    }

    @Test fun `removing playing item advances to successor at zero`() {
        val (player, _) = remoteQueue()
        player.removeMediaItem(1)
        assertEquals(listOf("a", "c", "d"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(1, player.pendingState?.snapshot?.index)
        assertEquals(0L, player.pendingState?.snapshot?.positionMs)
    }

    @Test fun `replacing current item plays replacement without forwarding unsigned uri`() {
        val (player, backing) = remoteQueue()
        player.replaceMediaItem(1, item("replacement"))
        assertEquals(listOf("a", "replacement", "c", "d"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(1, player.pendingState?.snapshot?.index)
        assertEquals(0L, player.pendingState?.snapshot?.positionMs)
        verify(exactly = 0) { backing.replaceMediaItems(any(), any(), any()) }
    }

    @Test fun `clear publishes an empty logical queue for cancellation and restoration`() {
        val (player, backing) = remoteQueue()
        player.clearMediaItems()
        assertEquals(emptyList<String>(), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(false, player.pendingState?.playWhenReady)
        verify(exactly = 0) { backing.clearMediaItems() }
    }

    @Test fun `receiver index maps into full logical queue before mutation`() {
        val (player, _) = remoteQueue(index = 2, logicalIndexOf = { it + 2 })
        player.removeMediaItem(0)
        assertEquals(listOf("a", "b", "d"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(2, player.pendingState?.snapshot?.index)
        assertEquals(0L, player.pendingState?.snapshot?.positionMs)
    }

    @Test fun `batched window removals keep their logical offset while signing is pending`() {
        val (player, _) = remoteQueue(index = 1, logicalIndexOf = { it + 2 })
        player.removeMediaItem(1)
        player.removeMediaItem(0)
        assertEquals(listOf("a", "b"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(1, player.pendingState?.snapshot?.index)
        assertEquals(12_000L, player.pendingState?.snapshot?.positionMs)
    }
    @Test fun `sequential removals use controller masked coordinates while signing`() {
        val (player, backing) = remoteQueue(index = 1, logicalIndexOf = { it + 2 })
        // MediaController masks its timeline synchronously: after removing window slot zero,
        // the next visible row is also slot zero, not its old receiver index one.
        player.removeMediaItem(0)
        player.removeMediaItem(0)
        assertEquals(listOf("a", "b"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(1, player.pendingState?.snapshot?.index)
        assertEquals(12_000L, player.pendingState?.snapshot?.positionMs)
        verify(exactly = 0) { backing.removeMediaItems(any(), any()) }
    }

    @Test fun `duplicate track occurrences retain the actual playing entry`() {
        val (player, _) = remoteQueue(index = 2, ids = listOf("same", "b", "same", "d"))
        player.removeMediaItem(0)
        player.removeMediaItem(0)
        assertEquals(listOf("same", "d"), player.pendingState?.snapshot?.items?.map { it.mediaId })
        assertEquals(0, player.pendingState?.snapshot?.index)
        assertEquals(12_000L, player.pendingState?.snapshot?.positionMs)
    }


    @Test fun `settled remote shuffle toggles update logical state and notify session listeners`() {
        val (player, backing) = remoteQueue(index = 1)
        val observed = mutableListOf<Boolean>()
        val listener = object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                observed += shuffleModeEnabled
            }
        }
        player.addListener(listener)
        assertEquals(true, player.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE))
        player.shuffleModeEnabled = true
        val pending = checkNotNull(player.pendingState)
        assertEquals(true, pending.snapshot.shuffle)
        assertEquals(1, pending.snapshot.shuffleOrder.first())
        assertEquals(pending.snapshot.items.indices.toSet(), pending.snapshot.shuffleOrder.toSet())
        assertEquals(true, player.shuffleModeEnabled)
        player.shuffleModeEnabled = false
        assertEquals(false, player.pendingState?.snapshot?.shuffle)
        assertEquals(false, player.shuffleModeEnabled)
        assertEquals(listOf(true, false), observed)
        verify(exactly = 0) { backing.shuffleModeEnabled = any() }
    }

    @Test fun `local reshuffle regenerates order when turning shuffle back on`() {
        val backing = delegate(playWhenReady = true)
        var reshuffles = 0
        val player = CastSessionPlayer(
            player = backing,
            isRemoteActive = { false },
            isLoading = { false },
            currentLogicalState = { null },
            remoteIndexIfLoaded = { _, _ -> null },
            onPendingQueue = {},
            onLocalReshuffle = { reshuffles++ },
        )
        player.shuffleModeEnabled = true
        player.shuffleModeEnabled = false
        player.shuffleModeEnabled = true
        assertEquals(2, reshuffles)
    }
}
