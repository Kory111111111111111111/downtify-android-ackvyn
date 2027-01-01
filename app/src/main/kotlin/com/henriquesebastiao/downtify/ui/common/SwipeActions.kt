package com.henriquesebastiao.downtify.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import kotlinx.coroutines.launch

/** Visual + behavioral spec for a single swipe direction on a list row. */
data class SwipeSpec(
    @DrawableRes val icon: Int,
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val onSwiped: () -> Unit,
    val resetAfter: Boolean = true,
)

/**
 * Bidirectional swipeable row supporting optional [startToEnd] (swipe right) and [endToStart]
 * (swipe left) actions. Each direction is enabled only when its [SwipeSpec] is non-null.
 *
 * Locks the visual background to the gesture's initial direction until the row settles back to
 * [SwipeToDismissBoxValue.Settled], preventing spring overshoot from strobing between the two
 * directions' colors.
 */
@Composable
fun SwipeableTrackRow(
    startToEnd: SwipeSpec?,
    endToStart: SwipeSpec?,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    content: @Composable RowScope.() -> Unit,
) {
    if (startToEnd == null && endToStart == null) {
        Row(modifier = modifier, content = content)
        return
    }
    val state = rememberSwipeToDismissBoxState(
        positionalThreshold = { totalDistance -> totalDistance * SWIPE_THRESHOLD_FRACTION },
    )
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var lockedDirection by remember { mutableStateOf(SwipeToDismissBoxValue.Settled) }
    var resetting by remember { mutableStateOf(false) }

    LaunchedEffect(state.dismissDirection, state.currentValue, resetting) {
        when {
            resetting -> {
                if (state.currentValue == SwipeToDismissBoxValue.Settled &&
                    state.dismissDirection == SwipeToDismissBoxValue.Settled
                ) {
                    resetting = false
                    lockedDirection = SwipeToDismissBoxValue.Settled
                }
            }

            state.dismissDirection == SwipeToDismissBoxValue.Settled &&
                state.currentValue == SwipeToDismissBoxValue.Settled -> {
                lockedDirection = SwipeToDismissBoxValue.Settled
            }

            lockedDirection == SwipeToDismissBoxValue.Settled &&
                state.dismissDirection != SwipeToDismissBoxValue.Settled -> {
                lockedDirection = state.dismissDirection
            }
        }
    }

    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            val active = when (lockedDirection) {
                SwipeToDismissBoxValue.StartToEnd -> startToEnd
                SwipeToDismissBoxValue.EndToStart -> endToStart
                SwipeToDismissBoxValue.Settled -> null
            }
            if (active != null) {
                val isStart = lockedDirection == SwipeToDismissBoxValue.StartToEnd
                Row(
                    Modifier.fillMaxSize().background(active.containerColor, shape).padding(horizontal = Spacing.xl),
                    horizontalArrangement = if (isStart) Arrangement.Start else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isStart) {
                        Icon(painterResource(active.icon), contentDescription = null, tint = active.contentColor)
                        Text(
                            active.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = active.contentColor,
                            modifier = Modifier.padding(horizontal = Spacing.sm),
                        )
                    } else {
                        Text(
                            active.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = active.contentColor,
                            modifier = Modifier.padding(horizontal = Spacing.sm),
                        )
                        Icon(painterResource(active.icon), contentDescription = null, tint = active.contentColor)
                    }
                }
            }
        },
        enableDismissFromStartToEnd = startToEnd != null && !resetting,
        enableDismissFromEndToStart = endToStart != null && !resetting,
        onDismiss = { value ->
            if (resetting) return@SwipeToDismissBox
            val spec = when (value) {
                SwipeToDismissBoxValue.StartToEnd -> startToEnd
                SwipeToDismissBoxValue.EndToStart -> endToStart
                SwipeToDismissBoxValue.Settled -> null
            }
            if (spec != null) {
                lockedDirection = value
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                spec.onSwiped()
                if (spec.resetAfter) {
                    resetting = true
                    scope.launch {
                        try {
                            state.reset()
                        } finally {
                            resetting = false
                            lockedDirection = SwipeToDismissBoxValue.Settled
                        }
                    }
                }
            }
        },
        modifier = modifier,
        content = content,
    )
}

/**
 * Swipe a song to the right to add it to the queue, as in Spotify. The row
 * springs back once the swipe passes the threshold; nothing is dismissed.
 */
@Composable
fun SwipeToQueue(
    onAddToQueue: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    content: @Composable RowScope.() -> Unit,
) {
    SwipeableTrackRow(
        startToEnd = SwipeSpec(
            icon = DowntifyIcons.AddToQueue,
            label = stringResource(R.string.track_add_to_queue),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            onSwiped = onAddToQueue,
            resetAfter = true,
        ),
        endToStart = null,
        shape = shape,
        modifier = modifier,
        content = content,
    )
}

/** Swipe a queue row to the left to take it out of the queue. */
@Composable
fun SwipeToRemove(
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    content: @Composable RowScope.() -> Unit,
) {
    SwipeableTrackRow(
        startToEnd = null,
        endToStart = if (LocalTrackSwipeActions.current.enabled) {
            SwipeSpec(
                icon = DowntifyIcons.Delete,
                label = stringResource(R.string.player_queue_remove),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                onSwiped = onRemove,
                resetAfter = false,
            )
        } else {
            null
        },
        shape = shape,
        modifier = modifier,
        content = content,
    )
}

// Require a deliberate 40% horizontal drag so diagonal vertical scrolling doesn't trigger swipes.
private const val SWIPE_THRESHOLD_FRACTION = 0.4f
