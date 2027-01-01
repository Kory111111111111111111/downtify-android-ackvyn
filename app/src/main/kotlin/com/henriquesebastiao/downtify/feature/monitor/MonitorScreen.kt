package com.henriquesebastiao.downtify.feature.monitor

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
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.component.Tag
import com.henriquesebastiao.downtify.core.designsystem.component.TagTone
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.MonitorIntervals
import com.henriquesebastiao.downtify.core.model.MonitorWatchItem
import com.henriquesebastiao.downtify.core.model.MonitorWatchKind
import com.henriquesebastiao.downtify.ui.common.LocalBottomBarsInset
import com.henriquesebastiao.downtify.ui.common.SkeletonList
import com.henriquesebastiao.downtify.ui.common.WebSessionLoginDialog
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

@Composable
fun MonitorRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MonitorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MonitorScreen(
        state = state,
        onBack = onBack,
        onSelectTab = viewModel::selectTab,
        onRefresh = { viewModel.refresh(initial = false) },
        onToggleEnabled = viewModel::toggleEnabled,
        onUpdateInterval = viewModel::updateInterval,
        onCheckNow = viewModel::checkNow,
        onDelete = viewModel::deleteWatch,
        onAddWatch = { url, interval -> viewModel.addWatch(url, interval) },
        onUnlock = { username, password, onOk -> viewModel.signInWebSession(username, password, onOk) },
        onClearLoginError = viewModel::clearLoginError,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MonitorScreen(
    state: MonitorUiState,
    onBack: () -> Unit,
    onSelectTab: (MonitorTab) -> Unit,
    onRefresh: () -> Unit,
    onToggleEnabled: (MonitorWatchItem) -> Unit,
    onUpdateInterval: (MonitorWatchItem, Int) -> Unit,
    onCheckNow: (MonitorWatchItem) -> Unit,
    onDelete: (MonitorWatchItem) -> Unit,
    onAddWatch: (String, Int) -> Unit,
    onUnlock: (String, String, () -> Unit) -> Unit = { _, _, _ -> },
    onClearLoginError: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showLoginDialog by remember { mutableStateOf(false) }
    var editingIntervalItem by remember { mutableStateOf<MonitorWatchItem?>(null) }
    val shown = state.filteredWatches

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(stringResource(R.string.nav_monitor)) },
                    navigationIcon = {
                        CircleButton(
                            DowntifyIcons.Menu,
                            stringResource(R.string.action_open_menu),
                            onBack,
                            Modifier.padding(start = Spacing.xs),
                        )
                    },
                    actions = {
                        if (state.canWrite) {
                            CircleButton(
                                DowntifyIcons.Add,
                                stringResource(R.string.monitor_add),
                                { showAddDialog = true },
                                Modifier.padding(end = Spacing.xs),
                            )
                        }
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
                PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
                    MonitorTab.entries.forEach { tab ->
                        Tab(
                            selected = state.tab == tab,
                            onClick = { onSelectTab(tab) },
                            text = {
                                Text(
                                    stringResource(
                                        when (tab) {
                                            MonitorTab.Playlists -> R.string.monitor_tab_playlists
                                            MonitorTab.Artists -> R.string.monitor_tab_artists
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (state.canWrite) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.padding(bottom = LocalBottomBarsInset.current),
                ) {
                    Icon(painterResource(DowntifyIcons.Add), contentDescription = stringResource(R.string.monitor_add))
                }
            }
        },
    ) { padding ->
        when {
            state.loading -> SkeletonList(
                rows = 5,
                modifier = Modifier.padding(padding),
            )

            shown.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    icon = DowntifyIcons.Cloud,
                    title = stringResource(R.string.monitor_empty_title),
                    body = stringResource(R.string.monitor_empty_body),
                    hero = true,
                )
                if (state.canWrite) {
                    Button(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.padding(top = Spacing.md),
                    ) {
                        Text(stringResource(R.string.monitor_add))
                    }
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
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (state.message != MonitorMessage.None) {
                    item(key = "banner") {
                        StatusBanner(state.message)
                    }
                }
                if (!state.canWrite) {
                    item(key = "unlock") {
                        Surface(
                            shape = DowntifyShape.Section,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            ) {
                                Text(
                                    stringResource(R.string.monitor_web_session_required),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    onClearLoginError()
                                    showLoginDialog = true
                                }) {
                                    Text(stringResource(R.string.web_session_unlock))
                                }
                            }
                        }
                    }
                }
                items(shown, key = { it.watch.id }) { item ->
                    WatchCard(
                        item = item,
                        busy = state.busyWatchId == item.watch.id,
                        canWrite = state.canWrite,
                        onToggleEnabled = { onToggleEnabled(item) },
                        onEditInterval = { editingIntervalItem = item },
                        onCheckNow = { onCheckNow(item) },
                        onDelete = { onDelete(item) },
                    )
                }
                item(key = "system-bar") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
            }
        }
    }

    if (showAddDialog && state.canWrite) {
        AddWatchDialog(
            onAdd = { url, interval ->
                showAddDialog = false
                onAddWatch(url, interval)
            },
            onDismiss = { showAddDialog = false },
        )
    }

    editingIntervalItem?.takeIf { state.canWrite }?.let { item ->
        EditIntervalDialog(
            name = item.watch.name.ifBlank { item.watch.sourceId },
            currentMinutes = item.watch.intervalMinutes,
            onSave = { minutes ->
                editingIntervalItem = null
                onUpdateInterval(item, minutes)
            },
            onDismiss = { editingIntervalItem = null },
        )
    }

    if (showLoginDialog) {
        WebSessionLoginDialog(
            busy = state.signingIn,
            error = state.loginError,
            initialUsername = state.username,
            onSubmit = { u, p -> onUnlock(u, p) { showLoginDialog = false } },
            onDismiss = { showLoginDialog = false },
        )
    }
}

