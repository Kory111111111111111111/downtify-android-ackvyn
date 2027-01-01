package com.henriquesebastiao.downtify.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.BuildConfig
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.data.offline.OfflineLocationChange
import com.henriquesebastiao.downtify.core.data.session.ConnectionState
import com.henriquesebastiao.downtify.core.data.settings.AppIcon
import com.henriquesebastiao.downtify.core.data.settings.CastEngine
import com.henriquesebastiao.downtify.core.data.settings.PlayerArtworkStyle
import com.henriquesebastiao.downtify.core.data.settings.ThemeMode
import com.henriquesebastiao.downtify.core.data.settings.TrackSwipeAction
import com.henriquesebastiao.downtify.core.data.settings.UserSettings
import com.henriquesebastiao.downtify.core.designsystem.component.ChoiceGroup
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyLogo
import com.henriquesebastiao.downtify.core.designsystem.component.PageHeader
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.SectionCard
import com.henriquesebastiao.downtify.core.designsystem.component.Tag
import com.henriquesebastiao.downtify.core.designsystem.component.TagTone
import com.henriquesebastiao.downtify.core.designsystem.theme.DmSans
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyType
import com.henriquesebastiao.downtify.core.designsystem.theme.GoogleSansFlex
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.designsystem.theme.withDataValues
import com.henriquesebastiao.downtify.core.model.AppFont
import com.henriquesebastiao.downtify.core.model.NormalizationLevel
import com.henriquesebastiao.downtify.core.model.OfflinePlanner
import com.henriquesebastiao.downtify.core.model.StreamFormat
import com.henriquesebastiao.downtify.core.model.StreamQuality
import com.henriquesebastiao.downtify.core.model.Transcoding
import com.henriquesebastiao.downtify.core.model.formatBytes
import com.henriquesebastiao.downtify.ui.common.GroupTitle
import com.henriquesebastiao.downtify.ui.common.GroupedList
import com.henriquesebastiao.downtify.ui.common.GroupedRow
import com.henriquesebastiao.downtify.ui.common.RowAction
import com.henriquesebastiao.downtify.ui.common.chooseClientCertificate
import com.henriquesebastiao.downtify.update.ReleaseHistoryState
import com.henriquesebastiao.downtify.update.ReleaseInfo
import com.henriquesebastiao.downtify.update.UpdateState
import java.io.File
import kotlin.math.roundToInt

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenCustomization: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.setOfflineDirectory(it.toString()) }
    }
    var pendingInstallFile by rememberSaveable { mutableStateOf<String?>(null) }
    val installPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val path = pendingInstallFile
        pendingInstallFile = null
        if (path != null && viewModel.canInstallUpdates()) {
            runCatching { context.startActivity(viewModel.installIntent(File(path))) }
        }
    }
    fun installApk(apkFile: File) {
        if (viewModel.canInstallUpdates()) {
            runCatching { context.startActivity(viewModel.installIntent(apkFile)) }
        } else {
            pendingInstallFile = apkFile.absolutePath
            runCatching { installPermLauncher.launch(viewModel.unknownSourcesIntent()) }
        }
    }
    var autoInstallOnReady by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.updateState) {
        val ready = state.updateState as? UpdateState.ReadyToInstall
        if (ready != null && autoInstallOnReady) {
            autoInstallOnReady = false
            installApk(ready.apkFile)
        }
    }
    SettingsScreen(
        state = state,
        actions = SettingsActions(
            onBack = onBack,
            onWifiQuality = viewModel::setWifiQuality,
            onMobileQuality = viewModel::setMobileQuality,
            onNormalizeVolume = viewModel::setNormalizeVolume,
            onNormalizationLevel = viewModel::setNormalizationLevel,
            onTheme = viewModel::setTheme,
            onDynamicColor = viewModel::setDynamicColor,
            onAmoled = viewModel::setAmoled,
            onFont = viewModel::setFont,
            onFloatingNavBar = viewModel::setFloatingNavBar,
            onAppIcon = viewModel::setAppIcon,
            onSwipeGesturesEnabled = viewModel::setSwipeGesturesEnabled,
            onSwipeRightAction = viewModel::setSwipeRightAction,
            onSwipeLeftAction = viewModel::setSwipeLeftAction,
            onPlayerArtworkStyle = viewModel::setPlayerArtworkStyle,
            onVinylWearEnabled = viewModel::setVinylWearEnabled,
            onShowPlaybackDetails = viewModel::setShowPlaybackDetails,
            onShowLyricsControls = viewModel::setShowLyricsControls,
            onOpenAbout = onOpenAbout,
            onOpenCustomization = onOpenCustomization,
            onOpenLanguage = { openAppLanguageSettings(context) },
            onDownloadWifiOnly = viewModel::setDownloadWifiOnly,
            onOfflineLimit = viewModel::setOfflineLimit,
            onChooseOfflineDirectory = { folderPicker.launch(null) },
            onResetOfflineDirectory = { viewModel.setOfflineDirectory(null) },
            onReadAhead = viewModel::setReadAhead,
            onStreamCacheMb = viewModel::setStreamCacheMb,
            onReadAheadMobile = viewModel::setReadAheadMobile,
            onSelectClientCertificate = {
                chooseClientCertificate(
                    context = context,
                    currentAlias = state.clientCertificate,
                    addressOrUrl = state.baseUrl,
                    onSelected = viewModel::setClientCertificate,
                )
            },
            onClearClientCertificate = { viewModel.setClientCertificate(null) },
            onUnpair = viewModel::unpair,
            onOpenWeb = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, state.baseUrl.toUri())) }
            },
            onCheckForUpdates = viewModel::checkForUpdates,
            onLoadReleaseHistory = viewModel::loadReleaseHistory,
            onDownloadUpdate = { release ->
                autoInstallOnReady = true
                viewModel.downloadUpdate(release)
            },
            onInstallUpdate = ::installApk,
            onAutoCheckUpdates = viewModel::setAutoCheckUpdates,
            onCastEngine = viewModel::setCastEngine,
        ),
        modifier = modifier,
    )
}

