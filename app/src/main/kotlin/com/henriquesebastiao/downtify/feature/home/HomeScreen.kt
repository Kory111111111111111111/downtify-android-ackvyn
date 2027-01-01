package com.henriquesebastiao.downtify.feature.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.ArtworkTone
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyLogo
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.SectionCard
import com.henriquesebastiao.downtify.core.designsystem.component.SectionHeader
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.Album
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.RecentContext
import com.henriquesebastiao.downtify.core.network.ServerUrls
import com.henriquesebastiao.downtify.ui.common.CoverCard
import com.henriquesebastiao.downtify.ui.common.LocalCoverUrls
import com.henriquesebastiao.downtify.ui.common.PreviewData
import com.henriquesebastiao.downtify.ui.common.SkeletonHome
import com.henriquesebastiao.downtify.ui.common.albumSubtitle
import com.henriquesebastiao.downtify.ui.common.plusBottomBars
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun HomeRoute(
    onOpenMenu: () -> Unit,
    onOpenRecent: (RecentContext) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(
        state,
        onOpenRecent,
        onOpenAlbum,
        onSeeAll,
        viewModel::refresh,
        modifier,
        onOpenMenu = onOpenMenu,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onOpenRecent: (RecentContext) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onSeeAll: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMenu: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    CircleButton(
                        DowntifyIcons.Menu,
                        stringResource(R.string.action_open_menu),
                        onOpenMenu,
                        Modifier.padding(start = Spacing.sm),
                    )
                },
                title = {
                    val syncing = state.status == ServerStatus.Syncing
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(38.dp)) {
                            if (syncing) {
                                val waveTransition = rememberInfiniteTransition(label = "headerSyncWave")
                                val phase by waveTransition.animateFloat(
                                    initialValue = 0f,
                                    targetValue = (2.0 * PI).toFloat(),
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(durationMillis = 1800, easing = LinearEasing),
                                        repeatMode = RepeatMode.Restart,
                                    ),
                                    label = "syncWavePhase",
                                )
                                val pulseAlpha by waveTransition.animateFloat(
                                    initialValue = 0.85f,
                                    targetValue = 0.3f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(durationMillis = 900),
                                        repeatMode = RepeatMode.Reverse,
                                    ),
                                    label = "syncWaveAlpha",
                                )
                                val ringColor = MaterialTheme.colorScheme.primary
                                Canvas(Modifier.fillMaxSize()) {
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val baseRadius = size.minDimension * 0.46f
                                    val amp = 0.9.dp.toPx()
                                    val lobes = 6
                                    val steps = 60
                                    val path = Path()
                                    for (i in 0..steps) {
                                        val angle = (i.toFloat() / steps) * (2.0 * PI).toFloat()
                                        val r = baseRadius + amp * sin(angle * lobes + phase)
                                        val x = cx + r * cos(angle)
                                        val y = cy + r * sin(angle)
                                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                    }
                                    path.close()
                                    drawPath(
                                        path = path,
                                        color = ringColor.copy(alpha = pulseAlpha),
                                        style = Stroke(width = 1.8.dp.toPx()),
                                    )
                                }
                            }
                            DowntifyLogo(size = 32.dp)
                        }
                        Text(
                            stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            indicator = {},
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = Spacing.xl).plusBottomBars(),
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    state.loading -> item(key = "loading") {
                        SkeletonHome()
                    }

                    state.libraryEmpty -> item(key = "empty") {
                        if (state.favoritePlaylists.isNotEmpty()) {
                            FavoritePlaylistsShelf(state.favoritePlaylists, onOpenRecent)
                        }
                        EmptyState(
                            icon = DowntifyIcons.Library,
                            title = stringResource(R.string.home_empty_title),
                            body = stringResource(R.string.home_empty_body),
                            hero = true,
                        )
                    }

                    else -> {
                        if (state.jumpBackIn.isNotEmpty()) {
                            item(key = "jump-back-in") { HomeAccess(state, onOpenRecent) }
                        }
                        if (state.favoritePlaylists.isNotEmpty()) {
                            item(key = "favorite-playlists") {
                                FavoritePlaylistsShelf(state.favoritePlaylists, onOpenRecent)
                            }
                        }
                        if (state.recentlyAdded.isNotEmpty()) {
                            item(key = "recent") { RecentlyAdded(state.recentlyAdded, onOpenAlbum, onSeeAll) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeAccess(state: HomeUiState, onOpen: (RecentContext) -> Unit) {
    val playlists = state.favoritePlaylists.associateBy { it.name }
    if (state.jumpBackIn.isNotEmpty()) {
        JumpBackInShelf(stringResource(R.string.home_jump_back_in), state.jumpBackIn, playlists, onOpen)
    }
}

@Composable
private fun JumpBackInShelf(
    title: String,
    entries: List<RecentContext>,
    playlists: Map<String, Playlist>,
    onOpen: (RecentContext) -> Unit,
) {
    val covers = LocalCoverUrls.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val liked = stringResource(R.string.liked_songs)
    Column(Modifier.padding(top = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(title, actionLabel = stringResource(R.string.home_see_all), onAction = { expanded = true })
        LazyRow(
            contentPadding = PaddingValues(horizontal = Spacing.screen),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            items(entries, key = { "${it.type}:${it.refId}" }) { entry ->
                val label = when (entry.type) {
                    PlaybackContextType.Liked -> liked
                    PlaybackContextType.Songs -> stringResource(R.string.library_songs)
                    else -> entry.title
                }
                val coverUrl = when (entry.type) {
                    PlaybackContextType.Playlist -> playlists[entry.refId]?.let {
                        covers.playlist(it, entry.coverTrackId, 300)
                    } ?: covers.track(entry.coverTrackId, 300)

                    else -> covers.track(entry.coverTrackId, 300)
                }
                val icon = when (entry.type) {
                    PlaybackContextType.Liked -> DowntifyIcons.FavoriteFilled
                    PlaybackContextType.Songs -> DowntifyIcons.Song
                    PlaybackContextType.Playlist -> DowntifyIcons.Playlist
                    PlaybackContextType.Artist -> DowntifyIcons.Artist
                    else -> DowntifyIcons.Album
                }
                CoverCard(
                    title = label,
                    subtitle = null,
                    coverUrl = coverUrl,
                    onClick = { onOpen(entry) },
                    shape = DowntifyShape.Artwork,
                    placeholderIcon = icon,
                    modifier = Modifier.width(140.dp),
                )
            }
        }
    }
    if (expanded) {
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text(title) },
            text = {
                LazyColumn(
                    Modifier.heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(entries) { entry ->
                        QuickAccessTile(entry, playlists, {
                            expanded = false
                            onOpen(it)
                        }, Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@Composable
private fun FavoritePlaylistsShelf(playlists: List<Playlist>, onOpen: (RecentContext) -> Unit) {
    val covers = LocalCoverUrls.current
    Column(Modifier.padding(top = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.favorite_playlists))
        LazyRow(
            contentPadding = PaddingValues(horizontal = Spacing.screen),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            items(playlists, key = { it.name }) { playlist ->
                val trackCount = playlist.trackIds.size
                CoverCard(
                    title = playlist.title,
                    subtitle = pluralStringResource(R.plurals.songs_count, trackCount, trackCount),
                    coverUrl = covers.playlist(playlist, playlist.trackIds.firstOrNull(), 300),
                    onClick = {
                        onOpen(
                            RecentContext(
                                PlaybackContextType.Playlist,
                                playlist.name,
                                playlist.title,
                                playlist.trackIds.firstOrNull(),
                                0,
                            ),
                        )
                    },
                    shape = DowntifyShape.Artwork,
                    placeholderIcon = DowntifyIcons.Playlist,
                    modifier = Modifier.width(164.dp),
                )
            }
        }
    }
}

/** A recent album, artist or playlist as a 64 dp tile: its cover in a squircle, its name on two lines. */
@Composable
private fun QuickAccessTile(
    entry: RecentContext,
    playlists: Map<String, Playlist>,
    onOpen: (RecentContext) -> Unit,
    modifier: Modifier = Modifier,
) {
    val covers = LocalCoverUrls.current
    val playlist = if (entry.type == PlaybackContextType.Playlist) playlists[entry.refId] else null
    val title = when (entry.type) {
        PlaybackContextType.Liked -> stringResource(R.string.liked_songs)
        PlaybackContextType.Songs -> stringResource(R.string.library_songs)
        else -> entry.title.ifEmpty { stringResource(R.string.library_songs) }
    }
    Surface(
        onClick = { onOpen(entry) },
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.height(64.dp),
    ) {
        Row(
            Modifier.padding(start = Spacing.sm, end = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Artwork(
                url = if (playlist != null) {
                    covers.playlist(playlist, playlist.trackIds.firstOrNull())
                } else {
                    covers.track(entry.coverTrackId, ServerUrls.COVER_SMALL)
                },
                contentDescription = null,
                shape = if (entry.type == PlaybackContextType.Artist) CircleShape else DowntifyShape.ArtworkThumb,
                placeholderIcon = when (entry.type) {
                    PlaybackContextType.Liked -> DowntifyIcons.FavoriteFilled
                    PlaybackContextType.Artist -> DowntifyIcons.Artist
                    PlaybackContextType.Playlist -> DowntifyIcons.Playlist
                    PlaybackContextType.Songs -> DowntifyIcons.Song
                    else -> DowntifyIcons.Album
                },
                tone = if (entry.type == PlaybackContextType.Liked) ArtworkTone.Primary else ArtworkTone.Neutral,
                modifier = Modifier.size(48.dp),
            )
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RecentlyAdded(albums: List<Album>, onOpenAlbum: (String) -> Unit, onSeeAll: () -> Unit) {
    val covers = LocalCoverUrls.current
    Column(Modifier.padding(top = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(
            stringResource(R.string.home_recently_added),
            actionLabel = stringResource(R.string.home_see_all),
            onAction = onSeeAll,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = Spacing.screen),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            items(albums, key = { it.id }) { album ->
                CoverCard(
                    title = album.title,
                    subtitle = albumSubtitle(album),
                    coverUrl = covers.track(album.coverTrackId),
                    onClick = { onOpenAlbum(album.id) },
                    shape = DowntifyShape.Artwork,
                    modifier = Modifier.width(172.dp),
                )
            }
        }
    }
}

private val previewState = HomeUiState(
    loading = false,
    serverName = "nas.local",
    jumpBackIn = listOf(RecentContext(PlaybackContextType.Liked, "", "", null, 0)) +
        PreviewData.albums.map { RecentContext(PlaybackContextType.Album, it.id, it.title, null, 0) },
    recentlyAdded = PreviewData.albums,
    showDiscover = true,
    showPodcasts = true,
)

@PhonePreviews
@Composable
private fun HomePreview() {
    DowntifyTheme {
        HomeScreen(
            state = previewState,
            onOpenRecent = {},
            onOpenAlbum = {},
            onSeeAll = {},
            onRefresh = {},
        )
    }
}

@PhonePreviews
@Composable
private fun HomeEmptyPreview() {
    DowntifyTheme {
        HomeScreen(
            state = HomeUiState(loading = false, serverName = "nas.local", libraryEmpty = true),
            onOpenRecent = {},
            onOpenAlbum = {},
            onSeeAll = {},
            onRefresh = {},
        )
    }
}