@Composable
private fun StatusBanner(message: MonitorMessage) {
    val text = when (message) {
        MonitorMessage.WebSessionRequired -> stringResource(R.string.monitor_web_session_required)
        MonitorMessage.LoadFailed -> stringResource(R.string.monitor_load_failed)
        MonitorMessage.InvalidUrl -> stringResource(R.string.monitor_invalid_url)
        MonitorMessage.ActionFailed -> stringResource(R.string.monitor_action_failed)
        MonitorMessage.CheckTriggered -> stringResource(R.string.monitor_check_started)
        MonitorMessage.WatchAdded -> stringResource(R.string.monitor_added)
        MonitorMessage.WatchUpdated -> stringResource(R.string.monitor_updated)
        MonitorMessage.WatchRemoved -> stringResource(R.string.monitor_removed)
        MonitorMessage.None -> return
    }
    Surface(
        shape = DowntifyShape.Section,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(Spacing.md),
        )
    }
}

@Composable
private fun WatchCard(
    item: MonitorWatchItem,
    busy: Boolean,
    canWrite: Boolean,
    onToggleEnabled: () -> Unit,
    onEditInterval: () -> Unit,
    onCheckNow: () -> Unit,
    onDelete: () -> Unit,
) {
    val watch = item.watch
    val isPodcast = watch.kind == MonitorWatchKind.Podcast
    val sourceLabel = when (watch.source.lowercase()) {
        "spotify" -> "Spotify"
        "deezer" -> "Deezer"
        "youtube_music" -> "YouTube Music"
        "listenbrainz" -> "ListenBrainz"
        else -> watch.kind.name
    }
    Surface(
        shape = DowntifyShape.Section,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                item.progress?.takeIf { it.total > 0 }?.let { progress ->
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(40.dp)) {
                        CircularProgressIndicator(
                            progress = { progress.fraction },
                            modifier = Modifier.size(40.dp),
                            strokeWidth = 3.5.dp,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                        Text(
                            "${(progress.fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        watch.name.ifBlank { watch.sourceId },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Tag(sourceLabel, tone = TagTone.Surface, small = true)
                        Tag(watch.kind.name, tone = TagTone.Surface, small = true)
                        Text(
                            MonitorIntervals.format(watch.intervalMinutes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                } else if (canWrite && !isPodcast) {
                    Switch(checked = watch.enabled, onCheckedChange = { onToggleEnabled() })
                }
            }

            item.progress?.takeIf { it.total > 0 }?.let { progress ->
                Text(
                    "${progress.done} / ${progress.total}" +
                        if (progress.failed > 0) " • ${progress.failed} failed" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (canWrite && !isPodcast) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(
                        onClick = onCheckNow,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.monitor_check_now))
                    }
                    TextButton(
                        onClick = onEditInterval,
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.monitor_edit_interval))
                    }
                    TextButton(
                        onClick = onDelete,
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.monitor_remove))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddWatchDialog(
    onAdd: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var intervalMinutes by remember { mutableIntStateOf(60) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.monitor_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    stringResource(R.string.monitor_add_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    placeholder = { Text("https://open.spotify.com/playlist/...") },
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    MonitorIntervals.presets.forEach { (minutes, label) ->
                        FilterChip(
                            selected = intervalMinutes == minutes,
                            onClick = { intervalMinutes = minutes },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(url, intervalMinutes) }, enabled = url.isNotBlank()) {
                Text(stringResource(R.string.monitor_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditIntervalDialog(
    name: String,
    currentMinutes: Int,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableIntStateOf(currentMinutes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.monitor_edit_interval_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    MonitorIntervals.presets.forEach { (minutes, label) ->
                        FilterChip(
                            selected = selected == minutes,
                            onClick = { selected = minutes },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selected) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
