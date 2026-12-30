package com.henriquesebastiao.downtify.core.player.widget

import android.content.Context
import android.os.Looper
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.henriquesebastiao.downtify.core.player.R
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class WidgetPlaybackTrackerTest {
    @Test fun `all three launcher layouts inflate with a useful empty state and wavy progress view`() {
        val context = RuntimeEnvironment.getApplication()
        for (layout in listOf(R.layout.widget_compact, R.layout.widget_expanded, R.layout.widget_cover)) {
            val view = RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
            assertEquals("Downtify", view.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals("Choose something to play", view.findViewById<TextView>(R.id.widget_artist).text.toString())
            assertNotNull(view.findViewById<ImageView>(R.id.widget_progress_wave))
            assertNotNull(view.findViewById<ImageView>(R.id.widget_bg))
        }
    }

    @Test fun `widget follows the current item, liked state, and clears when queue is cleared`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("player_widget", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val likes = MutableStateFlow<Set<String>>(emptySet())
        val player = ExoPlayer.Builder(context).setLooper(Looper.getMainLooper()).build()
        val tracker = WidgetPlaybackTracker(context, player, likes)
        try {
            tracker.start()
            player.setMediaItem(
                MediaItem.Builder()
                    .setMediaId("track-42")
                    .setUri("https://example.test/song")
                    .setMediaMetadata(MediaMetadata.Builder().setTitle("A song").setArtist("An artist").build())
                    .build(),
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("A song", prefs.getString("title", null))
            assertEquals("An artist", prefs.getString("artist", null))
            assertFalse(prefs.getBoolean("playing", true))
            assertTrue(prefs.getBoolean("can_like", false))
            assertFalse(prefs.getBoolean("liked", true))

            likes.value = setOf("track-42")
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(prefs.getBoolean("liked", false))

            // Podcast episodes should not expose like
            player.setMediaItem(
                MediaItem.Builder()
                    .setMediaId("episode:7")
                    .setUri("https://example.test/ep")
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Episode 7")
                            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                            .build(),
                    )
                    .build(),
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(prefs.getBoolean("podcast", false))
            assertFalse(prefs.getBoolean("can_like", true))

            player.clearMediaItems()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(null, prefs.getString("title", null))
        } finally {
            tracker.stop()
            player.release()
        }
    }
}
