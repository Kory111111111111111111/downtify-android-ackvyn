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
import android.os.Build
import android.os.Bundle
import android.util.SizeF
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
import com.henriquesebastiao.downtify.core.player.MediaItems
import com.henriquesebastiao.downtify.core.player.PlaybackService
import com.henriquesebastiao.downtify.core.player.R
import com.henriquesebastiao.downtify.core.player.SessionArtworkCache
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
    private val artworkCache: SessionArtworkCache? = null,
) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private var likesJob: Job? = null
    private var artworkJob: Job? = null
    private var artworkJobKey: Pair<String, String>? = null
    private var hadMediaItem = false

    fun start() {
        WidgetRenderer.tracking = true
        hadMediaItem = player.currentMediaItem != null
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
        artworkJob?.cancel()
        artworkJobKey = null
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
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val mediaId = player.currentMediaItem?.mediaId
        val storedMediaId = prefs.getString(MEDIA_ID, null)
        // Cold service start before saved queue finishes restoring: do not wipe cached track/art
        // (doing so causes the widgets to flash the default green empty state on Play).
        if (mediaId == null && !hadMediaItem && storedMediaId != null) {
            return
        }
        if (mediaId != null) {
            hadMediaItem = true
        } else {
            hadMediaItem = false
        }

        val metadata = player.mediaMetadata
        val sameTrack = mediaId != null && mediaId == storedMediaId
        val canLike = mediaId != null && !EpisodeIds.isEpisode(mediaId) && !StreamIds.isStream(mediaId)
        val liked = canLike && mediaId in likedIds.value
        val uri = metadata.artworkUri?.takeIf {
            it.scheme == "content" && it.authority == "${context.packageName}.artwork"
        }
        val resolvedArt = cachedText(uri?.toString(), prefs, ART, sameTrack)
        val remoteArtSource = resolveRemoteArtSource(player, mediaId, resolvedArt)
        writeTrackPrefs(prefs, player, mediaId, storedMediaId, sameTrack, canLike, liked, resolvedArt, remoteArtSource)
        WidgetRenderer.refresh(context)
        syncRemoteArtwork(player, mediaId, resolvedArt, remoteArtSource)
    }

    private fun resolveRemoteArtSource(player: Player, mediaId: String?, resolvedArt: String?): Uri? {
        if (resolvedArt != null || mediaId == null || artworkCache == null) return null
        val candidate = player.currentMediaItem?.let(MediaItems::originalArtwork) ?: player.mediaMetadata.artworkUri
        return candidate?.takeIf { it.scheme in setOf("http", "https") }
    }

    @Suppress("LongParameterList")
    private fun writeTrackPrefs(
        prefs: android.content.SharedPreferences,
        player: Player,
        mediaId: String?,
        storedMediaId: String?,
        sameTrack: Boolean,
        canLike: Boolean,
        liked: Boolean,
        resolvedArt: String?,
        remoteArtSource: Uri?,
    ) {
        val metadata = player.mediaMetadata
        val durationMs = resolveDurationMs(
            playerDurationMs = player.duration,
            metadataDurationMs = metadata.durationMs,
            storedMediaId = storedMediaId,
            currentMediaId = mediaId,
            storedDurationMs = prefs.getLong(DURATION, 0L),
        )
        val editor = prefs.edit()
            .putString(MEDIA_ID, mediaId)
            .putString(TITLE, cachedText(metadata.title, prefs, TITLE, sameTrack))
            .putString(ARTIST, cachedText(metadata.artist, prefs, ARTIST, sameTrack))
            .putString(ART, resolvedArt)
            .putBoolean(PLAYING, player.playWhenReady && player.playbackState != Player.STATE_ENDED)
            .putBoolean(PODCAST, metadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .putBoolean(CAN_LIKE, canLike)
            .putBoolean(LIKED, liked)
            .putLong(POSITION, player.currentPosition.coerceAtLeast(0))
            .putLong(DURATION, durationMs)
        if (!sameTrack && resolvedArt == null && remoteArtSource == null) {
            editor.remove(PALETTE_SEED)
        }
        editor.apply()
    }

    private fun syncRemoteArtwork(player: Player, mediaId: String?, resolvedArt: String?, remoteArtSource: Uri?) {
        if (resolvedArt != null) {
            artworkJob?.cancel()
            artworkJobKey = null
            return
        }
        val cache = artworkCache ?: return
        if (remoteArtSource == null || mediaId == null) return
        val key = mediaId to remoteArtSource.toString()
        if (artworkJobKey == key && artworkJob?.isActive == true) return
        artworkJob?.cancel()
        artworkJobKey = key
        artworkJob = scope.launch {
            val contentUri = cache.prepare(mediaId, remoteArtSource, allowNetwork = true)
            if (player.currentMediaItem?.mediaId != mediaId) return@launch
            val artPrefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            if (contentUri != null) {
                artPrefs.putString(ART, contentUri.toString())
            } else {
                artPrefs.remove(PALETTE_SEED)
            }
            artPrefs.apply()
            WidgetRenderer.refresh(context)
        }
    }

    private fun cachedText(
        value: CharSequence?,
        prefs: android.content.SharedPreferences,
        key: String,
        sameTrack: Boolean,
    ): String? = value?.toString() ?: if (sameTrack) prefs.getString(key, null) else null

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
            val density = app.resources.displayMetrics.density

            val (bitmap, artThumb, palette) = loadPresentation(app, density)
            lastPalette = palette

            if (compactIds.isNotEmpty()) {
                refreshCompact(app, manager, compactIds, state, bitmap, artThumb, palette, density)
            }
            if (expandedIds.isNotEmpty()) {
                refreshExpanded(app, manager, expandedIds, state, bitmap, artThumb, palette, density)
            }
            if (coverIds.isNotEmpty()) {
                refreshCover(app, manager, coverIds, state, bitmap, palette, density)
            }
        }
        return checkNotNull(renderJob)
    }

    @Suppress("LongParameterList")
    private suspend fun refreshCompact(
        app: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        state: WidgetState,
        bitmap: Bitmap?,
        artThumb: Bitmap?,
        palette: WidgetPalette,
        density: Float,
    ) {
        val backdrop = withContext(Dispatchers.Default) {
            WidgetCoverTheme.renderAtmosphericBackdrop(
                artwork = bitmap,
                palette = palette,
                widthPx = (COMPACT_BACKDROP_W_DP * density).toInt(),
                heightPx = (COMPACT_BACKDROP_H_DP * density).toInt(),
            )
        }
        for (id in ids) {
            val widthDp = widgetWidthDp(manager, id, DEFAULT_WIDE_DP)
            val views = WidgetViews.buildResponsiveCompact(app, state, artThumb, backdrop, palette, widthDp, density)
            manager.updateAppWidget(id, views)
        }
    }

    @Suppress("LongParameterList")
    private suspend fun refreshExpanded(
        app: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        state: WidgetState,
        bitmap: Bitmap?,
        artThumb: Bitmap?,
        palette: WidgetPalette,
        density: Float,
    ) {
        val backdrop = withContext(Dispatchers.Default) {
            WidgetCoverTheme.renderAtmosphericBackdrop(
                artwork = bitmap,
                palette = palette,
                widthPx = (EXPANDED_BACKDROP_W_DP * density).toInt(),
                heightPx = (EXPANDED_BACKDROP_H_DP * density).toInt(),
            )
        }
        for (id in ids) {
            val (widthDp, heightDp) = widgetSizeDp(manager, id, DEFAULT_WIDE_DP, DEFAULT_EXPANDED_H_DP)
            val views = WidgetViews.buildResponsiveExpanded(
                app,
                state,
                artThumb,
                backdrop,
                palette,
                widthDp,
                heightDp,
                density,
            )
            manager.updateAppWidget(id, views)
        }
    }

    @Suppress("LongParameterList")
    private suspend fun refreshCover(
        app: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        state: WidgetState,
        bitmap: Bitmap?,
        palette: WidgetPalette,
        density: Float,
    ) {
        for (id in ids) {
            val (widthDp, heightDp) = widgetSizeDp(manager, id, DEFAULT_COVER_DP, DEFAULT_COVER_DP)
            val fullBleed = withContext(Dispatchers.Default) {
                WidgetCoverTheme.renderFullBleedCover(
                    artwork = bitmap,
                    palette = palette,
                    widthPx = (widthDp * density).toInt(),
                    heightPx = (heightDp * density).toInt(),
                )
            }
            val views = WidgetViews.buildResponsiveCover(app, state, fullBleed, palette, widthDp, heightDp, density)
            manager.updateAppWidget(id, views)
        }
    }

    private suspend fun loadPresentation(app: Context, density: Float): Triple<Bitmap?, Bitmap?, WidgetPalette> {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val artKey = prefs.getString(ART, null)
        val uri = artKey?.let(Uri::parse)
        val isDark = isNightMode(app)
        return withContext(Dispatchers.IO) {
            val decoded = loadArtwork(app, uri, maxDimPx = ART_COVER_MAX_PX)
            val thumbMaxPx = (ART_THUMB_DP * density).toInt().coerceIn(96, ART_THUMB_MAX_PX)
            val thumb = decoded?.let { downscaleBitmap(it, thumbMaxPx) }
            val seed = WidgetCoverTheme.extractSeed(decoded, cacheKey = artKey)
            val theme = when {
                seed != null -> {
                    prefs.edit().putInt(PALETTE_SEED, seed).apply()
                    WidgetCoverTheme.fromSeed(seed, isDark)
                }

                artKey != null && prefs.contains(PALETTE_SEED) -> {
                    WidgetCoverTheme.fromSeed(prefs.getInt(PALETTE_SEED, 0), isDark)
                }

                else -> WidgetCoverTheme.default(isDark)
            }
            Triple(decoded, thumb, theme)
        }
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
            val isDark = isNightMode(app)
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val palette = lastPalette
                ?: if (prefs.contains(PALETTE_SEED)) {
                    WidgetCoverTheme.fromSeed(prefs.getInt(PALETTE_SEED, 0), isDark)
                } else {
                    WidgetCoverTheme.default(isDark)
                }
            val density = app.resources.displayMetrics.density

            for (id in compactIds) {
                val widthDp = widgetWidthDp(manager, id, DEFAULT_WIDE_DP)
                val partial = WidgetViews.buildResponsiveCompactProgress(app, state, palette, widthDp, density)
                manager.partiallyUpdateAppWidget(id, partial)
            }

            for (id in expandedIds) {
                val (widthDp, heightDp) = widgetSizeDp(manager, id, DEFAULT_WIDE_DP, DEFAULT_EXPANDED_H_DP)
                val partial = WidgetViews.buildResponsiveExpandedProgress(
                    app,
                    state,
                    palette,
                    widthDp,
                    heightDp,
                    density,
                )
                manager.partiallyUpdateAppWidget(id, partial)
            }

            for (id in coverIds) {
                val (widthDp, heightDp) = widgetSizeDp(manager, id, DEFAULT_COVER_DP, DEFAULT_COVER_DP)
                val partial = WidgetViews.buildResponsiveCoverProgress(app, state, palette, widthDp, heightDp, density)
                manager.partiallyUpdateAppWidget(id, partial)
            }
        }
    }

    private fun readState(app: Context): WidgetState {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return WidgetState(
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

    private fun widgetSizeDp(
        manager: AppWidgetManager,
        widgetId: Int,
        fallbackWidthDp: Int,
        fallbackHeightDp: Int,
    ): Pair<Int, Int> {
        val options = manager.getAppWidgetOptions(widgetId)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        return (if (width > 0) width else fallbackWidthDp) to (if (height > 0) height else fallbackHeightDp)
    }

    private fun loadArtwork(context: Context, uri: Uri?, maxDimPx: Int): Bitmap? = try {
        uri?.let { artUri ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(artUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx)
            val decoded = context.contentResolver.openInputStream(artUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            } ?: return null
            val scaled = downscaleBitmap(decoded, maxDimPx)
            if (scaled !== decoded) decoded.recycle()
            scaled
        }
    } catch (_: Exception) {
        null
    }

    private fun downscaleBitmap(source: Bitmap, maxDimPx: Int): Bitmap {
        val maxSide = maxOf(source.width, source.height)
        if (maxSide <= maxDimPx) return source
        val scale = maxDimPx.toFloat() / maxSide
        val targetW = (source.width * scale).toInt().coerceAtLeast(1)
        val targetH = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }
}

private data class WidgetState(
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

private object WidgetViews {
    private enum class Style { COMPACT, EXPANDED, COVER }

    private fun renderWave(
        style: Style,
        widgetWidthDp: Int,
        overheadDp: Int,
        density: Float,
        state: WidgetState,
        palette: WidgetPalette,
    ): Bitmap {
        val (waveWidthDp, waveHeightDp, compact) = when (style) {
            Style.COMPACT -> Triple((widgetWidthDp - overheadDp).coerceAtLeast(64), 16, true)
            Style.EXPANDED -> Triple((widgetWidthDp - overheadDp).coerceAtLeast(96), 20, false)
            Style.COVER -> Triple((widgetWidthDp - overheadDp).coerceAtLeast(80), 14, true)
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

    @Suppress("LongParameterList")
    fun buildResponsiveCompact(
        app: Context,
        state: WidgetState,
        artwork: Bitmap?,
        backdrop: Bitmap,
        palette: WidgetPalette,
        widthDp: Int,
        density: Float,
    ): RemoteViews {
        val narrow = buildCompactViews(
            app = app,
            layout = R.layout.widget_compact_narrow,
            includeNext = false,
            overheadDp = COMPACT_NARROW_WAVE_OVERHEAD_DP,
            state = state,
            artwork = artwork,
            backdrop = backdrop,
            palette = palette,
            widgetWidthDp = widthDp.coerceAtMost(COMPACT_FULL_MIN_W_DP - 1),
            density = density,
        )
        val full = buildCompactViews(
            app = app,
            layout = R.layout.widget_compact,
            includeNext = true,
            overheadDp = COMPACT_WAVE_OVERHEAD_DP,
            state = state,
            artwork = artwork,
            backdrop = backdrop,
            palette = palette,
            widgetWidthDp = widthDp.coerceAtLeast(COMPACT_FULL_MIN_W_DP),
            density = density,
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(COMPACT_NARROW_W_DP, COMPACT_H_DP) to narrow,
                    SizeF(COMPACT_FULL_MIN_W_DP.toFloat(), COMPACT_H_DP) to full,
                ),
            )
        } else {
            if (widthDp < COMPACT_FULL_MIN_W_DP) narrow else full
        }
    }

    fun buildResponsiveCompactProgress(
        app: Context,
        state: WidgetState,
        palette: WidgetPalette,
        widthDp: Int,
        density: Float,
    ): RemoteViews {
        val narrow = RemoteViews(app.packageName, R.layout.widget_compact_narrow).apply {
            setImageViewBitmap(
                R.id.widget_progress_wave,
                renderWave(
                    Style.COMPACT,
                    widthDp.coerceAtMost(COMPACT_FULL_MIN_W_DP - 1),
                    COMPACT_NARROW_WAVE_OVERHEAD_DP,
                    density,
                    state,
                    palette,
                ),
            )
        }
        val full = RemoteViews(app.packageName, R.layout.widget_compact).apply {
            setImageViewBitmap(
                R.id.widget_progress_wave,
                renderWave(
                    Style.COMPACT,
                    widthDp.coerceAtLeast(COMPACT_FULL_MIN_W_DP),
                    COMPACT_WAVE_OVERHEAD_DP,
                    density,
                    state,
                    palette,
                ),
            )
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(COMPACT_NARROW_W_DP, COMPACT_H_DP) to narrow,
                    SizeF(COMPACT_FULL_MIN_W_DP.toFloat(), COMPACT_H_DP) to full,
                ),
            )
        } else {
            if (widthDp < COMPACT_FULL_MIN_W_DP) narrow else full
        }
    }

    @Suppress("LongParameterList")
    fun buildResponsiveExpanded(
        app: Context,
        state: WidgetState,
        artwork: Bitmap?,
        backdrop: Bitmap,
        palette: WidgetPalette,
        widthDp: Int,
        heightDp: Int,
        density: Float,
    ): RemoteViews {
        val shortViews = buildExpandedViews(
            app = app,
            layout = R.layout.widget_expanded_short,
            overheadDp = EXPANDED_SHORT_WAVE_OVERHEAD_DP,
            state = state,
            artwork = artwork,
            backdrop = backdrop,
            palette = palette,
            widgetWidthDp = widthDp,
            density = density,
        )
        val fullViews = buildExpandedViews(
            app = app,
            layout = R.layout.widget_expanded,
            overheadDp = EXPANDED_WAVE_OVERHEAD_DP,
            state = state,
            artwork = artwork,
            backdrop = backdrop,
            palette = palette,
            widgetWidthDp = widthDp,
            density = density,
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(EXPANDED_SHORT_W_DP, EXPANDED_SHORT_H_DP) to shortViews,
                    SizeF(EXPANDED_FULL_W_DP, EXPANDED_FULL_MIN_H_DP.toFloat()) to fullViews,
                ),
            )
        } else {
            if (heightDp < EXPANDED_FULL_MIN_H_DP) shortViews else fullViews
        }
    }

    @Suppress("LongParameterList")
    fun buildResponsiveExpandedProgress(
        app: Context,
        state: WidgetState,
        palette: WidgetPalette,
        widthDp: Int,
        heightDp: Int,
        density: Float,
    ): RemoteViews {
        val shortViews = RemoteViews(app.packageName, R.layout.widget_expanded_short).apply {
            setTextViewText(R.id.widget_elapsed, time(state.positionMs))
            setTextViewText(R.id.widget_duration, time(state.durationMs))
            setImageViewBitmap(
                R.id.widget_progress_wave,
                renderWave(Style.EXPANDED, widthDp, EXPANDED_SHORT_WAVE_OVERHEAD_DP, density, state, palette),
            )
        }
        val fullViews = RemoteViews(app.packageName, R.layout.widget_expanded).apply {
            setTextViewText(R.id.widget_elapsed, time(state.positionMs))
            setTextViewText(R.id.widget_duration, time(state.durationMs))
            setImageViewBitmap(
                R.id.widget_progress_wave,
                renderWave(Style.EXPANDED, widthDp, EXPANDED_WAVE_OVERHEAD_DP, density, state, palette),
            )
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(EXPANDED_SHORT_W_DP, EXPANDED_SHORT_H_DP) to shortViews,
                    SizeF(EXPANDED_FULL_W_DP, EXPANDED_FULL_MIN_H_DP.toFloat()) to fullViews,
                ),
            )
        } else {
            if (heightDp < EXPANDED_FULL_MIN_H_DP) shortViews else fullViews
        }
    }

    @Suppress("LongParameterList")
    fun buildResponsiveCover(
        app: Context,
        state: WidgetState,
        backdrop: Bitmap,
        palette: WidgetPalette,
        widthDp: Int,
        heightDp: Int,
        density: Float,
    ): RemoteViews {
        val smallViews = buildCoverViews(
            app = app,
            small = true,
            state = state,
            backdrop = backdrop,
            palette = palette,
            widgetWidthDp = widthDp,
            density = density,
        )
        val fullViews = buildCoverViews(
            app = app,
            small = false,
            state = state,
            backdrop = backdrop,
            palette = palette,
            widgetWidthDp = widthDp.coerceAtLeast(COVER_FULL_MIN_DP),
            density = density,
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(COVER_SMALL_DP, COVER_SMALL_DP) to smallViews,
                    SizeF(COVER_FULL_MIN_DP.toFloat(), COVER_FULL_MIN_DP.toFloat()) to fullViews,
                ),
            )
        } else {
            if (widthDp < COVER_FULL_MIN_DP || heightDp < COVER_FULL_MIN_DP) smallViews else fullViews
        }
    }

    @Suppress("LongParameterList")
    fun buildResponsiveCoverProgress(
        app: Context,
        state: WidgetState,
        palette: WidgetPalette,
        widthDp: Int,
        heightDp: Int,
        density: Float,
    ): RemoteViews {
        val smallViews = RemoteViews(app.packageName, R.layout.widget_cover_small)
        val fullViews = RemoteViews(app.packageName, R.layout.widget_cover).apply {
            setImageViewBitmap(
                R.id.widget_progress_wave,
                renderWave(
                    Style.COVER,
                    widthDp.coerceAtLeast(COVER_FULL_MIN_DP),
                    COVER_WAVE_OVERHEAD_DP,
                    density,
                    state,
                    palette,
                ),
            )
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(COVER_SMALL_DP, COVER_SMALL_DP) to smallViews,
                    SizeF(COVER_FULL_MIN_DP.toFloat(), COVER_FULL_MIN_DP.toFloat()) to fullViews,
                ),
            )
        } else {
            if (widthDp < COVER_FULL_MIN_DP || heightDp < COVER_FULL_MIN_DP) smallViews else fullViews
        }
    }

    @Suppress("LongParameterList")
    private fun buildCompactViews(
        app: Context,
        layout: Int,
        includeNext: Boolean,
        overheadDp: Int,
        state: WidgetState,
        artwork: Bitmap?,
        backdrop: Bitmap,
        palette: WidgetPalette,
        widgetWidthDp: Int,
        density: Float,
    ): RemoteViews {
        val waveBitmap = renderWave(Style.COMPACT, widgetWidthDp, overheadDp, density, state, palette)
        val playShape = if (state.playing) R.drawable.widget_shape_squircle else R.drawable.widget_shape_circle
        val displayTitle = cleanWidgetTitle(state.title, state.artist)

        return RemoteViews(app.packageName, layout).apply {
            setImageViewBitmap(R.id.widget_bg, backdrop)
            setTextViewText(R.id.widget_title, displayTitle)
            setTextViewText(R.id.widget_artist, state.artist)
            setImageViewBitmap(R.id.widget_progress_wave, waveBitmap)
            bindPlayButton(app, this, state, palette, playShape)
            bindRootLaunch(app, this)
            bindHeader(this, artwork, palette)
            if (includeNext) {
                val nextIcon = if (state.podcast) R.drawable.widget_forward_30 else R.drawable.widget_next
                setInt(R.id.widget_next_bg, "setColorFilter", palette.tonalButtonOnCard)
                setImageViewResource(R.id.widget_next, nextIcon)
                setInt(R.id.widget_next, "setColorFilter", palette.onContainer)
                setContentDescription(
                    R.id.widget_next_container,
                    app.getString(if (state.podcast) R.string.widget_skip_forward else R.string.widget_next),
                )
                setOnClickPendingIntent(R.id.widget_next_container, command(app, NEXT))
            }
        }
    }

    @Suppress("LongParameterList")
    private fun buildExpandedViews(
        app: Context,
        layout: Int,
        overheadDp: Int,
        state: WidgetState,
        artwork: Bitmap?,
        backdrop: Bitmap,
        palette: WidgetPalette,
        widgetWidthDp: Int,
        density: Float,
    ): RemoteViews {
        val waveBitmap = renderWave(Style.EXPANDED, widgetWidthDp, overheadDp, density, state, palette)
        val playShape = if (state.playing) R.drawable.widget_shape_squircle else R.drawable.widget_shape_pill
        val displayTitle = cleanWidgetTitle(state.title, state.artist)

        return RemoteViews(app.packageName, layout).apply {
            setImageViewBitmap(R.id.widget_bg, backdrop)
            setTextViewText(R.id.widget_title, displayTitle)
            setTextViewText(R.id.widget_artist, state.artist)
            setImageViewBitmap(R.id.widget_progress_wave, waveBitmap)
            bindPlayButton(app, this, state, palette, playShape)
            bindRootLaunch(app, this)
            bindExpanded(app, this, state, artwork, palette)
        }
    }

    @Suppress("LongParameterList")
    private fun buildCoverViews(
        app: Context,
        small: Boolean,
        state: WidgetState,
        backdrop: Bitmap,
        palette: WidgetPalette,
        widgetWidthDp: Int,
        density: Float,
    ): RemoteViews {
        val layout = if (small) R.layout.widget_cover_small else R.layout.widget_cover
        val playShape = if (state.playing) R.drawable.widget_shape_squircle else R.drawable.widget_shape_circle
        val displayTitle = cleanWidgetTitle(state.title, state.artist)

        return RemoteViews(app.packageName, layout).apply {
            setImageViewBitmap(R.id.widget_bg, backdrop)
            setTextViewText(R.id.widget_title, displayTitle)
            setTextColor(R.id.widget_title, COVER_TITLE_COLOR)
            if (!small) {
                val waveBitmap = renderWave(
                    Style.COVER,
                    widgetWidthDp,
                    COVER_WAVE_OVERHEAD_DP,
                    density,
                    state,
                    palette,
                )
                setTextViewText(R.id.widget_artist, state.artist)
                setTextColor(R.id.widget_artist, COVER_ARTIST_COLOR)
                setImageViewBitmap(R.id.widget_progress_wave, waveBitmap)
            }
            bindPlayButton(app, this, state, palette, playShape)
            bindRootLaunch(app, this)
        }
    }

    private fun bindPlayButton(
        app: Context,
        views: RemoteViews,
        state: WidgetState,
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

    private fun bindExpanded(
        app: Context,
        views: RemoteViews,
        state: WidgetState,
        artwork: Bitmap?,
        palette: WidgetPalette,
    ) {
        val prevIcon = if (state.podcast) R.drawable.widget_replay_10 else R.drawable.widget_previous
        val nextIcon = if (state.podcast) R.drawable.widget_forward_30 else R.drawable.widget_next
        bindHeader(views, artwork, palette)
        views.setTextColor(R.id.widget_elapsed, palette.onContainerMuted)
        views.setTextColor(R.id.widget_duration, palette.onContainerMuted)
        views.setTextViewText(R.id.widget_elapsed, time(state.positionMs))
        views.setTextViewText(R.id.widget_duration, time(state.durationMs))

        views.setInt(R.id.widget_previous_bg, "setColorFilter", palette.tonalButtonOnCard)
        views.setImageViewResource(R.id.widget_previous, prevIcon)
        views.setInt(R.id.widget_previous, "setColorFilter", palette.onContainer)
        views.setContentDescription(
            R.id.widget_previous_container,
            app.getString(if (state.podcast) R.string.widget_skip_back else R.string.widget_previous),
        )
        views.setOnClickPendingIntent(R.id.widget_previous_container, command(app, PREVIOUS))

        views.setInt(R.id.widget_next_bg, "setColorFilter", palette.tonalButtonOnCard)
        views.setImageViewResource(R.id.widget_next, nextIcon)
        views.setInt(R.id.widget_next, "setColorFilter", palette.onContainer)
        views.setContentDescription(
            R.id.widget_next_container,
            app.getString(if (state.podcast) R.string.widget_skip_forward else R.string.widget_next),
        )
        views.setOnClickPendingIntent(R.id.widget_next_container, command(app, NEXT))

        bindLikeButton(app, views, state, palette)
    }

    private fun bindHeader(views: RemoteViews, artwork: Bitmap?, palette: WidgetPalette) {
        views.setTextColor(R.id.widget_title, palette.onContainer)
        views.setTextColor(R.id.widget_artist, palette.onContainerMuted)
        bindArtwork(views, artwork, palette)
    }

    private fun bindLikeButton(app: Context, views: RemoteViews, state: WidgetState, palette: WidgetPalette) {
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

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun command(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        action.hashCode(),
        Intent(context, WidgetActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private const val PREFS = "player_widget"
private const val MEDIA_ID = "media_id"
private const val TITLE = "title"
private const val ARTIST = "artist"
private const val ART = "art"
private const val PLAYING = "playing"
private const val PODCAST = "podcast"
private const val CAN_LIKE = "can_like"
private const val LIKED = "liked"
private const val POSITION = "position"
private const val DURATION = "duration"
private const val PALETTE_SEED = "palette_seed"

private const val PLAY = "com.henriquesebastiao.downtify.widget.PLAY"
private const val PREVIOUS = "com.henriquesebastiao.downtify.widget.PREVIOUS"
private const val NEXT = "com.henriquesebastiao.downtify.widget.NEXT"
private const val LIKE = "com.henriquesebastiao.downtify.widget.LIKE"

private const val TICK_INTERVAL_MS = 1_000L
private const val ACTION_TIMEOUT_MS = 9_000L
private const val POLL_QUEUE_MS = 100L

private const val COMPACT_BACKDROP_W_DP = 320
private const val COMPACT_BACKDROP_H_DP = 104
private const val EXPANDED_BACKDROP_W_DP = 320
private const val EXPANDED_BACKDROP_H_DP = 196

private const val ART_COVER_MAX_PX = 360
private const val ART_THUMB_DP = 80
private const val ART_THUMB_MAX_PX = 240

private const val DEFAULT_WIDE_DP = 320
private const val DEFAULT_EXPANDED_H_DP = 180
private const val DEFAULT_COVER_DP = 165

// Responsive size breakpoints for RemoteViews size mapping (API 31+) and fallback below.
private const val COMPACT_NARROW_W_DP = 220f
private const val COMPACT_FULL_MIN_W_DP = 280
private const val COMPACT_H_DP = 100f
private const val EXPANDED_SHORT_W_DP = 220f
private const val EXPANDED_SHORT_H_DP = 140f
private const val EXPANDED_FULL_W_DP = 250f
private const val EXPANDED_FULL_MIN_H_DP = 180
private const val COVER_SMALL_DP = 120f
private const val COVER_FULL_MIN_DP = 165

// Derived from widget_compact.xml: root padding (12+12) + art (72) + middle padding (12+8) +
// play (48) + next margin/width (8+48) = 220dp.
private const val COMPACT_WAVE_OVERHEAD_DP = 24 + 72 + 20 + 48 + 56

// Derived from widget_compact_narrow.xml: root padding (12+12) + art (64) + middle padding (12+8) + play (48) = 156dp.
private const val COMPACT_NARROW_WAVE_OVERHEAD_DP = 24 + 64 + 20 + 48

// Derived from widget_expanded.xml: root padding (16+16) + elapsed/margins/duration (34+8+8+34) = 116dp.
private const val EXPANDED_WAVE_OVERHEAD_DP = 32 + 84

// Derived from widget_expanded_short.xml: root padding (12+12) + elapsed/margins/duration (34+8+8+34) = 108dp.
private const val EXPANDED_SHORT_WAVE_OVERHEAD_DP = 24 + 84

// Derived from widget_cover.xml: root padding (16+16) = 32dp.
private const val COVER_WAVE_OVERHEAD_DP = 32

private val FEAT_CLAUSE_REGEX = Regex("""(?i)\s*[\(\[]\s*(?:feat\.?|ft\.?|featuring)\s+([^\)\]]+)[\)\]]""")
private val FEAT_SPLIT_REGEX = Regex("""(?i)\s*(?:,|&|;|\band\b|\bx\b)\s*""")

/**
 * Strips `(feat. X)` / `[ft. X]` / `(featuring X)` from [title] only when every featured artist
 * in `X` already appears in [artist] (case-insensitive).
 */
internal fun cleanWidgetTitle(title: String, artist: String): String {
    if (title.isBlank() || artist.isBlank()) return title
    val cleaned = FEAT_CLAUSE_REGEX.replace(title) { match ->
        val featured = match.groupValues[1]
            .split(FEAT_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (featured.isNotEmpty() && featured.all { artist.contains(it, ignoreCase = true) }) {
            ""
        } else {
            match.value
        }
    }.trim()
    return cleaned.ifEmpty { title }
}

/**
 * Resolves a reliable track duration in ms when `player.duration` is unset (e.g. a restored queue
 * before `prepare()`). Falls back to `MediaMetadata.durationMs`, and only keeps the stored
 * duration when it belongs to the same `mediaId`.
 */
@UnstableApi
internal fun resolveDurationMs(
    playerDurationMs: Long,
    metadataDurationMs: Long?,
    storedMediaId: String?,
    currentMediaId: String?,
    storedDurationMs: Long,
): Long = when {
    playerDurationMs > 0L && playerDurationMs != C.TIME_UNSET -> playerDurationMs
    metadataDurationMs != null && metadataDurationMs > 0L && metadataDurationMs != C.TIME_UNSET -> metadataDurationMs
    currentMediaId != null && currentMediaId == storedMediaId && storedDurationMs > 0L -> storedDurationMs
    else -> 0L
}

/** Largest power-of-two sample size that keeps the decoded image at or above [targetMaxPx]. */
internal fun computeInSampleSize(srcWidth: Int, srcHeight: Int, targetMaxPx: Int): Int {
    var sampleSize = 1
    var halfW = srcWidth / 2
    var halfH = srcHeight / 2
    while (halfW / sampleSize >= targetMaxPx && halfH / sampleSize >= targetMaxPx) {
        sampleSize *= 2
    }
    return sampleSize
}

private const val COVER_TITLE_COLOR = 0xFFFFFFFF.toInt()
private const val COVER_ARTIST_COLOR = 0xD9FFFFFF.toInt()
private const val COVER_WAVE_ACTIVE = 0xFFFFFFFF.toInt()
private const val COVER_WAVE_TRACK = 0x59FFFFFF
