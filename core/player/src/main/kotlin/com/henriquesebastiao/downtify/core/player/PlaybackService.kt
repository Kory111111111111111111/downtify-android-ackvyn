package com.henriquesebastiao.downtify.core.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.cast.Cast
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaQueueData
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.api.PendingResult
import com.henriquesebastiao.downtify.core.data.NetworkMonitor
import com.henriquesebastiao.downtify.core.data.activity.PlaybackActivityReporter
import com.henriquesebastiao.downtify.core.data.cast.SignedUrlRepository
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.listens.ListenReporter
import com.henriquesebastiao.downtify.core.data.loudness.LoudnessProfiles
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.data.playback.PlaybackRepository
import com.henriquesebastiao.downtify.core.data.playback.playbackOwner
import com.henriquesebastiao.downtify.core.data.podcasts.PodcastsRepository
import com.henriquesebastiao.downtify.core.data.sync.SyncCoordinator
import com.henriquesebastiao.downtify.core.model.EpisodeIds
import com.henriquesebastiao.downtify.core.model.PlayQueue
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot
import com.henriquesebastiao.downtify.core.model.StreamIds
import com.henriquesebastiao.downtify.core.network.di.StreamingClient
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.player.castv2.CastV2Client
import com.henriquesebastiao.downtify.core.player.castv2.CastV2ConnectionPhase
import com.henriquesebastiao.downtify.core.player.castv2.CastV2Device
import com.henriquesebastiao.downtify.core.player.castv2.CastV2QueueItem
import com.henriquesebastiao.downtify.core.player.castv2.NativeCastProxyPlayer
import com.henriquesebastiao.downtify.core.player.castv2.NativeCastStateHolder
import com.henriquesebastiao.downtify.core.player.castv2.NativeCastUiState
import com.henriquesebastiao.downtify.core.player.widget.WidgetPlaybackTracker
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import okhttp3.OkHttpClient

/**
 * ExoPlayer in a [MediaLibraryService]: the media notification, lock screen,
 * Bluetooth and headset buttons, and other controllers all come from the
 * session. Audio focus is handled by ExoPlayer; unplugging headphones pauses.
 */
