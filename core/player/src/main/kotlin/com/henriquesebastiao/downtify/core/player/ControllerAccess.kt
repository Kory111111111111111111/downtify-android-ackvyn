package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

/**
 * External media controllers (Android Auto, Assistant, Bluetooth) can browse and play;
 * only this application gets custom server-write commands. Untrusted apps get transport,
 * but cannot replace or mutate the queue.
 */
@UnstableApi
internal object ControllerAccess {
    fun isApp(controller: MediaSession.ControllerInfo, packageName: String, uid: Int): Boolean =
        controller.uid == uid && controller.packageName == packageName

    fun playerCommands(own: Boolean, trusted: Boolean): Player.Commands = if (own || trusted) {
        MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
    } else {
        MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
            .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
            .remove(Player.COMMAND_SET_MEDIA_ITEM)
            .remove(Player.COMMAND_SET_PLAYLIST_METADATA)
            .build()
    }

    @Suppress("FunctionOnlyReturningConstant", "UNUSED_PARAMETER")
    fun canConnect(controller: MediaSession.ControllerInfo, packageName: String, uid: Int): Boolean = true
}
