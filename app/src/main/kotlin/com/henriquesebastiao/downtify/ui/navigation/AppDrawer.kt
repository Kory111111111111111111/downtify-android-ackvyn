package com.henriquesebastiao.downtify.ui.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.henriquesebastiao.downtify.BuildConfig
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyLogo
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.feature.home.ServerStatus

/**
 * The side menu: a modal drawer over the whole shell, swipeable from the left edge on any screen
 * (disabled only while full-screen Now Playing is expanded). Houses live server/sync status at the
 * top, secondary destinations in the middle, and a pinned Settings footer at the bottom.
 */
@Composable
fun AppDrawer(
    drawerState: DrawerState,
    selected: DrawerDestination?,
    onSelect: (DrawerDestination) -> Unit,
    modifier: Modifier = Modifier,
    destinations: List<DrawerDestination> = DrawerDestination.entries,
    statusState: DrawerStatusState = DrawerStatusState(),
    onRefreshSync: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    settingsSelected: Boolean = false,
    gesturesEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    ModalNavigationDrawer(
        drawerContent = {
            AppDrawerSheet(
                drawerState = drawerState,
                selected = selected,
                onSelect = onSelect,
                destinations = destinations,
                statusState = statusState,
                onRefreshSync = onRefreshSync,
                onOpenSettings = onOpenSettings,
                settingsSelected = settingsSelected,
            )
        },
        modifier = modifier,
        drawerState = drawerState,
        gesturesEnabled = gesturesEnabled,
        content = content,
    )
}

@Composable
private fun AppDrawerSheet(
    drawerState: DrawerState,
    selected: DrawerDestination?,
    onSelect: (DrawerDestination) -> Unit,
    destinations: List<DrawerDestination>,
    statusState: DrawerStatusState,
    onRefreshSync: () -> Unit,
    onOpenSettings: () -> Unit,
    settingsSelected: Boolean,
) {
    ModalDrawerSheet(drawerState = drawerState, drawerShape = DowntifyShape.Drawer) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Row(
                Modifier.padding(start = HEADER_INSET, end = Spacing.xl, top = Spacing.xl, bottom = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                DowntifyLogo(size = 40.dp)
                Column {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        stringResource(R.string.settings_app_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (statusState.serverName.isNotBlank()) {
                DrawerSyncCard(
                    statusState = statusState,
                    onRefreshSync = onRefreshSync,
                    modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                )
            }

            Spacer(Modifier.height(Spacing.xs))

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                destinations.forEach { destination ->
                    val isSelected = destination == selected
                    NavigationDrawerItem(
                        label = { Text(stringResource(destination.label)) },
                        selected = isSelected,
                        onClick = { onSelect(destination) },
                        icon = {
                            Icon(
                                painterResource(if (isSelected) destination.selectedIcon else destination.icon),
                                contentDescription = null,
                            )
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    )
                }
            }

            HorizontalDivider(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm))
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.action_settings)) },
                selected = settingsSelected,
                onClick = onOpenSettings,
                icon = {
                    Icon(
                        painterResource(DowntifyIcons.Settings),
                        contentDescription = null,
                    )
                },
                modifier = Modifier
                    .padding(NavigationDrawerItemDefaults.ItemPadding)
                    .padding(bottom = Spacing.md),
            )
        }
    }
}

@Composable
private fun DrawerSyncCard(statusState: DrawerStatusState, onRefreshSync: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (icon, tint, text) = when (statusState.status) {
        ServerStatus.Streaming ->
            Triple(
                DowntifyIcons.Cloud,
                scheme.primary,
                stringResource(R.string.home_streaming_from, statusState.serverName),
            )

        ServerStatus.Syncing ->
            Triple(DowntifyIcons.Refresh, scheme.primary, stringResource(R.string.home_syncing, statusState.serverName))

        ServerStatus.Unreachable ->
            Triple(
                DowntifyIcons.Offline,
                scheme.outline,
                stringResource(R.string.home_unreachable, statusState.serverName),
            )

        ServerStatus.DifferentServer ->
            Triple(DowntifyIcons.Warning, scheme.error, stringResource(R.string.home_different_server))
    }
    Surface(
        shape = DowntifyShape.Section,
        color = scheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = !statusState.syncing, onClick = onRefreshSync),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (statusState.syncing) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = tint)
            } else {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// Lined up with the items' icons: their 12 dp padding plus the item's own 16 dp.
private val HEADER_INSET = 28.dp

@PhonePreviews
@Composable
private fun AppDrawerPreview() {
    DowntifyTheme {
        AppDrawer(
            drawerState = rememberDrawerState(DrawerValue.Open),
            selected = null,
            onSelect = {},
            statusState = DrawerStatusState(serverName = "nas.local", status = ServerStatus.Streaming),
        ) {
            Surface { Box(Modifier.fillMaxSize()) }
        }
    }
}
