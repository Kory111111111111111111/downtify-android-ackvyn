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
}
