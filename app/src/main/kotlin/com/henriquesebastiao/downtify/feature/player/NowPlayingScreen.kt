package com.henriquesebastiao.downtify.feature.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.henriquesebastiao.downtify.ui.common.LocalShowPlaybackDetails
import com.henriquesebastiao.downtify.ui.common.LocalVinylWearEnabled
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.cast.MediaRouteButton
import androidx.media3.cast.rememberMediaRouteButtonState
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.data.settings.PlayerArtworkStyle
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.ui.common.LocalPlayerArtworkStyle
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.CoverTheme
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.MarqueeText
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.PlaybackControls
import com.henriquesebastiao.downtify.core.designsystem.component.PlaybackLabels
import com.henriquesebastiao.downtify.core.designsystem.component.PlayerToggle
import com.henriquesebastiao.downtify.core.designsystem.component.PlayerToggles
import com.henriquesebastiao.downtify.core.designsystem.component.Tag
import com.henriquesebastiao.downtify.core.designsystem.component.TagTone
import com.henriquesebastiao.downtify.core.designsystem.component.WavySeekBar
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyType
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.PlaybackContext
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.ServerJob
import com.henriquesebastiao.downtify.core.model.ServerJobStatus
import com.henriquesebastiao.downtify.core.model.StreamQuality
import com.henriquesebastiao.downtify.core.model.Track
import com.henriquesebastiao.downtify.core.model.codecLabel
import com.henriquesebastiao.downtify.core.model.formatDuration
import com.henriquesebastiao.downtify.core.model.kilobits
import com.henriquesebastiao.downtify.core.model.kilohertz
import com.henriquesebastiao.downtify.core.network.ServerUrls
import com.henriquesebastiao.downtify.core.player.PlaybackError
import com.henriquesebastiao.downtify.core.player.PlayerState
import com.henriquesebastiao.downtify.core.player.PlayingEpisode
import com.henriquesebastiao.downtify.core.player.RepeatMode
import com.henriquesebastiao.downtify.core.player.castv2.ActiveCastBackend
import com.henriquesebastiao.downtify.ui.common.PreviewData
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Everything Now Playing can ask for. */
data class NowPlayingActions(
    val onCollapse: () -> Unit = {},
    val onTogglePlay: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onToggleShuffle: () -> Unit = {},
    val onCycleRepeat: () -> Unit = {},
    val onToggleLike: () -> Unit = {},
    val onOpenLyrics: () -> Unit = {},
    val onOpenQueue: () -> Unit = {},
    val onOpenContext: (PlaybackContext) -> Unit = {},
    val onSkipBack: () -> Unit = {},
    val onSkipForward: () -> Unit = {},
    val onCycleSpeed: () -> Unit = {},
    val onGoToShow: (Long) -> Unit = {},
    val onGoToArtist: (String) -> Unit = {},
    val onDownloadStream: () -> Unit = {},
    /** Moves the synced lyrics this many ms later (earlier when negative). */
    val onShiftLyrics: (Long) -> Unit = {},
    val onResetLyrics: () -> Unit = {},
    val onOpenNativeCast: () -> Unit = {},
)

/**
 * Now Playing (v3), in the cover's colors: lyrics and the queue as a pair at the top end, the
 * cover as large as the controls leave room for, the title, the wavy seek bar with the sample
 * rate, bitrate and format between its times, the expressive transport, and the shuffle / repeat
 * / like toggles (beside a stream's download button).
 *
 * [hasLibraryCopy] is true when the playing stream has since been downloaded (a library track
 * matches it, passed as [libraryTrack]): the stream keeps playing, but the buttons switch to
 * the library set (like, lyrics, the artist link) and the download button goes away. A finished
 * server job ([ServerJobStatus.Done]) hides the download button at once; like and lyrics appear
 * with the library sync, when there is a track id behind them to act on. [coverModifier] goes on
 * the cover (it flies from and to the mini player's).
 */
