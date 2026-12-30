package com.henriquesebastiao.downtify.core.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.RemoteViews
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.henriquesebastiao.downtify.core.player.PlaybackService
import com.henriquesebastiao.downtify.core.player.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class CompactPlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }
}

class ExpandedPlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        WidgetRenderer.refresh(context).invokeOnCompletion { pending.finish() }
    }
}

/** Observe the service's real player, including playback controlled outside the app. */
@UnstableApi
class WidgetPlaybackTracker(private val context: Context, private val player: Player) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null

    fun start() {
        WidgetRenderer.tracking = true
        player.addListener(this)
        update(player)
        updateProgressTicker(player)
    }

    fun stop() {
        progressJob?.cancel()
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
        if (!events.containsAny(Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) return
        update(player)
        updateProgressTicker(player)
    }

    private fun update(player: Player) {
        val metadata = player.mediaMetadata
        val uri = metadata.artworkUri?.takeIf {
            it.scheme == "content" && it.authority == "${context.packageName}.artwork"
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TITLE, metadata.title?.toString())
            .putString(ARTIST, metadata.artist?.toString())
            .putString(ART, uri?.toString())
            .putBoolean(PLAYING, player.playWhenReady && player.playbackState != Player.STATE_ENDED)
            .putBoolean(PODCAST, metadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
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
                    delay(1_000)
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
        if (action !in setOf(PLAY, PREVIOUS, NEXT)) return
        // A BroadcastReceiver is given a ReceiverRestrictedContext. MediaController binds to the
        // service while building, and that bind is forbidden from the receiver context, including
        // when the work is moved into a coroutine. Use the application context for the whole job.
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            var future: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
            try {
                withTimeout(9_000) {
                    val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
                    val connection = MediaController.Builder(app, token).buildAsync()
                    future = connection
                    val controller = connection.await()
                    // The service restores its queue asynchronously after a cold start.
                    while (controller.mediaItemCount == 0) delay(100)
                    val podcast = controller.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                    when (action) {
                        PLAY -> if (controller.playWhenReady && controller.playbackState != Player.STATE_ENDED) {
                            controller.pause()
                        } else {
                            if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                            controller.play()
                        }
                        PREVIOUS -> if (podcast) {
                            controller.seekBack()
                        } else controller.seekToPrevious()
                        NEXT -> if (podcast) {
                            controller.seekForward()
                        } else controller.seekToNext()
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
    var tracking = false

    private data class State(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val podcast: Boolean,
        val positionMs: Long,
        val durationMs: Long,
    )

    fun refresh(context: Context): Job {
        val app = context.applicationContext
        renderJob?.cancel()
        renderJob = scope.launch {
            val manager = AppWidgetManager.getInstance(app)
            val compact = manager.getAppWidgetIds(ComponentName(app, CompactPlayerWidget::class.java))
            val expanded = manager.getAppWidgetIds(ComponentName(app, ExpandedPlayerWidget::class.java))
            if (compact.isEmpty() && expanded.isEmpty()) return@launch
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val state = State(
                prefs.getString(TITLE, null) ?: app.getString(R.string.widget_empty_title),
                prefs.getString(ARTIST, null) ?: app.getString(R.string.widget_empty_artist),
                tracking && prefs.getBoolean(PLAYING, false),
                prefs.getBoolean(PODCAST, false),
                prefs.getLong(POSITION, 0),
                prefs.getLong(DURATION, 0),
            )
            val uri = prefs.getString(ART, null)?.let(Uri::parse)
            val bitmap = withContext(Dispatchers.IO) { loadArtwork(app, uri) }
            if (compact.isNotEmpty()) {
                manager.updateAppWidget(compact, views(app, R.layout.widget_compact, state, bitmap, false))
            }
            if (expanded.isNotEmpty()) {
                manager.updateAppWidget(expanded, views(app, R.layout.widget_expanded, state, bitmap, true))
            }
        }
        return checkNotNull(renderJob)
    }

    fun refreshProgress(context: Context) {
        val app = context.applicationContext
        scope.launch {
            val manager = AppWidgetManager.getInstance(app)
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val position = prefs.getLong(POSITION, 0)
            val duration = prefs.getLong(DURATION, 0)
            val progress = if (duration > 0) {
                ((position.toDouble() / duration) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
            } else {
                0
            }
            val progressViews = RemoteViews(app.packageName, R.layout.widget_compact).apply {
                setTextViewText(R.id.widget_elapsed, time(position))
                setTextViewText(R.id.widget_duration, time(duration))
                setProgressBar(R.id.widget_progress, PROGRESS_MAX, progress, false)
            }
            manager.getAppWidgetIds(ComponentName(app, CompactPlayerWidget::class.java))
                .takeIf { it.isNotEmpty() }?.let { manager.partiallyUpdateAppWidget(it, progressViews) }
            val expandedProgressViews = RemoteViews(app.packageName, R.layout.widget_expanded).apply {
                setTextViewText(R.id.widget_elapsed, time(position))
                setTextViewText(R.id.widget_duration, time(duration))
                setProgressBar(R.id.widget_progress, PROGRESS_MAX, progress, false)
            }
            manager.getAppWidgetIds(ComponentName(app, ExpandedPlayerWidget::class.java))
                .takeIf { it.isNotEmpty() }?.let { manager.partiallyUpdateAppWidget(it, expandedProgressViews) }
        }
    }

    private fun loadArtwork(context: Context, uri: Uri?): Bitmap? = try {
        uri?.let {
            context.contentResolver.openInputStream(it)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun views(app: Context, layout: Int, state: State, bitmap: Bitmap?, large: Boolean): RemoteViews =
        RemoteViews(app.packageName, layout).apply {
            setTextViewText(R.id.widget_title, state.title)
            setTextViewText(R.id.widget_artist, state.artist)
            setTextViewText(R.id.widget_elapsed, time(state.positionMs))
            setTextViewText(R.id.widget_duration, time(state.durationMs))
            setProgressBar(
                R.id.widget_progress,
                PROGRESS_MAX,
                if (state.durationMs > 0) {
                    ((state.positionMs.toDouble() / state.durationMs) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
                } else {
                    0
                },
                false,
            )
            if (bitmap != null) setImageViewBitmap(R.id.widget_art, bitmap)
            else setImageViewResource(R.id.widget_art, R.drawable.widget_music)
            setImageViewResource(
                R.id.widget_play, if (state.playing) R.drawable.widget_pause else R.drawable.widget_play,
            )
            setContentDescription(
                R.id.widget_play, app.getString(if (state.playing) R.string.widget_pause else R.string.widget_play),
            )
            app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                val launch = PendingIntent.getActivity(
                    app, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                setOnClickPendingIntent(R.id.widget_root, launch)
            }
            setOnClickPendingIntent(R.id.widget_play, command(app, PLAY))
            if (large) {
                setContentDescription(
                    R.id.widget_previous,
                    app.getString(if (state.podcast) R.string.widget_skip_back else R.string.widget_previous),
                )
                setContentDescription(
                    R.id.widget_next,
                    app.getString(if (state.podcast) R.string.widget_skip_forward else R.string.widget_next),
                )
                setOnClickPendingIntent(R.id.widget_previous, command(app, PREVIOUS))
                setOnClickPendingIntent(R.id.widget_next, command(app, NEXT))
            }
        }

    private fun time(milliseconds: Long): String {
        val seconds = (milliseconds.coerceAtLeast(0) / 1_000).toInt()
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    private fun command(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, WidgetActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private const val PREFS = "player_widget"
private const val TITLE = "title"
private const val ARTIST = "artist"
private const val ART = "art"
private const val PLAYING = "playing"
private const val PODCAST = "podcast"
private const val POSITION = "position"
private const val DURATION = "duration"
private const val PROGRESS_MAX = 1_000
private const val PLAY = "com.henriquesebastiao.downtify.widget.PLAY"
private const val PREVIOUS = "com.henriquesebastiao.downtify.widget.PREVIOUS"
private const val NEXT = "com.henriquesebastiao.downtify.widget.NEXT"