data class SettingsActions(
    val onBack: () -> Unit = {},
    val onWifiQuality: (StreamQuality) -> Unit = {},
    val onMobileQuality: (StreamQuality) -> Unit = {},
    val onNormalizeVolume: (Boolean) -> Unit = {},
    val onNormalizationLevel: (NormalizationLevel) -> Unit = {},
    val onTheme: (ThemeMode) -> Unit = {},
    val onDynamicColor: (Boolean) -> Unit = {},
    val onAmoled: (Boolean) -> Unit = {},
    val onFont: (AppFont) -> Unit = {},
    val onFloatingNavBar: (Boolean) -> Unit = {},
    val onOpenAbout: () -> Unit = {},
    val onOpenCustomization: () -> Unit = {},
    val onOpenLanguage: () -> Unit = {},
    val onDownloadWifiOnly: (Boolean) -> Unit = {},
    val onOfflineLimit: (Long) -> Unit = {},
    val onChooseOfflineDirectory: () -> Unit = {},
    val onResetOfflineDirectory: () -> Unit = {},
    val onReadAhead: (Int) -> Unit = {},
    val onStreamCacheMb: (Int) -> Unit = {},
    val onReadAheadMobile: (Boolean) -> Unit = {},
    val onSelectClientCertificate: () -> Unit = {},
    val onClearClientCertificate: () -> Unit = {},
    val onUnpair: () -> Unit = {},
    val onOpenWeb: () -> Unit = {},
    val onCheckForUpdates: () -> Unit = {},
    val onLoadReleaseHistory: () -> Unit = {},
    val onDownloadUpdate: (ReleaseInfo) -> Unit = {},
    val onInstallUpdate: (File) -> Unit = {},
    val onAutoCheckUpdates: (Boolean) -> Unit = {},
    val onCastEngine: (CastEngine) -> Unit = {},
    val onAppIcon: (AppIcon) -> Unit = {},
    val onSwipeGesturesEnabled: (Boolean) -> Unit = {},
    val onSwipeRightAction: (TrackSwipeAction) -> Unit = {},
    val onSwipeLeftAction: (TrackSwipeAction) -> Unit = {},
    val onPlayerArtworkStyle: (PlayerArtworkStyle) -> Unit = {},
    val onVinylWearEnabled: (Boolean) -> Unit = {},
    val onShowPlaybackDetails: (Boolean) -> Unit = {},
    val onShowLyricsControls: (Boolean) -> Unit = {},
)