@Composable
fun NowPlayingScreen(
    state: PlayerState,
    isLiked: Boolean,
    serverName: String,
    actions: NowPlayingActions,
    modifier: Modifier = Modifier,
    downloadJob: ServerJob? = null,
    hasLibraryCopy: Boolean = false,
    libraryTrack: Track? = null,
    coverModifier: Modifier = Modifier,
    castBackend: ActiveCastBackend = ActiveCastBackend.Gms,
    nativeCastConnected: Boolean = false,
) {
    val track = state.track
    val episode = state.episode
    val stream = state.stream
    if (track == null && episode == null && stream == null) return
    val downloaded = hasLibraryCopy || downloadJob?.status == ServerJobStatus.Done
    // Where the artist tap goes: the track's artist, or that of the library copy behind a stream.
    val artistId = (track ?: libraryTrack.takeIf { stream != null })?.artistId.orEmpty()
    val coverUrl = playingCoverUrl(state, ServerUrls.COVER_LARGE)

    CoverTheme(playingCoverUrl(state)) {
        val scheme = MaterialTheme.colorScheme
        Surface(
            color = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
            modifier = modifier.fillMaxSize(),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val compact = maxHeight < COMPACT_HEIGHT
                Column(
                    Modifier.fillMaxSize().padding(horizontal = Spacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) Spacing.sm else Spacing.md),
                ) {
                    Header(
                        context = state.context,
                        episode = episode,
                        actions = actions,
                        lyrics = episode == null && (stream == null || hasLibraryCopy),
                        queue = episode == null,
                        castBackend = castBackend,
                        nativeCastConnected = nativeCastConnected,
                    )
                    // The cover takes whatever the rest leaves, square; horizontal swipe skips tracks.
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val trackKey = track?.id ?: stream?.videoId ?: episode?.let { "ep:${it.episodeId}" } ?: coverUrl.orEmpty()
                        SwipeableCover(
                            coverUrl = coverUrl,
                            trackKey = trackKey,
                            placeholderIcon = if (episode != null) DowntifyIcons.Podcasts else DowntifyIcons.Song,
                            isPlaying = state.isPlaying,
                            onSwipeNext = { if (episode != null) actions.onSkipForward() else actions.onNext() },
                            onSwipePrevious = { if (episode != null) actions.onSkipBack() else actions.onPrevious() },
                            coverModifier = coverModifier,
                        )
                    }
                    TitleBlock(
                        title = track?.displayTitle ?: stream?.title ?: episode?.title.orEmpty(),
                        artist = track?.displayArtist ?: stream?.artist ?: episode?.showName.orEmpty(),
                        onArtist = when {
                            episode != null -> ({ actions.onGoToShow(episode.showId) })
                            artistId.isNotEmpty() -> ({ actions.onGoToArtist(artistId) })
                            else -> null
                        },
                    )
                    SeekBar(state, actions.onSeek, formatOf(track, state))
                    if (episode != null) {
                        EpisodeTransport(state, actions, compact)
                    } else {
                        TrackTransport(
                            state = state,
                            actions = actions,
                            compact = compact,
                            isLiked = isLiked.takeIf { stream == null || hasLibraryCopy },
                            trailing = if (stream != null && !downloaded) {
                                {
                                    StreamDownloadButton(
                                        job = downloadJob,
                                        title = stream.title,
                                        onDownload = actions.onDownloadStream,
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                    SourceLines(state, track, serverName)
                }
            }
        }
    }
}

/**
 * The top row: collapse, where it plays from (tap to go there) — or just "Now playing" when that's
 * the whole library or nowhere in particular — and lyrics and the queue as a pair of buttons,
 * round outside, at the end. A stream with no library copy has no lyrics: the queue stands alone.
 * An episode has neither.
 */
@Composable
private fun Header(
    context: PlaybackContext?,
    episode: PlayingEpisode?,
    actions: NowPlayingActions,
    lyrics: Boolean,
    queue: Boolean,
    castBackend: ActiveCastBackend,
    nativeCastConnected: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        CircleButton(
            DowntifyIcons.Collapse,
            stringResource(R.string.player_close),
            actions.onCollapse,
            containerColor = playerTint(),
            contentColor = playerContent(),
        )
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (castBackend == ActiveCastBackend.Gms) {
                Surface(
                    shape = CircleShape,
                    color = playerTint(),
                    contentColor = playerContent(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides playerContent()) {
                            MediaRouteButton(
                                state = rememberMediaRouteButtonState(),
                                modifier = Modifier.size(48.dp),
                            )
                        }
                    }
                }
            } else {
                CircleButton(
                    if (nativeCastConnected) DowntifyIcons.CastConnected else DowntifyIcons.Cast,
                    stringResource(R.string.cast_native_title),
                    actions.onOpenNativeCast,
                    containerColor = playerTint(),
                    contentColor = playerContent(),
                )
            }
            if (lyrics) {
                HeaderButton(
                    DowntifyIcons.Lyrics,
                    stringResource(R.string.player_lyrics),
                    actions.onOpenLyrics,
                    if (queue) DowntifyShape.PairStart else CircleShape,
                )
            }
            if (queue) {
                HeaderButton(
                    DowntifyIcons.Queue,
                    stringResource(R.string.player_queue),
                    actions.onOpenQueue,
                    if (lyrics) DowntifyShape.PairEnd else CircleShape,
                )
            }
        }
    }
}

