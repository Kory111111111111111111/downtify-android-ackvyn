package com.henriquesebastiao.downtify.feature.mixes

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.data.mixes.MixSaveError
import com.henriquesebastiao.downtify.core.data.mixes.SavedMix
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.ChoiceGroup
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.EmptyState
import com.henriquesebastiao.downtify.core.designsystem.component.MediaListItem
import com.henriquesebastiao.downtify.core.designsystem.component.PageHeader
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.SectionCard
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.network.ServerUrls
import com.henriquesebastiao.downtify.ui.common.GroupTitle
import com.henriquesebastiao.downtify.ui.common.LocalCoverUrls
import com.henriquesebastiao.downtify.ui.common.SkeletonList
import com.henriquesebastiao.downtify.ui.common.plusBottomBars

@Composable
fun MixesRoute(
    onBack: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MixesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MixesScreen(
        state,
        viewModel.name,
        viewModel.artist,
        viewModel.title,
        MixesActions(
            onBack, onOpenPlaylist, viewModel::onNameChange, viewModel::onArtistChange, viewModel::onTitleChange,
            viewModel::setMode, viewModel::setSize, viewModel::generate, viewModel::generatePreset,
            viewModel::refreshPresets, viewModel::toggle, viewModel::save, viewModel::retry, viewModel::forget,
        ),
        modifier,
    )
}

data class MixesActions(
    val onBack: () -> Unit = {},
    val onOpenPlaylist: (String) -> Unit = {},
    val onName: (String) -> Unit = {},
    val onArtist: (String) -> Unit = {},
    val onTitle: (String) -> Unit = {},
    val onMode: (MixSeedMode) -> Unit = {},
    val onSize: (Int) -> Unit = {},
    val onGenerate: () -> Unit = {},
    val onGeneratePreset: (MixPreset) -> Unit = {},
    val onRefreshPresets: () -> Unit = {},
    val onToggle: (Int) -> Unit = {},
    val onSave: () -> Unit = {},
    val onRetry: (String) -> Unit = {},
    val onForget: (String) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixesScreen(
    state: MixesUiState,
    name: String,
    artist: String,
    title: String,
    actions: MixesActions,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var lastSeenSaveId by remember { mutableStateOf(state.saves.firstOrNull()?.id) }
    val newestSaveId = state.saves.firstOrNull()?.id
    LaunchedEffect(newestSaveId) {
        if (newestSaveId != null && newestSaveId != lastSeenSaveId) {
            listState.animateScrollToItem(2)
        }
        lastSeenSaveId = newestSaveId
    }
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0),
        topBar = {
            PageHeader(
                title = stringResource(R.string.nav_mixes),
                onBack = actions.onBack,
                backLabel = stringResource(R.string.action_open_menu),
                navigationIcon = DowntifyIcons.Menu,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(Spacing.screen).plusBottomBars(),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                when {
                    !state.supported -> EmptyState(
                        icon = DowntifyIcons.Graphic,
                        title = stringResource(R.string.nav_mixes),
                        body = stringResource(R.string.mixes_unsupported),
                        hero = true,
                    )

                    state.libraryOnly -> EmptyState(
                        icon = DowntifyIcons.Graphic,
                        title = stringResource(R.string.nav_mixes),
                        body = stringResource(R.string.mixes_library_only),
                        hero = true,
                    )

                    else -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        if (state.presets.isNotEmpty()) {
                            MadeForYouSection(state, actions)
                        }
                        GroupTitle(stringResource(R.string.mixes_custom_title))
                        MixGenerator(state, artist, title, actions)
                    }
                }
            }
            state.problem?.let { problem ->
                item {
                    SectionCard(
                        icon = DowntifyIcons.Warning,
                        title = stringResource(
                            when (problem) {
                                MixProblem.EmptySeeds -> R.string.mixes_empty_seeds
                                MixProblem.EmptyResults -> R.string.mixes_empty_results
                                MixProblem.Partial -> R.string.mixes_partial
                                MixProblem.Failed -> R.string.load_error_failed
                            },
                        ),
                    )
                }
            }
            if (state.generating) item { SkeletonList(rows = 4) }
            if (state.saves.isNotEmpty()) {
                item { GroupTitle(stringResource(R.string.mixes_saved)) }
            }
            items(state.saves, key = { it.id }) { mix -> SavedMixCard(mix, actions) }
            val canGenerate = state.supported && !state.libraryOnly && !state.generating
            val hasNoResults = state.songs.isEmpty() && state.saves.isEmpty() && state.problem == null
            if (canGenerate && hasNoResults) {
                item {
                    Spacer(Modifier.height(Spacing.lg))
                    EmptyState(
                        icon = DowntifyIcons.Graphic,
                        title = stringResource(R.string.mixes_empty_title),
                        body = stringResource(R.string.mixes_empty_body),
                    )
                }
            }
            if (state.songs.isNotEmpty() && !state.generating) {
                item {
                    SectionCard {
                        Text(
                            pluralStringResource(
                                R.plurals.mixes_review,
                                state.songs.size - state.excluded.size,
                                state.songs.size - state.excluded.size,
                            ),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        OutlinedTextField(
                            name,
                            actions.onName,
                            label = { Text(stringResource(R.string.mixes_name)) },
                            singleLine = true,
                            enabled = !state.saving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            stringResource(R.string.mixes_fetch_explanation),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            actions.onSave,
                            enabled = !state.saving && name.isNotBlank() &&
                                state.songs.indices.any {
                                    it !in state.excluded
                                } && state.supported && !state.libraryOnly,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.mixes_save_fetch))
                        }
                    }
                }
                itemsIndexed(
                    state.songs,
                    key = { index, song -> "$index-${song.id.ifBlank { song.title }}" },
                ) { index, song ->
                    val checked = index !in state.excluded
                    MediaListItem(
                        title = song.title,
                        subtitle = song.artist,
                        onClick = { if (!state.saving) actions.onToggle(index) },
                        leading = { Artwork(song.coverUrl.ifBlank { null }, null, Modifier.size(48.dp)) },
                        trailing = { Checkbox(checked, onCheckedChange = null, enabled = !state.saving) },
                        modifier = Modifier.semantics { selected = checked },
                    )
                }
            }
        }
    }
}

