package com.henriquesebastiao.downtify.core.player.castv2

import android.os.Looper
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NativeCastProxyPlayerTest {
    @Test fun `forwards local playback when inactive and handles all remote commands when active`() {
        val context = RuntimeEnvironment.getApplication()
        val base = ExoPlayer.Builder(context).setLooper(Looper.getMainLooper()).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var lastPlayPause: Boolean? = null
        var lastSeekMs: Long? = null
        var lastJumpIdx: Int? = null
        var lastRepeat: Int? = null
        var stopped = false

        val proxy = NativeCastProxyPlayer(
            basePlayer = base,
            scope = scope,
            onPlayPause = { lastPlayPause = it },
            onSeekPositionMs = { lastSeekMs = it },
            onJumpToIndex = { lastJumpIdx = it },
            onSetRepeatMode = { lastRepeat = it },
            onStopRemote = { stopped = true },
        )
        try {
            assertFalse(proxy.nativeActive)
            assertEquals(DeviceInfo.PLAYBACK_TYPE_LOCAL, proxy.deviceInfo.playbackType)

            val items = listOf(
                MediaItem.Builder().setMediaId("t1").setUri("https://example.test/1").build(),
                MediaItem.Builder().setMediaId("t2").setUri("https://example.test/2").build(),
            )
            proxy.activateRemote(
                initialItems = items,
                initialIndex = 0,
                initialPositionMs = 5_000L,
                playWhenReady = true,
                playlistMetadata = MediaMetadata.Builder().setTitle("CHILLIN").build(),
                repeatMode = Player.REPEAT_MODE_OFF,
            )
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue(proxy.nativeActive)
            assertEquals(DeviceInfo.PLAYBACK_TYPE_REMOTE, proxy.deviceInfo.playbackType)
            assertEquals(2, proxy.mediaItemCount)
            assertEquals(0, proxy.currentMediaItemIndex)
            assertTrue(proxy.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS))
            assertTrue(proxy.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM))
            assertTrue(proxy.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE))
            proxy.playlistMetadata = MediaMetadata.Builder().setTitle("New queue").build()
            assertEquals("New queue", proxy.playlistMetadata.title.toString())

            // Exercise every advertised command handler to guarantee zero IllegalStateExceptions
            proxy.pause()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(false, lastPlayPause)

            proxy.play()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(true, lastPlayPause)

            proxy.seekTo(12_000L)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(12_000L, lastSeekMs)

            proxy.seekToNextMediaItem()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, lastJumpIdx)

            proxy.repeatMode = Player.REPEAT_MODE_ALL
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Player.REPEAT_MODE_ALL, lastRepeat)

            proxy.setRemoteShuffleMode(true)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(proxy.shuffleModeEnabled)

            proxy.shuffleModeEnabled = false
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(proxy.shuffleModeEnabled)

            proxy.stop()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(stopped)

            proxy.deactivateRemote()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(proxy.nativeActive)
            assertEquals(DeviceInfo.PLAYBACK_TYPE_LOCAL, proxy.deviceInfo.playbackType)
        } finally {
            scope.cancel()
            base.release()
        }
    }
}