/** One of the header's pair: 56 × 48 dp, in the collapse button's tint, squarer while pressed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeaderButton(icon: Int, label: String, onClick: () -> Unit, shape: Shape) {
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonShapes(shape = shape, pressedShape = RoundedCornerShape(12.dp)),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = playerTint(),
            contentColor = playerContent(),
        ),
        modifier = Modifier.size(width = 56.dp, height = 48.dp),
    ) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

/**
 * The title and the artist (or the show), centred. One that doesn't fit slides, fading in and out
 * at both ends, so it stays readable.
 */
@Composable
private fun TitleBlock(title: String, artist: String, onArtist: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        MarqueeText(title, style = MaterialTheme.typography.headlineMediumEmphasized)
        MarqueeText(
            artist,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .alpha(SUBTITLE_ALPHA)
                .then(
                    if (onArtist != null) {
                        Modifier.minimumInteractiveComponentSize().clickable(onClick = onArtist)
                    } else {
                        Modifier
                    },
                ),
        )
    }
}

@Composable
private fun SeekBar(state: PlayerState, onSeek: (Long) -> Unit, format: String?) {
    val duration = state.durationMs.coerceAtLeast(1)
    WavySeekBar(
        progress = state.positionMs.toFloat() / duration,
        onSeek = { onSeek((it * duration).toLong()) },
        playing = state.isPlaying,
        timeAt = { formatDuration((it * duration).toLong() / 1000.0) },
        duration = formatDuration(state.durationMs / 1000.0),
        contentDescription = stringResource(R.string.player_seek),
        between = format?.let { { Tag(it, tone = TagTone.OnColor, small = true) } },
    )
}

/** What the transport button says, for both kinds of item. */
@Composable
private fun transportLabels(previous: Int, next: Int) = PlaybackLabels(
    play = stringResource(R.string.player_play),
    pause = stringResource(R.string.player_pause),
    previous = stringResource(previous),
    next = stringResource(next),
)

/**
 * A song's transport and its toggles: shuffle, repeat and, when there is something to like
 * ([isLiked] not null: a library track), like. Now Playing and the queue share it. Now Playing
 * puts a stream's download button after the toggles ([trailing]), in a 48 dp slot matched by an
 * empty one before them so the toggles stay centred.
 */
