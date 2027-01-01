package com.henriquesebastiao.downtify.core.player

import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ControllerAccessTest {
    @Test fun `untrusted apps retain transport but cannot mutate the playlist`() {
        val commands = ControllerAccess.playerCommands(own = false, trusted = false)
        assertTrue(commands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(commands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertFalse(commands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
        assertFalse(commands.contains(Player.COMMAND_SET_MEDIA_ITEM))
        assertFalse(commands.contains(Player.COMMAND_SET_PLAYLIST_METADATA))
    }

    @Test fun `app and trusted media controllers retain queue commands`() {
        val own = ControllerAccess.playerCommands(own = true, trusted = false)
        val trusted = ControllerAccess.playerCommands(own = false, trusted = true)
        assertTrue(own.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
        assertTrue(trusted.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
    }
}
