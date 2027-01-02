package com.henriquesebastiao.downtify.feature.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.ArtworkTone
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.CoverTheme
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.component.MediaListItem
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.Tag
import com.henriquesebastiao.downtify.core.designsystem.component.TagTone
import com.henriquesebastiao.downtify.core.designsystem.component.VerticalScrollbar
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.ListStyle
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.model.StreamVideo
import com.henriquesebastiao.downtify.core.model.totalMinutes
import com.henriquesebastiao.downtify.core.network.ServerUrls
import com.henriquesebastiao.downtify.feature.trash.LocalMoveToTrash
import com.henriquesebastiao.downtify.ui.common.GroupTitle
import com.henriquesebastiao.downtify.ui.common.LoadError
import com.henriquesebastiao.downtify.ui.common.LocalBottomBarsInset
import com.henriquesebastiao.downtify.ui.common.LocalCoverUrls
import com.henriquesebastiao.downtify.ui.common.PreviewData
import com.henriquesebastiao.downtify.ui.common.TrackActions
import com.henriquesebastiao.downtify.ui.common.TrackItem
import com.henriquesebastiao.downtify.ui.common.plusBottomBars
import com.henriquesebastiao.downtify.ui.common.songsCount

@Composable
private fun BoxScope.Scrollbar(state: LazyListState) {
    VerticalScrollbar(state, scrollbarPlacement())
}

@Composable
private fun BoxScope.scrollbarPlacement(): Modifier = Modifier
    .align(Alignment.TopEnd)
    .padding(top = Spacing.sm, bottom = Spacing.xl + LocalBottomBarsInset.current)

@Composable
fun CollectionRoute(
    onArtist: (String) -> Unit,
    onAlbum: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val favoriteBusy by viewModel.favoriteBusy.collectAsStateWithLifecycle()
    val favoriteError by viewModel.favoriteError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = androidx.compose.ui.platform.LocalResources.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is CollectionEvent.Duplicated -> onOpenPlaylist(event.playlistName)

                CollectionEvent.DuplicateFailed ->
                    snackbar.showSnackbar(resources.getString(R.string.playlist_duplicate_failed))

                CollectionEvent.RemoveTrackFailed ->
                    snackbar.showSnackbar(resources.getString(R.string.playlist_remove_track_failed))

                is CollectionEvent.SuggestionAdded ->
                    snackbar.showSnackbar(resources.getString(R.string.playlist_suggestions_added, event.playlistName))

                is CollectionEvent.SuggestionQueued ->
                    snackbar.showSnackbar(
                        resources.getString(R.string.playlist_suggestions_queued, event.playlistName),
                    )

                CollectionEvent.SuggestionFailed ->
                    snackbar.showSnackbar(resources.getString(R.string.playlist_suggestions_failed))

                CollectionEvent.NoStream ->
                    snackbar.showSnackbar(resources.getString(R.string.search_no_stream))
            }
        }
    }

    CollectionScreen(
        state = state.copy(favoriteBusy = favoriteBusy, favoriteError = favoriteError),
        onArtist = onArtist,
        onPlay = viewModel::play,
        onPlayOrPause = viewModel::playOrPause,
        onShuffle = viewModel::shuffle,
        onToggleOffline = viewModel::toggleOffline,
        trackActions = TrackActions(
            onToggleLike = viewModel::toggleLike,
            onAddToQueue = viewModel::addToQueue,
            onGoToAlbum = if (state.kind == CollectionKind.Album) null else { t -> onAlbum(t.albumId) },
            onGoToArtist = { onArtist(it.artistId) },
            onRemoveFromPlaylist = if (state.isEditable) viewModel::removeFromPlaylist else null,
            onMoveToTrash = LocalMoveToTrash.current,
        ),
        modifier = modifier,
        onToggleFavorite = viewModel::toggleFavorite,
        onMakeEditable = viewModel::makeEditable,
        onRefreshSuggestions = viewModel::refreshSuggestions,
        onPlaySuggestion = viewModel::playSuggestion,
        onAddSuggestion = viewModel::addSuggestion,
        snackbarHostState = snackbar,
    )
}