@Composable
internal fun TrackTransport(
    state: PlayerState,
    actions: NowPlayingActions,
    compact: Boolean,
    isLiked: Boolean?,
    trailing: (@Composable () -> Unit)? = null,
) {
    PlaybackControls(
        playing = state.isPlaying,
        buffering = state.isBuffering,
        onTogglePlay = actions.onTogglePlay,
        onPrevious = actions.onPrevious,
        onNext = actions.onNext,
        labels = transportLabels(R.string.player_previous, R.string.player_next),
        compact = compact,
    )
    val toggles = buildList {
        add(
            PlayerToggle(
                icon = DowntifyIcons.Shuffle,
                label = stringResource(if (state.shuffle) R.string.player_shuffle_on else R.string.player_shuffle_off),
                checked = state.shuffle,
                onClick = actions.onToggleShuffle,
            ),
        )
        add(
            PlayerToggle(
                icon = if (state.repeat == RepeatMode.One) DowntifyIcons.RepeatOne else DowntifyIcons.Repeat,
                label = stringResource(
                    when (state.repeat) {
                        RepeatMode.Off -> R.string.player_repeat_off
                        RepeatMode.All -> R.string.player_repeat_all
                        RepeatMode.One -> R.string.player_repeat_one
                    },
                ),
                checked = state.repeat != RepeatMode.Off,
                onClick = actions.onCycleRepeat,
            ),
        )
        // Nothing to like on a stream the library doesn't have yet.
        if (isLiked != null) {
            add(
                PlayerToggle(
                    icon = if (isLiked) DowntifyIcons.FavoriteFilled else DowntifyIcons.Favorite,
                    label = stringResource(if (isLiked) R.string.player_unlike else R.string.player_like),
                    checked = isLiked,
                    onClick = actions.onToggleLike,
                ),
            )
        }
    }
    if (trailing == null) {
        PlayerToggles(toggles, Modifier.fillMaxWidth(TOGGLES_WIDTH))
    } else {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Spacer(Modifier.size(48.dp))
            PlayerToggles(toggles, Modifier.weight(1f))
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { trailing() }
        }
    }
}

/** An episode: 10 s back, play, 30 s forward, and its speed — no shuffle, repeat or like. */
@Composable
private fun EpisodeTransport(state: PlayerState, actions: NowPlayingActions, compact: Boolean) {
    PlaybackControls(
        playing = state.isPlaying,
        buffering = state.isBuffering,
        onTogglePlay = actions.onTogglePlay,
        onPrevious = actions.onSkipBack,
        onNext = actions.onSkipForward,
        labels = transportLabels(R.string.player_skip_back, R.string.player_skip_forward),
        compact = compact,
        previousIcon = DowntifyIcons.SkipBack,
        nextIcon = DowntifyIcons.SkipForward,
    )
    val speedText = speedLabel(state.speed)
    val speedDescription = stringResource(R.string.player_speed, speedText)
    FilledTonalButton(
        onClick = actions.onCycleSpeed,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = playerTint(),
            contentColor = playerContent(),
        ),
        modifier = Modifier.heightIn(min = 56.dp).semantics { contentDescription = speedDescription },
    ) {
        Text(speedText, style = DowntifyType.dataMedium)
    }
}

