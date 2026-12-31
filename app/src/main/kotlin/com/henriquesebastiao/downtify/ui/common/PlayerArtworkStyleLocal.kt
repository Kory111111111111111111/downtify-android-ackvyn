package com.henriquesebastiao.downtify.ui.common

import androidx.compose.runtime.compositionLocalOf
import com.henriquesebastiao.downtify.core.data.settings.PlayerArtworkStyle

/** Now Playing artwork style chosen in Settings → Appearance. */
val LocalPlayerArtworkStyle = compositionLocalOf { PlayerArtworkStyle.Cover }

/** Whether the vinyl record subtly accumulates wear marks as a track is played more often. */
val LocalVinylWearEnabled = compositionLocalOf { true }

/** Whether Now Playing shows verbose streaming source and buffer lines at the bottom. */
val LocalShowPlaybackDetails = compositionLocalOf { false }

/** Whether the floating play/pause and seek-bar pill shows on the Lyrics screen. */
val LocalShowLyricsControls = compositionLocalOf { false }
