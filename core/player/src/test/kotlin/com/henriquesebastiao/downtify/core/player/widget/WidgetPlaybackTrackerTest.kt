package com.henriquesebastiao.downtify.core.player.widget

import android.content.Context
import android.os.Looper
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.henriquesebastiao.downtify.core.player.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    @Test fun `both launcher layouts inflate with a useful empty state`() {
        val context = RuntimeEnvironment.getApplication()
        for (layout in listOf(R.layout.widget_compact, R.layout.widget_expanded)) {
            val view = RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
            assertEquals("Downtify", view.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals("Choose something to play", view.findViewById<TextView>(R.id.widget_artist).text.toString())
        }
    }

    @Test fun `widget follows the current item and clears it when the queue is cleared`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("player_widget", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val player = ExoPlayer.Builder(context).setLooper(Looper.getMainLooper()).build()
        val tracker = WidgetPlaybackTracker(context, player)
        try {
            tracker.start()
            player.setMediaItem(MediaItem.Builder().setUri("https://example.test/song")
                .setMediaMetadata(MediaMetadata.Builder().setTitle("A song").setArtist("An artist").build()).build())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("A song", prefs.getString("title", null))
            assertEquals("An artist", prefs.getString("artist", null))
            assertFalse(prefs.getBoolean("playing", true))
            player.clearMediaItems()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(null, prefs.getString("title", null))
        } finally {
            tracker.stop()
            player.release()
        }
    }
}
