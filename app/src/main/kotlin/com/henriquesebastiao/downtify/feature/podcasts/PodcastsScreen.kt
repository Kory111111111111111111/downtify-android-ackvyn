package com.henriquesebastiao.downtify.feature.podcasts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.component.PageHeader
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.ListStyle
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.PodcastShow
import com.henriquesebastiao.downtify.core.network.dto.PodcastSearchResultDto
import com.henriquesebastiao.downtify.ui.common.CoverItem
import com.henriquesebastiao.downtify.ui.common.LoadError
import com.henriquesebastiao.downtify.ui.common.WebSessionLoginDialog
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

@Composable
fun PodcastsRoute(
    onBack: () -> Unit,
    onShow: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PodcastsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    var showLogin by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            when (message) {
                is PodcastsMessage.Subscribed ->
                    snackbar.showSnackbar(resources.getString(R.string.podcasts_subscribed, message.name))

                PodcastsMessage.AlreadySubscribed ->
                    snackbar.showSnackbar(resources.getString(R.string.podcasts_already_subscribed))

                PodcastsMessage.Unsubscribed ->
                    snackbar.showSnackbar(resources.getString(R.string.podcasts_unsubscribe))

                PodcastsMessage.NeedsLogin -> {
                    viewModel.clearLoginError()
                    showLogin = true
                }

                PodcastsMessage.Failed ->
                    snackbar.showSnackbar(resources.getString(R.string.load_error_failed))
            }
        }
    }

    PodcastsScreen(
        state = state,
        onBack = onBack,
        onShow = onShow,
        onRefresh = viewModel::refresh,
        onSearch = viewModel::searchPodcasts,
        onSelectCategory = viewModel::selectCategory,
        onSubscribe = viewModel::subscribeItem,
        onUnsubscribe = viewModel::unsubscribe,
        onOpenFindDialog = viewModel::ensureBrowseLoaded,
        snackbarHostState = snackbar,
        modifier = modifier,
    )

    if (showLogin) {
        WebSessionLoginDialog(
            busy = state.signingIn,
            error = state.loginError,
            initialUsername = state.username,
            onSubmit = { u, p -> viewModel.signInWebSession(u, p) { showLogin = false } },
            onDismiss = {
                viewModel.dismissPendingSubscribe()
                showLogin = false
            },
        )
    }
}