/**
 * An album, a playlist or Liked songs (v3): the header and its top bar take the cover's colors
 * ([CoverTheme]), fading into the app's surface; the songs are cards of a separated list in the
 * app's own scheme (pure black included), the duration of each in tabular figures.
 */
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CollectionScreen(
    state: CollectionUiState,
    onArtist: (String) -> Unit,
    onPlay: (Int) -> Unit,
    onPlayOrPause: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleOffline: () -> Unit = {},
    trackActions: TrackActions = TrackActions(),
    onToggleFavorite: () -> Unit = {},
    onMakeEditable: () -> Unit = {},
    onRefreshSuggestions: () -> Unit = {},
    onPlaySuggestion: (RemoteSong) -> Unit = {},
    onAddSuggestion: (RemoteSong) -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val covers = LocalCoverUrls.current
    val coverUrl = state.playlist?.let { covers.playlist(it, state.coverTrackId, ServerUrls.COVER_LARGE) }
        ?: covers.track(state.coverTrackId, ServerUrls.COVER_LARGE)
    val seedUrl = covers.track(state.coverTrackId, ServerUrls.COVER_SMALL)
    val title = if (state.kind == CollectionKind.Liked) stringResource(R.string.liked_songs) else state.title
    // Captured outside the cover's theme: the header fades into the app's surface, not the cover's.
    val appSurface = MaterialTheme.colorScheme.surface
    val list = rememberLazyListState()

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState, Modifier.padding(bottom = LocalBottomBarsInset.current)) },
        topBar = {
            CoverTheme(seedUrl) {
                val scheme = MaterialTheme.colorScheme
                TopAppBar(
                    title = {},
                    actions = {
                        if (state.isTracked && state.canDuplicateEditable) {
                            FilledTonalButton(
                                onClick = onMakeEditable,
                                enabled = !state.duplicating,
                                modifier = Modifier.padding(end = Spacing.sm),
                            ) {
                                if (state.duplicating) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        painterResource(DowntifyIcons.Edit),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.playlist_make_editable))
                            }
                        }
                        state.playlist?.takeIf { it.favoriteSupported }?.let { playlist ->
                            FavoriteButton(playlist.favorite, onClick = onToggleFavorite)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.primaryContainer),
                )
            }
        },
    ) { padding ->
        when {
            state.loading -> Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator()
            }

            state.notFound -> EmptyState(
                icon = DowntifyIcons.Album,
                title = stringResource(R.string.collection_not_found),
                hero = true,
                modifier = Modifier.padding(padding),
            )

            else -> Box(Modifier.fillMaxSize().padding(padding)) {
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Spacing.xl).plusBottomBars(),
                    verticalArrangement = Arrangement.spacedBy(ListStyle.Separated.gap),
                ) {
                    item(key = "header") {
                        CoverTheme(seedUrl) {
                            Header(
                                state,
                                title,
                                coverUrl,
                                appSurface,
                                onArtist,
                                onPlayOrPause,
                                onShuffle,
                                onToggleOffline,
                            )
                        }
                    }
                    if (state.favoriteError) {
                        item(key = "favorite-error") {
                            Text(
                                stringResource(R.string.playlist_favorite_failed),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(Spacing.screen),
                            )
                        }
                    }
                    itemsIndexed(state.tracks, key = { i, t -> "$i:${t.id}" }) { index, track ->
                        TrackItem(
                            track = track,
                            onClick = { onPlay(index) },
                            number = if (state.kind == CollectionKind.Album) {
                                track.trackNumber.takeIf { it > 0 } ?: (index + 1)
                            } else {
                                null
                            },
                            coverUrl = covers.track(track.id.takeIf { track.hasCover }, ServerUrls.COVER_SMALL),
                            isCurrent = track.id == state.currentTrackId && state.isCurrentContext,
                            isPlaying = state.isPlaying,
                            isLiked = track.id in state.likedIds,
                            downloaded = track.id in state.offline.downloadedIds,
                            actions = trackActions,
                            modifier = Modifier.padding(horizontal = Spacing.screen),
                        )
                    }
                    itemsIndexed(state.pendingTracks, key = { _, s -> "pending:${s.id}" }) { index, song ->
                        PendingTrackRow(
                            song = song,
                            shape = ListStyle.Separated.shapeOf(index, state.pendingTracks.size),
                        )
                    }
                    if (state.isEditable && state.tracks.isNotEmpty()) {
                        item(key = "suggestions-header") {
                            SuggestionsHeader(
                                loading = state.suggestionsLoading,
                                onRefresh = onRefreshSuggestions,
                            )
                        }
                        if (state.suggestionsLoading && state.suggestions.isEmpty()) {
                            item(key = "suggestions-loading") {
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = Spacing.lg),
                                    contentAlignment = Alignment.Center,
                                ) { LoadingIndicator() }
                            }
                        } else if (state.suggestionsError != null && state.suggestions.isEmpty()) {
                            item(key = "suggestions-error") {
                                SuggestionsErrorRow(
                                    error = state.suggestionsError,
                                    onRetry = onRefreshSuggestions,
                                )
                            }
                        } else {
                            itemsIndexed(state.suggestions, key = { i, s -> "sug:$i:${s.id}" }) { index, song ->
                                val videoId = StreamVideo.videoIdOf(song)
                                val playingThis = state.isPlaying &&
                                    videoId != null &&
                                    videoId == state.playingStreamId
                                SuggestedSongRow(
                                    song = song,
                                    shape = ListStyle.Separated.shapeOf(index, state.suggestions.size),
                                    isPlaying = playingThis,
                                    adding = song.id in state.addingSuggestionIds,
                                    onPlay = { onPlaySuggestion(song) },
                                    onAdd = { onAddSuggestion(song) },
                                )
                            }
                        }
                    }
                }
                Scrollbar(list)
            }
        }
    }
}

