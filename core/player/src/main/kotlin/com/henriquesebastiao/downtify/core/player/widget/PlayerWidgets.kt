package com.henriquesebastiao.downtify.core.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.henriquesebastiao.downtify.core.model.EpisodeIds
import com.henriquesebastiao.downtify.core.model.StreamIds
import com.henriquesebastiao.downtify.core.player.PlaybackService
import com.henriquesebastiao.downtify.core.player.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class CompactPlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }
}

class ExpandedPlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }
}

class CoverPlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }
}

/** Observe the service's real player, including playback controlled outside the app. */
@UnstableApi
class WidgetPlaybackTracker(
    private val context: Context,
    private val player: Player,
    private val likedIds: StateFlow<Collection<String>> = MutableStateFlow(emptyList()),
) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private var likesJob: Job? = null

    fun start() {
        WidgetRenderer.tracking = true
        player.addListener(this)
        update(player)
        updateProgressTicker(player)
        likesJob = scope.launch {
            likedIds.collect { update(player) }
        }
    }

    fun stop() {
        progressJob?.cancel()
        likesJob?.cancel()
        scope.cancel()
        player.removeListener(this)
        WidgetRenderer.tracking = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(PLAYING, false)
            .putLong(POSITION, player.currentPosition.coerceAtLeast(0))
            .apply()
        WidgetRenderer.refresh(context)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (
            !events.containsAny(
                Player.EVENT_MEDIA_METADATA_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED,
            )
        ) {
            return
        }
        update(player)
        updateProgressTicker(player)
    }

    private fun update(player: Player) {
        val metadata = player.mediaMetadata
        val mediaId = player.currentMediaItem?.mediaId
        val canLike = mediaId != null && !EpisodeIds.isEpisode(mediaId) && !StreamIds.isStream(mediaId)
        val liked = canLike && mediaId in likedIds.value
        val uri = metadata.artworkUri?.takeIf {
            it.scheme == "content" && it.authority == "${context.packageName}.artwork"
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TITLE, metadata.title?.toString())
            .putString(ARTIST, metadata.artist?.toString())
            .putString(ART, uri?.toString())
            .putBoolean(PLAYING, player.playWhenReady && player.playbackState != Player.STATE_ENDED)
            .putBoolean(PODCAST, metadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .putBoolean(CAN_LIKE, canLike)
            .putBoolean(LIKED, liked)
            .putLong(POSITION, player.currentPosition.coerceAtLeast(0))
            .putLong(DURATION, player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0)
            .apply()
        WidgetRenderer.refresh(context)
    }

    private fun updateProgressTicker(player: Player) {
        if (player.isPlaying) {
            if (progressJob?.isActive == true) return
            progressJob = scope.launch {
                while (player.isPlaying) {
                    delay(TICK_INTERVAL_MS)
                    if (player.isPlaying) {
                        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                            .putLong(POSITION, player.currentPosition.coerceAtLeast(0))
                            .apply()
                        WidgetRenderer.refreshProgress(context)
                    }
                }
            }
        } else {
            progressJob?.cancel()
            progressJob = null
        }
    }
}

/** Private receiver: only our immutable pending intents can issue transport commands. */
@UnstableApi
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in setOf(PLAY, PREVIOUS, NEXT, LIKE)) return
        // A BroadcastReceiver is given a ReceiverRestrictedContext. MediaController binds to the
        // service while building, and that bind is forbidden from the receiver context, including
        // when the work is moved into a coroutine. Use the application context for the whole job.
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            var future: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
            try {
                withTimeout(ACTION_TIMEOUT_MS) {
                    val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
                    val connection = MediaController.Builder(app, token).buildAsync()
                    future = connection
                    val controller = connection.await()
                    // The service restores its queue asynchronously after a cold start.
                    while (controller.mediaItemCount == 0) delay(POLL_QUEUE_MS)
                    val podcast = controller.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                    when (action) {
                        PLAY -> if (controller.playWhenReady && controller.playbackState != Player.STATE_ENDED) {
                            controller.pause()
                        } else {
                            if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                            controller.play()
                        }
                        PREVIOUS -> if (podcast) controller.seekBack() else controller.seekToPrevious()
                        NEXT -> if (podcast) controller.seekForward() else controller.seekToNext()
                        LIKE -> controller.sendCustomCommand(
                            SessionCommand(PlaybackService.ACTION_TOGGLE_LIKE, Bundle.EMPTY),
                            Bundle.EMPTY,
                        ).await()
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // No saved queue or no connection: the widget remains an app shortcut.
            } finally {
                future?.let(MediaController::releaseFuture)
                pending.finish()
            }
        }
    }
}

