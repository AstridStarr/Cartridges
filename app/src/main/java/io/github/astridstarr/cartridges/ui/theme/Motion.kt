// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** Material 3 Emphasized Decelerate curve for entering/expanding elements. */
val EmphasizedDecelerateEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

/** Material 3 Emphasized Accelerate curve for exiting/receding elements. */
val EmphasizedAccelerateEasing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

/**
 * Applies subtle spring press-scale feedback driven by a Material 3 card's own
 * [InteractionSource], keeping ripples strictly clipped inside the card shape.
 */
@Composable
fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.98f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "card_press_scale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Material 3 Standard easing for smooth transitions */
val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

/** Material 3 Motion duration constants */
object MotionDuration {
    const val SHORT = 150
    const val MEDIUM = 220
    const val NAV_ENTER = 280
    const val NAV_EXIT = 200
    const val TAB_EXIT = 80
    const val TAB_ENTER = 180
}