@Composable
private fun SuggestionsHeader(loading: Boolean, onRefresh: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Spacing.screen, end = Spacing.sm, top = Spacing.xl, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupTitle(
            text = stringResource(R.string.playlist_suggestions_title),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRefresh, enabled = !loading) {
            Icon(
                painterResource(DowntifyIcons.Refresh),
                contentDescription = stringResource(R.string.playlist_suggestions_refresh),
            )
        }
    }
}

@Composable
private fun SuggestionsErrorRow(error: LoadError, onRetry: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screen, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = stringResource(
                if (error == LoadError.Unreachable) {
                    R.string.load_error_unreachable
                } else {
                    R.string.playlist_suggestions_failed
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
    }
}

@Composable
private fun PendingTrackRow(song: RemoteSong, shape: Shape) {
    MediaListItem(
        title = song.title,
        subtitle = stringResource(R.string.playlist_track_downloading, song.artist),
        onClick = {},
        shape = shape,
        modifier = Modifier
            .padding(horizontal = Spacing.screen)
            .alpha(PENDING_ALPHA),
        leading = {
            Artwork(
                url = song.coverUrl.takeIf { it.isNotBlank() },
                contentDescription = null,
                shape = DowntifyShape.ArtworkThumb,
                placeholderIcon = DowntifyIcons.Album,
                modifier = Modifier.size(SUGGESTION_COVER),
            )
        },
        trailing = {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        },
    )
}

@Composable
private fun SuggestedSongRow(
    song: RemoteSong,
    shape: Shape,
    isPlaying: Boolean,
    adding: Boolean,
    onPlay: () -> Unit,
    onAdd: () -> Unit,
) {
    MediaListItem(
        title = song.title,
        subtitle = song.artist,
        onClick = onPlay,
        active = isPlaying,
        shape = shape,
        modifier = Modifier.padding(horizontal = Spacing.screen),
        leading = {
            Artwork(
                url = song.coverUrl.takeIf { it.isNotBlank() },
                contentDescription = null,
                shape = DowntifyShape.ArtworkThumb,
                placeholderIcon = DowntifyIcons.Album,
                modifier = Modifier.size(SUGGESTION_COVER),
            )
        },
        trailing = {
            if (adding) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            } else {
                CircleButton(
                    icon = DowntifyIcons.Add,
                    contentDescription = stringResource(R.string.playlist_suggestions_add),
                    onClick = onAdd,
                )
            }
        },
    )
}

/** A playlist's favorite (the server's pin on the home screen), on the cover's colors. */
@Composable
private fun FavoriteButton(favorite: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    CircleButton(
        if (favorite) DowntifyIcons.FavoriteFilled else DowntifyIcons.Favorite,
        stringResource(if (favorite) R.string.playlist_remove_favorite else R.string.playlist_add_favorite),
        onClick,
        Modifier.padding(end = Spacing.sm),
        containerColor = if (favorite) scheme.primary else scheme.onPrimaryContainer.copy(alpha = TINT_ALPHA),
        contentColor = if (favorite) scheme.onPrimary else scheme.onPrimaryContainer,
    )
}

@Suppress("LongParameterList")
@Composable
private fun Header(
    state: CollectionUiState,
    title: String,
    coverUrl: String?,
    appSurface: Color,
    onArtist: (String) -> Unit,
    onPlayOrPause: () -> Unit,
    onShuffle: () -> Unit,
    onToggleOffline: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(scheme.primaryContainer, appSurface)))
            .padding(horizontal = Spacing.xl, vertical = Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Artwork(
            url = coverUrl,
            contentDescription = null,
            shape = DowntifyShape.Artwork,
            placeholderIcon = if (state.kind ==
                CollectionKind.Liked
            ) {
                DowntifyIcons.FavoriteFilled
            } else {
                DowntifyIcons.Album
            },
            tone = if (state.kind == CollectionKind.Liked) ArtworkTone.Primary else ArtworkTone.Neutral,
            modifier = Modifier.size(COVER_SIZE),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMediumEmphasized,
                color = scheme.onPrimaryContainer,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (state.artist.isNotBlank()) {
                Text(
                    state.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onPrimaryContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clickable(enabled = state.artistId.isNotEmpty()) { onArtist(state.artistId) },
                )
            }
            Details(state)
        }
        Actions(state, title, onPlayOrPause, onShuffle, onToggleOffline)
    }
}

