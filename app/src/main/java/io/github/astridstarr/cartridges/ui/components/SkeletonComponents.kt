// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Draw-phase shimmer. The animated offset is only read from [brush] while
 * drawing, so advancing the shimmer invalidates drawing without triggering
 * recomposition.
 */
@Stable
class SkeletonShimmer internal constructor(
    private val baseColor: Color,
    private val highlightColor: Color,
    private val animatedOffset: State<Float>
) {
    internal fun brush(): Brush {
        val offset = animatedOffset.value
        return Brush.linearGradient(
            colors = listOf(baseColor, highlightColor, baseColor),
            start = Offset(offset, 0f),
            end = Offset(offset + 400f, 400f)
        )
    }
}

@Composable
fun rememberSkeletonShimmer(): SkeletonShimmer {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val offset = transition.animateFloat(
        initialValue = -400f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "skeleton_shimmer_offset"
    )
    return remember(base, highlight, transition, offset) {
        SkeletonShimmer(
            baseColor = base,
            highlightColor = highlight,
            animatedOffset = offset
        )
    }
}

@Composable
fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    shimmer: SkeletonShimmer = rememberSkeletonShimmer()
) {
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind { drawRect(brush = shimmer.brush()) }
    )
}

@Composable
fun HomeSkeleton(modifier: Modifier = Modifier) {
    val shimmer = rememberSkeletonShimmer()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        repeat(3) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SkeletonBox(
                        modifier = Modifier
                            .width(132.dp)
                            .height(22.dp),
                        shimmer = shimmer
                    )
                    SkeletonBox(
                        modifier = Modifier
                            .width(64.dp)
                            .height(16.dp),
                        shimmer = shimmer
                    )
                }
                LazyRow(
                    userScrollEnabled = false,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(count = 4) {
                        ElevatedCard(
                            modifier = Modifier.width(140.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column {
                                SkeletonBox(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(188.dp),
                                    shape = RectangleShape,
                                    shimmer = shimmer
                                )
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SkeletonBox(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(14.dp),
                                        shimmer = shimmer
                                    )
                                    SkeletonBox(
                                        modifier = Modifier
                                            .fillMaxWidth(0.7f)
                                            .height(14.dp),
                                        shimmer = shimmer
                                    )
                                    SkeletonBox(
                                        modifier = Modifier
                                            .width(40.dp)
                                            .height(10.dp),
                                        shimmer = shimmer
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchResultCardSkeleton(
    shimmer: SkeletonShimmer,
    modifier: Modifier = Modifier
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            SkeletonBox(
                modifier = Modifier
                    .width(64.dp)
                    .height(88.dp),
                shape = RoundedCornerShape(12.dp),
                shimmer = shimmer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp),
                    shimmer = shimmer
                )
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(12.dp),
                    shimmer = shimmer
                )
                SkeletonBox(
                    modifier = Modifier
                        .width(116.dp)
                        .height(32.dp),
                    shape = RoundedCornerShape(50),
                    shimmer = shimmer
                )
            }
        }
    }
}

@Composable
fun SearchResultsSkeleton(
    count: Int = 6,
    modifier: Modifier = Modifier
) {
    val shimmer = rememberSkeletonShimmer()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = false,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(count = count) {
            SearchResultCardSkeleton(shimmer = shimmer)
        }
    }
}

@Composable
fun LibrarySkeleton(modifier: Modifier = Modifier) {
    val shimmer = rememberSkeletonShimmer()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SkeletonBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(28.dp),
            shimmer = shimmer
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(4) {
                SkeletonBox(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp),
                    shape = RoundedCornerShape(50),
                    shimmer = shimmer
                )
            }
        }
        repeat(5) {
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SkeletonBox(
                        modifier = Modifier
                            .width(64.dp)
                            .height(88.dp),
                        shape = RoundedCornerShape(12.dp),
                        shimmer = shimmer
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp),
                            shimmer = shimmer
                        )
                        SkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth(0.6f)
                                .height(12.dp),
                            shimmer = shimmer
                        )
                        SkeletonBox(
                            modifier = Modifier
                                .width(72.dp)
                                .height(22.dp),
                            shape = RoundedCornerShape(50),
                            shimmer = shimmer
                        )
                    }
                    SkeletonBox(
                        modifier = Modifier.size(24.dp),
                        shape = CircleShape,
                        shimmer = shimmer
                    )
                }
            }
        }
    }
}

@Composable
fun BrowseCardSkeleton(
    shimmer: SkeletonShimmer,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column {
            SkeletonBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f),
                shape = RectangleShape,
                shimmer = shimmer
            )
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp),
                    shimmer = shimmer
                )
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(14.dp),
                    shimmer = shimmer
                )
                SkeletonBox(
                    modifier = Modifier
                        .width(36.dp)
                        .height(10.dp),
                    shimmer = shimmer
                )
            }
        }
    }
}

@Composable
fun BrowseGridSkeleton(
    count: Int = 12,
    modifier: Modifier = Modifier
) {
    val shimmer = rememberSkeletonShimmer()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 112.dp),
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = false,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(
            count = count,
            key = { "browse_grid_skeleton_$it" }
        ) {
            BrowseCardSkeleton(shimmer = shimmer)
        }
    }
}

@Composable
fun DetailMediaSkeleton(
    shimmer: SkeletonShimmer,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SkeletonBox(
                modifier = Modifier
                    .width(120.dp)
                    .height(20.dp),
                shimmer = shimmer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(2) {
                    SkeletonBox(
                        modifier = Modifier
                            .width(232.dp)
                            .height(130.dp),
                        shape = RoundedCornerShape(14.dp),
                        shimmer = shimmer
                    )
                }
            }
        }
    }
}

@Composable
fun DetailSectionSkeleton(
    lines: Int = 3,
    shimmer: SkeletonShimmer,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBox(
                    modifier = Modifier.size(32.dp),
                    shape = CircleShape,
                    shimmer = shimmer
                )
                Spacer(modifier = Modifier.width(10.dp))
                SkeletonBox(
                    modifier = Modifier
                        .width(140.dp)
                        .height(18.dp),
                    shimmer = shimmer
                )
            }
            repeat(lines) { index ->
                SkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth(if (index == lines - 1) 0.65f else 1f)
                        .height(14.dp),
                    shimmer = shimmer
                )
            }
        }
    }
}

@Composable
fun GameDetailFullSkeleton(modifier: Modifier = Modifier) {
    val shimmer = rememberSkeletonShimmer()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = false,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "detail_header_skeleton") {
            Row(modifier = Modifier.fillMaxWidth()) {
                SkeletonBox(
                    modifier = Modifier
                        .width(116.dp)
                        .height(164.dp),
                    shape = RoundedCornerShape(16.dp),
                    shimmer = shimmer
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SkeletonBox(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp),
                        shimmer = shimmer
                    )
                    SkeletonBox(
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .height(14.dp),
                        shimmer = shimmer
                    )
                    SkeletonBox(
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(14.dp),
                        shimmer = shimmer
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(2) {
                            SkeletonBox(
                                modifier = Modifier
                                    .width(64.dp)
                                    .height(20.dp),
                                shape = RoundedCornerShape(50),
                                shimmer = shimmer
                            )
                        }
                    }
                }
            }
        }
        item(key = "detail_media_skeleton") {
            DetailMediaSkeleton(shimmer = shimmer)
        }
        item(key = "detail_section_skeleton_1") {
            DetailSectionSkeleton(lines = 3, shimmer = shimmer)
        }
        item(key = "detail_section_skeleton_2") {
            DetailSectionSkeleton(lines = 3, shimmer = shimmer)
        }
    }
}
