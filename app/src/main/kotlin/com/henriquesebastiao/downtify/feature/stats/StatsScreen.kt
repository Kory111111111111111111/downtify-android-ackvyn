package com.henriquesebastiao.downtify.feature.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.StatsPeriod
import com.henriquesebastiao.downtify.core.model.StatsRankItem
import com.henriquesebastiao.downtify.ui.common.SkeletonList
import com.henriquesebastiao.downtify.ui.common.WebSessionLoginDialog
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

@Composable
fun StatsRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StatsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showLogin by remember { mutableStateOf(false) }
    StatsScreen(
        state = state,
        onBack = onBack,
        onSelectPeriod = viewModel::selectPeriod,
        onRefresh = viewModel::refresh,
        onRequestLogin = {
            viewModel.clearLoginError()
            showLogin = true
        },
        modifier = modifier,
    )
    if (showLogin) {
        WebSessionLoginDialog(
            busy = state.signingIn,
            error = state.loginError,
            initialUsername = state.username,
            onSubmit = { u, p -> viewModel.signInWebSession(u, p) { showLogin = false } },
            onDismiss = { showLogin = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    state: StatsUiState,
    onBack: () -> Unit,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onRefresh: () -> Unit,
    onRequestLogin: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_stats)) },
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
        },
    ) { padding ->
        when {
            state.loading -> SkeletonList(
                rows = 6,
                modifier = Modifier.padding(padding),
            )

            state.needsLogin -> Column(
                Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    icon = DowntifyIcons.History,
                    title = stringResource(R.string.nav_stats),
                    body = stringResource(R.string.web_session_body),
                    hero = true,
                )
                Button(onClick = onRequestLogin, modifier = Modifier.padding(top = Spacing.md)) {
                    Text(stringResource(R.string.web_session_unlock))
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
                    body = stringResource(R.string.stats_empty_body),
                )
                Button(onClick = onRefresh, modifier = Modifier.padding(top = Spacing.md)) {
                    Text(stringResource(R.string.action_retry))
                }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(
                    start = Spacing.screen,
                    end = Spacing.screen,
                    top = Spacing.sm,
                    bottom = Spacing.xl,
                ).plusBottomBars(),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                item(key = "periods") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        StatsPeriod.entries.forEach { period ->
                            FilterChip(
                                selected = state.period == period,
                                onClick = { onSelectPeriod(period) },
                                label = {
                                    Text(
                                        stringResource(
                                            when (period) {
                                                StatsPeriod.Week -> R.string.stats_period_week
                                                StatsPeriod.Month -> R.string.stats_period_month
                                                StatsPeriod.Year -> R.string.stats_period_year
                                                StatsPeriod.All -> R.string.stats_period_all
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }

                if (state.stats.isEmpty) {
                    item(key = "empty") {
                        EmptyState(
                            icon = DowntifyIcons.Graphic,
                            title = stringResource(R.string.stats_empty_title),
                            body = stringResource(R.string.stats_empty_body),
                            hero = true,
                        )
                    }
                } else {
                    item(key = "summary") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SummaryTile(
                                label = stringResource(R.string.stats_total_plays),
                                value = state.stats.totalPlays.toString(),
                                modifier = Modifier.weight(1f),
                            )
                            SummaryTile(
                                label = stringResource(R.string.stats_listen_hours),
                                value = formatHours(state.stats.totalListenSeconds),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (state.stats.topArtists.isNotEmpty()) {
                        item(key = "artists-header") {
                            Text(
                                stringResource(R.string.stats_top_artists),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        itemsIndexed(state.stats.topArtists, key = { i, a -> "artist-$i-${a.name}" }) { i, item ->
                            RankRow(index = i, item = item)
                        }
                    }

                    if (state.stats.topTracks.isNotEmpty()) {
                        item(key = "tracks-header") {
                            Text(
                                stringResource(R.string.stats_top_tracks),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        itemsIndexed(state.stats.topTracks, key = { i, t -> "track-$i-${t.name}" }) { i, item ->
                            RankRow(index = i, item = item)
                        }
                    }

                    if (state.stats.topAlbums.isNotEmpty()) {
                        item(key = "albums-header") {
                            Text(
                                stringResource(R.string.stats_top_albums),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        itemsIndexed(state.stats.topAlbums, key = { i, a -> "album-$i-${a.name}" }) { i, item ->
                            RankRow(index = i, item = item)
                        }
                    }
                }

                item(key = "system-bar") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
            }
        }
    }
}

@Composable
private fun SummaryTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = DowntifyShape.Section,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RankRow(index: Int, item: StatsRankItem) {
    Surface(
        shape = DowntifyShape.Section,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                "${index + 1}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(28.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.playCount > 0) {
                Text(
                    item.playCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatHours(seconds: Long): String {
    val hours = seconds / 3600f
    return if (hours >= 10f) "${hours.toInt()}h" else String.format(java.util.Locale.US, "%.1fh", hours)
}