private enum class SettingsDialog {
    StreamingQuality,
    OfflineLimit,
    ReadAhead,
    StreamCache,
    ClientCertificate,
    Unpair,
    UpdateAvailable,
    VersionHistory,
    CastEngine,
    SwipeRight,
    SwipeLeft,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions, modifier: Modifier = Modifier) {
    var dialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    var playbackExpanded by rememberSaveable { mutableStateOf(true) }
    var bufferingExpanded by rememberSaveable { mutableStateOf(false) }
    var downloadsExpanded by rememberSaveable { mutableStateOf(true) }
    var gesturesExpanded by rememberSaveable { mutableStateOf(true) }
    var updatesExpanded by rememberSaveable { mutableStateOf(true) }
    var serverExpanded by rememberSaveable { mutableStateOf(true) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            PageHeader(
                title = stringResource(R.string.settings_title),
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
            ServerCard(state, onChangeServer = { dialog = SettingsDialog.Unpair }, onOpenWeb = actions.onOpenWeb)

            Spacer(Modifier.height(Spacing.sm))
            GroupedList(
                listOf(
                    GroupedRow(
                        title = stringResource(R.string.settings_customize),
                        summary = stringResource(R.string.settings_customize_summary),
                        icon = DowntifyIcons.Palette,
                        action = RowAction.Click(actions.onOpenCustomization, DowntifyIcons.ChevronRight),
                    ),
                ),
            )

            CollapsibleSection(
                title = stringResource(R.string.settings_playback),
                expanded = playbackExpanded,
                onToggle = { playbackExpanded = !playbackExpanded },
            ) {
                GroupedList(playbackRows(state, actions) { dialog = it })
            }

            CollapsibleSection(
                title = stringResource(R.string.settings_buffering),
                expanded = bufferingExpanded,
                onToggle = { bufferingExpanded = !bufferingExpanded },
            ) {
                GroupedList(bufferRows(state, actions) { dialog = it })
            }

            CollapsibleSection(
                title = stringResource(R.string.settings_downloads),
                expanded = downloadsExpanded,
                onToggle = { downloadsExpanded = !downloadsExpanded },
            ) {
                GroupedList(downloadRows(state, actions) { dialog = it })
            }

            CollapsibleSection(
                title = stringResource(R.string.settings_gestures_controls),
                expanded = gesturesExpanded,
                onToggle = { gesturesExpanded = !gesturesExpanded },
            ) {
                GroupedList(gestureRows(state, actions) { dialog = it })
            }

            CollapsibleSection(
                title = stringResource(R.string.settings_updates_and_about),
                expanded = updatesExpanded,
                onToggle = { updatesExpanded = !updatesExpanded },
            ) {
                GroupedList(
                    updateRows(state, actions) { dialog = it } + GroupedRow(
                        title = stringResource(R.string.settings_about_entry),
                        summary = stringResource(R.string.settings_app_version, BuildConfig.VERSION_NAME),
                        summaryValues = listOf(BuildConfig.VERSION_NAME),
                        icon = DowntifyIcons.Info,
                        action = RowAction.Click(actions.onOpenAbout, DowntifyIcons.ChevronRight),
                    ),
                )
            }

            CollapsibleSection(
                title = stringResource(R.string.settings_server),
                expanded = serverExpanded,
                onToggle = { serverExpanded = !serverExpanded },
            ) {
                GroupedList(
                    listOf(
                        GroupedRow(
                            title = stringResource(R.string.settings_client_certificate),
                            summary =
                                state.clientCertificate ?: stringResource(R.string.settings_client_certificate_none),
                            summaryValues = listOfNotNull(state.clientCertificate),
                            icon = DowntifyIcons.Terms,
                            action = RowAction.Click({
                                if (state.clientCertificate != null) {
                                    dialog = SettingsDialog.ClientCertificate
                                } else {
                                    actions.onSelectClientCertificate()
                                }
                            }),
                        ),
                        GroupedRow(
                            title = stringResource(R.string.settings_unpair),
                            summary = stringResource(R.string.settings_unpair_body),
                            icon = DowntifyIcons.Unpair,
                            destructive = true,
                            action = RowAction.Click({ dialog = SettingsDialog.Unpair }),
                        ),
                    ),
                )
            }
            Spacer(Modifier.height(Spacing.xl))
        }
    }

    when (dialog) {
        SettingsDialog.StreamingQuality -> StreamingQualityDialog(
            options = state.qualityOptions,
            wifiQuality = state.settings.wifiQuality,
            mobileQuality = state.settings.mobileQuality,
            transcodingAvailable = state.transcoding.available,
            onWifiQuality = actions.onWifiQuality,
            onMobileQuality = actions.onMobileQuality,
            onDismiss = { dialog = null },
        )

        SettingsDialog.SwipeRight -> ChoiceDialog(
            title = stringResource(R.string.settings_swipe_right),
            options = TrackSwipeAction.entries,
            selected = state.settings.swipeRightAction,
            label = { stringResource(it.label) },
            onSelect = actions.onSwipeRightAction,
            onDismiss = { dialog = null },
        )

        SettingsDialog.SwipeLeft -> ChoiceDialog(
            title = stringResource(R.string.settings_swipe_left),
            options = TrackSwipeAction.entries,
            selected = state.settings.swipeLeftAction,
            label = { stringResource(it.label) },
            onSelect = actions.onSwipeLeftAction,
            onDismiss = { dialog = null },
        )

        SettingsDialog.OfflineLimit -> ChoiceDialog(
            title = stringResource(R.string.settings_offline_limit),
            options = UserSettings.OFFLINE_LIMITS,
            selected = state.settings.offlineLimitBytes,
            label = { limitLabel(it) },
            values = { if (it == OfflinePlanner.UNLIMITED) emptyList() else listOf(limitLabel(it)) },
            onSelect = actions.onOfflineLimit,
            onDismiss = { dialog = null },
        )

        SettingsDialog.ReadAhead -> ChoiceDialog(
            title = stringResource(R.string.settings_read_ahead),
            options = listOf(0, 1, 2, 3, 4, 5),
            selected = state.settings.readAhead.tracks,
            label = { readAheadLabel(it) },
            onSelect = actions.onReadAhead,
            onDismiss = { dialog = null },
        )

        SettingsDialog.UpdateAvailable -> {
            val release = (state.updateState as? UpdateState.Available)?.release
            if (release != null) {
                UpdateAvailableDialog(
                    release = release,
                    onDownload = {
                        dialog = null
                        actions.onDownloadUpdate(release)
                    },
                    onDismiss = { dialog = null },
                )
            }
        }

        SettingsDialog.VersionHistory -> VersionHistoryDialog(
            history = state.releaseHistory,
            onRetry = actions.onLoadReleaseHistory,
            onDismiss = { dialog = null },
        )

        SettingsDialog.CastEngine -> ChoiceDialog(
            title = stringResource(R.string.settings_cast_engine),
            options = CastEngine.entries,
            selected = state.settings.castEngine,
            label = {
                stringResource(
                    when (it) {
                        CastEngine.Auto -> R.string.settings_cast_engine_auto
                        CastEngine.Native -> R.string.settings_cast_engine_native
                    },
                )
            },
            onSelect = actions.onCastEngine,
            onDismiss = { dialog = null },
        )

        SettingsDialog.StreamCache -> CacheLimitDialog(
            state.settings.readAhead.cacheMb,
            actions.onStreamCacheMb,
            onDismiss = { dialog = null },
        )

        SettingsDialog.ClientCertificate -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(painterResource(DowntifyIcons.Terms), contentDescription = null) },
            title = { Text(stringResource(R.string.settings_client_certificate)) },
            text = {
                Text(stringResource(R.string.settings_client_certificate_active, state.clientCertificate.orEmpty()))
            },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    actions.onSelectClientCertificate()
                }) { Text(stringResource(R.string.settings_client_certificate_change)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    dialog = null
                    actions.onClearClientCertificate()
                }) { Text(stringResource(R.string.settings_client_certificate_remove)) }
            },
        )

        SettingsDialog.Unpair -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(painterResource(DowntifyIcons.Unpair), contentDescription = null) },
            title = { Text(stringResource(R.string.settings_unpair_title)) },
            text = { Text(stringResource(R.string.settings_unpair_message)) },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    actions.onUnpair()
                }) { Text(stringResource(R.string.settings_unpair_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )

        null -> Unit
    }
}

