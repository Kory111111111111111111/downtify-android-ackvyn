package com.henriquesebastiao.downtify.feature.monitor

import android.content.Intent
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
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
import com.henriquesebastiao.downtify.ui.common.LocalBottomBarsInset
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

@Composable
fun MonitorRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MonitorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    MonitorScreen(
        state = state,
        onBack = onBack,
        onRefresh = { viewModel.refresh(initial = false) },
        onToggleEnabled = viewModel::toggleEnabled,
        onCheckNow = viewModel::checkNow,
        onDelete = viewModel::deleteWatch,
        onAddWatch = { url, interval -> viewModel.addWatch(url, interval) },
        onOpenWeb = {
            if (state.baseUrl.isNotBlank()) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, state.baseUrl.toUri())) }
            }
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MonitorScreen(
    state: MonitorUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleEnabled: (MonitorWatchItem) -> Unit,
    onCheckNow: (MonitorWatchItem) -> Unit,
    onDelete: (MonitorWatchItem) -> Unit,
    onAddWatch: (String, Int) -> Unit,
    onOpenWeb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_monitor)) },
                navigationIcon = {
                    CircleButton(
                        DowntifyIcons.Back,
                        stringResource(R.string.action_back),
                        onBack,
                        Modifier.padding(start = Spacing.xs),
                    )
                },
                actions = {
                    if (!state.readOnlyBanner) {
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
        },
        floatingActionButton = {
            if (!state.readOnlyBanner) {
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
            state.loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator()
            }

            state.watches.isEmpty() -> Column(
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
                if (!state.readOnlyBanner) {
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
                if (state.readOnlyBanner || state.message != MonitorMessage.None) {
                    item(key = "banner") {
                        StatusBanner(state, onOpenWeb)
                    }
                }
                items(state.watches, key = { it.watch.id }) { item ->
                    WatchCard(
                        item = item,
                        busy = state.busyWatchId == item.watch.id,
                        readOnly = state.readOnlyBanner,
                        onToggleEnabled = { onToggleEnabled(item) },
                        onCheckNow = { onCheckNow(item) },
                        onDelete = { onDelete(item) },
                    )
                }
                item(key = "system-bar") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
            }
        }
    }

    if (showAddDialog) {
        AddWatchDialog(
            onAdd = { url, interval ->
                showAddDialog = false
                onAddWatch(url, interval)
            },
            onDismiss = { showAddDialog = false },
        )
    }
}

@Composable
private fun StatusBanner(state: MonitorUiState, onOpenWeb: () -> Unit) {
    val text = when {
        state.readOnlyBanner -> stringResource(R.string.monitor_web_session_required)
        state.message == MonitorMessage.LoadFailed -> stringResource(R.string.monitor_load_failed)
        state.message == MonitorMessage.InvalidUrl -> stringResource(R.string.monitor_invalid_url)
        state.message == MonitorMessage.ActionFailed -> stringResource(R.string.monitor_action_failed)
        state.message == MonitorMessage.CheckTriggered -> stringResource(R.string.monitor_check_started)
        state.message == MonitorMessage.WatchAdded -> stringResource(R.string.monitor_added)
        state.message == MonitorMessage.WatchRemoved -> stringResource(R.string.monitor_removed)
        else -> return
    }
    Surface(
        shape = DowntifyShape.Section,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            if (state.readOnlyBanner && state.baseUrl.isNotBlank()) {
                TextButton(onClick = onOpenWeb) {
                    Text(stringResource(R.string.settings_open_web))
                }
            }
        }
    }
}

@Composable
private fun WatchCard(
    item: MonitorWatchItem,
    busy: Boolean,
    readOnly: Boolean,
    onToggleEnabled: () -> Unit,
    onCheckNow: () -> Unit,
    onDelete: () -> Unit,
) {
    val watch = item.watch
    val sourceLabel = when (watch.source.lowercase()) {
        "spotify" -> "Spotify"
        "deezer" -> "Deezer"
        "youtube_music" -> "YouTube Music"
        "listenbrainz" -> "ListenBrainz"
        else -> watch.kind.replaceFirstChar { it.uppercase() }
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
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        watch.name.ifBlank { watch.spotifyId },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Tag(sourceLabel, tone = TagTone.Surface, small = true)
                        Tag(watch.kind.replaceFirstChar { it.uppercase() }, tone = TagTone.Surface, small = true)
                        Text(
                            "${watch.intervalMinutes}m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                } else if (!readOnly && watch.kind != "podcast") {
                    Switch(checked = watch.enabled, onCheckedChange = { onToggleEnabled() })
                }
            }

            item.progress?.takeIf { it.total > 0 }?.let { progress ->
                LinearProgressIndicator(
                    progress = { (progress.done.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${progress.done} / ${progress.total}" +
                        if (progress.failed > 0) " • ${progress.failed} failed" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!readOnly && watch.kind != "podcast") {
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
    var intervalMinutes by remember { mutableStateOf(60) }
    val intervals = listOf(15 to "15m", 30 to "30m", 60 to "1h", 180 to "3h", 360 to "6h", 720 to "12h", 1440 to "24h")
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
                    intervals.forEach { (minutes, label) ->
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
