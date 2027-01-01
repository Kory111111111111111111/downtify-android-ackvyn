package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.henriquesebastiao.downtify.core.model.PlaybackSnapshot

/** Keeps transport/settings edits attached to a logical queue while its signed receiver load is pending. */
@UnstableApi
internal abstract class CastPendingPlayer(
    player: Player,
    protected val isRemoteActive: () -> Boolean,
) : ForwardingPlayer(player) {
    var pendingState: CastPlaybackState? = null
        protected set

    fun clearPendingState() {
        pendingState = null
    }

    fun clearPendingStateIfMatching(snapshot: PlaybackSnapshot) {
        val current = pendingState?.snapshot?.validated()?.inCastOrder() ?: return
        if (current.items == snapshot.items && current.index == snapshot.index) {
            clearPendingState()
        }
    }

    override fun prepare() {
        if (isRemoteActive() && pendingState != null) return
        super.prepare()
    }

    override fun play() {
        if (isRemoteActive() && pendingState != null) {
            pendingState = pendingState?.copy(playWhenReady = true)
            return
        }
        super.play()
    }

    override fun pause() {
        if (isRemoteActive() && pendingState != null) {
            pendingState = pendingState?.copy(playWhenReady = false)
            return
        }
        super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (isRemoteActive() && pendingState != null) {
            pendingState = pendingState?.copy(playWhenReady = playWhenReady)
            return
        }
        super.setPlayWhenReady(playWhenReady)
    }

    override fun setPlaylistMetadata(mediaMetadata: MediaMetadata) {
        if (isRemoteActive() && pendingState != null) {
            val pending = pendingState ?: return
            pendingState = pending.copy(
                snapshot = pending.snapshot.copy(context = MediaItems.contextOf(mediaMetadata)),
            )
            return
        }
        super.setPlaylistMetadata(mediaMetadata)
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (isRemoteActive() && pendingState != null) {
            val pending = pendingState ?: return
            pendingState = pending.copy(snapshot = pending.snapshot.copy(speed = speed))
            return
        }
        super.setPlaybackSpeed(speed)
    }

    override fun setRepeatMode(repeatMode: Int) {
        if (isRemoteActive() && pendingState != null) {
            val pending = pendingState ?: return
            pendingState = pending.copy(snapshot = pending.snapshot.copy(repeatMode = repeatMode))
            return
        }
        super.setRepeatMode(repeatMode)
    }

}