@Composable
private fun MadeForYouSection(state: MixesUiState, actions: MixesActions) {
    val covers = LocalCoverUrls.current
    val enabled = !state.generating && !state.saving
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupTitle(
            text = stringResource(R.string.mixes_made_for_you),
            modifier = Modifier.weight(1f),
        )
        CircleButton(
            icon = DowntifyIcons.Refresh,
            contentDescription = stringResource(R.string.mixes_refresh_presets),
            onClick = actions.onRefreshPresets,
            enabled = enabled && !state.presetsLoading,
        )
    }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        items(state.presets, key = { it.id }) { preset ->
            val selected = state.activePresetId == preset.id
            SectionCard(
                onClick = if (enabled) {
                    { actions.onGeneratePreset(preset) }
                } else {
                    null
                },
                hero = selected,
                modifier = Modifier.width(176.dp),
            ) {
                Artwork(
                    url = covers.track(preset.coverTrackId, ServerUrls.COVER_MEDIUM),
                    contentDescription = null,
                    placeholderIcon = DowntifyIcons.Graphic,
                    modifier = Modifier.fillMaxWidth().height(128.dp),
                )
                Text(
                    text = preset.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MixGenerator(
    state: MixesUiState,
    artist: String,
    title: String,
    actions: MixesActions,
    modifier: Modifier = Modifier,
) {
    val enabled = !state.generating && !state.saving
    SectionCard(hero = true, modifier = modifier) {
        Text(
            stringResource(R.string.mixes_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.mixes_seed_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChoiceGroup(
            options = MixSeedMode.entries,
            selected = state.mode,
            label = { mode ->
                stringResource(
                    when (mode) {
                        MixSeedMode.Liked -> R.string.mixes_seed_liked
                        MixSeedMode.Library -> R.string.mixes_seed_library
                        MixSeedMode.Song -> R.string.mixes_seed_song
                    },
                )
            },
            onSelect = { if (enabled) actions.onMode(it) },
        )
        if (state.mode == MixSeedMode.Song) {
            OutlinedTextField(
                artist,
                actions.onArtist,
                label = { Text(stringResource(R.string.mixes_artist)) },
                enabled = enabled,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                title,
                actions.onTitle,
                label = { Text(stringResource(R.string.mixes_song)) },
                enabled = enabled,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            stringResource(R.string.mixes_size_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChoiceGroup(
            options = listOf(10, 20, 30),
            selected = state.size,
            label = { count -> "$count" },
            onSelect = { if (enabled) actions.onSize(it) },
        )
        Spacer(Modifier.height(Spacing.xs))
        Button(
            actions.onGenerate,
            enabled = enabled &&
                (state.mode != MixSeedMode.Song || (artist.isNotBlank() && title.isNotBlank())),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Text(stringResource(R.string.mixes_generate))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedMixCard(mix: SavedMix, actions: MixesActions, modifier: Modifier = Modifier) {
    val state = mix.state
    var confirming by rememberSaveable(mix.id) { mutableStateOf(false) }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.mixes_forget)) },
            text = { Text(stringResource(R.string.mixes_forget_hint)) },
            confirmButton = {
                TextButton({
                    confirming = false
                    actions.onForget(mix.id)
                }) {
                    Text(stringResource(R.string.mixes_forget))
                }
            },
            dismissButton = {
                TextButton({ confirming = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    SectionCard(modifier = modifier) {
        Text(state.playlist ?: state.name, style = MaterialTheme.typography.titleMedium)
        Text(pluralStringResource(R.plurals.mixes_progress, state.songs.size, state.added.size, state.songs.size))
        if (!state.complete && state.error == null) {
            LinearProgressIndicator(
                progress = { state.added.size.toFloat() / state.songs.size.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.mixes_waiting))
        }
        if (state.complete) Text(stringResource(R.string.mixes_ready))
        state.error?.let { error ->
            Text(
                stringResource(
                    when (error) {
                        MixSaveError.NameTaken -> R.string.mixes_name_taken
                        MixSaveError.Unsupported -> R.string.mixes_unsupported
                        MixSaveError.Permission -> R.string.mixes_permission
                        MixSaveError.MissingPlaylist -> R.string.mixes_missing_playlist
                        MixSaveError.Download -> R.string.mixes_download_failed
                        MixSaveError.Unavailable -> R.string.mixes_unavailable
                    },
                ),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            state.playlist?.takeIf { state.added.isNotEmpty() || state.complete }?.let { playlist ->
                TextButton({ actions.onOpenPlaylist(playlist) }) { Text(stringResource(R.string.mixes_open)) }
            }
            if (state.error != null && state.error != MixSaveError.NameTaken &&
                state.error != MixSaveError.MissingPlaylist
            ) {
                TextButton({ actions.onRetry(mix.id) }) { Text(stringResource(R.string.action_retry)) }
            }
            TextButton({ if (state.complete) actions.onForget(mix.id) else confirming = true }) {
                Text(stringResource(R.string.mixes_forget))
            }
        }
        if (!state.complete) {
            Text(
                stringResource(R.string.mixes_forget_hint),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@PhonePreviews
@Composable
private fun MixesPreview() {
    DowntifyTheme { MixesScreen(MixesUiState(supported = true), "", "", "", MixesActions()) }
}
