package com.henriquesebastiao.downtify.core.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.henriquesebastiao.downtify.core.data.loudness.LoudnessProfiles

@UnstableApi
internal fun createPlaybackPlayer(
    context: Context,
    audioDataSource: DataSource.Factory,
    loudness: LoudnessProfiles,
): ExoPlayer {
    val normalizer = NormalizationAudioProcessor(
        gainForTrack = loudness::gainDb,
        isEnabled = { loudness.enabled.value },
        gainRevision = { loudness.level.value.ordinal },
    )
    val renderers = object : DefaultRenderersFactory(context) {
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
    return ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(audioDataSource))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            /* handleAudioFocus = */
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        // For podcast episodes: the buttons in the app and the notification skip by these.
        .setSeekBackIncrementMs(PlaybackService.SKIP_BACK_MS)
        .setSeekForwardIncrementMs(PlaybackService.SKIP_FORWARD_MS)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
}
