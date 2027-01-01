package com.henriquesebastiao.downtify.core.player

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.model.EpisodeIds
import com.henriquesebastiao.downtify.core.model.StreamIds
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.ACTION_ADD_TO_QUEUE
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.ACTION_MOVE_IN_QUEUE
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.ACTION_NATIVE_CAST_CONNECT
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.ACTION_NATIVE_CAST_DISCONNECT
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.ACTION_NATIVE_CAST_VOLUME
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.ACTION_TOGGLE_LIKE
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_AFTER
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_CAST_HOST
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_CAST_ID
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_CAST_IS_DISPLAY
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_CAST_MODEL
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_CAST_NAME
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_CAST_PORT
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_CAST_VOLUME
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_FROM
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_QUEUED
import com.henriquesebastiao.downtify.core.player.PlaybackService.Companion.EXTRA_TRACK_ID
import com.henriquesebastiao.downtify.core.player.castv2.CastV2Device
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** App-only commands; authorization remains in PlaybackSessionCallback before dispatch. */
@UnstableApi
internal class PlaybackSessionCommands(
    private val library: LibraryRepository,
    private val sessions: SessionStore,
    private val scope: CoroutineScope,
    private val addToQueue: (Player, MediaItem) -> Unit,
    private val moveInQueue: (Player, Int, Int, Boolean) -> Unit,
    private val connectCast: (CastV2Device) -> Unit,
    private val disconnectCast: () -> Unit,
    private val castVolume: (Float) -> Unit,
) {
    val available = listOf(
        ACTION_TOGGLE_LIKE,
        ACTION_ADD_TO_QUEUE,
        ACTION_MOVE_IN_QUEUE,
        ACTION_NATIVE_CAST_CONNECT,
        ACTION_NATIVE_CAST_DISCONNECT,
        ACTION_NATIVE_CAST_VOLUME,
    ).map { SessionCommand(it, Bundle.EMPTY) }

    fun execute(player: Player, action: String, args: Bundle): SessionResult? = when (action) {
        ACTION_TOGGLE_LIKE -> toggleLike(player)

        ACTION_ADD_TO_QUEUE -> addTrack(player, args)

        ACTION_MOVE_IN_QUEUE -> {
            moveInQueue(
                player,
                args.getInt(EXTRA_FROM, C.INDEX_UNSET),
                args.getInt(EXTRA_AFTER, C.INDEX_UNSET),
                args.getBoolean(EXTRA_QUEUED),
            )
            SessionResult(SessionResult.RESULT_SUCCESS)
        }

        ACTION_NATIVE_CAST_CONNECT -> connect(args)

        ACTION_NATIVE_CAST_DISCONNECT -> {
            disconnectCast()
            SessionResult(SessionResult.RESULT_SUCCESS)
        }

        ACTION_NATIVE_CAST_VOLUME -> {
            castVolume(args.getFloat(EXTRA_CAST_VOLUME, 0.5f))
            SessionResult(SessionResult.RESULT_SUCCESS)
        }

        else -> null
    }

    private fun toggleLike(player: Player): SessionResult {
        val id = player.currentMediaItem?.mediaId
        if (id != null && !EpisodeIds.isEpisode(id) && !StreamIds.isStream(id)) {
            val liked = id in library.likedIds.value
            scope.launch { library.setLiked(id, !liked) }
        }
        return SessionResult(SessionResult.RESULT_SUCCESS)
    }

    private fun addTrack(player: Player, args: Bundle): SessionResult {
        val track = args.getString(EXTRA_TRACK_ID)?.let { library.library.value?.byId?.get(it) }
            ?: return SessionResult(SessionError.ERROR_BAD_VALUE)
        addToQueue(player, MediaItems.from(track, sessions.current?.baseUrl, queued = true))
        return SessionResult(SessionResult.RESULT_SUCCESS)
    }

    private fun connect(args: Bundle): SessionResult {
        val host = args.getString(EXTRA_CAST_HOST) ?: return SessionResult(SessionError.ERROR_BAD_VALUE)
        connectCast(
            CastV2Device(
                id = args.getString(EXTRA_CAST_ID).orEmpty(),
                name = args.getString(EXTRA_CAST_NAME).orEmpty(),
                model = args.getString(EXTRA_CAST_MODEL).orEmpty(),
                host = host,
                port = args.getInt(EXTRA_CAST_PORT, 8009),
                isDisplay = args.getBoolean(EXTRA_CAST_IS_DISPLAY, false),
            ),
        )
        return SessionResult(SessionResult.RESULT_SUCCESS)
    }
}
