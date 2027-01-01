package com.henriquesebastiao.downtify.feature.settings

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.data.settings.AppIcon
import com.henriquesebastiao.downtify.core.data.settings.PlayerArtworkStyle
import com.henriquesebastiao.downtify.core.data.settings.ThemeMode
import com.henriquesebastiao.downtify.core.designsystem.component.ChoiceGroup
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.PageHeader
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.AppFont
import com.henriquesebastiao.downtify.ui.common.GroupTitle
import com.henriquesebastiao.downtify.ui.common.GroupedList
import com.henriquesebastiao.downtify.ui.common.GroupedRow
import com.henriquesebastiao.downtify.ui.common.RowAction

@Composable
fun CustomizationRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    CustomizationScreen(
        state = state,
        actions = CustomizationActions(
            onBack = onBack,
            onTheme = viewModel::setTheme,
            onDynamicColor = viewModel::setDynamicColor,
            onAmoled = viewModel::setAmoled,
            onFont = viewModel::setFont,
            onAppIcon = viewModel::setAppIcon,
            onPlayerArtworkStyle = viewModel::setPlayerArtworkStyle,
            onVinylWearEnabled = viewModel::setVinylWearEnabled,
            onFloatingNavBar = viewModel::setFloatingNavBar,
            onOpenLanguage = { openAppLanguageSettings(context) },
        ),
        modifier = modifier,
    )
}

data class CustomizationActions(
    val onBack: () -> Unit = {},
    val onTheme: (ThemeMode) -> Unit = {},
    val onDynamicColor: (Boolean) -> Unit = {},
    val onAmoled: (Boolean) -> Unit = {},
    val onFont: (AppFont) -> Unit = {},
    val onAppIcon: (AppIcon) -> Unit = {},
    val onPlayerArtworkStyle: (PlayerArtworkStyle) -> Unit = {},
    val onVinylWearEnabled: (Boolean) -> Unit = {},
    val onFloatingNavBar: (Boolean) -> Unit = {},
    val onOpenLanguage: () -> Unit = {},
)

