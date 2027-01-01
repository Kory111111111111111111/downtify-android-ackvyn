package com.henriquesebastiao.downtify.feature.charts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.ChartArtist
import com.henriquesebastiao.downtify.core.model.ChartPlaylist
import com.henriquesebastiao.downtify.core.model.RemoteAlbum
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.ui.common.CoverCard
import com.henriquesebastiao.downtify.ui.common.SkeletonCoverGrid
import com.henriquesebastiao.downtify.ui.common.SkeletonList
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

private enum class TrackSort { Rank, Title, Artist, Duration }
private enum class AlbumSort { Rank, Title, Artist, Year }
private enum class ArtistSort { Rank, Name }
private enum class PlaylistSort { Rank, Title, Tracks }

@Composable
fun ChartsRoute(
    onBack: () -> Unit,
    onOpenInSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ChartsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            when (message) {
                is ChartsMessage.Queued ->
                    snackbar.showSnackbar(resources.getString(R.string.charts_queued, message.title))

                ChartsMessage.NoStream ->
                    snackbar.showSnackbar(resources.getString(R.string.search_no_stream))

                ChartsMessage.Failed ->
                    snackbar.showSnackbar(resources.getString(R.string.load_error_failed))
            }
        }
    }

    ChartsScreen(
        state = state,
        onBack = onBack,
        onSelectTab = viewModel::selectTab,
        onRefresh = viewModel::refresh,
        onPlayTrack = viewModel::playTrack,
        onDownloadTrack = viewModel::downloadTrack,
        onOpenInSearch = onOpenInSearch,
        snackbarHostState = snackbar,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChartsScreen(
    state: ChartsUiState,
    onBack: () -> Unit,
    onSelectTab: (ChartsTab) -> Unit,
    onRefresh: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onDownloadTrack: (RemoteSong) -> Unit,
    onOpenInSearch: (String) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    var trackSort by rememberSaveable { mutableStateOf(TrackSort.Rank) }
    var albumSort by rememberSaveable { mutableStateOf(AlbumSort.Rank) }
    var artistSort by rememberSaveable { mutableStateOf(ArtistSort.Rank) }
    var playlistSort by rememberSaveable { mutableStateOf(PlaylistSort.Rank) }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(stringResource(R.string.nav_charts)) },
                    navigationIcon = {
                        CircleButton(
                            DowntifyIcons.Menu,
                            stringResource(R.string.action_open_menu),
                            onBack,
                            Modifier.padding(start = Spacing.xs),
                        )
                    },
                    actions = {
                        if (state.refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.padding(end = Spacing.md).size(22.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            CircleButton(
                                DowntifyIcons.Refresh,
                                stringResource(R.string.action_retry),
                                onRefresh,
                                Modifier.padding(end = Spacing.xs),
                            )
                        }
                    },
                )
                PrimaryScrollableTabRow(
                    selectedTabIndex = state.tab.ordinal,
                    edgePadding = Spacing.screen,
                ) {
                    ChartsTab.entries.forEach { tab ->
                        Tab(
                            selected = state.tab == tab,
                            onClick = { onSelectTab(tab) },
                            text = {
                                Text(
                                    stringResource(
                                        when (tab) {
                                            ChartsTab.Tracks -> R.string.charts_tab_tracks
                                            ChartsTab.Albums -> R.string.charts_tab_albums
                                            ChartsTab.Artists -> R.string.charts_tab_artists
                                            ChartsTab.Playlists -> R.string.charts_tab_playlists
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        when {
            state.loading -> {
                if (state.tab == ChartsTab.Tracks) {
                    SkeletonList(rows = 8, modifier = Modifier.padding(padding))
                } else {
                    SkeletonCoverGrid(rows = 3, modifier = Modifier.padding(padding))
                }
            }

            state.failed -> Column(
                Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    icon = DowntifyIcons.Error,
                    title = stringResource(R.string.load_error_failed),
                    body = stringResource(R.string.charts_empty_body),
                )
                Button(onClick = onRefresh, modifier = Modifier.padding(top = Spacing.md)) {
                    Text(stringResource(R.string.action_retry))
                }
            }

            state.chart.isEmpty -> Column(
                Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    icon = DowntifyIcons.Explore,
                    title = stringResource(R.string.charts_empty_title),
                    body = stringResource(R.string.charts_empty_body),
                    hero = true,
                )
            }

            else -> when (state.tab) {
                ChartsTab.Tracks -> TracksTab(
                    tracks = state.chart.tracks,
                    sort = trackSort,
                    onSort = { trackSort = it },
                    padding = padding,
                    onPlay = onPlayTrack,
                    onDownload = onDownloadTrack,
                )

                ChartsTab.Albums -> AlbumsTab(
                    albums = state.chart.albums,
                    sort = albumSort,
                    onSort = { albumSort = it },
                    padding = padding,
                    onOpen = { onOpenInSearch(it.url) },
                )

                ChartsTab.Artists -> ArtistsTab(
                    artists = state.chart.artists,
                    sort = artistSort,
                    onSort = { artistSort = it },
                    padding = padding,
                    onOpen = { onOpenInSearch(it.url.ifBlank { it.name }) },
                )

                ChartsTab.Playlists -> PlaylistsTab(
                    playlists = state.chart.playlists,
                    sort = playlistSort,
                    onSort = { playlistSort = it },
                    padding = padding,
                    onOpen = { onOpenInSearch(it.url.ifBlank { it.title }) },
                )
            }
        }
    }
}

@Composable
private fun SortChipRow(
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.screen, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        options.forEachIndexed { index, (label, selected) ->
            FilterChip(
                selected = selected,
                onClick = { onSelect(index) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun TracksTab(
    tracks: List<RemoteSong>,
    sort: TrackSort,
    onSort: (TrackSort) -> Unit,
    padding: PaddingValues,
    onPlay: (Int) -> Unit,
    onDownload: (RemoteSong) -> Unit,
) {
    val indexed = remember(tracks) { tracks.mapIndexed { idx, song -> idx to song } }
    val sorted = remember(indexed, sort) {
        when (sort) {
            TrackSort.Rank -> indexed
            TrackSort.Title -> indexed.sortedBy { it.second.title.lowercase() }
            TrackSort.Artist -> indexed.sortedBy { it.second.artist.lowercase() }
            TrackSort.Duration -> indexed.sortedByDescending { it.second.durationSeconds }
        }
    }
    Column(Modifier.fillMaxSize().padding(padding)) {
        SortChipRow(
            options = listOf(
                stringResource(R.string.charts_sort_rank) to (sort == TrackSort.Rank),
                stringResource(R.string.charts_sort_title) to (sort == TrackSort.Title),
                stringResource(R.string.charts_sort_artist) to (sort == TrackSort.Artist),
                stringResource(R.string.charts_sort_duration) to (sort == TrackSort.Duration),
            ),
            onSelect = { onSort(TrackSort.entries[it]) },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.screen,
                end = Spacing.screen,
                top = Spacing.xs,
                bottom = Spacing.xl,
            ).plusBottomBars(),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            items(sorted, key = { (origIdx, song) -> "${song.id}-$origIdx" }) { (origIdx, song) ->
                val detail = listOfNotNull(
                    song.artist.ifBlank { null },
                    song.album.ifBlank { null },
                ).joinToString(" • ")
                Surface(
                    shape = DowntifyShape.Section,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlay(origIdx) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(
                            "#${origIdx + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(30.dp),
                        )
                        Artwork(
                            url = song.coverUrl.ifBlank { null },
                            contentDescription = null,
                            shape = DowntifyShape.Section,
                            placeholderIcon = DowntifyIcons.Song,
                            modifier = Modifier.size(44.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                song.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (song.durationSeconds > 0 || song.year.isNotBlank()) {
                                Text(
                                    listOfNotNull(
                                        song.durationSeconds.takeIf { it > 0 }?.let(::formatTrackDuration),
                                        song.year.ifBlank { null },
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                )
                            }
                        }
                        IconButton(onClick = { onDownload(song) }) {
                            Icon(
                                painterResource(DowntifyIcons.Downloads),
                                contentDescription = stringResource(R.string.action_download),
                            )
                        }
                    }
                }
            }
            item(key = "system-bar") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}

@Composable
private fun AlbumsTab(
    albums: List<RemoteAlbum>,
    sort: AlbumSort,
    onSort: (AlbumSort) -> Unit,
    padding: PaddingValues,
    onOpen: (RemoteAlbum) -> Unit,
) {
    val indexed = remember(albums) { albums.mapIndexed { idx, album -> idx to album } }
    val sorted = remember(indexed, sort) {
        when (sort) {
            AlbumSort.Rank -> indexed
            AlbumSort.Title -> indexed.sortedBy { it.second.title.lowercase() }
            AlbumSort.Artist -> indexed.sortedBy { it.second.artist.lowercase() }
            AlbumSort.Year -> indexed.sortedByDescending { it.second.year }
        }
    }
    Column(Modifier.fillMaxSize().padding(padding)) {
        SortChipRow(
            options = listOf(
                stringResource(R.string.charts_sort_rank) to (sort == AlbumSort.Rank),
                stringResource(R.string.charts_sort_title) to (sort == AlbumSort.Title),
                stringResource(R.string.charts_sort_artist) to (sort == AlbumSort.Artist),
                stringResource(R.string.charts_sort_year) to (sort == AlbumSort.Year),
            ),
            onSelect = { onSort(AlbumSort.entries[it]) },
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 148.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.screen,
                end = Spacing.screen,
                top = Spacing.xs,
                bottom = Spacing.xl,
            ).plusBottomBars(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            items(sorted, key = { (_, album) -> album.id }) { (origIdx, album) ->
                val meta = listOfNotNull(
                    "#${origIdx + 1}",
                    album.artist.ifBlank { null },
                    album.year.ifBlank { null },
                    album.releaseType.ifBlank { null },
                ).joinToString(" • ")
                CoverCard(
                    title = album.title,
                    subtitle = meta,
                    coverUrl = album.coverUrl,
                    onClick = { onOpen(album) },
                    placeholderIcon = DowntifyIcons.Album,
                )
            }
        }
    }
}

@Composable
private fun ArtistsTab(
    artists: List<ChartArtist>,
    sort: ArtistSort,
    onSort: (ArtistSort) -> Unit,
    padding: PaddingValues,
    onOpen: (ChartArtist) -> Unit,
) {
    val sorted = remember(artists, sort) {
        when (sort) {
            ArtistSort.Rank -> artists.sortedBy { if (it.position > 0) it.position else Int.MAX_VALUE }
            ArtistSort.Name -> artists.sortedBy { it.name.lowercase() }
        }
    }
    Column(Modifier.fillMaxSize().padding(padding)) {
        SortChipRow(
            options = listOf(
                stringResource(R.string.charts_sort_rank) to (sort == ArtistSort.Rank),
                stringResource(R.string.charts_sort_title) to (sort == ArtistSort.Name),
            ),
            onSelect = { onSort(ArtistSort.entries[it]) },
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 148.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.screen,
                end = Spacing.screen,
                top = Spacing.xs,
                bottom = Spacing.xl,
            ).plusBottomBars(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            items(sorted, key = { it.id }) { artist ->
                CoverCard(
                    title = artist.name,
                    subtitle = "#${artist.position}",
                    coverUrl = artist.imageUrl,
                    onClick = { onOpen(artist) },
                    placeholderIcon = DowntifyIcons.Artist,
                )
            }
        }
    }
}

@Composable
private fun PlaylistsTab(
    playlists: List<ChartPlaylist>,
    sort: PlaylistSort,
    onSort: (PlaylistSort) -> Unit,
    padding: PaddingValues,
    onOpen: (ChartPlaylist) -> Unit,
) {
    val sorted = remember(playlists, sort) {
        when (sort) {
            PlaylistSort.Rank -> playlists.sortedBy { if (it.position > 0) it.position else Int.MAX_VALUE }
            PlaylistSort.Title -> playlists.sortedBy { it.title.lowercase() }
            PlaylistSort.Tracks -> playlists.sortedByDescending { it.trackCount }
        }
    }
    Column(Modifier.fillMaxSize().padding(padding)) {
        SortChipRow(
            options = listOf(
                stringResource(R.string.charts_sort_rank) to (sort == PlaylistSort.Rank),
                stringResource(R.string.charts_sort_title) to (sort == PlaylistSort.Title),
                stringResource(R.string.charts_sort_tracks) to (sort == PlaylistSort.Tracks),
            ),
            onSelect = { onSort(PlaylistSort.entries[it]) },
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 148.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.screen,
                end = Spacing.screen,
                top = Spacing.xs,
                bottom = Spacing.xl,
            ).plusBottomBars(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            items(sorted, key = { it.id }) { playlist ->
                val meta = listOfNotNull(
                    "#${playlist.position}",
                    playlist.creator.ifBlank { null },
                    playlist.trackCount.takeIf { it > 0 }?.let { "$it tracks" },
                ).joinToString(" • ")
                CoverCard(
                    title = playlist.title,
                    subtitle = meta,
                    coverUrl = playlist.coverUrl,
                    onClick = { onOpen(playlist) },
                    placeholderIcon = DowntifyIcons.Playlist,
                )
            }
        }
    }
}

private fun formatTrackDuration(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return "$m:${s.toString().padStart(2, '0')}"
}