@UnstableApi
@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {

    @Inject
    @AudioDataSource
    lateinit var audioDataSource: DataSource.Factory

    @Inject
    @ArtworkDataSource
    lateinit var artworkDataSource: DataSource.Factory

    @Inject lateinit var library: LibraryRepository

    @Inject lateinit var reporter: ListenReporter

    @Inject lateinit var activityReporter: PlaybackActivityReporter

    @Inject lateinit var podcasts: PodcastsRepository

    @Inject lateinit var sessions: SessionStore

    @Inject lateinit var catalog: CatalogRepository

    @Inject lateinit var resolver: StreamResolver

    @Inject lateinit var loudness: LoudnessProfiles

    @Inject lateinit var readAhead: ReadAheadBuffer

    @Inject lateinit var playback: PlaybackRepository

    @Inject
    @StreamingClient
    lateinit var streamingClient: OkHttpClient

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Inject lateinit var offline: OfflineRepository

    @Inject lateinit var network: NetworkMonitor

    @Inject lateinit var artwork: SessionArtworkCache

    @Inject lateinit var syncCoordinator: SyncCoordinator

    @Inject lateinit var signedUrls: SignedUrlRepository

    @Inject lateinit var nativeCastState: NativeCastStateHolder

    private var session: MediaLibrarySession? = null
    private var localPlayer: Player? = null
    private var artworkTracker: SessionArtworkTracker? = null
    private var listens: ListenTracker? = null
    private var activity: ActivityTracker? = null
    private var episodes: EpisodeProgressTracker? = null
    private var prefetch: StreamPrefetchTracker? = null
    private var warmer: TranscodeWarmer? = null
    private var persistence: PlaybackPersistence? = null
    private var widgetTracker: WidgetPlaybackTracker? = null
    private var castPreparation: CastPreparation? = null
    private var castTransfer: CastTransferCoordinator? = null
    private var castSessionPlayer: CastSessionPlayer? = null
    private var nativeCastClient: CastV2Client? = null
    private var nativeProxyPlayer: NativeCastProxyPlayer? = null
    private val castWindow = CastQueueWindow()
    private var castRefillJob: Job? = null
    private var castRemote: Player? = null
    private var castSource: Player? = null
    private var castSourceState: CastPlaybackState? = null
    private var castLoading = false
    private val likeCommand = SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY)
    private val addToQueueCommand = SessionCommand(ACTION_ADD_TO_QUEUE, Bundle.EMPTY)
    private val moveInQueueCommand = SessionCommand(ACTION_MOVE_IN_QUEUE, Bundle.EMPTY)
    private val nativeCastConnectCommand = SessionCommand(ACTION_NATIVE_CAST_CONNECT, Bundle.EMPTY)
    private val nativeCastDisconnectCommand = SessionCommand(ACTION_NATIVE_CAST_DISCONNECT, Bundle.EMPTY)
    private val nativeCastVolumeCommand = SessionCommand(ACTION_NATIVE_CAST_VOLUME, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        CarDiagnostics.service(true)
        val normalizer = NormalizationAudioProcessor(
            gainForTrack = loudness::gainDb,
            isEnabled = { loudness.enabled.value },
            gainRevision = { loudness.level.value.ordinal },
        )
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .setAudioProcessors(arrayOf(normalizer))
                .setEnableFloatOutput(false)
                .setAudioOffloadSupportProvider { _, _ -> AudioOffloadSupport.DEFAULT_UNSUPPORTED }
                .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(audioDataSource))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            // For podcast episodes: the buttons in the app and the notification skip by these.
            .setSeekBackIncrementMs(SKIP_BACK_MS)
            .setSeekForwardIncrementMs(SKIP_FORWARD_MS)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // Start restoring the persisted phone queue before CastPlayer observes a route that may
        // already be selected. Its transfer callback waits on this before inspecting the queue.
        persistence = PlaybackPersistence(player, playback, sessions, scope).also { it.start() }

        val transferCallback = CastPlayer.TransferCallback { source, target ->
            if (target.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                castRefillJob?.cancel()
                castWindow.clear()
                castSource = source
                castRemote = target
                castSourceState = castState(source)
                // PlaybackPersistence restores the saved queue asynchronously. Starting URL
                // preparation before it is ready mistakes that brief empty local player for an
                // empty queue and tears down the newly selected Cast route.
                scope.launch(Dispatchers.Main) {
                    try {
                        persistence?.awaitReady()
                    } catch (error: Exception) {
                        Log.w("CastTransfer", "Playback restore did not finish before Cast handoff", error)
                    }
                    if (castRemote === target) castTransfer?.select()
                }
            } else {
                val localFallback = castSource
                val pendingFallback = castSessionPlayer?.pendingState
                val windowedFallback = remoteLogicalState(source)
                val savedFallback = castSourceState
                castRefillJob?.cancel()
                castWindow.clear()
                castSessionPlayer?.clearPendingState()
                castTransfer?.disconnect()
                castRemote = null
                castSource = null
                castSourceState = null
                if (source.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE &&
                    target.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_LOCAL
                ) {
                    restoreLocalAfterCast(
                        source,
                        target,
                        localFallback,
                        pendingFallback ?: windowedFallback,
                        savedFallback,
                    )
                } else {
                    CastPlayer.TransferCallback.DEFAULT.transferState(source, target)
                }
            }
        }
        val castPlayer: Player? = try {
            CastPlayer.Builder(this)
                .setLocalPlayer(player)
                .setTransferCallback(transferCallback)
                .build()
        } catch (error: RuntimeException) {
            Log.w("CastTransfer", "GMS Cast unavailable; Native CastV2 fallback ready", error)
            null
        }
        localPlayer = player

        val client = CastV2Client(
            scope = scope,
            onDisconnected = { scope.launch(Dispatchers.Main) { handleNativeCastDisconnected() } },
        )
        nativeCastClient = client

        val proxyPlayer = NativeCastProxyPlayer(
            basePlayer = castPlayer ?: player,
            scope = scope,
            onPlayPause = { play -> if (play) client.play() else client.pause() },
            onSeekPositionMs = { posMs -> client.seek(posMs / 1_000.0) },
            onJumpToIndex = { idx ->
                val itemId = client.state.value.itemIds.getOrNull(idx)
                if (itemId != null) client.jumpToItem(itemId)
            },
            onSetRepeatMode = { mode -> client.setRepeatMode(castV2RepeatMode(mode)) },
            onStopRemote = { disconnectNativeCast() },
        )
        nativeProxyPlayer = proxyPlayer

        client.state.onEach { status ->
            if (::nativeCastState.isInitialized) {
                nativeCastState.update(
                    NativeCastUiState(
                        connected = status.phase == CastV2ConnectionPhase.Connected,
                        connecting = status.phase == CastV2ConnectionPhase.Connecting,
                        device = status.device,
                        volume = status.volume,
                        muted = status.muted,
                        error = status.error,
                    ),
                )
            }
            if (proxyPlayer.nativeActive) {
                proxyPlayer.applyRemoteStatus(status)
                if (!castLoading) maybeRefillCastWindow(proxyPlayer)
            }
        }.launchIn(scope)

        val activePlayer: Player = proxyPlayer
        val wrapped = CastSessionPlayer(
            player = proxyPlayer,
            isRemoteActive = {
                proxyPlayer.nativeActive ||
                    castRemote != null ||
                    castPlayer?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
            },
            isLoading = { castLoading },
            currentLogicalState = {
                castRemote?.let(::remoteLogicalState) ?: castSource?.let(::castState) ?: castSourceState
            },
            remoteIndexIfLoaded = castWindow::remoteIndexIfLoaded,
            onPendingQueue = {
                castRefillJob?.cancel()
                if (!proxyPlayer.nativeActive &&
                    castRemote == null &&
                    castPlayer?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
                ) {
                    castRemote = castPlayer
                    castSource = player
                    castTransfer?.select()
                } else {
                    castTransfer?.queueChanged()
                }
            },
        )
        castSessionPlayer = wrapped
        val preparation = CastPreparation(
            sign = { items ->
                if (::signedUrls.isInitialized) {
                    signedUrls.sign(items)
                } else {
                    com.henriquesebastiao.downtify.core.data.ServerResult.Unreachable
                }
            },
        )
        castPreparation = preparation
        castTransfer = CastTransferCoordinator(
            preparation = preparation,
            scope = scope,
            currentState = {
                wrapped.pendingState ?: castRemote?.let(::remoteLogicalState) ?: castSource?.let(::castState)
                    ?: castSourceState
            },
            load = ::loadCastQueue,
            fallback = {
                scope.launch(Dispatchers.Main) {
                    if (proxyPlayer.nativeActive) {
                        disconnectNativeCast()
                    } else {
                        runCatching { Cast.getSingletonInstance(this@PlaybackService).endCurrentSession(true) }
                    }
                }
            },
            window = castWindow,
        )
        castPlayer?.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!proxyPlayer.nativeActive && castRemote != null && !castLoading) {
                    maybeRefillCastWindow(castPlayer)
                }
            }
        })
        if (castPlayer?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
            castSource = player
            castRemote = castPlayer
            castSourceState = castState(player)
            scope.launch(Dispatchers.Main) {
                try {
                    persistence?.awaitReady()
                } catch (error: Exception) {
                    Log.w("CastTransfer", "Playback restore did not finish before Cast handoff", error)
                }
                if (castRemote === castPlayer) castTransfer?.select()
            }
        }
        val sessionPlayer: Player = wrapped

        val callback = SessionCallback()
        session = MediaLibrarySession.Builder(this, sessionPlayer, callback)
            .setBitmapLoader(
                CacheBitmapLoader(
                    DataSourceBitmapLoader(DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(), artworkDataSource),
                ),
            )
            .apply { launchIntent()?.let(::setSessionActivity) }
            .build()

        callback.observe(checkNotNull(session))
        syncCoordinator.setMediaServiceActive(true)
        scope.launch {
            withContext(Dispatchers.IO) { sessions.ensureLoaded() }
            artworkTracker = SessionArtworkTracker(player, artwork, sessions, network, scope).also { it.start() }
        }

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_notification) },
        )

        listens = ListenTracker(activePlayer, reporter, scope).also { it.start() }
        activity = ActivityTracker(activePlayer, activityReporter, scope).also { it.start() }
        episodes = EpisodeProgressTracker(activePlayer, podcasts, scope).also { it.start() }
        prefetch = StreamPrefetchTracker(player, catalog, scope, enabled = { !readAhead.enabled }).also { it.start() }
        warmer =
            TranscodeWarmer(player, resolver, streamingClient, scope, enabled = {
                !readAhead.enabled
            }).also { it.start() }
        readAhead.start(player, scope)
        keepLikeButtonCurrent(player)
        stopWhenSignedOut(player)
        removeDeletedLibraryTracks(player)
        // Persist the phone's logical queue, not the remote player's temporarily empty handoff state.
        widgetTracker = WidgetPlaybackTracker(this, activePlayer, library.likedIds).also { it.start() }
    }

    /**
     * Songs that left the library (deleted, moved to the server's trash, hidden) leave the queue
     * too — but only once a sync of this session has succeeded: until then the local library may be
     * a stale copy, and a queue restored offline must survive.
     */
    private fun removeDeletedLibraryTracks(player: Player) {
        combine(library.successfulSync, library.library) { count, snapshot -> count to snapshot }
            .onEach { (count, snapshot) ->
                if (count > 0 && snapshot != null) {
                    for (index in player.mediaItemCount - 1 downTo 0) {
                        val item = player.getMediaItemAt(index)
                        val id = item.localConfiguration?.uri?.let(MediaItems::trackIdOf)
                        if (id != null && id !in snapshot.byId) {
                            if (index == player.currentMediaItemIndex) player.pause()
                            player.removeMediaItem(index)
                        }
                    }
                }
            }.launchIn(scope)
    }

    /** Unpaired (here or from the web): the queue belongs to a server the app can't reach anymore. */
    private fun stopWhenSignedOut(player: Player) {
        scope.launch {
            withContext(Dispatchers.IO) { sessions.ensureLoaded() }
            val expected = sessions.current?.playbackOwner
            sessions.session.collect { paired ->
                if (paired == null || paired.playbackOwner != expected) {
                    player.stop()
                    player.clearMediaItems()
                    stopSelf()
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Stop when the user swipes the app away while nothing is playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        widgetTracker?.stop()
        nativeCastClient?.disconnect(stopReceiverApp = false, notify = false)
        if (::nativeCastState.isInitialized) nativeCastState.update(NativeCastUiState())
        CarDiagnostics.service(false)
        syncCoordinator.setMediaServiceActive(false)
        artworkTracker?.stop()
        readAhead.stop()
        persistence?.stop()
        listens?.stop()
        activity?.stop()
        episodes?.stop()
        prefetch?.stop()
        warmer?.stop()
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private fun launchIntent(): PendingIntent? {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun castState(player: Player): CastPlaybackState? {
        val count = player.mediaItemCount
        val index = player.currentMediaItemIndex
        if (count == 0 || index !in 0 until count) return null
        return CastPlaybackState(
            snapshot = PlaybackSnapshot(
                items = (0 until count).map { MediaItems.saved(player.getMediaItemAt(it)) },
                index = index,
                positionMs = player.currentPosition.coerceAtLeast(0),
                shuffle = player.shuffleModeEnabled,
                shuffleOrder = PlayOrder.shuffled(player.currentTimeline),
                repeatMode = player.repeatMode,
                speed = player.playbackParameters.speed,
                context = MediaItems.contextOf(player.playlistMetadata),
            ),
            playWhenReady = player.playWhenReady,
        )
    }

    private fun remoteLogicalState(remote: Player): CastPlaybackState? {
        val full = castWindow.fullSnapshotAt(
            remoteIndex = remote.currentMediaItemIndex,
            positionMs = remote.currentPosition,
            repeatMode = remote.repeatMode,
            speed = remote.playbackParameters.speed,
        )
        return if (full != null) CastPlaybackState(full, remote.playWhenReady) else castState(remote)
    }

    private fun buildCastReceiverItem(
        saved: com.henriquesebastiao.downtify.core.model.SavedPlaybackItem,
        baseUrl: String,
        streamUrl: String,
        coverUrl: String?,
    ): MediaItem {
        val base = MediaItems.restored(saved, baseUrl)
        val metadata = if (coverUrl != null) {
            base.mediaMetadata.buildUpon().setArtworkUri(Uri.parse(coverUrl)).build()
        } else {
            base.mediaMetadata
        }
        return base.buildUpon().setUri(streamUrl).setMediaMetadata(metadata).build()
    }

    /** Signed bearer URLs are put only on the remote player's transient MediaItems. */
    private suspend fun loadCastQueue(result: CastPreparation.Result.Ready, state: CastPlaybackState) {
        if (nativeProxyPlayer?.nativeActive == true) {
            loadNativeCastQueue(result, state)
            return
        }
        val target = castRemote ?: return
        val client = Cast.getSingletonInstance(this).currentCastSession?.remoteMediaClient
            ?: error("Cast session unavailable")
        val baseUrl = sessions.current?.baseUrl ?: return
        val fullSnapshot = state.snapshot
        val slice = castWindow.sliceFor(fullSnapshot)
        check(slice.snapshot.items.size == result.urls.size) { "Cast window size mismatch" }
        val items = slice.snapshot.items.mapIndexed { index, saved ->
            buildCastReceiverItem(saved, baseUrl, result.urls[index], result.coverUrls.getOrNull(index))
        }
        castRefillJob?.cancel()
        castWindow.clear()
        val converter = DefaultMediaItemConverter()
        val receiverItems = items.map(converter::toMediaQueueItem)
        val first = (slice.snapshot.index / CAST_BATCH_SIZE) * CAST_BATCH_SIZE
        val end = (first + CAST_BATCH_SIZE).coerceAtMost(items.size)
        val queueBuilder = MediaQueueData.Builder()
            .setItems(receiverItems.subList(first, end))
            .setStartIndex(slice.snapshot.index - first)
            .setStartTime(slice.snapshot.positionMs)
        fullSnapshot.context?.title?.takeIf { it.isNotBlank() }?.let(queueBuilder::setName)
        val load = MediaLoadRequestData.Builder().setQueueData(queueBuilder.build())
            .setAutoplay(state.playWhenReady).setCurrentTime(slice.snapshot.positionMs).build()
        castLoading = true
        try {
            client.load(load).awaitCastResult()
            waitForCastItems(client, end - first)
            var count = end - first
            for (batch in receiverItems.subList(0, first).chunked(CAST_BATCH_SIZE).asReversed()) {
                val before = client.mediaQueue.itemIdAtIndex(0)
                check(before != MediaQueueItem.INVALID_ITEM_ID) { "Cast queue not ready" }
                client.queueInsertItems(batch.toTypedArray(), before, null).awaitCastResult()
                count += batch.size
                waitForCastItems(client, count)
            }
            for (batch in receiverItems.subList(end, receiverItems.size).chunked(CAST_BATCH_SIZE)) {
                client.queueInsertItems(batch.toTypedArray(), MediaQueueItem.INVALID_ITEM_ID, null).awaitCastResult()
                count += batch.size
                waitForCastItems(client, count)
            }
            target.repeatMode = fullSnapshot.repeatMode
            if (fullSnapshot.speed != 1f && target.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
                target.setPlaybackSpeed(fullSnapshot.speed)
            }
            castWindow.attach(fullSnapshot, slice.startIndex, slice.endIndexExclusive)
            castSessionPlayer?.clearPendingStateIfMatching(fullSnapshot)
        } finally {
            castLoading = false
        }
    }

    private suspend fun loadNativeCastQueue(result: CastPreparation.Result.Ready, state: CastPlaybackState) {
        val proxy = nativeProxyPlayer ?: return
        val client = nativeCastClient ?: return
        val baseUrl = sessions.current?.baseUrl ?: return
        val fullSnapshot = state.snapshot
        val slice = castWindow.sliceFor(fullSnapshot)
        check(slice.snapshot.items.size == result.urls.size) { "Cast window size mismatch" }
        val mediaItems = slice.snapshot.items.mapIndexed { index, saved ->
            buildCastReceiverItem(saved, baseUrl, result.urls[index], result.coverUrls.getOrNull(index))
        }
        val castV2Items = slice.snapshot.items.mapIndexed { index, saved ->
            toCastV2Item(saved, result.urls[index], result.coverUrls.getOrNull(index))
        }
        castRefillJob?.cancel()
        castWindow.clear()
        castLoading = true
        try {
            proxy.updateRemoteQueue(
                items = mediaItems,
                startIndex = slice.snapshot.index,
                startPositionMs = slice.snapshot.positionMs,
                playWhenReady = state.playWhenReady,
                playlistMetadata = fullSnapshot.context?.let(MediaItems::contextMetadata) ?: MediaMetadata.EMPTY,
                repeatMode = fullSnapshot.repeatMode,
            )
            client.queueLoad(
                items = castV2Items,
                startIndex = slice.snapshot.index,
                startPositionSec = slice.snapshot.positionMs / 1_000.0,
                repeatMode = castV2RepeatMode(fullSnapshot.repeatMode),
                queueTitle = fullSnapshot.context?.title,
            )
            if (!state.playWhenReady) {
                delay(250)
                client.pause()
            }
            castWindow.attach(fullSnapshot, slice.startIndex, slice.endIndexExclusive)
            castSessionPlayer?.clearPendingStateIfMatching(fullSnapshot)
        } finally {
            castLoading = false
        }
    }

    private fun connectNativeCast(device: CastV2Device) {
        val local = localPlayer ?: return
        val proxy = nativeProxyPlayer ?: return
        val client = nativeCastClient ?: return
        scope.launch(Dispatchers.Main) {
            val savedState = castState(local)
            local.pause()
            val connected = client.connect(device)
            if (!connected) {
                if (savedState?.playWhenReady == true) local.play()
                return@launch
            }
            castRefillJob?.cancel()
            castWindow.clear()
            castSource = local
            castRemote = proxy
            castSourceState = savedState
            proxy.activateRemote(
                playWhenReady = savedState?.playWhenReady == true,
                playlistMetadata = local.playlistMetadata,
                repeatMode = local.repeatMode,
            )
            runCatching { persistence?.awaitReady() }
            if (proxy.nativeActive) castTransfer?.select()
        }
    }

    private fun disconnectNativeCast() {
        nativeCastClient?.disconnect(stopReceiverApp = true, notify = true)
    }

    private fun handleNativeCastDisconnected() {
        val proxy = nativeProxyPlayer ?: return
        if (!proxy.nativeActive) return
        val local = localPlayer
        val localFallback = castSource
        val pendingFallback = castSessionPlayer?.pendingState
        val windowedFallback = remoteLogicalState(proxy)
        val savedFallback = castSourceState
        castRefillJob?.cancel()
        castWindow.clear()
        castSessionPlayer?.clearPendingState()
        castTransfer?.disconnect()
        castRemote = null
        castSource = null
        castSourceState = null
        proxy.deactivateRemote()
        if (local != null) {
            restoreLocalAfterCast(
                source = proxy,
                target = local,
                localFallback = localFallback,
                pendingFallback = pendingFallback ?: windowedFallback,
                savedFallback = savedFallback,
            )
        }
    }

    private fun toCastV2Item(
        saved: com.henriquesebastiao.downtify.core.model.SavedPlaybackItem,
        streamUrl: String,
        coverUrl: String?,
    ): CastV2QueueItem {
        val lower = (saved.episodeFile ?: saved.title).lowercase()
        val mime = when {
            lower.endsWith(".flac") -> "audio/flac"
            lower.endsWith(".m4a") || lower.endsWith(".aac") || lower.endsWith(".mp4") -> "audio/mp4"
            lower.endsWith(".ogg") || lower.endsWith(".opus") -> "audio/ogg"
            lower.endsWith(".wav") -> "audio/wav"
            else -> "audio/mpeg"
        }
        return CastV2QueueItem(
            streamUrl = streamUrl,
            contentType = mime,
            title = saved.title,
            artist = saved.artist,
            album = saved.album,
            coverUrl = coverUrl,
        )
    }

    private fun castV2RepeatMode(repeatMode: Int): String = when (repeatMode) {
        Player.REPEAT_MODE_ONE -> "REPEAT_SINGLE"
        Player.REPEAT_MODE_ALL -> "REPEAT_ALL"
        else -> "REPEAT_OFF"
    }

    private fun maybeRefillCastWindow(remote: Player) {
        if (castRefillJob?.isActive == true) return
        val batch = castWindow.nextRefill(remote.currentMediaItemIndex) ?: return
        val preparation = castPreparation ?: return
        val baseUrl = sessions.current?.baseUrl ?: return
        castRefillJob = scope.launch {
            try {
                val signed = preparation.prepareSlice(batch.items) as? CastPreparation.Result.Ready ?: return@launch
                if (nativeProxyPlayer?.nativeActive == true) {
                    val client = nativeCastClient ?: return@launch
                    val state = client.state.value
                    if (state.mediaSessionId == null || state.itemIds.isEmpty()) return@launch
                    val castV2Items = batch.items.mapIndexed { index, saved ->
                        toCastV2Item(saved, signed.urls[index], signed.coverUrls.getOrNull(index))
                    }
                    val mediaItems = batch.items.mapIndexed { index, saved ->
                        buildCastReceiverItem(saved, baseUrl, signed.urls[index], signed.coverUrls.getOrNull(index))
                    }
                    val insertBefore = if (batch.prepend) state.itemIds.firstOrNull() else null
                    client.queueInsert(castV2Items, insertBefore)
                    nativeProxyPlayer?.insertRemoteItems(mediaItems, batch.prepend)
                    castWindow.commitRefill(batch)
                    return@launch
                }
                val client = Cast.getSingletonInstance(this@PlaybackService).currentCastSession?.remoteMediaClient
                    ?: return@launch
                val converter = DefaultMediaItemConverter()
                val receiverItems = batch.items.mapIndexed { index, saved ->
                    converter.toMediaQueueItem(
                        buildCastReceiverItem(saved, baseUrl, signed.urls[index], signed.coverUrls.getOrNull(index)),
                    )
                }
                val expected = client.mediaQueue.itemCount + receiverItems.size
                val insertBefore = if (batch.prepend) {
                    client.mediaQueue.itemIdAtIndex(0).takeIf { it != MediaQueueItem.INVALID_ITEM_ID } ?: return@launch
                } else {
                    MediaQueueItem.INVALID_ITEM_ID
                }
                client.queueInsertItems(receiverItems.toTypedArray(), insertBefore, null).awaitCastResult()
                waitForCastItems(client, expected)
                castWindow.commitRefill(batch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("CastTransfer", "Cast window refill skipped: ${error.javaClass.simpleName}")
            }
        }
    }

    private suspend fun waitForCastItems(client: RemoteMediaClient, count: Int) = withTimeout(10_000) {
        while (client.mediaQueue.itemCount != count) delay(50)
    }

    private suspend fun PendingResult<RemoteMediaClient.MediaChannelResult>.awaitCastResult() = withTimeout(10_000) {
        val result = suspendCancellableCoroutine { continuation ->
            setResultCallback { if (continuation.isActive) continuation.resume(it) }
            continuation.invokeOnCancellation { cancel() }
        }
        check(result.status.isSuccess) { "Cast queue request failed (${result.status.statusCode})" }
    }

    /** Rebuild phone-local URIs instead of handing a receiver-only signed URL to ExoPlayer. */
    private fun restoreLocalAfterCast(
        source: Player,
        target: Player,
        localFallback: Player?,
        pendingFallback: CastPlaybackState?,
        savedFallback: CastPlaybackState?,
    ) {
        // A failed sign/receiver load leaves the remote player empty because the signed queue was
        // intentionally never copied there. Prefer any pending user selection, then live remote
        // state, then the original phone queue.
        val state = pendingFallback ?: castState(source) ?: savedFallback ?: localFallback?.let(::castState)
        val baseUrl = sessions.current?.baseUrl
        if (state == null || baseUrl == null) {
            CastPlayer.TransferCallback.DEFAULT.transferState(source, target)
            return
        }
        val snapshot = state.snapshot
        target.setMediaItems(
            snapshot.items.map { MediaItems.restored(it, baseUrl) },
            snapshot.index,
            snapshot.positionMs,
        )
        target.playlistMetadata = snapshot.context?.let(MediaItems::contextMetadata) ?: MediaMetadata.EMPTY
        target.shuffleModeEnabled = snapshot.shuffle
        target.repeatMode = snapshot.repeatMode
        target.setPlaybackSpeed(snapshot.speed)
        if (state.playWhenReady) {
            target.prepare()
            target.play()
        } else {
            target.playWhenReady = false
        }
    }

    /** The heart in the notification follows the current track's like. */
    private fun keepLikeButtonCurrent(player: Player) {
        val currentId = MutableStateFlow(player.currentMediaItem?.mediaId)
        player.addListener(
            object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    currentId.value = mediaItem?.mediaId
                }
            },
        )
        // Songs get a heart; an episode or a stream has nothing to like.
        combine(currentId, library.likedIds) { id, liked ->
            when {
                EpisodeIds.isEpisode(id) || StreamIds.isStream(id) -> null
                else -> id != null && id in liked
            }
        }
            .distinctUntilChanged()
            .onEach { liked ->
                session?.setMediaButtonPreferences(if (liked == null) emptyList() else listOf(likeButton(liked)))
            }
            .launchIn(scope)
    }

    /**
     * Puts [item] after the current song and anything queued before it, ahead of the rest of
     * the album or playlist — in the shuffled order too, where ExoPlayer alone would put it
     * at a random spot. With nothing loaded it becomes the queue, paused.
     */
    private fun addToQueue(player: Player, item: MediaItem) {
        if (player.mediaItemCount == 0) {
            player.setMediaItem(item)
            player.prepare()
            return
        }
        val anchor = PlayQueue.anchor(PlayOrder.fromCurrent(player)) {
            MediaItems.isQueued(player.getMediaItemAt(it))
        } ?: return
        if (player.shuffleModeEnabled) {
            val shuffled = PlayOrder.shuffled(player.currentTimeline)
            val newIndex = player.mediaItemCount
            player.addMediaItem(item)
            if (player is ExoPlayer) {
                val order = PlayQueue.shuffleOrderWith(shuffled, anchor, newIndex)
                player.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), Random.nextLong()))
            }
        } else {
            player.addMediaItem(anchor + 1, item)
        }
    }

    /**
     * Moves the item at [from] to play right after the item at [after] (indices in the
     * player's list), marked as queued or not. With shuffle on only the shuffled order
     * changes; otherwise the item moves in the list.
     */
    private fun moveInQueue(player: Player, from: Int, after: Int, queued: Boolean) {
        val count = player.mediaItemCount
        if (from !in 0 until count || after !in 0 until count || from == after) return
        if (from == player.currentMediaItemIndex) return
        val item = player.getMediaItemAt(from)
        if (MediaItems.isQueued(item) != queued) player.replaceMediaItem(from, MediaItems.withQueued(item, queued))
        if (player.shuffleModeEnabled && player is ExoPlayer) {
            val order = PlayQueue.moveAfter(PlayOrder.shuffled(player.currentTimeline), from, after)
            player.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), Random.nextLong()))
        } else {
            player.moveMediaItem(from, PlayQueue.moveTarget(from, after))
        }
    }

    private fun likeButton(liked: Boolean): CommandButton =
        CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(getString(if (liked) R.string.player_unlike else R.string.player_like))
            .setSessionCommand(likeCommand)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    private inner class SessionCallback : CarBrowser(this@PlaybackService, library, offline, sessions, artwork, scope) {
        private fun own(controller: MediaSession.ControllerInfo): Boolean =
            ControllerAccess.isApp(controller, packageName, Process.myUid())

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            persistence?.awaitReady()
            if (own(controller) && mediaItems.none { it.requestMetadata.searchQuery != null }) {
                MediaSession.MediaItemsWithStartPosition(
                    onAddMediaItems(mediaSession, controller, mediaItems).await(),
                    startIndex,
                    startPositionMs,
                )
            } else {
                super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs).await()
            }
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            persistence?.awaitReady()
            val player = mediaSession.player
            val count = player.mediaItemCount
            if (count == 0) {
                return@future MediaSession.MediaItemsWithStartPosition(
                    emptyList(),
                    C.INDEX_UNSET,
                    C.TIME_UNSET,
                )
            }
            val index = player.currentMediaItemIndex.coerceIn(0, count - 1)
            val position = player.currentPosition.coerceAtLeast(0)
            MediaSession.MediaItemsWithStartPosition(
                (0 until count).map(player::getMediaItemAt),
                index,
                position,
            )
        }

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            if (!ControllerAccess.canConnect(controller, packageName, Process.myUid())) {
                return MediaSession.ConnectionResult.reject()
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
            if (own(controller)) {
                commands.add(likeCommand)
                    .add(addToQueueCommand)
                    .add(moveInQueueCommand)
                    .add(nativeCastConnectCommand)
                    .add(nativeCastDisconnectCommand)
                    .add(nativeCastVolumeCommand)
            } else {
                commands.add(likeCommand)
            }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build()).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (!own(controller) && customCommand.customAction != ACTION_TOGGLE_LIKE) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            if (customCommand.customAction == ACTION_TOGGLE_LIKE) {
                val id = session.player.currentMediaItem?.mediaId
                if (id != null && !EpisodeIds.isEpisode(id) && !StreamIds.isStream(id)) {
                    val liked = id in library.likedIds.value
                    scope.launch { library.setLiked(id, !liked) }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_ADD_TO_QUEUE) {
                val track = args.getString(EXTRA_TRACK_ID)?.let { library.library.value?.byId?.get(it) }
                    ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                addToQueue(
                    session.player,
                    MediaItems.from(track, sessions.current?.baseUrl, queued = true),
                )
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_MOVE_IN_QUEUE) {
                moveInQueue(
                    session.player,
                    from = args.getInt(EXTRA_FROM, C.INDEX_UNSET),
                    after = args.getInt(EXTRA_AFTER, C.INDEX_UNSET),
                    queued = args.getBoolean(EXTRA_QUEUED),
                )
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_NATIVE_CAST_CONNECT) {
                val host = args.getString(EXTRA_CAST_HOST)
                    ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                val device = CastV2Device(
                    id = args.getString(EXTRA_CAST_ID).orEmpty(),
                    name = args.getString(EXTRA_CAST_NAME).orEmpty(),
                    model = args.getString(EXTRA_CAST_MODEL).orEmpty(),
                    host = host,
                    port = args.getInt(EXTRA_CAST_PORT, 8009),
                    isDisplay = args.getBoolean(EXTRA_CAST_IS_DISPLAY, false),
                )
                connectNativeCast(device)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_NATIVE_CAST_DISCONNECT) {
                disconnectNativeCast()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == ACTION_NATIVE_CAST_VOLUME) {
                val vol = args.getFloat(EXTRA_CAST_VOLUME, 0.5f)
                scope.launch { nativeCastClient?.setVolume(vol) }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        /**
         * Controllers send items without a URI (it's stripped between processes):
         * rebuild each from the library by its id.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (!own(controller)) {
                return scope.future {
                    withContext(Dispatchers.Default) { carAddItems(mediaItems).toMutableList() }
                }
            }
            val snapshot = library.library.value
            val baseUrl = sessions.current?.baseUrl
            return scope.future {
                val resolved = withContext(Dispatchers.Default) {
                    mediaItems.mapNotNull { item ->
                        // An episode carries its file's address in the request metadata.
                        if (EpisodeIds.isEpisode(item.mediaId)) {
                            return@mapNotNull item.requestMetadata.mediaUri?.let { item.buildUpon().setUri(it).build() }
                        }
                        // A stream rebuilt as a library address would point the
                        // resolver at `/api/v1/tracks/stream:…` (404): keep its own.
                        StreamIds.videoIdOf(item.mediaId)?.let { videoId ->
                            return@mapNotNull item.buildUpon().setUri(MediaItems.streamUri(videoId)).build()
                        }
                        snapshot?.byId?.get(item.mediaId)?.let {
                            MediaItems.from(it, baseUrl, MediaItems.isQueued(item))
                        } ?: item.takeIf {
                            it.mediaId.isNotEmpty()
                        }?.let { it.buildUpon().setUri(MediaItems.uriFor(it.mediaId)).build() }
                    }
                }
                resolved.toMutableList()
            }
        }
    }

    companion object {
        private const val CAST_BATCH_SIZE = 10
        const val ACTION_TOGGLE_LIKE = "com.henriquesebastiao.downtify.TOGGLE_LIKE"
        const val ACTION_ADD_TO_QUEUE = "com.henriquesebastiao.downtify.ADD_TO_QUEUE"
        const val ACTION_MOVE_IN_QUEUE = "com.henriquesebastiao.downtify.MOVE_IN_QUEUE"
        const val ACTION_NATIVE_CAST_CONNECT = "com.henriquesebastiao.downtify.NATIVE_CAST_CONNECT"
        const val ACTION_NATIVE_CAST_DISCONNECT = "com.henriquesebastiao.downtify.NATIVE_CAST_DISCONNECT"
        const val ACTION_NATIVE_CAST_VOLUME = "com.henriquesebastiao.downtify.NATIVE_CAST_VOLUME"
        const val EXTRA_CAST_ID = "cast_id"
        const val EXTRA_CAST_NAME = "cast_name"
        const val EXTRA_CAST_MODEL = "cast_model"
        const val EXTRA_CAST_HOST = "cast_host"
        const val EXTRA_CAST_PORT = "cast_port"
        const val EXTRA_CAST_IS_DISPLAY = "cast_is_display"
        const val EXTRA_CAST_VOLUME = "cast_volume"
        const val EXTRA_TRACK_ID = "track_id"
        const val EXTRA_FROM = "from"
        const val EXTRA_AFTER = "after"
        const val EXTRA_QUEUED = "queued"
        const val SKIP_BACK_MS = 10_000L
        const val SKIP_FORWARD_MS = 30_000L
    }
}