/**
 * The paired server, the screen's one hero card: its name, its address in the data style, and its
 * state as tags (color, icon and words) that wrap between each other, never inside one.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ServerCard(state: SettingsUiState, onChangeServer: () -> Unit, onOpenWeb: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    SectionCard(
        hero = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DowntifyLogo(size = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    state.serverName,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    state.address,
                    style = DowntifyType.dataMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            ConnectionTag(state.connection)
            if (state.version.isNotBlank()) {
                Tag(stringResource(R.string.settings_server_version, state.version))
            }
        }
        if (state.username.isNotBlank()) {
            Text(
                stringResource(R.string.settings_signed_in_as, state.username),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }
        // Stacked: the labels are long in some languages and would wrap inside a half-width button.
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            OutlinedButton(
                onClick = onChangeServer,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.settings_change_server))
            }
            OutlinedButton(
                onClick = onOpenWeb,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(
                    painterResource(DowntifyIcons.OpenInNew),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.settings_open_web))
            }
        }
    }
}

@Composable
private fun ConnectionTag(connection: ConnectionState) {
    when (connection) {
        ConnectionState.Connected ->
            Tag(stringResource(R.string.settings_connected), icon = DowntifyIcons.CheckCircle, tone = TagTone.Primary)

        ConnectionState.Unknown ->
            Tag(stringResource(R.string.settings_checking), icon = DowntifyIcons.Refresh)

        ConnectionState.Unreachable ->
            Tag(stringResource(R.string.settings_unreachable), icon = DowntifyIcons.Offline)

        ConnectionState.DifferentServer ->
            Tag(stringResource(R.string.settings_different_server), icon = DowntifyIcons.Warning, tone = TagTone.Error)
    }
}

@Composable
private fun playbackRows(
    state: SettingsUiState,
    actions: SettingsActions,
    open: (SettingsDialog) -> Unit,
): List<GroupedRow> {
    val wifiLabel = qualityLabel(state.settings.wifiQuality)
    val mobileLabel = if (state.transcoding.available) {
        qualityLabel(state.settings.mobileQuality)
    } else {
        stringResource(R.string.settings_quality_original)
    }
    return listOfNotNull(
        GroupedRow(
            title = stringResource(R.string.settings_streaming_quality),
            summary = stringResource(R.string.settings_streaming_quality_summary, wifiLabel, mobileLabel),
            summaryValues = listOf(wifiLabel, mobileLabel),
            icon = DowntifyIcons.Wifi,
            action = RowAction.Click({ open(SettingsDialog.StreamingQuality) }),
        ),
        GroupedRow(
            title = stringResource(R.string.settings_normalize_volume),
            summary = stringResource(R.string.settings_normalize_volume_hint),
            icon = DowntifyIcons.Graphic,
            action = RowAction.Toggle(state.settings.normalizeVolume, actions.onNormalizeVolume),
        ),
        if (state.settings.normalizeVolume) {
            GroupedRow(
                title = stringResource(R.string.settings_normalization_level),
                summary = stringResource(R.string.settings_normalization_level_hint),
                action = RowAction.Control {
                    ChoiceGroup(
                        options = NormalizationLevel.entries,
                        selected = state.settings.normalizationLevel,
                        label = { level ->
                            stringResource(
                                when (level) {
                                    NormalizationLevel.Normal -> R.string.settings_normalization_normal
                                    NormalizationLevel.Louder -> R.string.settings_normalization_louder
                                    NormalizationLevel.Maximum -> R.string.settings_normalization_maximum
                                },
                            )
                        },
                        onSelect = actions.onNormalizationLevel,
                    )
                },
            )
        } else {
            null
        },
        GroupedRow(
            title = stringResource(R.string.settings_show_playback_details),
            summary = stringResource(R.string.settings_show_playback_details_summary),
            icon = DowntifyIcons.Info,
            action = RowAction.Toggle(state.settings.showPlaybackDetails, actions.onShowPlaybackDetails),
        ),
        GroupedRow(
            title = stringResource(R.string.settings_show_lyrics_controls),
            summary = stringResource(R.string.settings_show_lyrics_controls_summary),
            icon = DowntifyIcons.Lyrics,
            action = RowAction.Toggle(state.settings.showLyricsControls, actions.onShowLyricsControls),
        ),
        GroupedRow(
            title = stringResource(R.string.settings_cast_engine),
            summary = stringResource(
                when (state.settings.castEngine) {
                    CastEngine.Auto -> R.string.settings_cast_engine_auto_summary
                    CastEngine.Native -> R.string.settings_cast_engine_native_summary
                },
            ),
            icon = DowntifyIcons.Cast,
            action = RowAction.Click({ open(SettingsDialog.CastEngine) }),
        ),
    )
}

@Composable
private fun downloadRows(
    state: SettingsUiState,
    actions: SettingsActions,
    open: (SettingsDialog) -> Unit,
): List<GroupedRow> {
    val moving = state.locationChange is OfflineLocationChange.Moving
    val directorySummary = when (state.locationChange) {
        OfflineLocationChange.Moving -> stringResource(R.string.settings_offline_directory_moving)
        is OfflineLocationChange.Failed -> stringResource(R.string.settings_offline_directory_error)
        OfflineLocationChange.Idle -> state.offlineDirectory
    }
    return listOfNotNull(
        GroupedRow(
            title = stringResource(R.string.settings_download_wifi_only),
            summary = stringResource(R.string.settings_download_wifi_only_body),
            icon = DowntifyIcons.Downloads,
            action = RowAction.Toggle(state.settings.downloadWifiOnly, actions.onDownloadWifiOnly),
        ),
        GroupedRow(
            title = stringResource(R.string.settings_offline_directory),
            summary = directorySummary,
            summaryValues = listOfNotNull(
                state.offlineDirectory.takeIf { state.locationChange is OfflineLocationChange.Idle },
            ),
            icon = DowntifyIcons.Storage,
            enabled = !moving,
            action = RowAction.Click(actions.onChooseOfflineDirectory, DowntifyIcons.ChevronRight),
        ),
        if (state.settings.offlineDirectoryUri != null) {
            GroupedRow(
                title = stringResource(R.string.settings_offline_directory_reset),
                icon = DowntifyIcons.Downloads,
                enabled = !moving,
                action = RowAction.Click(actions.onResetOfflineDirectory),
            )
        } else {
            null
        },
        GroupedRow(
            title = stringResource(R.string.settings_offline_limit),
            summary = stringResource(
                R.string.settings_offline_limit_summary,
                limitLabel(state.settings.offlineLimitBytes),
                formatBytes(state.offlineUsedBytes),
            ),
            summaryValues = listOfNotNull(
                limitLabel(state.settings.offlineLimitBytes).takeIf {
                    state.settings.offlineLimitBytes != OfflinePlanner.UNLIMITED
                },
                formatBytes(state.offlineUsedBytes),
            ),
            icon = DowntifyIcons.Storage,
            action = RowAction.Click({ open(SettingsDialog.OfflineLimit) }),
        ),
    )
}

@Composable
private fun bufferRows(
    state: SettingsUiState,
    actions: SettingsActions,
    open: (SettingsDialog) -> Unit,
): List<GroupedRow> = listOf(
    GroupedRow(
        title = stringResource(R.string.settings_read_ahead),
        summary = readAheadLabel(state.settings.readAhead.tracks),
        icon = DowntifyIcons.Downloads,
        action = RowAction.Click({ open(SettingsDialog.ReadAhead) }),
    ),
    GroupedRow(
        title = stringResource(R.string.settings_stream_cache),
        summary = stringResource(R.string.settings_stream_cache_size, state.settings.readAhead.cacheMb),
        summaryValues = listOf(stringResource(R.string.settings_stream_cache_size, state.settings.readAhead.cacheMb)),
        icon = DowntifyIcons.Storage,
        action = RowAction.Click({ open(SettingsDialog.StreamCache) }),
    ),
    GroupedRow(
        title = stringResource(R.string.settings_read_ahead_mobile),
        summary = stringResource(R.string.settings_read_ahead_mobile_body),
        icon = DowntifyIcons.Cellular,
        enabled = state.settings.readAhead.tracks > 0,
        action = RowAction.Toggle(state.settings.readAhead.mobile, actions.onReadAheadMobile),
    ),
)

/** The cache size on a stepped slider (10 to 200 MB), the value over it; nothing is saved until Apply. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CacheLimitDialog(current: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val sliderState = rememberSliderState(
        value = ((current - 10f) / 190f).coerceIn(0f, 1f),
        steps = 18,
    )
    val selectedMb = (10f + sliderState.value * 190f).roundToInt()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_stream_cache)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                Text(stringResource(R.string.settings_stream_cache_body))
                Tag(
                    stringResource(R.string.settings_stream_cache_size, selectedMb),
                    tone = TagTone.Secondary,
                )
                Slider(state = sliderState, onValueChange = { sliderState.value = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSelect(selectedMb)
                onDismiss()
            }) {
                Text(stringResource(R.string.settings_cache_apply))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CollapsibleSection(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "section-chevron",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = Spacing.screen + Spacing.md, end = Spacing.screen, top = Spacing.xl, bottom = Spacing.sm),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        Icon(
            painterResource(DowntifyIcons.Collapse),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(20.dp)
                .rotate(rotation),
        )
    }
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
            fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
            fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
    ) {
        content()
    }
}

@Composable
private fun gestureRows(
    state: SettingsUiState,
    actions: SettingsActions,
    open: (SettingsDialog) -> Unit,
): List<GroupedRow> = listOf(
    GroupedRow(
        title = stringResource(R.string.settings_swipe_gestures),
        summary = stringResource(R.string.settings_swipe_gestures_body),
        icon = DowntifyIcons.AddToQueue,
        action = RowAction.Toggle(state.settings.swipeGesturesEnabled, actions.onSwipeGesturesEnabled),
    ),
    GroupedRow(
        title = stringResource(R.string.settings_swipe_right),
        summary = stringResource(state.settings.swipeRightAction.label),
        icon = DowntifyIcons.AddToQueue,
        action = RowAction.Click({ open(SettingsDialog.SwipeRight) }),
        enabled = state.settings.swipeGesturesEnabled,
    ),
    GroupedRow(
        title = stringResource(R.string.settings_swipe_left),
        summary = stringResource(state.settings.swipeLeftAction.label),
        icon = DowntifyIcons.Favorite,
        action = RowAction.Click({ open(SettingsDialog.SwipeLeft) }),
        enabled = state.settings.swipeGesturesEnabled,
    ),
)

@Composable
private fun StreamingQualityDialog(
    options: List<StreamQuality>,
    wifiQuality: StreamQuality,
    mobileQuality: StreamQuality,
    transcodingAvailable: Boolean,
    onWifiQuality: (StreamQuality) -> Unit,
    onMobileQuality: (StreamQuality) -> Unit,
    onDismiss: () -> Unit,
) {
    var editingMobile by rememberSaveable { mutableStateOf(false) }
    val selected = if (editingMobile) mobileQuality else wifiQuality
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_streaming_quality)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                ChoiceGroup(
                    options = listOf(false, true),
                    selected = editingMobile,
                    label = { mobile ->
                        stringResource(
                            if (mobile) {
                                R.string.settings_streaming_quality_mobile_tab
                            } else {
                                R.string.settings_streaming_quality_wifi_tab
                            },
                        )
                    },
                    onSelect = { editingMobile = it },
                )
                if (editingMobile && !transcodingAvailable) {
                    Text(
                        stringResource(R.string.settings_quality_no_transcoding),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        Modifier
                            .heightIn(max = 360.dp)
                            .selectableGroup()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        options.forEach { option ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(selected = option == selected, role = Role.RadioButton) {
                                        if (editingMobile) onMobileQuality(option) else onWifiQuality(option)
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = Spacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                            ) {
                                RadioButton(selected = option == selected, onClick = null)
                                Text(
                                    withDataValues(qualityLabel(option), qualityValues(option)),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}

/** The name of the language the app shows now, in that language. */
@Composable
internal fun currentLanguageName(): String {
    val locale = LocalLocale.current.platformLocale
    return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
}