/** The shows the server follows, plus inline browseable podcast discovery when empty or via `+`. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastsScreen(
    state: PodcastsUiState,
    onBack: () -> Unit,
    onShow: (Long) -> Unit,
    onRefresh: () -> Unit,
    onSearch: (String) -> Unit = {},
    onSelectCategory: (PodcastBrowseCategory) -> Unit = {},
    onSubscribe: (PodcastSearchResultDto) -> Unit = {},
    onUnsubscribe: (PodcastShow) -> Unit = {},
    onOpenFindDialog: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var showFindDialog by remember { mutableStateOf(false) }
    val subscribedNames = remember(state.shows) {
        state.shows.map { it.name.trim().lowercase() }.toSet()
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            PageHeader(
                title = stringResource(R.string.podcasts_title),
                onBack = onBack,
                backLabel = stringResource(R.string.action_open_menu),
                navigationIcon = DowntifyIcons.Menu,
                scrollBehavior = scrollBehavior,
                actions = {
                    CircleButton(
                        DowntifyIcons.Add,
                        stringResource(R.string.podcasts_find),
                        {
                            onOpenFindDialog()
                            showFindDialog = true
                        },
                        Modifier.padding(end = Spacing.xs),
                    )
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }

                state.shows.isEmpty() && state.error != null -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    EmptyState(
                        icon = DowntifyIcons.Podcasts,
                        title = stringResource(errorTitle(state.error)),
                        body = stringResource(R.string.podcasts_pull_to_retry),
                    )
                }

                state.shows.isEmpty() -> InlinePodcastDiscovery(
                    state = state,
                    subscribedNames = subscribedNames,
                    onSearch = onSearch,
                    onSelectCategory = onSelectCategory,
                    onSubscribe = onSubscribe,
                )

                else -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.sm).plusBottomBars(),
                    verticalArrangement = Arrangement.spacedBy(ListStyle.Separated.gap),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.shows, key = { it.id }) { show ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            CoverItem(
                                title = show.name,
                                subtitle = subtitle(show),
                                coverUrl = show.artworkUrl.ifBlank { null },
                                onClick = { onShow(show.id) },
                                placeholderIcon = DowntifyIcons.Podcasts,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.hasWebSession) {
                                IconButton(onClick = { onUnsubscribe(show) }) {
                                    Icon(
                                        painterResource(DowntifyIcons.Delete),
                                        contentDescription = stringResource(R.string.podcasts_unsubscribe),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFindDialog) {
        FindPodcastDialog(
            state = state,
            subscribedNames = subscribedNames,
            onSearch = onSearch,
            onSelectCategory = onSelectCategory,
            onSubscribe = onSubscribe,
            onDismiss = { showFindDialog = false },
        )
    }
}

@Composable
private fun InlinePodcastDiscovery(
    state: PodcastsUiState,
    subscribedNames: Set<String>,
    onSearch: (String) -> Unit,
    onSelectCategory: (PodcastBrowseCategory) -> Unit,
    onSubscribe: (PodcastSearchResultDto) -> Unit,
) {
    var query by remember { mutableStateOf(state.browseQuery) }

    LazyColumn(
        contentPadding = PaddingValues(
            start = Spacing.screen,
            end = Spacing.screen,
            top = Spacing.sm,
            bottom = Spacing.xl,
        ).plusBottomBars(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    stringResource(R.string.podcasts_empty_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    stringResource(R.string.podcasts_discover_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item(key = "search-bar") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.podcasts_search_hint)) },
                singleLine = true,
                trailingIcon = {
                    IconButton(
                        onClick = { onSearch(query) },
                        enabled = query.isNotBlank() && !state.browseLoading,
                    ) {
                        Icon(
                            painterResource(DowntifyIcons.Search),
                            contentDescription = stringResource(R.string.podcasts_search_action),
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                shape = DowntifyShape.Section,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(key = "categories") {
            CategoryChipRow(
                selected = state.selectedCategory,
                onSelect = { cat ->
                    query = ""
                    onSelectCategory(cat)
                },
            )
        }

        when {
            state.browseLoading -> item(key = "loading") {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = Spacing.xl),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(30.dp), strokeWidth = 2.5.dp)
                }
            }

            state.browseDone && state.browseResults.isEmpty() -> item(key = "empty") {
                Text(
                    stringResource(R.string.podcasts_search_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = Spacing.md),
                )
            }

            else -> items(state.browseResults, key = { it.stableKey }) { item ->
                PodcastCatalogCard(
                    item = item,
                    busy = state.busyKey == item.stableKey,
                    following = item.displayTitle.trim().lowercase() in subscribedNames,
                    onSubscribe = { onSubscribe(item) },
                )
            }
        }
    }
}

@Composable
private fun FindPodcastDialog(
    state: PodcastsUiState,
    subscribedNames: Set<String>,
    onSearch: (String) -> Unit,
    onSelectCategory: (PodcastBrowseCategory) -> Unit,
    onSubscribe: (PodcastSearchResultDto) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(state.browseQuery) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f),
        title = { Text(stringResource(R.string.podcasts_find)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.podcasts_search_hint)) },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = { onSearch(query) },
                            enabled = query.isNotBlank() && !state.browseLoading,
                        ) {
                            Icon(
                                painterResource(DowntifyIcons.Search),
                                contentDescription = stringResource(R.string.podcasts_search_action),
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                    shape = DowntifyShape.Section,
                    modifier = Modifier.fillMaxWidth(),
                )
                CategoryChipRow(
                    selected = state.selectedCategory,
                    onSelect = { cat ->
                        query = ""
                        onSelectCategory(cat)
                    },
                )
                when {
                    state.browseLoading -> Box(
                        Modifier.fillMaxWidth().padding(vertical = Spacing.lg),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }

                    state.browseDone && state.browseResults.isEmpty() -> Text(
                        stringResource(R.string.podcasts_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    state.browseResults.isNotEmpty() -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        items(state.browseResults, key = { it.stableKey }) { item ->
                            PodcastCatalogCard(
                                item = item,
                                busy = state.busyKey == item.stableKey,
                                following = item.displayTitle.trim().lowercase() in subscribedNames,
                                onSubscribe = { onSubscribe(item) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun CategoryChipRow(
    selected: PodcastBrowseCategory?,
    onSelect: (PodcastBrowseCategory) -> Unit,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(PodcastBrowseCategory.entries, key = { it.name }) { category ->
            FilterChip(
                selected = selected == category,
                onClick = { onSelect(category) },
                label = { Text(stringResource(categoryLabel(category))) },
            )
        }
    }
}

@Composable
private fun PodcastCatalogCard(
    item: PodcastSearchResultDto,
    busy: Boolean,
    following: Boolean,
    onSubscribe: () -> Unit,
) {
    Surface(
        shape = DowntifyShape.Section,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Artwork(
                url = item.artworkUrl?.ifBlank { null },
                contentDescription = null,
                shape = DowntifyShape.Section,
                placeholderIcon = DowntifyIcons.Podcasts,
                modifier = Modifier.size(52.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    item.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.displayAuthor.isNotBlank()) {
                    Text(
                        item.displayAuthor,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FilledTonalButton(
                onClick = onSubscribe,
                enabled = !busy && !following,
                contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        stringResource(
                            if (following) R.string.podcasts_following else R.string.podcasts_subscribe,
                        ),
                    )
                }
            }
        }
    }
}

private fun categoryLabel(category: PodcastBrowseCategory): Int = when (category) {
    PodcastBrowseCategory.TopCharts -> R.string.podcasts_category_top
    PodcastBrowseCategory.Music -> R.string.podcasts_category_music
    PodcastBrowseCategory.Tech -> R.string.podcasts_category_tech
    PodcastBrowseCategory.Comedy -> R.string.podcasts_category_comedy
    PodcastBrowseCategory.News -> R.string.podcasts_category_news
    PodcastBrowseCategory.TrueCrime -> R.string.podcasts_category_true_crime
    PodcastBrowseCategory.Science -> R.string.podcasts_category_science
}

@Composable
private fun subtitle(show: PodcastShow): String {
    val episodes = pluralStringResource(R.plurals.podcasts_episodes, show.episodeCount, show.episodeCount)
    return if (show.author.isBlank()) episodes else stringResource(R.string.album_subtitle, show.author, episodes)
}

internal fun errorTitle(error: LoadError): Int = when (error) {
    LoadError.Unreachable -> R.string.load_error_unreachable
    LoadError.Failed -> R.string.load_error_failed
}

@PhonePreviews
@Composable
private fun PodcastsPreview() {
    DowntifyTheme {
        PodcastsScreen(
            state = PodcastsUiState(
                loading = false,
                shows = listOf(
                    PodcastShow(1, "Radiolab", "WNYC Studios", "", "", 671, 3),
                    PodcastShow(2, "99% Invisible", "Roman Mars", "", "", 580, 1),
                ),
            ),
            onBack = {},
            onShow = {},
            onRefresh = {},
        )
    }
}

@PhonePreviews
@Composable
private fun PodcastsEmptyPreview() {
    DowntifyTheme { PodcastsScreen(PodcastsUiState(loading = false), onBack = {}, onShow = {}, onRefresh = {}) }
}
