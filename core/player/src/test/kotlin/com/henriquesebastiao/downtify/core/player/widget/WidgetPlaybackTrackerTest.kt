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
import org.junit.Assert.assertNull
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
    @Test fun `all responsive launcher layouts inflate with expected empty state and views`() {
        val context = RuntimeEnvironment.getApplication()
        for (
        layout in listOf(
            R.layout.widget_compact,
            R.layout.widget_compact_narrow,
            R.layout.widget_expanded,
            R.layout.widget_expanded_short,
            R.layout.widget_cover,
        )
        ) {
            val view = RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
            assertEquals("Downtify", view.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals("Choose something to play", view.findViewById<TextView>(R.id.widget_artist).text.toString())
            assertNotNull(view.findViewById<ImageView>(R.id.widget_progress_wave))
            assertNotNull(view.findViewById<ImageView>(R.id.widget_bg))
        }

        // Compact layouts omit elapsed and duration timestamps.
        for (layout in listOf(R.layout.widget_compact, R.layout.widget_compact_narrow)) {
            val view = RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
            assertNull(view.findViewById<TextView>(R.id.widget_elapsed))
            assertNull(view.findViewById<TextView>(R.id.widget_duration))
        }

        // Small cover layout contains only art, title, and play.
        val smallCover = RemoteViews(context.packageName, R.layout.widget_cover_small)
            .apply(context, FrameLayout(context))
        assertEquals("Downtify", smallCover.findViewById<TextView>(R.id.widget_title).text.toString())
        assertNotNull(smallCover.findViewById<ImageView>(R.id.widget_bg))
        assertNotNull(smallCover.findViewById<FrameLayout>(R.id.widget_play_container))
        assertNull(smallCover.findViewById<TextView>(R.id.widget_artist))
        assertNull(smallCover.findViewById<ImageView>(R.id.widget_progress_wave))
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

    @Test fun `cold start with empty player preserves saved track until queue restores`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("player_widget", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putString("media_id", "track-99")
            .putString("title", "Saved Song")
            .putString("artist", "Saved Artist")
            .putString("art", "content://${context.packageName}.artwork/track-99")
            .putInt("palette_seed", 0xFF6B2D5C.toInt())
            .commit()
        val player = ExoPlayer.Builder(context).setLooper(Looper.getMainLooper()).build()
        val tracker = WidgetPlaybackTracker(context, player)
        try {
            tracker.start()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Saved Song", prefs.getString("title", null))
            assertEquals("content://${context.packageName}.artwork/track-99", prefs.getString("art", null))
            assertEquals(0xFF6B2D5C.toInt(), prefs.getInt("palette_seed", 0))
        } finally {
            tracker.stop()
            player.release()
        }
    }

    @Test fun `resolves https artwork uri via artwork cache for casting and uncached tracks`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("player_widget", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val contentUri = android.net.Uri.parse("content://${context.packageName}.artwork/owner/hash123")
        val artworkCache = io.mockk.mockk<com.henriquesebastiao.downtify.core.player.SessionArtworkCache>()
        io.mockk.coEvery { artworkCache.prepare("track-cast", any(), true) } returns contentUri
        val player = ExoPlayer.Builder(context).setLooper(Looper.getMainLooper()).build()
        val tracker = WidgetPlaybackTracker(context, player, artworkCache = artworkCache)
        try {
            tracker.start()
            player.setMediaItem(
                MediaItem.Builder()
                    .setMediaId("track-cast")
                    .setUri("https://example.test/stream")
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Cast Song")
                            .setArtist("Cast Artist")
                            .setArtworkUri(android.net.Uri.parse("https://example.test/cover?size=600"))
                            .build(),
                    )
                    .build(),
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(contentUri.toString(), prefs.getString("art", null))
        } finally {
            tracker.stop()
            player.release()
        }
    }

    @Test fun `duration falls back to metadata or same-track stored value when player duration is unset`() {
        val unset = androidx.media3.common.C.TIME_UNSET
        // Live player duration wins when known.
        assertEquals(210_000L, resolveDurationMs(210_000L, 180_000L, "t1", "t1", 150_000L))
        // Metadata duration used when player.duration is TIME_UNSET.
        assertEquals(180_000L, resolveDurationMs(unset, 180_000L, "t1", "t1", 150_000L))
        // Stored duration preserved ONLY for the same mediaId.
        assertEquals(150_000L, resolveDurationMs(unset, null, "t1", "t1", 150_000L))
        // Different track with unknown duration does not inherit previous track's duration.
        assertEquals(0L, resolveDurationMs(unset, null, "t1", "t2", 150_000L))
        assertEquals(0L, resolveDurationMs(unset, null, "t1", null, 150_000L))
    }

    @Test fun `computeInSampleSize downscales large cover bitmaps safely`() {
        assertEquals(1, computeInSampleSize(300, 300, 360))
        assertEquals(4, computeInSampleSize(1500, 1500, 360))
        assertEquals(8, computeInSampleSize(3000, 3000, 360))
    }

    @Test fun `cleanWidgetTitle strips feat clause only when every featured artist is in artist string`() {
        assertEquals(
            "Minute",
            cleanWidgetTitle("Minute (feat. Playboi Carti & Offset)", "NAV; Metro Boomin; Playboi Carti & Offset"),
        )
        assertEquals(
            "Song",
            cleanWidgetTitle("Song [ft. Guest A, Guest B]", "Main Artist, guest a & guest b"),
        )
        assertEquals(
            "Song (featuring Solo)",
            cleanWidgetTitle("Song (featuring Solo)", "Main Artist"),
        )
        // Partial match: only one of two featured artists is present -> keep original title.
        assertEquals(
            "Minute (feat. Playboi Carti & Offset)",
            cleanWidgetTitle("Minute (feat. Playboi Carti & Offset)", "NAV; Playboi Carti"),
        )
        assertEquals(
            "Regular Track (Remix)",
            cleanWidgetTitle("Regular Track (Remix)", "Artist"),
        )
    }
}