/** `1×`, `1.25×`: no trailing zeros. */
private fun speedLabel(speed: Float): String =
    (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×"

/** Download the playing stream to the server, then what the server is doing with it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StreamDownloadButton(job: ServerJob?, title: String, onDownload: () -> Unit) {
    val tint = playerTint()
    val content = playerContent()
    when (job?.status) {
        null -> CircleButton(
            DowntifyIcons.Downloads,
            stringResource(R.string.search_download_to_server, title),
            onDownload,
            containerColor = tint,
            contentColor = content,
        )

        ServerJobStatus.Queued, ServerJobStatus.Downloading -> {
            val label = stringResource(
                if (job.status ==
                    ServerJobStatus.Queued
                ) {
                    R.string.search_job_queued
                } else {
                    R.string.search_job_downloading
                },
            )
            Box(Modifier.size(48.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                LoadingIndicator(color = content, modifier = Modifier.size(40.dp))
            }
        }

        ServerJobStatus.Done -> Icon(
            painterResource(DowntifyIcons.CheckCircle),
            contentDescription = stringResource(R.string.search_job_done),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp).padding(12.dp),
        )

        ServerJobStatus.Error -> CircleButton(
            DowntifyIcons.Error,
            stringResource(R.string.search_job_error),
            onDownload,
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

/** Where it plays from, the offline buffer (when enabled in Settings) and the last error, under everything else. */
@Composable
private fun SourceLines(state: PlayerState, track: Track?, serverName: String) {
    val showDetails = LocalShowPlaybackDetails.current
    if (!showDetails && state.error == null) return
    Column(
        Modifier.fillMaxWidth().padding(bottom = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        if (showDetails) {
            Text(
                when {
                    track != null -> sourceLine(serverName, state.quality, state.fromPhone)
                    state.stream != null -> stringResource(R.string.player_source_stream, serverName)
                    else -> stringResource(R.string.player_source_unknown, serverName)
                },
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(MUTED_ALPHA),
            )
            if (state.readAheadTarget > 0) {
                Text(
                    stringResource(R.string.player_buffer_ready, state.readAheadReady, state.readAheadTarget),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.alpha(MUTED_ALPHA),
                )
            }
        }
        state.error?.let { error ->
            Text(
                errorText(error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** "Playing from album" and the like; nothing for the whole library (or search results). */
private fun playingFromLabel(type: PlaybackContextType): Int? = when (type) {
    PlaybackContextType.Album -> R.string.player_playing_from_album
    PlaybackContextType.Artist -> R.string.player_playing_from_artist
    PlaybackContextType.Playlist, PlaybackContextType.Liked -> R.string.player_playing_from_playlist
    PlaybackContextType.Songs -> null
}

@Composable
private fun sourceLine(server: String, quality: StreamQuality?, fromPhone: Boolean): String = when {
    fromPhone -> stringResource(R.string.player_source_this_phone)
    quality?.isOriginal == true -> stringResource(R.string.player_source_original_quality, server)
    else -> stringResource(R.string.player_source_unknown, server)
}

/**
 * What plays, for the tag between the times: `44.1 kHz · 941 kbps · FLAC` for the file (from the
 * server or the phone's copy), or the bitrate and codec the server converts it to (its sample rate
 * isn't known then). A value the library doesn't have is left out. Unknown (a stream, an episode,
 * before the server says how it streams): no tag.
 */
@Composable
private fun formatOf(track: Track?, state: PlayerState): String? {
    if (track == null) return null
    val quality = state.quality
    val (sampleRate, kbps, codec) = when {
        quality != null && !quality.isOriginal && !state.fromPhone -> Triple(
            0,
            quality.bitrate,
            quality.format.wireName,
        )

        state.fromPhone || quality != null -> Triple(track.sampleRate, kilobits(track.bitrate), track.codec)

        else -> return null
    }
    return listOfNotNull(
        sampleRate.takeIf { it > 0 }?.let { stringResource(R.string.player_sample_rate, kilohertz(it)) },
        kbps.takeIf { it > 0 }?.let { stringResource(R.string.player_bitrate, it) },
        codec.takeIf { it.isNotBlank() }?.let(::codecLabel),
    ).joinToString(" · ").ifEmpty { null }
}

@Composable
private fun errorText(error: PlaybackError): String = stringResource(
    when (error) {
        PlaybackError.Network, PlaybackError.Unauthorized -> R.string.player_error_network
        PlaybackError.NotFound -> R.string.player_error_not_found
        PlaybackError.OldServer -> R.string.player_error_old_server
        PlaybackError.Other -> R.string.player_error_other
    },
)

/** The player's round buttons: a wash of the content color on the cover's background. */
@Composable
internal fun playerTint(): Color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = TINT_ALPHA)

/** The player's text and icons on the cover's background. */
@Composable
internal fun playerContent(): Color = MaterialTheme.colorScheme.onPrimaryContainer

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SwipeableCover(
    coverUrl: String?,
    trackKey: String,
    placeholderIcon: Int,
    isPlaying: Boolean,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    coverModifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thresholdPx = with(density) { COVER_SWIPE_THRESHOLD.toPx() }
    val flingVelocityPx = with(density) { COVER_SWIPE_FLING.toPx() }
    val maxDragPx = with(density) { COVER_SWIPE_MAX_DRAG.toPx() }
    val dragOffsetX = remember { Animatable(0f) }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val artworkStyle = LocalPlayerArtworkStyle.current

    Box(
        modifier = Modifier
            .widthIn(max = MAX_COVER)
            .fillMaxWidth()
            .aspectRatio(1f, matchHeightConstraintsFirst = true)
            .then(coverModifier)
            .draggable(
                state = rememberDraggableState { delta ->
                    scope.launch {
                        dragOffsetX.snapTo((dragOffsetX.value + delta).coerceIn(-maxDragPx, maxDragPx))
                    }
                },
                orientation = Orientation.Horizontal,
                onDragStopped = { velocity ->
                    val offset = dragOffsetX.value
                    when {
                        offset <= -thresholdPx || velocity <= -flingVelocityPx -> onSwipeNext()
                        offset >= thresholdPx || velocity >= flingVelocityPx -> onSwipePrevious()
                    }
                    scope.launch { dragOffsetX.animateTo(0f, spatialSpec) }
                },
            ),
    ) {
        val swipeTransform = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val x = dragOffsetX.value
                translationX = x
                rotationZ = (x / thresholdPx).coerceIn(-1.5f, 1.5f) * COVER_SWIPE_TILT_DEG
                alpha = 1f - (abs(x) / (thresholdPx * COVER_SWIPE_FADE_SPAN)).coerceIn(0f, COVER_SWIPE_MAX_FADE)
            }
        if (artworkStyle == PlayerArtworkStyle.Vinyl) {
            JukeboxVinylRecord(
                coverUrl = coverUrl,
                trackKey = trackKey,
                placeholderIcon = placeholderIcon,
                isPlaying = isPlaying,
                modifier = swipeTransform,
            )
        } else {
            Artwork(
                url = coverUrl,
                contentDescription = null,
                shape = DowntifyShape.Artwork,
                placeholderIcon = placeholderIcon,
                modifier = swipeTransform,
            )
        }
    }
}

/**
 * Classic jukebox vinyl record: concentric pressed micro-grooves, subtle diagonal sheen,
 * album-art center label, and spindle hole. Spins smoothly while playing and coasts to a
 * gentle stop using the M3E spatial spring when paused.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun JukeboxVinylRecord(
    coverUrl: String?,
    trackKey: String,
    placeholderIcon: Int,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val wearEnabled = LocalVinylWearEnabled.current
    val prefs = remember(context) { context.getSharedPreferences(VINYL_WEAR_PREFS, Context.MODE_PRIVATE) }
    var playCount by remember(trackKey) { mutableIntStateOf(if (trackKey.isBlank()) 0 else prefs.getInt(trackKey, 0)) }
    LaunchedEffect(trackKey, isPlaying) {
        if (isPlaying && trackKey.isNotBlank()) {
            val next = prefs.getInt(trackKey, 0) + 1
            prefs.edit().putInt(trackKey, next).apply()
            playCount = next
        }
    }
    // 0 = brand new mint record; ramps gently over 40 listens to subtle vintage patina.
    val wear = if (wearEnabled && playCount > 1) {
        ((playCount - 1).toFloat() / VINYL_FULL_WEAR_PLAYS).coerceIn(0f, 1f)
    } else {
        0f
    }
    val wearMarks = remember(trackKey) { generateVinylWearMarks(trackKey.hashCode()) }

    val rotation = remember { Animatable(0f) }
    val coastSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                val start = rotation.value % 360f
                rotation.snapTo(start)
                rotation.animateTo(
                    targetValue = start + 360f,
                    animationSpec = tween(durationMillis = VINYL_REV_MS, easing = LinearEasing),
                )
            }
        } else {
            rotation.animateTo(rotation.value + VINYL_COAST_DEG, coastSpec)
        }
    }

    val accent = MaterialTheme.colorScheme.primary
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Soft ambient platter shadow lifting the vinyl disc off the dynamic background.
        val scrim = MaterialTheme.colorScheme.scrim
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                brush = Brush.radialGradient(
                    0.82f to scrim.copy(alpha = 0.42f),
                    0.96f to scrim.copy(alpha = 0.18f),
                    1.0f to Color.Transparent,
                    center = center,
                    radius = radius * 1.04f,
                ),
                radius = radius * 1.04f,
                center = Offset(center.x, center.y + radius * 0.03f),
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotation.value },
        ) {
            val radius = size.minDimension / 2f * 0.96f
            val center = Offset(size.width / 2f, size.height / 2f)

            drawCircle(color = Color(0xFF0E0E10), radius = radius, center = center)
            drawCircle(
                color = Color(0xFF28282D),
                radius = radius * 0.99f,
                center = center,
                style = Stroke(width = radius * 0.025f),
            )

            val grooveSteps = 18
            for (i in 0 until grooveSteps) {
                val f = 0.43f + (i.toFloat() / grooveSteps) * 0.51f
                drawCircle(
                    color = Color.White.copy(alpha = (if (i % 3 == 0) 0.085f else 0.035f) + wear * 0.035f),
                    radius = radius * f,
                    center = center,
                    style = Stroke(width = 1.2f),
                )
            }

            if (wear > 0f) {
                val scratchCount = (wearMarks.scratches.size * wear).toInt().coerceAtLeast(1)
                for (i in 0 until scratchCount) {
                    val s = wearMarks.scratches[i]
                    val startR = radius * s.startR
                    val endR = radius * s.endR
                    drawLine(
                        color = Color.White.copy(alpha = 0.045f + wear * 0.09f),
                        start = Offset(center.x + startR * cos(s.angle), center.y + startR * sin(s.angle)),
                        end = Offset(center.x + endR * cos(s.angle + s.drift), center.y + endR * sin(s.angle + s.drift)),
                        strokeWidth = 1f,
                    )
                }
                val speckCount = (wearMarks.specks.size * wear).toInt().coerceAtLeast(1)
                for (i in 0 until speckCount) {
                    val d = wearMarks.specks[i]
                    val r = radius * d.radius
                    drawCircle(
                        color = Color.White.copy(alpha = 0.08f + wear * 0.14f),
                        radius = d.size * (0.7f + wear * 0.5f),
                        center = Offset(center.x + r * cos(d.angle), center.y + r * sin(d.angle)),
                    )
                }
            }

            drawCircle(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.08f to Color.White.copy(alpha = (0.14f - wear * 0.04f).coerceAtLeast(0.06f)),
                    0.18f to Color.Transparent,
                    0.50f to Color.Transparent,
                    0.58f to Color.White.copy(alpha = (0.12f - wear * 0.03f).coerceAtLeast(0.05f)),
                    0.68f to Color.Transparent,
                    1.0f to Color.Transparent,
                ),
                radius = radius * 0.96f,
                center = center,
            )

            drawCircle(
                color = accent.copy(alpha = (0.55f - wear * 0.18f).coerceAtLeast(0.32f)),
                radius = radius * 0.40f,
                center = center,
                style = Stroke(width = radius * 0.016f),
            )
        }

        Artwork(
            url = coverUrl,
            contentDescription = null,
            shape = CircleShape,
            placeholderIcon = placeholderIcon,
            modifier = Modifier
                .fillMaxSize(0.39f)
                .graphicsLayer { rotationZ = rotation.value },
        )

        // Subtle warm ring patina on the label edge once played many times.
        if (wear > 0.1f) {
            Canvas(modifier = Modifier.fillMaxSize(0.39f)) {
                val radius = size.minDimension / 2f
                drawCircle(
                    color = Color(0xFFD9C7A3).copy(alpha = wear * 0.16f),
                    radius = radius * 0.95f,
                    style = Stroke(width = radius * 0.045f),
                )
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            drawCircle(color = Color(0xFF1A1A1D), radius = radius * 0.048f)
            drawCircle(
                color = Color.White.copy(alpha = 0.35f + wear * 0.15f),
                radius = radius * 0.048f,
                style = Stroke(width = 1.5f),
            )
        }
    }
}

private data class VinylScratch(val angle: Float, val drift: Float, val startR: Float, val endR: Float)
private data class VinylSpeck(val angle: Float, val radius: Float, val size: Float)
private data class VinylWearMarks(val scratches: List<VinylScratch>, val specks: List<VinylSpeck>)

private fun generateVinylWearMarks(seed: Int): VinylWearMarks {
    val rng = Random(seed)
    val scratches = List(14) {
        val startR = 0.46f + rng.nextFloat() * 0.40f
        VinylScratch(
            angle = rng.nextFloat() * (2f * Math.PI.toFloat()),
            drift = (rng.nextFloat() - 0.5f) * 0.24f,
            startR = startR,
            endR = (startR + 0.04f + rng.nextFloat() * 0.09f).coerceAtMost(0.95f),
        )
    }
    val specks = List(22) {
        VinylSpeck(
            angle = rng.nextFloat() * (2f * Math.PI.toFloat()),
            radius = 0.45f + rng.nextFloat() * 0.48f,
            size = 1.2f + rng.nextFloat() * 1.4f,
        )
    }
    return VinylWearMarks(scratches, specks)
}

private const val VINYL_WEAR_PREFS = "vinyl_wear"
private const val VINYL_FULL_WEAR_PLAYS = 40f
private const val VINYL_REV_MS = 12_000
private const val VINYL_COAST_DEG = 14f

private val COMPACT_HEIGHT = 720.dp
private val MAX_COVER = 420.dp
private val COVER_SWIPE_THRESHOLD = 72.dp
private val COVER_SWIPE_FLING = 420.dp
private val COVER_SWIPE_MAX_DRAG = 160.dp
private const val COVER_SWIPE_TILT_DEG = 2.5f
private const val COVER_SWIPE_FADE_SPAN = 3.5f
private const val COVER_SWIPE_MAX_FADE = 0.25f
private const val TOGGLES_WIDTH = 0.82f
private const val TINT_ALPHA = 0.12f
private const val MUTED_ALPHA = 0.72f
private const val SUBTITLE_ALPHA = 0.8f

@PhonePreviews
@Composable
private fun NowPlayingPreview() {
    DowntifyTheme {
        NowPlayingScreen(
            state = PlayerState(
                track = PreviewData.tracks[1],
                isPlaying = true,
                positionMs = 70_000,
                durationMs = 239_000,
                context = PlaybackContext(PlaybackContextType.Album, "alb-Glass Harbor", "Glass Harbor"),
                quality = StreamQuality.Original,
            ),
            isLiked = true,
            serverName = "nas.local",
            actions = NowPlayingActions(),
        )
    }
}

@PhonePreviews
@Composable
private fun NowPlayingEpisodePreview() {
    DowntifyTheme {
        NowPlayingScreen(
            state = PlayerState(
                episode = PlayingEpisode(7, 1, "The Sweetest Thing", "Radiolab", "", "Podcasts/R/e.mp3"),
                isPlaying = false,
                positionMs = 83_000,
                durationMs = 1_862_000,
                speed = 1.25f,
            ),
            isLiked = false,
            serverName = "nas.local",
            actions = NowPlayingActions(),
        )
    }
}
