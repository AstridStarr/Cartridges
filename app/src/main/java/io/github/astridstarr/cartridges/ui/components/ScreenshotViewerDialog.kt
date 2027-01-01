// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import io.github.astridstarr.cartridges.ui.theme.MotionDuration

private const val MIN_SCREENSHOT_SCALE = 1f
private const val MAX_SCREENSHOT_SCALE = 4f
private const val DOUBLE_TAP_SCREENSHOT_SCALE = 2.5f
private const val SCREENSHOT_SCALE_EPSILON = 1.01f

/**
 * Full-screen swipeable screenshot viewer with a close button, page counter,
 * pinch-to-zoom, pan, and double-tap zoom.
 */
@Composable
fun ScreenshotViewerDialog(
    screenshots: List<String>,
    initialIndex: Int,
    gameTitle: String,
    onDismiss: () -> Unit
) {
    if (screenshots.isEmpty()) return
    val haptics = LocalAppHaptics.current
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, screenshots.lastIndex)
    ) { screenshots.size }

    var scale by remember { mutableFloatStateOf(MIN_SCREENSHOT_SCALE) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(pagerState.currentPage) {
        scale = MIN_SCREENSHOT_SCALE
        offset = Offset.Zero
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { visible = true }
        val alpha by animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = tween(MotionDuration.SHORT, easing = EmphasizedDecelerateEasing),
            label = "viewer_fade"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { this.alpha = alpha }
                .background(Color.Black)
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = scale <= SCREENSHOT_SCALE_EPSILON,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { containerSize = it }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    haptics.click()
                                    if (scale > SCREENSHOT_SCALE_EPSILON) {
                                        scale = MIN_SCREENSHOT_SCALE
                                        offset = Offset.Zero
                                    } else {
                                        scale = DOUBLE_TAP_SCREENSHOT_SCALE
                                        offset = Offset.Zero
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var transforming = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedPointers = event.changes.count { it.pressed }
                                    if (pressedPointers > 1) {
                                        transforming = true
                                    }
                                    val shouldHandle =
                                        transforming || scale > SCREENSHOT_SCALE_EPSILON
                                    if (shouldHandle && event.changes.isNotEmpty()) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val newScale = (scale * zoomChange)
                                            .coerceIn(MIN_SCREENSHOT_SCALE, MAX_SCREENSHOT_SCALE)
                                        val nextScale = if (newScale <= SCREENSHOT_SCALE_EPSILON) {
                                            MIN_SCREENSHOT_SCALE
                                        } else {
                                            newScale
                                        }
                                        val nextOffset = if (nextScale <= MIN_SCREENSHOT_SCALE) {
                                            Offset.Zero
                                        } else {
                                            clampScreenshotOffset(
                                                offset = offset + panChange,
                                                scale = nextScale,
                                                containerSize = containerSize
                                            )
                                        }
                                        scale = nextScale
                                        offset = nextOffset
                                        event.changes.forEach { change ->
                                            if (change.pressed || change.previousPressed) {
                                                change.consume()
                                            }
                                        }
                                    }
                                    if (event.changes.none { it.pressed }) break
                                }
                                if (scale <= SCREENSHOT_SCALE_EPSILON) {
                                    scale = MIN_SCREENSHOT_SCALE
                                    offset = Offset.Zero
                                }
                            }
                        }
                ) {
                    AsyncImage(
                        model = screenshots[page],
                        contentDescription = stringResource(
                            R.string.detail_screenshot_description,
                            gameTitle,
                            page + 1
                        ),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = {
                        haptics.click()
                        onDismiss()
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.detail_screenshot_close),
                        tint = Color.White
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .background(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(50)
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.detail_screenshot_counter,
                            pagerState.currentPage + 1,
                            screenshots.size
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

private fun clampScreenshotOffset(
    offset: Offset,
    scale: Float,
    containerSize: IntSize
): Offset {
    if (scale <= MIN_SCREENSHOT_SCALE || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val maxX = containerSize.width * (scale - 1f) / 2f
    val maxY = containerSize.height * (scale - 1f) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}
