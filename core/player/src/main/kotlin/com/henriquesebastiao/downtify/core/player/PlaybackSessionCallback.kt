package com.henriquesebastiao.downtify.core.player

import android.content.Context
import android.os.Bundle
import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.model.EpisodeIds
import com.henriquesebastiao.downtify.core.model.StreamIds
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withContext

@UnstableApi
internal class PlaybackSessionCallback(
    context: Context,
    private val library: LibraryRepository,
    offline: OfflineRepository,
    private val sessions: SessionStore,
    artwork: SessionArtworkCache,
    private val scope: CoroutineScope,
    private val awaitReady: suspend () -> Unit,
    private val commands: PlaybackSessionCommands,
) : CarBrowser(context, library, offline, sessions, artwork, scope) {
    private val packageName = context.packageName
    private fun own(controller: MediaSession.ControllerInfo): Boolean =
        ControllerAccess.isApp(controller, packageName, Process.myUid())

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
        awaitReady()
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
        awaitReady()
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
            this.commands.available.forEach { commands.add(it) }
        }
        val playerCommands = ControllerAccess.playerCommands(own(controller), controller.isTrusted)
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailablePlayerCommands(playerCommands)
            .setAvailableSessionCommands(commands.build()).build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        if (!own(controller)) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
        }
        val result = commands.execute(session.player, customCommand.customAction, args)
            ?: return super.onCustomCommand(session, controller, customCommand, args)
        return Futures.immediateFuture(result)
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
