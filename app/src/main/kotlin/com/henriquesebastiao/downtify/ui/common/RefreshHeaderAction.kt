package com.henriquesebastiao.downtify.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.CircleButton
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing

/** Shared header refresh button that swaps to a compact progress indicator while refreshing. */
@Composable
fun RefreshHeaderAction(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (refreshing) {
        CircularProgressIndicator(
            modifier = modifier.padding(end = Spacing.md).size(22.dp),
            strokeWidth = 2.dp,
        )
    } else {
        CircleButton(
            DowntifyIcons.Refresh,
            stringResource(R.string.action_retry),
            onRefresh,
            modifier.padding(end = Spacing.xs),
        )
    }
}