/** Year, songs and length as small tags: they wrap whole, never mid-value. */
@Composable
private fun Details(state: CollectionUiState) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (state.year.isNotBlank()) Tag(state.year, small = true, tone = TagTone.OnColor)
        Tag(songsCount(state.tracks.size), small = true, tone = TagTone.OnColor)
        Tag(
            stringResource(R.string.minutes_short, totalMinutes(state.durationSeconds)),
            small = true,
            tone = TagTone.OnColor,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Actions(
    state: CollectionUiState,
    title: String,
    onPlayOrPause: () -> Unit,
    onShuffle: () -> Unit,
    onToggleOffline: () -> Unit,
) {
    val playing = state.isCurrentContext && state.isPlaying
    val scheme = MaterialTheme.colorScheme
    var confirmRemove by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        OfflineChip(
            offline = state.offline,
            enabled = state.tracks.isNotEmpty() || state.offline.kept,
            onClick = { if (state.offline.kept) confirmRemove = true else onToggleOffline() },
        )
        Spacer(Modifier.weight(1f))
        CircleButton(
            DowntifyIcons.Shuffle,
            stringResource(R.string.collection_shuffle),
            onShuffle,
            enabled = state.tracks.isNotEmpty(),
            containerColor = scheme.onPrimaryContainer.copy(alpha = TINT_ALPHA),
            contentColor = scheme.onPrimaryContainer,
        )
        FilledIconButton(
            onClick = onPlayOrPause,
            enabled = state.tracks.isNotEmpty(),
            shapes = IconButtonShapes(shape = DowntifyShape.Fab, pressedShape = RoundedCornerShape(16.dp)),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = scheme.primary,
                contentColor = scheme.onPrimary,
            ),
            modifier = Modifier.size(64.dp),
        ) {
            Icon(
                painterResource(if (playing) DowntifyIcons.Pause else DowntifyIcons.Play),
                contentDescription = stringResource(
                    if (playing) R.string.collection_pause else R.string.collection_play,
                    title,
                ),
                modifier = Modifier.size(32.dp),
            )
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.collection_remove_title)) },
            text = { Text(stringResource(R.string.collection_remove_message, title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        onToggleOffline()
                    },
                ) { Text(stringResource(R.string.collection_remove_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** "Download", then "Downloading 3 of 10", then "On this phone" — the design's offline toggle. */
@Composable
private fun OfflineChip(offline: CollectionOffline, enabled: Boolean, onClick: () -> Unit) {
    val active = offline.kept || offline.isComplete
    FilterChip(
        selected = active,
        onClick = onClick,
        enabled = enabled,
        label = {
            Text(
                when {
                    offline.isComplete -> stringResource(R.string.collection_on_phone)
                    !offline.kept -> stringResource(R.string.collection_download)
                    else -> stringResource(R.string.collection_downloading, offline.downloaded, offline.total)
                },
            )
        },
        leadingIcon = {
            Icon(
                painterResource(if (offline.isComplete) DowntifyIcons.CheckCircle else DowntifyIcons.Downloads),
                contentDescription = null,
                tint = if (active) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                modifier = Modifier.size(FilterChipDefaults.IconSize),
            )
        },
        shape = CircleShape,
        modifier = Modifier.heightIn(min = 40.dp),
    )
}

private val COVER_SIZE = 232.dp
private val SUGGESTION_COVER = 56.dp
private const val TINT_ALPHA = 0.12f
private const val PENDING_ALPHA = 0.55f

@PhonePreviews
@Composable
private fun AlbumPreview() {
    val album = PreviewData.albums.first()
    DowntifyTheme {
        CollectionScreen(
            state = CollectionUiState(
                loading = false,
                title = album.title,
                artist = album.artist,
                artistId = album.artistId,
                year = album.year,
                tracks = album.tracks,
                currentTrackId = "t2",
                isPlaying = true,
                isCurrentContext = true,
            ),
            onArtist = {},
            onPlay = {},
            onPlayOrPause = {},
            onShuffle = {},
            modifier = Modifier.statusBarsPadding(),
        )
    }
}
