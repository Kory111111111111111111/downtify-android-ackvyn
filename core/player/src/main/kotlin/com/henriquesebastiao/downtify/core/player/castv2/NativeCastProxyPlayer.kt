package com.henriquesebastiao.downtify.core.player.castv2

import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Permanent [ForwardingSimpleBasePlayer] sitting inside `MediaLibrarySession`:
 * - When Native CastV2 is inactive, transparently forwards to [basePlayer] (local ExoPlayer or GMS CastPlayer).
 * - When Native CastV2 is active, presents remote playback state from [CastV2Client] and routes
 *   Media3 transport commands to [CastV2Client] without ever hot-swapping `MediaSession.setPlayer()`.
 */
@UnstableApi
internal class NativeCastProxyPlayer(
    basePlayer: Player,
    private val scope: CoroutineScope,
    private val onPlayPause: suspend (Boolean) -> Unit,
    private val onSeekPositionMs: suspend (Long) -> Unit,
    private val onJumpToIndex: suspend (Int) -> Unit,
    private val onSetRepeatMode: suspend (Int) -> Unit,
    private val onStopRemote: () -> Unit,
) : ForwardingSimpleBasePlayer(basePlayer) {

    @Volatile var nativeActive: Boolean = false
        private set

    private var remoteItems: List<MediaItem> = emptyList()
    private var remotePlaylistMetadata: MediaMetadata = MediaMetadata.EMPTY
    private var remoteIndex: Int = 0
    private var remotePlayWhenReady: Boolean = false
    private var remotePlaybackState: Int = STATE_IDLE
    private var remotePositionMs: Long = 0L
    private var remotePositionTimestampMs: Long = 0L
    private var remoteDurationMs: Long = C.TIME_UNSET
    private var remoteRepeatMode: Int = REPEAT_MODE_OFF
    private var remoteShuffleModeEnabled: Boolean = false

    fun activateRemote(
        initialItems: List<MediaItem> = emptyList(),
        initialIndex: Int = 0,
        initialPositionMs: Long = 0L,
        playWhenReady: Boolean = false,
        playlistMetadata: MediaMetadata = MediaMetadata.EMPTY,
        repeatMode: Int = REPEAT_MODE_OFF,
        shuffleModeEnabled: Boolean = false,
    ) {
        nativeActive = true
        remoteItems = initialItems
        remoteIndex = initialIndex.coerceIn(0, (initialItems.size - 1).coerceAtLeast(0))
        remotePositionMs = initialPositionMs.coerceAtLeast(0L)
        remotePositionTimestampMs = System.currentTimeMillis()
        remotePlayWhenReady = playWhenReady
        remotePlaybackState = if (initialItems.isEmpty()) STATE_IDLE else STATE_BUFFERING
        remoteDurationMs = C.TIME_UNSET
        remotePlaylistMetadata = playlistMetadata
        remoteRepeatMode = repeatMode
        remoteShuffleModeEnabled = shuffleModeEnabled
        invalidateState()
    }

    fun updateRemoteQueue(
        items: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
        playWhenReady: Boolean,
        playlistMetadata: MediaMetadata,
        repeatMode: Int,
        shuffleModeEnabled: Boolean = remoteShuffleModeEnabled,
    ) {
        remoteItems = items
        remoteIndex = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        remotePositionMs = startPositionMs.coerceAtLeast(0L)
        remotePositionTimestampMs = System.currentTimeMillis()
        remotePlayWhenReady = playWhenReady
        remotePlaybackState = if (items.isEmpty()) STATE_IDLE else STATE_BUFFERING
        remotePlaylistMetadata = playlistMetadata
        remoteRepeatMode = repeatMode
        remoteShuffleModeEnabled = shuffleModeEnabled
        invalidateState()
    }

    fun setRemoteShuffleMode(enabled: Boolean) {
        if (!nativeActive || remoteShuffleModeEnabled == enabled) return
        remoteShuffleModeEnabled = enabled
        invalidateState()
    }

    fun insertRemoteItems(items: List<MediaItem>, prepend: Boolean) {
        if (items.isEmpty()) return
        remoteItems = if (prepend) {
            remoteIndex += items.size
            items + remoteItems
        } else {
            remoteItems + items
        }
        invalidateState()
    }

    fun applyRemoteStatus(status: CastV2SessionState) {
        if (!nativeActive) return
        val mappedIndex = if (status.currentItemId != null && status.itemIds.isNotEmpty()) {
            status.itemIds.indexOf(status.currentItemId).takeIf { it >= 0 }
        } else {
            null
        }
        if (mappedIndex != null && mappedIndex in remoteItems.indices) {
            remoteIndex = mappedIndex
        }
        remotePlaybackState = when (status.playerState) {
            "PLAYING", "PAUSED" -> STATE_READY
            "BUFFERING", "LOADING" -> STATE_BUFFERING
            "IDLE" -> if (status.idleReason == "FINISHED") STATE_ENDED else STATE_READY
            else -> STATE_BUFFERING
        }
        if (status.playerState == "PLAYING") remotePlayWhenReady = true
        if (status.playerState == "PAUSED") remotePlayWhenReady = false
        remotePositionMs = (status.currentTimeSec * 1_000.0).toLong().coerceAtLeast(0L)
        remotePositionTimestampMs = status.statusTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        status.durationSec?.let { dur ->
            if (dur > 0.0) remoteDurationMs = (dur * 1_000.0).toLong()
        }
        invalidateState()
    }

    fun deactivateRemote() {
        nativeActive = false
        remoteItems = emptyList()
        remoteIndex = 0
        remotePlayWhenReady = false
        remotePlaybackState = STATE_IDLE
        remotePositionMs = 0L
        remoteDurationMs = C.TIME_UNSET
        remotePlaylistMetadata = MediaMetadata.EMPTY
        remoteShuffleModeEnabled = false
        invalidateState()
    }

    override fun getState(): State {
        if (!nativeActive) return super.getState()
        val playlistData = remoteItems.mapIndexed { idx, item ->
            val durationUs = if (idx == remoteIndex && remoteDurationMs != C.TIME_UNSET) {
                remoteDurationMs * 1_000L
            } else {
                C.TIME_UNSET
            }
            MediaItemData.Builder("native-cast-$idx-${item.mediaId}")
                .setMediaItem(item)
                .setDurationUs(durationUs)
                .setIsSeekable(true)
                .build()
        }
        val safeIndex = if (playlistData.isEmpty()) C.INDEX_UNSET else remoteIndex.coerceIn(0, playlistData.lastIndex)
        val isPlayingNow = remotePlayWhenReady && remotePlaybackState == STATE_READY
        val elapsedSinceStatus = (System.currentTimeMillis() - remotePositionTimestampMs).coerceAtLeast(0L)
        val basePos = if (isPlayingNow) remotePositionMs + elapsedSinceStatus else remotePositionMs
        val posSupplier = PositionSupplier.getExtrapolating(basePos, if (isPlayingNow) 1f else 0f)

        return State.Builder()
            .setAvailableCommands(NATIVE_COMMANDS)
            .setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).build())
            .setPlayWhenReady(remotePlayWhenReady, PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setPlaybackState(remotePlaybackState)
            .setPlaylist(playlistData)
            .setPlaylistMetadata(remotePlaylistMetadata)
            .setCurrentMediaItemIndex(safeIndex)
            .setContentPositionMs(posSupplier)
            .setRepeatMode(remoteRepeatMode)
            .setShuffleModeEnabled(remoteShuffleModeEnabled)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!nativeActive) return super.handleSetPlayWhenReady(playWhenReady)
        remotePlayWhenReady = playWhenReady
        invalidateState()
        scope.launch { onPlayPause(playWhenReady) }
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (!nativeActive) return super.handlePrepare()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        if (!nativeActive) return super.handleStop()
        scope.launch { onStopRemote() }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (!nativeActive) return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        val targetIndex = if (mediaItemIndex == C.INDEX_UNSET) remoteIndex else mediaItemIndex
        val targetPos = if (positionMs == C.TIME_UNSET) 0L else positionMs.coerceAtLeast(0L)
        if (targetIndex != remoteIndex && targetIndex in remoteItems.indices) {
            remoteIndex = targetIndex
            remotePositionMs = targetPos
            remotePositionTimestampMs = System.currentTimeMillis()
            remotePlaybackState = STATE_BUFFERING
            invalidateState()
            scope.launch { onJumpToIndex(targetIndex) }
        } else {
            remotePositionMs = targetPos
            remotePositionTimestampMs = System.currentTimeMillis()
            invalidateState()
            scope.launch { onSeekPositionMs(targetPos) }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaylistMetadata(playlistMetadata: MediaMetadata): ListenableFuture<*> {
        if (!nativeActive) return super.handleSetPlaylistMetadata(playlistMetadata)
        remotePlaylistMetadata = playlistMetadata
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        if (!nativeActive) return super.handleSetRepeatMode(repeatMode)
        remoteRepeatMode = repeatMode
        invalidateState()
        scope.launch { onSetRepeatMode(repeatMode) }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        if (!nativeActive) return super.handleSetShuffleModeEnabled(shuffleModeEnabled)
        remoteShuffleModeEnabled = shuffleModeEnabled
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    companion object {
        internal val NATIVE_COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(
                COMMAND_CHANGE_MEDIA_ITEMS,
                COMMAND_SET_MEDIA_ITEM,
                COMMAND_SET_PLAYLIST_METADATA,
                COMMAND_PLAY_PAUSE,
                COMMAND_PREPARE,
                COMMAND_STOP,
                COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                COMMAND_SEEK_TO_DEFAULT_POSITION,
                COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_PREVIOUS,
                COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                COMMAND_SEEK_TO_MEDIA_ITEM,
                COMMAND_SEEK_BACK,
                COMMAND_SEEK_FORWARD,
                COMMAND_SET_REPEAT_MODE,
                COMMAND_SET_SHUFFLE_MODE,
                COMMAND_GET_CURRENT_MEDIA_ITEM,
                COMMAND_GET_TIMELINE,
                COMMAND_GET_MEDIA_ITEMS_METADATA,
                COMMAND_GET_METADATA,
                COMMAND_GET_DEVICE_VOLUME,
            )
            .build()
    }
}
