package com.henriquesebastiao.downtify.core.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.media3.cast.Cast
import androidx.media3.cast.CastPlayer
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import com.henriquesebastiao.downtify.core.data.NetworkMonitor
import com.henriquesebastiao.downtify.core.data.activity.PlaybackActivityReporter
import com.henriquesebastiao.downtify.core.data.cast.SignedUrlRepository
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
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
import com.henriquesebastiao.downtify.core.player.castv2.NativeCastProxyPlayer
import com.henriquesebastiao.downtify.core.player.castv2.NativeCastStateHolder
import com.henriquesebastiao.downtify.core.player.castv2.NativeCastUiState
import com.henriquesebastiao.downtify.core.player.widget.WidgetPlaybackTracker
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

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
    private var castLoader: CastQueueLoader? = null
    private var castRemote: Player? = null
    private var castSource: Player? = null
    private var castSourceState: CastPlaybackState? = null
    private var castLoading = false
    private val likeCommand = SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        CarDiagnostics.service(true)
        val player = createPlaybackPlayer(this, audioDataSource, loudness)
        // Restore before observing a Cast route, so an async queue load is not mistaken for an empty queue.
        persistence = PlaybackPersistence(player, playback, sessions, scope).also { it.start() }
        val castPlayer = createGmsCastPlayer(player)
        localPlayer = player
        val proxyPlayer = createNativeProxy(player, castPlayer)
        val wrapped = createSessionPlayer(player, castPlayer, proxyPlayer)
        startCastTransfer(wrapped, proxyPlayer, castPlayer, player)
        createMediaSession(wrapped)
        startPlaybackObservers(player, proxyPlayer)
    }

    private fun createGmsCastPlayer(player: ExoPlayer): Player? {
        val transferCallback = CastPlayer.TransferCallback { source, target ->
            if (target.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                castLoader?.cancelRefill()
                castWindow.clear()
                castSource = source
                castRemote = target
                castSourceState = castState(source)
                // PlaybackPersistence restores the saved queue asynchronously. Starting URL
                // preparation before it is ready mistakes that brief empty local player for an
                // empty queue and tears down the newly selected Cast route.
                selectCastAfterRestore(target)
            } else {
                val localFallback = castSource
                val pendingFallback = castSessionPlayer?.pendingState
                val windowedFallback = remoteStateForLocal(source)
                val savedFallback = castSourceState
                castLoader?.cancelRefill()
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
        return try {
            CastPlayer.Builder(this)
                .setLocalPlayer(player)
                .setTransferCallback(transferCallback)
                .build()
        } catch (error: IllegalStateException) {
            Log.w("CastTransfer", "GMS Cast unavailable; Native CastV2 fallback ready", error)
            null
        }
    }

    private fun selectCastAfterRestore(target: Player) {
        scope.launch(Dispatchers.Main) {
            try {
                persistence?.awaitReady()
            } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
                Log.w("CastTransfer", "Playback restore did not finish before Cast handoff", error)
            }
            if (castRemote === target) castTransfer?.select()
        }
    }

    private fun createNativeProxy(player: ExoPlayer, castPlayer: Player?): NativeCastProxyPlayer {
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
                if (!castLoading) castLoader?.refill(proxyPlayer)
            }
        }.launchIn(scope)

        return proxyPlayer
    }

    private fun createSessionPlayer(
        player: ExoPlayer,
        castPlayer: Player?,
        proxyPlayer: NativeCastProxyPlayer,
    ): CastSessionPlayer {
        val wrapped = CastSessionPlayer(
            player = proxyPlayer,
            isRemoteActive = {
                proxyPlayer.nativeActive ||
                    castRemote != null ||
                    castPlayer?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
            },
            isLoading = { castLoading },
            currentLogicalState = ::logicalCastState,
            remoteIndexIfLoaded = castWindow::remoteIndexIfLoaded,
            logicalIndexOf = castWindow::logicalIndex,
            localShuffleState = { it.copy(snapshot = castWindow.forLocal(it.snapshot)) },
            onShuffleModeChanged = { enabled ->
                if (proxyPlayer.nativeActive) {
                    proxyPlayer.setRemoteShuffleMode(enabled)
                    true
                } else {
                    false
                }
            },
            onLocalReshuffle = { reshuffleLocalPlayer(player) },
            onPendingQueue = { onPendingCastQueue(it, proxyPlayer, castPlayer, player) },
        )
        castSessionPlayer = wrapped
        return wrapped
    }

    private fun onPendingCastQueue(
        pending: CastPlaybackState,
        proxyPlayer: NativeCastProxyPlayer,
        castPlayer: Player?,
        player: ExoPlayer,
    ) {
        castLoader?.cancelRefill()
        if (pending.snapshot.items.isEmpty()) {
            castWindow.clear()
            castSourceState = pending
            castSource?.clearMediaItems()
            if (proxyPlayer.nativeActive) {
                scope.launch { nativeCastClient?.pause() }
                proxyPlayer.updateRemoteQueue(
                    emptyList(),
                    0,
                    0L,
                    false,
                    MediaMetadata.EMPTY,
                    Player.REPEAT_MODE_OFF,
                )
            } else {
                castRemote?.clearMediaItems()
            }
        }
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
    }

    private fun startCastTransfer(
        wrapped: CastSessionPlayer,
        proxyPlayer: NativeCastProxyPlayer,
        castPlayer: Player?,
        player: ExoPlayer,
    ) {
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
        val loader = CastQueueLoader(
            this,
            sessions,
            castWindow,
            scope,
            CastReceivers({ castRemote }, { nativeProxyPlayer }, { nativeCastClient }),
            { castPreparation },
            wrapped::clearPendingStateIfMatching,
            { castLoading = it },
        )
        castLoader = loader
        castTransfer = CastTransferCoordinator(
            preparation = preparation,
            scope = scope,
            currentState = ::logicalCastState,
            load = loader::load,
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
                    castLoader?.refill(castPlayer)
                }
            }
        })
        resumeExistingCastRoute(castPlayer, player)
    }

    private fun resumeExistingCastRoute(castPlayer: Player?, player: ExoPlayer) {
        if (castPlayer?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
            castSource = player
            castRemote = castPlayer
            castSourceState = castState(player)
            selectCastAfterRestore(castPlayer)
        }
    }

    private fun createMediaSession(wrapped: CastSessionPlayer) {
        val commands = PlaybackSessionCommands(
            library,
            sessions,
            scope,
            ::addToQueue,
            ::moveInQueue,
            ::connectNativeCast,
            ::disconnectNativeCast,
        ) { volume ->
            scope.launch { nativeCastClient?.setVolume(volume) }
        }
        val callback = PlaybackSessionCallback(
            this,
            library,
            offline,
            sessions,
            artwork,
            scope,
            { persistence?.awaitReady() },
            commands,
        )
        session = MediaLibrarySession.Builder(this, wrapped, callback)
            .setBitmapLoader(
                CacheBitmapLoader(
                    DataSourceBitmapLoader.Builder(this)
                        .setExecutorService(DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get())
                        .setDataSourceFactory(artworkDataSource)
                        .build(),
                ),
            )
            .apply { launchIntent()?.let(::setSessionActivity) }
            .build()

        callback.observe(checkNotNull(session))
    }

    private fun startPlaybackObservers(player: ExoPlayer, activePlayer: Player) {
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
        widgetTracker = WidgetPlaybackTracker(this, activePlayer, library.likedIds, artwork).also { it.start() }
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
        episodes?.stop(applicationScope)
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

    private fun logicalCastState(): CastPlaybackState? = castSessionPlayer?.pendingState
        ?: castWindow.fullSnapshot?.let { castRemote?.let(::remoteLogicalState) }
        ?: castSourceState
        ?: castSource?.let(::castState)

    private fun remoteStateForLocal(remote: Player): CastPlaybackState? = castWindow.localSnapshotAt(
        remote.currentMediaItemIndex,
        remote.currentPosition,
        remote.repeatMode,
        remote.playbackParameters.speed,
    )?.let { CastPlaybackState(it, remote.playWhenReady) } ?: remoteLogicalState(remote)

    private fun remoteLogicalState(remote: Player): CastPlaybackState? {
        val full = castWindow.fullSnapshotAt(
            remoteIndex = remote.currentMediaItemIndex,
            positionMs = remote.currentPosition,
            repeatMode = remote.repeatMode,
            speed = remote.playbackParameters.speed,
        )
        return if (full != null) CastPlaybackState(full, remote.playWhenReady) else castState(remote)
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
            castLoader?.cancelRefill()
            castWindow.clear()
            castSource = local
            castRemote = proxy
            castSourceState = savedState
            val initialItems = (0 until local.mediaItemCount).map(local::getMediaItemAt)
            proxy.activateRemote(
                initialItems = initialItems,
                initialIndex = local.currentMediaItemIndex,
                initialPositionMs = local.currentPosition.coerceAtLeast(0L),
                playWhenReady = savedState?.playWhenReady == true,
                playlistMetadata = local.playlistMetadata,
                repeatMode = local.repeatMode,
                shuffleModeEnabled = savedState?.snapshot?.shuffle == true,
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
        val windowedFallback = remoteStateForLocal(proxy)
        val savedFallback = castSourceState
        castLoader?.cancelRefill()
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
        if (snapshot.items.isEmpty()) {
            target.clearMediaItems()
            target.playWhenReady = false
            return
        }
        target.setMediaItems(
            snapshot.items.map { MediaItems.restored(it, baseUrl) },
            snapshot.index,
            snapshot.positionMs,
        )
        target.playlistMetadata = snapshot.context?.let(MediaItems::contextMetadata) ?: MediaMetadata.EMPTY
        val order = snapshot.validated()?.shuffleOrder ?: snapshot.items.indices.toList()
        (target as? ExoPlayer)?.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), 0L))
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

    companion object {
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

@UnstableApi
private fun reshuffleLocalPlayer(player: ExoPlayer) {
    val count = player.mediaItemCount
    if (count > 1) {
        val currentIdx = player.currentMediaItemIndex.coerceIn(0, count - 1)
        val order = listOf(currentIdx) + ((0 until count) - currentIdx).shuffled()
        player.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), Random.nextLong()))
    }
}