private object WidgetRenderer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var renderJob: Job? = null
    private var lastPalette: WidgetPalette? = null
    var tracking = false

    private enum class Style { COMPACT, EXPANDED, COVER }

    private data class State(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val podcast: Boolean,
        val canLike: Boolean,
        val liked: Boolean,
        val positionMs: Long,
        val durationMs: Long,
    ) {
        val progress: Float
            get() = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    }

    fun refresh(context: Context): Job {
        val app = context.applicationContext
        renderJob?.cancel()
        renderJob = scope.launch {
            val manager = AppWidgetManager.getInstance(app)
            val compactIds = manager.getAppWidgetIds(ComponentName(app, CompactPlayerWidget::class.java))
            val expandedIds = manager.getAppWidgetIds(ComponentName(app, ExpandedPlayerWidget::class.java))
            val coverIds = manager.getAppWidgetIds(ComponentName(app, CoverPlayerWidget::class.java))
            if (compactIds.isEmpty() && expandedIds.isEmpty() && coverIds.isEmpty()) return@launch

            val state = readState(app)
            val artKey = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ART, null)
            val uri = artKey?.let(Uri::parse)
            val isDark = isNightMode(app)
            val density = app.resources.displayMetrics.density

            val (bitmap, palette) = withContext(Dispatchers.IO) {
                val decoded = loadArtwork(app, uri)
                val theme = WidgetCoverTheme.fromBitmap(decoded, isDark, cacheKey = artKey)
                decoded to theme
            }
            lastPalette = palette

            if (compactIds.isNotEmpty()) {
                val backdrop = withContext(Dispatchers.Default) {
                    WidgetCoverTheme.renderAtmosphericBackdrop(
                        artwork = bitmap,
                        palette = palette,
                        widthPx = (COMPACT_BACKDROP_W_DP * density).toInt(),
                        heightPx = (COMPACT_BACKDROP_H_DP * density).toInt(),
                        cornerRadiusPx = CARD_CORNER_DP * density,
                    )
                }
                for (id in compactIds) {
                    val widthDp = widgetWidthDp(manager, id, DEFAULT_WIDE_DP)
                    val views = buildViews(app, Style.COMPACT, state, bitmap, backdrop, palette, widthDp, density)
                    manager.updateAppWidget(id, views)
                }
            }

            if (expandedIds.isNotEmpty()) {
                val backdrop = withContext(Dispatchers.Default) {
                    WidgetCoverTheme.renderAtmosphericBackdrop(
                        artwork = bitmap,
                        palette = palette,
                        widthPx = (EXPANDED_BACKDROP_W_DP * density).toInt(),
                        heightPx = (EXPANDED_BACKDROP_H_DP * density).toInt(),
                        cornerRadiusPx = CARD_CORNER_DP * density,
                    )
                }
                for (id in expandedIds) {
                    val widthDp = widgetWidthDp(manager, id, DEFAULT_WIDE_DP)
                    val views = buildViews(app, Style.EXPANDED, state, bitmap, backdrop, palette, widthDp, density)
                    manager.updateAppWidget(id, views)
                }
            }

            if (coverIds.isNotEmpty()) {
                val fullBleed = withContext(Dispatchers.Default) {
                    WidgetCoverTheme.renderFullBleedCover(
                        artwork = bitmap,
                        palette = palette,
                        sizePx = (COVER_BACKDROP_DP * density).toInt(),
                        cornerRadiusPx = CARD_CORNER_DP * density,
                    )
                }
                for (id in coverIds) {
                    val widthDp = widgetWidthDp(manager, id, DEFAULT_COVER_DP)
                    val views = buildViews(app, Style.COVER, state, bitmap, fullBleed, palette, widthDp, density)
                    manager.updateAppWidget(id, views)
                }
            }
        }
        return checkNotNull(renderJob)
    }

    fun refreshProgress(context: Context) {
        val app = context.applicationContext
        scope.launch {
            val manager = AppWidgetManager.getInstance(app)
            val compactIds = manager.getAppWidgetIds(ComponentName(app, CompactPlayerWidget::class.java))
            val expandedIds = manager.getAppWidgetIds(ComponentName(app, ExpandedPlayerWidget::class.java))
            val coverIds = manager.getAppWidgetIds(ComponentName(app, CoverPlayerWidget::class.java))
            if (compactIds.isEmpty() && expandedIds.isEmpty() && coverIds.isEmpty()) return@launch

            val state = readState(app)
            val palette = lastPalette ?: WidgetCoverTheme.default(isNightMode(app))
            val density = app.resources.displayMetrics.density

            for (id in compactIds) {
                val widthDp = widgetWidthDp(manager, id, DEFAULT_WIDE_DP)
                val wave = renderWave(Style.COMPACT, widthDp, density, state, palette)
                val partial = RemoteViews(app.packageName, R.layout.widget_compact).apply {
                    setTextViewText(R.id.widget_elapsed, time(state.positionMs))
                    setTextViewText(R.id.widget_duration, time(state.durationMs))
                    setImageViewBitmap(R.id.widget_progress_wave, wave)
                }
                manager.partiallyUpdateAppWidget(id, partial)
            }

            for (id in expandedIds) {
                val widthDp = widgetWidthDp(manager, id, DEFAULT_WIDE_DP)
                val wave = renderWave(Style.EXPANDED, widthDp, density, state, palette)
                val partial = RemoteViews(app.packageName, R.layout.widget_expanded).apply {
                    setTextViewText(R.id.widget_elapsed, time(state.positionMs))
                    setTextViewText(R.id.widget_duration, time(state.durationMs))
                    setImageViewBitmap(R.id.widget_progress_wave, wave)
                }
                manager.partiallyUpdateAppWidget(id, partial)
            }

            for (id in coverIds) {
                val widthDp = widgetWidthDp(manager, id, DEFAULT_COVER_DP)
                val wave = renderWave(Style.COVER, widthDp, density, state, palette)
                val partial = RemoteViews(app.packageName, R.layout.widget_cover).apply {
                    setImageViewBitmap(R.id.widget_progress_wave, wave)
                }
                manager.partiallyUpdateAppWidget(id, partial)
            }
        }
    }

    private fun readState(app: Context): State {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return State(
            title = prefs.getString(TITLE, null) ?: app.getString(R.string.widget_empty_title),
            artist = prefs.getString(ARTIST, null) ?: app.getString(R.string.widget_empty_artist),
            playing = tracking && prefs.getBoolean(PLAYING, false),
            podcast = prefs.getBoolean(PODCAST, false),
            canLike = prefs.getBoolean(CAN_LIKE, false),
            liked = prefs.getBoolean(LIKED, false),
            positionMs = prefs.getLong(POSITION, 0),
            durationMs = prefs.getLong(DURATION, 0),
        )
    }

    private fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun widgetWidthDp(manager: AppWidgetManager, widgetId: Int, fallbackDp: Int): Int {
        val width = manager.getAppWidgetOptions(widgetId).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        return if (width > 0) width else fallbackDp
    }

    private fun renderWave(
        style: Style,
        widgetWidthDp: Int,
        density: Float,
        state: State,
        palette: WidgetPalette,
    ): Bitmap {
        val (waveWidthDp, waveHeightDp, compact) = when (style) {
            Style.COMPACT -> Triple((widgetWidthDp - COMPACT_WAVE_OVERHEAD_DP).coerceAtLeast(64), 16, true)
            Style.EXPANDED -> Triple((widgetWidthDp - EXPANDED_WAVE_OVERHEAD_DP).coerceAtLeast(96), 20, false)
            Style.COVER -> Triple((widgetWidthDp - COVER_WAVE_OVERHEAD_DP).coerceAtLeast(80), 14, true)
        }
        val activeColor = if (style == Style.COVER) COVER_WAVE_ACTIVE else palette.primary
        val trackColor = if (style == Style.COVER) COVER_WAVE_TRACK else palette.trackInactive
        return WavyProgressRenderer.render(
            widthPx = (waveWidthDp * density).toInt(),
            heightPx = (waveHeightDp * density).toInt(),
            density = density,
            progress = state.progress,
            playing = state.playing,
            phaseRad = 0f,
            activeColor = activeColor,
            trackColor = trackColor,
            compact = compact,
        )
    }

    private fun loadArtwork(context: Context, uri: Uri?): Bitmap? = try {
        uri?.let {
            context.contentResolver.openInputStream(it)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = 2 })
            }
        }
    } catch (_: Exception) {
        null
    }

    @Suppress("LongParameterList")
    private fun buildViews(
        app: Context,
        style: Style,
        state: State,
        artwork: Bitmap?,
        backdrop: Bitmap,
        palette: WidgetPalette,
        widgetWidthDp: Int,
        density: Float,
    ): RemoteViews {
        val layout = when (style) {
            Style.COMPACT -> R.layout.widget_compact
            Style.EXPANDED -> R.layout.widget_expanded
            Style.COVER -> R.layout.widget_cover
        }
        val waveBitmap = renderWave(style, widgetWidthDp, density, state, palette)
        val playShape = when {
            state.playing -> R.drawable.widget_shape_squircle
            style == Style.EXPANDED -> R.drawable.widget_shape_pill
            else -> R.drawable.widget_shape_circle
        }

        return RemoteViews(app.packageName, layout).apply {
            setImageViewBitmap(R.id.widget_bg, backdrop)
            setTextViewText(R.id.widget_title, state.title)
            setTextViewText(R.id.widget_artist, state.artist)
            setImageViewBitmap(R.id.widget_progress_wave, waveBitmap)
            bindPlayButton(app, this, state, palette, playShape)
            bindRootLaunch(app, this)

            when (style) {
                Style.COMPACT -> bindCompact(app, this, state, artwork, palette)
                Style.EXPANDED -> bindExpanded(app, this, state, artwork, palette)
                Style.COVER -> {
                    setTextColor(R.id.widget_title, COVER_TITLE_COLOR)
                    setTextColor(R.id.widget_artist, COVER_ARTIST_COLOR)
                }
            }
        }
    }

    private fun bindPlayButton(
        app: Context,
        views: RemoteViews,
        state: State,
        palette: WidgetPalette,
        playShape: Int,
    ) {
        views.setImageViewResource(R.id.widget_play_bg, playShape)
        views.setInt(R.id.widget_play_bg, "setColorFilter", palette.primary)
        views.setImageViewResource(
            R.id.widget_play,
            if (state.playing) R.drawable.widget_pause else R.drawable.widget_play,
        )
        views.setInt(R.id.widget_play, "setColorFilter", palette.onPrimary)
        views.setContentDescription(
            R.id.widget_play_container,
            app.getString(if (state.playing) R.string.widget_pause else R.string.widget_play),
        )
        views.setOnClickPendingIntent(R.id.widget_play_container, command(app, PLAY))
    }

    private fun bindRootLaunch(app: Context, views: RemoteViews) {
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
            val launch = PendingIntent.getActivity(
                app,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, launch)
        }
    }

    private fun bindCompact(
        app: Context,
        views: RemoteViews,
        state: State,
        artwork: Bitmap?,
        palette: WidgetPalette,
    ) {
        val nextIcon = if (state.podcast) R.drawable.widget_forward_30 else R.drawable.widget_next
        bindHeaderAndTimes(views, state, artwork, palette)
        views.setInt(R.id.widget_next_bg, "setColorFilter", palette.tonalButtonOnCard)
        views.setImageViewResource(R.id.widget_next, nextIcon)
        views.setInt(R.id.widget_next, "setColorFilter", palette.onContainer)
        views.setContentDescription(
            R.id.widget_next_container,
            app.getString(if (state.podcast) R.string.widget_skip_forward else R.string.widget_next),
        )
        views.setOnClickPendingIntent(R.id.widget_next_container, command(app, NEXT))
    }

    private fun bindExpanded(
        app: Context,
        views: RemoteViews,
        state: State,
        artwork: Bitmap?,
        palette: WidgetPalette,
    ) {
        val prevIcon = if (state.podcast) R.drawable.widget_replay_10 else R.drawable.widget_previous
        val nextIcon = if (state.podcast) R.drawable.widget_forward_30 else R.drawable.widget_next
        bindHeaderAndTimes(views, state, artwork, palette)

        views.setInt(R.id.widget_dock_bg, "setColorFilter", palette.dockContainer)
        views.setInt(R.id.widget_previous_bg, "setColorFilter", palette.tonalButtonOnDock)
        views.setImageViewResource(R.id.widget_previous, prevIcon)
        views.setInt(R.id.widget_previous, "setColorFilter", palette.onContainer)
        views.setContentDescription(
            R.id.widget_previous_container,
            app.getString(if (state.podcast) R.string.widget_skip_back else R.string.widget_previous),
        )
        views.setOnClickPendingIntent(R.id.widget_previous_container, command(app, PREVIOUS))

        views.setInt(R.id.widget_next_bg, "setColorFilter", palette.tonalButtonOnDock)
        views.setImageViewResource(R.id.widget_next, nextIcon)
        views.setInt(R.id.widget_next, "setColorFilter", palette.onContainer)
        views.setContentDescription(
            R.id.widget_next_container,
            app.getString(if (state.podcast) R.string.widget_skip_forward else R.string.widget_next),
        )
        views.setOnClickPendingIntent(R.id.widget_next_container, command(app, NEXT))

        bindLikeButton(app, views, state, palette)
    }

    private fun bindHeaderAndTimes(
        views: RemoteViews,
        state: State,
        artwork: Bitmap?,
        palette: WidgetPalette,
    ) {
        views.setTextColor(R.id.widget_title, palette.onContainer)
        views.setTextColor(R.id.widget_artist, palette.onContainerMuted)
        views.setTextColor(R.id.widget_elapsed, palette.onContainerMuted)
        views.setTextColor(R.id.widget_duration, palette.onContainerMuted)
        views.setTextViewText(R.id.widget_elapsed, time(state.positionMs))
        views.setTextViewText(R.id.widget_duration, time(state.durationMs))
        bindArtwork(views, artwork, palette)
    }

    private fun bindLikeButton(
        app: Context,
        views: RemoteViews,
        state: State,
        palette: WidgetPalette,
    ) {
        views.setViewVisibility(R.id.widget_like_container, if (state.canLike) View.VISIBLE else View.GONE)
        if (!state.canLike) return
        views.setInt(
            R.id.widget_like_bg,
            "setColorFilter",
            if (state.liked) palette.likedButton else palette.tonalButtonOnCard,
        )
        views.setImageViewResource(
            R.id.widget_like,
            if (state.liked) R.drawable.widget_favorite_filled else R.drawable.widget_favorite,
        )
        views.setInt(
            R.id.widget_like,
            "setColorFilter",
            if (state.liked) palette.primary else palette.onContainer,
        )
        views.setContentDescription(
            R.id.widget_like_container,
            app.getString(if (state.liked) R.string.player_unlike else R.string.player_like),
        )
        views.setOnClickPendingIntent(R.id.widget_like_container, command(app, LIKE))
    }

    private fun bindArtwork(views: RemoteViews, artwork: Bitmap?, palette: WidgetPalette) {
        if (artwork != null) {
            views.setImageViewBitmap(R.id.widget_art, artwork)
            views.setInt(R.id.widget_art, "setColorFilter", 0)
        } else {
            views.setImageViewResource(R.id.widget_art, R.drawable.widget_music)
            views.setInt(R.id.widget_art, "setColorFilter", palette.onContainerMuted)
        }
    }

    private fun time(milliseconds: Long): String {
        val seconds = (milliseconds.coerceAtLeast(0) / 1_000).toInt()
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    private fun command(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        action.hashCode(),
        Intent(context, WidgetActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private const val PREFS = "player_widget"
private const val TITLE = "title"
private const val ARTIST = "artist"
private const val ART = "art"
private const val PLAYING = "playing"
private const val PODCAST = "podcast"
private const val CAN_LIKE = "can_like"
private const val LIKED = "liked"
private const val POSITION = "position"
private const val DURATION = "duration"

private const val PLAY = "com.henriquesebastiao.downtify.widget.PLAY"
private const val PREVIOUS = "com.henriquesebastiao.downtify.widget.PREVIOUS"
private const val NEXT = "com.henriquesebastiao.downtify.widget.NEXT"
private const val LIKE = "com.henriquesebastiao.downtify.widget.LIKE"

private const val TICK_INTERVAL_MS = 1_000L
private const val ACTION_TIMEOUT_MS = 9_000L
private const val POLL_QUEUE_MS = 100L

private const val CARD_CORNER_DP = 28f
private const val COMPACT_BACKDROP_W_DP = 320
private const val COMPACT_BACKDROP_H_DP = 104
private const val EXPANDED_BACKDROP_W_DP = 320
private const val EXPANDED_BACKDROP_H_DP = 196
private const val COVER_BACKDROP_DP = 180

private const val DEFAULT_WIDE_DP = 320
private const val DEFAULT_COVER_DP = 160
private const val COMPACT_WAVE_OVERHEAD_DP = 236
private const val EXPANDED_WAVE_OVERHEAD_DP = 100
private const val COVER_WAVE_OVERHEAD_DP = 20

private const val COVER_TITLE_COLOR = 0xFFFFFFFF.toInt()
private const val COVER_ARTIST_COLOR = 0xD9FFFFFF.toInt()
private const val COVER_WAVE_ACTIVE = 0xFFFFFFFF.toInt()
private const val COVER_WAVE_TRACK = 0x59FFFFFF