private enum class CustomizationDialog {
    Font,
    AppIcon,
    PlayerArtwork,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomizationScreen(
    state: SettingsUiState,
    actions: CustomizationActions,
    modifier: Modifier = Modifier,
) {
    var dialog by rememberSaveable { mutableStateOf<CustomizationDialog?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            PageHeader(
                title = stringResource(R.string.settings_customize),
                onBack = actions.onBack,
                backLabel = stringResource(R.string.action_back),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            GroupTitle(stringResource(R.string.settings_customize_theme_group))
            GroupedList(
                buildList {
                    add(
                        GroupedRow(
                            title = stringResource(R.string.settings_theme),
                            summary = stringResource(R.string.settings_theme_body),
                            icon = DowntifyIcons.DarkMode,
                            action = RowAction.Control {
                                ChoiceGroup(
                                    options = listOf(ThemeMode.System, ThemeMode.Light, ThemeMode.Dark),
                                    selected = state.settings.theme,
                                    label = { stringResource(it.label) },
                                    onSelect = actions.onTheme,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                )
                            },
                        ),
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        add(
                            GroupedRow(
                                title = stringResource(R.string.settings_dynamic_color),
                                summary = stringResource(R.string.settings_dynamic_color_body),
                                icon = DowntifyIcons.Palette,
                                action = RowAction.Toggle(state.settings.dynamicColor, actions.onDynamicColor),
                            ),
                        )
                    }
                    add(
                        GroupedRow(
                            title = stringResource(R.string.settings_amoled),
                            summary = stringResource(R.string.settings_amoled_body),
                            icon = DowntifyIcons.Contrast,
                            action = RowAction.Toggle(state.settings.amoled, actions.onAmoled),
                        ),
                    )
                },
            )

            GroupTitle(stringResource(R.string.settings_customize_typography_group))
            GroupedList(
                listOf(
                    GroupedRow(
                        title = stringResource(R.string.settings_font),
                        summary = stringResource(state.settings.font.label),
                        icon = DowntifyIcons.Font,
                        action = RowAction.Click({ dialog = CustomizationDialog.Font }),
                    ),
                    GroupedRow(
                        title = stringResource(R.string.settings_app_icon),
                        summary = stringResource(state.settings.appIcon.label),
                        icon = DowntifyIcons.Palette,
                        action = RowAction.Click({ dialog = CustomizationDialog.AppIcon }),
                    ),
                ),
            )

            GroupTitle(stringResource(R.string.settings_customize_player_group))
            GroupedList(
                buildList {
                    add(
                        GroupedRow(
                            title = stringResource(R.string.settings_player_artwork),
                            summary = stringResource(
                                when (state.settings.playerArtworkStyle) {
                                    PlayerArtworkStyle.Cover -> R.string.settings_player_artwork_cover
                                    PlayerArtworkStyle.Vinyl -> R.string.settings_player_artwork_vinyl
                                },
                            ),
                            icon = DowntifyIcons.Album,
                            action = RowAction.Click({ dialog = CustomizationDialog.PlayerArtwork }),
                        ),
                    )
                    add(
                        GroupedRow(
                            title = stringResource(R.string.settings_vinyl_wear),
                            summary = stringResource(R.string.settings_vinyl_wear_summary),
                            icon = DowntifyIcons.History,
                            action = RowAction.Toggle(state.settings.vinylWearEnabled, actions.onVinylWearEnabled),
                            enabled = state.settings.playerArtworkStyle == PlayerArtworkStyle.Vinyl,
                        ),
                    )
                    add(
                        GroupedRow(
                            title = stringResource(R.string.settings_floating_nav_bar),
                            summary = stringResource(R.string.settings_floating_nav_bar_body),
                            icon = DowntifyIcons.FloatingBar,
                            action = RowAction.Toggle(state.settings.floatingNavBar, actions.onFloatingNavBar),
                        ),
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(
                            GroupedRow(
                                title = stringResource(R.string.settings_language),
                                summary = stringResource(R.string.settings_language_summary, currentLanguageName()),
                                icon = DowntifyIcons.Language,
                                action = RowAction.Click(actions.onOpenLanguage, DowntifyIcons.OpenInNew),
                            ),
                        )
                    }
                },
            )
            Spacer(Modifier.height(Spacing.xl))
        }
    }

    when (dialog) {
        CustomizationDialog.Font -> ChoiceDialog(
            title = stringResource(R.string.settings_font),
            options = AppFont.entries,
            selected = state.settings.font,
            label = { stringResource(it.label) },
            labelFont = { it.previewFamily },
            onSelect = actions.onFont,
            onDismiss = { dialog = null },
        )

        CustomizationDialog.AppIcon -> AppIconDialog(
            selected = state.settings.appIcon,
            onSelect = {
                actions.onAppIcon(it)
                dialog = null
            },
            onDismiss = { dialog = null },
        )

        CustomizationDialog.PlayerArtwork -> ChoiceDialog(
            title = stringResource(R.string.settings_player_artwork),
            options = PlayerArtworkStyle.entries,
            selected = state.settings.playerArtworkStyle,
            label = {
                stringResource(
                    when (it) {
                        PlayerArtworkStyle.Cover -> R.string.settings_player_artwork_cover
                        PlayerArtworkStyle.Vinyl -> R.string.settings_player_artwork_vinyl
                    },
                )
            },
            onSelect = actions.onPlayerArtworkStyle,
            onDismiss = { dialog = null },
        )

        null -> Unit
    }
}

@PhonePreviews
@Composable
private fun CustomizationPreview() {
    DowntifyTheme {
        CustomizationScreen(state = SettingsUiState(), actions = CustomizationActions())
    }
}