/** Android 13+ keeps a language per app; its screen is where the user picks it. */
internal fun openAppLanguageSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Composable
internal fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    values: @Composable (T) -> List<String> = { emptyList() },
    labelFont: (T) -> FontFamily? = { null },
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                options.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = option == selected, role = Role.RadioButton) {
                                onSelect(option)
                                onDismiss()
                            }
                            .heightIn(min = 48.dp)
                            .padding(vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Text(
                            withDataValues(label(option), values(option)),
                            style = MaterialTheme.typography.bodyLarge,
                            fontFamily = labelFont(option),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun qualityLabel(quality: StreamQuality): String = if (quality.isOriginal) {
    stringResource(R.string.settings_quality_original)
} else {
    stringResource(R.string.settings_quality_label, quality.format.displayName, quality.bitrate)
}

/** A transcoded quality's format and bitrate, in tabular figures; the " · " between them isn't. */
@Composable
private fun qualityValues(quality: StreamQuality): List<String> =
    if (quality.isOriginal) emptyList() else qualityLabel(quality).split(" · ")

@Composable
private fun readAheadLabel(tracks: Int): String = if (tracks == 0) {
    stringResource(R.string.settings_read_ahead_off)
} else {
    stringResource(R.string.settings_read_ahead_count, tracks)
}

private val StreamFormat.displayName: String
    get() = when (this) {
        StreamFormat.Original -> "Original"
        StreamFormat.Opus -> "Opus"
        StreamFormat.Aac -> "AAC"
        StreamFormat.Mp3 -> "MP3"
    }

internal val AppFont.label: Int
    get() = when (this) {
        AppFont.Downtify -> R.string.settings_font_downtify
        AppFont.System -> R.string.settings_font_system
        AppFont.GoogleSansFlex -> R.string.settings_font_google_sans_flex
    }

/** Each option in its own typeface, so the list is its own preview. */
internal val AppFont.previewFamily: FontFamily
    get() = when (this) {
        AppFont.Downtify -> DmSans
        AppFont.System -> FontFamily.Default
        AppFont.GoogleSansFlex -> GoogleSansFlex
    }

internal val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.System -> R.string.settings_theme_system
        ThemeMode.Dark -> R.string.settings_theme_dark
        ThemeMode.Light -> R.string.settings_theme_light
    }

@Composable
private fun updateRows(
    state: SettingsUiState,
    actions: SettingsActions,
    openDialog: (SettingsDialog) -> Unit,
): List<GroupedRow> {
    val update = state.updateState
    val spec = when (update) {
        UpdateState.Idle -> UpdateRowSpec(
            title = stringResource(R.string.settings_update_check),
            summary = stringResource(R.string.settings_app_version, BuildConfig.VERSION_NAME),
            values = listOf(BuildConfig.VERSION_NAME),
            icon = DowntifyIcons.Refresh,
            onClick = actions.onCheckForUpdates,
        )

        UpdateState.Checking -> UpdateRowSpec(
            title = stringResource(R.string.settings_update_check),
            summary = stringResource(R.string.settings_update_checking),
            values = emptyList(),
            icon = DowntifyIcons.Refresh,
            onClick = {},
        )

        is UpdateState.UpToDate -> UpdateRowSpec(
            title = stringResource(R.string.settings_update_up_to_date),
            summary = stringResource(R.string.settings_app_version, update.currentVersion),
            values = listOf(update.currentVersion),
            icon = DowntifyIcons.CheckCircle,
            onClick = actions.onCheckForUpdates,
        )

        is UpdateState.Available -> UpdateRowSpec(
            title = stringResource(R.string.settings_update_available, update.release.version),
            summary = stringResource(R.string.settings_update_available_summary),
            values = listOf(update.release.version),
            icon = DowntifyIcons.Downloads,
            onClick = { openDialog(SettingsDialog.UpdateAvailable) },
        )

        is UpdateState.Downloading -> {
            val pct = if (update.progress >= 0f) "${(update.progress * 100).roundToInt()}%" else ""
            UpdateRowSpec(
                title = stringResource(R.string.settings_update_downloading, update.release.version),
                summary = if (pct.isNotEmpty()) pct else stringResource(R.string.settings_update_checking),
                values = listOfNotNull(pct.takeIf { it.isNotEmpty() }),
                icon = DowntifyIcons.Downloads,
                onClick = {},
            )
        }

        is UpdateState.ReadyToInstall -> UpdateRowSpec(
            title = stringResource(R.string.settings_update_install, update.release.version),
            summary = stringResource(R.string.settings_update_ready_summary),
            values = listOf(update.release.version),
            icon = DowntifyIcons.DownloadsFilled,
            onClick = { actions.onInstallUpdate(update.apkFile) },
        )

        is UpdateState.Error -> UpdateRowSpec(
            title = stringResource(R.string.settings_update_check),
            summary = stringResource(R.string.settings_update_error),
            values = emptyList(),
            icon = DowntifyIcons.Warning,
            onClick = actions.onCheckForUpdates,
        )
    }

    return listOf(
        GroupedRow(
            title = spec.title,
            summary = spec.summary,
            summaryValues = spec.values,
            icon = spec.icon,
            enabled = update !is UpdateState.Checking && update !is UpdateState.Downloading,
            action = RowAction.Click(spec.onClick),
        ),
        GroupedRow(
            title = stringResource(R.string.settings_update_auto),
            summary = stringResource(R.string.settings_update_auto_summary),
            icon = DowntifyIcons.Refresh,
            action = RowAction.Toggle(state.settings.autoCheckUpdates, actions.onAutoCheckUpdates),
        ),
        GroupedRow(
            title = stringResource(R.string.settings_version_history),
            summary = stringResource(R.string.settings_version_history_summary),
            icon = DowntifyIcons.History,
            action = RowAction.Click({
                actions.onLoadReleaseHistory()
                openDialog(SettingsDialog.VersionHistory)
            }),
        ),
    )
}

private data class UpdateRowSpec(
    val title: String,
    val summary: String,
    val values: List<String>,
    val icon: Int,
    val onClick: () -> Unit,
)

@Composable
private fun UpdateAvailableDialog(release: ReleaseInfo, onDownload: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f),
        title = { Text(stringResource(R.string.settings_update_dialog_title, release.version)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (release.apkSizeBytes > 0) {
                    Text(
                        withDataValues(
                            stringResource(R.string.settings_update_size, formatBytes(release.apkSizeBytes)),
                            listOf(formatBytes(release.apkSizeBytes)),
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val rawNotes = release.releaseNotes.ifBlank { stringResource(R.string.settings_update_no_notes) }
                Text(
                    renderMarkdownNotes(
                        raw = rawNotes,
                        codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest,
                        headingColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDownload, enabled = release.apkUrl != null) {
                Text(stringResource(R.string.settings_update_download_install))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun VersionHistoryDialog(history: ReleaseHistoryState, onRetry: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f),
        title = { Text(stringResource(R.string.settings_version_history)) },
        text = {
            when (history) {
                ReleaseHistoryState.Idle,
                ReleaseHistoryState.Loading,
                -> Box(
                    Modifier.fillMaxWidth().padding(vertical = Spacing.xl),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.settings_update_checking),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ReleaseHistoryState.Error -> Column(
                    Modifier.fillMaxWidth().padding(vertical = Spacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text(
                        stringResource(R.string.settings_version_history_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.action_retry))
                    }
                }

                is ReleaseHistoryState.Loaded -> {
                    if (history.releases.isEmpty()) {
                        Text(
                            stringResource(R.string.settings_update_no_notes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            history.releases.forEachIndexed { index, release ->
                                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    Text(
                                        release.tagName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    val rawNotes = release.releaseNotes.ifBlank {
                                        stringResource(R.string.settings_update_no_notes)
                                    }
                                    Text(
                                        renderMarkdownNotes(
                                            raw = rawNotes,
                                            codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            headingColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (index < history.releases.lastIndex) {
                                    androidx.compose.material3.HorizontalDivider()
                                }
                            }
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

@PhonePreviews
@Composable
private fun SettingsPreview() {
    DowntifyTheme {
        val transcoding = Transcoding(true, listOf("aac", "mp3", "opus"), listOf(96, 128, 160, 192, 256, 320))
        SettingsScreen(
            state = SettingsUiState(
                serverName = "nas.local",
                username = "admin",
                address = "192.168.1.20:8000",
                version = "3.2.0",
                apiVersion = 1,
                connection = ConnectionState.Connected,
                transcoding = transcoding,
                qualityOptions = SettingsViewModel.qualityOptions(transcoding),
            ),
            actions = SettingsActions(),
        )
    }
}

/** Lightweight, dependency-free Markdown renderer for GitHub Release patch notes. */
private fun renderMarkdownNotes(raw: String, codeBackground: Color, headingColor: Color): AnnotatedString =
    buildAnnotatedString {
        val lines = raw.replace("\r\n", "\n").trimEnd().split('\n')
        lines.forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trimStart()
            val indentLevel = (rawLine.length - trimmed.length) / 2
            when {
                trimmed == "---" || trimmed == "***" -> {
                    append("──────────")
                }

                trimmed.startsWith("### ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = headingColor)) {
                        appendInlineMarkdown(trimmed.removePrefix("### ").trim(), codeBackground)
                    }
                }

                trimmed.startsWith("## ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = headingColor)) {
                        appendInlineMarkdown(trimmed.removePrefix("## ").trim(), codeBackground)
                    }
                }

                trimmed.startsWith("# ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = headingColor)) {
                        appendInlineMarkdown(trimmed.removePrefix("# ").trim(), codeBackground)
                    }
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    val prefix = "  ".repeat(indentLevel.coerceAtMost(3)) + "• "
                    append(prefix)
                    appendInlineMarkdown(trimmed.drop(2).trim(), codeBackground)
                }

                else -> appendInlineMarkdown(rawLine, codeBackground)
            }
            if (index < lines.lastIndex) append('\n')
        }
    }

private fun AnnotatedString.Builder.appendInlineMarkdown(text: String, codeBackground: Color) {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInlineMarkdown(text.substring(i + 2, end), codeBackground)
                    }
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }

            text[i] == '*' && (i + 1 >= text.length || text[i + 1] != ' ') -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        appendInlineMarkdown(text.substring(i + 1, end), codeBackground)
                    }
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }

            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }

            text[i] == '[' -> {
                i = appendMarkdownLink(text, i)
            }

            else -> {
                append(text[i])
                i++
            }
        }
    }
}

private fun AnnotatedString.Builder.appendMarkdownLink(text: String, start: Int): Int {
    val labelEnd = text.indexOf("](", start + 1)
    val urlEnd = if (labelEnd > start) text.indexOf(')', labelEnd + 2) else -1
    return if (labelEnd > start && urlEnd > labelEnd) {
        append(text.substring(start + 1, labelEnd))
        urlEnd + 1
    } else {
        append(text[start])
        start + 1
    }
}

@Composable
private fun limitLabel(bytes: Long): String = if (bytes == OfflinePlanner.UNLIMITED) {
    stringResource(R.string.settings_offline_limit_none)
} else {
    formatBytes(bytes)
}

internal val AppIcon.label: Int
    get() = when (this) {
        AppIcon.Classic -> R.string.settings_app_icon_classic
        AppIcon.Pulse -> R.string.settings_app_icon_pulse
        AppIcon.Vinyl -> R.string.settings_app_icon_vinyl
        AppIcon.Ackvyn -> R.string.settings_app_icon_ackvyn
        AppIcon.Wavfin -> R.string.settings_app_icon_wavfin
    }

private val TrackSwipeAction.label: Int
    get() = when (this) {
        TrackSwipeAction.None -> R.string.settings_swipe_none
        TrackSwipeAction.AddToQueue -> R.string.track_add_to_queue
        TrackSwipeAction.ToggleLike -> R.string.settings_swipe_like
        TrackSwipeAction.FindSimilar -> R.string.similar_find
        TrackSwipeAction.GoToArtist -> R.string.track_go_to_artist
        TrackSwipeAction.GoToAlbum -> R.string.track_go_to_album
    }

private val AppIcon.previewBackground: Color
    get() = when (this) {
        AppIcon.Classic -> Color(0xFF1AD05C)
        AppIcon.Pulse -> Color(0xFF1AD05C)
        AppIcon.Vinyl -> Color(0xFF04140A)
        AppIcon.Ackvyn -> Color(0xFF0D100F)
        AppIcon.Wavfin -> Color(0xFF0C1A22)
    }

private val AppIcon.previewForeground: Int
    get() = when (this) {
        AppIcon.Classic -> R.drawable.ic_launcher_foreground
        AppIcon.Pulse -> R.drawable.ic_launcher_pulse_foreground
        AppIcon.Vinyl -> R.drawable.ic_launcher_vinyl_foreground
        AppIcon.Ackvyn -> R.drawable.ic_launcher_ackvyn_mark
        AppIcon.Wavfin -> R.drawable.ic_launcher_wavfin_foreground
    }

@Composable
internal fun AppIconDialog(selected: AppIcon, onSelect: (AppIcon) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_app_icon)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    stringResource(R.string.settings_app_icon_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Spacing.xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                ) {
                    AppIcon.entries.forEach { icon ->
                        val isSelected = icon == selected
                        val shape = MaterialTheme.shapes.large
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            modifier = Modifier
                                .clip(shape)
                                .selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { onSelect(icon) },
                                )
                                .padding(Spacing.xs),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(shape)
                                    .background(icon.previewBackground)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape)
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                Image(
                                    painter = painterResource(icon.previewForeground),
                                    contentDescription = stringResource(icon.label),
                                    modifier = Modifier.size(64.dp),
                                )
                            }
                            Text(
                                stringResource(icon.label),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}
