package com.henriquesebastiao.downtify.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing

/** Shared M3E-toned shimmer brush for skeleton placeholders. */
@Composable
private fun shimmerBrush(): Brush {
    val scheme = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "skeletonShimmer")
    val progress by transition.animateFloat(
        initialValue = -400f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "skeletonShift",
    )
    return Brush.linearGradient(
        colors = listOf(
            scheme.surfaceContainerHigh,
            scheme.surfaceContainerHighest,
            scheme.surfaceContainerHigh,
        ),
        start = Offset(progress, 0f),
        end = Offset(progress + 400f, 220f),
    )
}

@Composable
private fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = DowntifyShape.Section,
    brush: Brush = shimmerBrush(),
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush),
    )
}

/** Skeleton for list-based screens (Charts tracks, Monitor watches, Stats ranks). */
@Composable
fun SkeletonList(
    rows: Int = 7,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.sm),
) {
    val brush = shimmerBrush()
    Column(
        modifier = modifier.fillMaxSize().padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        repeat(rows) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DowntifyShape.Section)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = Spacing.md, vertical = Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                SkeletonBox(Modifier.size(44.dp), shape = DowntifyShape.Section, brush = brush)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    SkeletonBox(Modifier.fillMaxWidth(0.65f).height(14.dp), shape = CircleShape, brush = brush)
                    SkeletonBox(Modifier.fillMaxWidth(0.42f).height(11.dp), shape = CircleShape, brush = brush)
                }
                SkeletonBox(Modifier.width(34.dp).height(12.dp), shape = CircleShape, brush = brush)
            }
        }
    }
}

/** Skeleton for cover-art grids (Charts albums/artists/playlists, Discover collections). */
@Composable
fun SkeletonCoverGrid(
    rows: Int = 3,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.sm),
) {
    val brush = shimmerBrush()
    Column(
        modifier = modifier.fillMaxSize().padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.fillMaxWidth()) {
                repeat(2) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        SkeletonBox(
                            Modifier.fillMaxWidth().aspectRatio(1f),
                            shape = DowntifyShape.Section,
                            brush = brush,
                        )
                        SkeletonBox(Modifier.fillMaxWidth(0.75f).height(13.dp), shape = CircleShape, brush = brush)
                        SkeletonBox(Modifier.fillMaxWidth(0.48f).height(11.dp), shape = CircleShape, brush = brush)
                    }
                }
            }
        }
    }
}

/** Skeleton for Home shelves during initial load. */
@Composable
fun SkeletonHome(modifier: Modifier = Modifier) {
    val brush = shimmerBrush()
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        repeat(2) { shelf ->
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SkeletonBox(Modifier.width(140.dp).height(18.dp), shape = CircleShape, brush = brush)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    repeat(3) {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            SkeletonBox(
                                Modifier.size(if (shelf == 0) 136.dp else 156.dp),
                                shape = DowntifyShape.Section,
                                brush = brush,
                            )
                            SkeletonBox(
                                Modifier.width(if (shelf == 0) 104.dp else 120.dp).height(12.dp),
                                shape = CircleShape,
                                brush = brush,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Skeleton for Discover artists + shelves while waiting on the server. */
@Composable
fun SkeletonDiscover(modifier: Modifier = Modifier) {
    val brush = shimmerBrush()
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        SkeletonBox(Modifier.width(180.dp).height(20.dp), shape = CircleShape, brush = brush)
        repeat(4) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SkeletonBox(Modifier.size(52.dp), shape = CircleShape, brush = brush)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    SkeletonBox(Modifier.fillMaxWidth(0.55f).height(14.dp), shape = CircleShape, brush = brush)
                    SkeletonBox(Modifier.fillMaxWidth(0.36f).height(11.dp), shape = CircleShape, brush = brush)
                }
            }
        }
        SkeletonBox(Modifier.width(150.dp).height(18.dp), shape = CircleShape, brush = brush)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            repeat(2) {
                SkeletonBox(
                    Modifier.weight(1f).aspectRatio(1f),
                    shape = DowntifyShape.Section,
                    brush = brush,
                )
            }
        }
    }
}
