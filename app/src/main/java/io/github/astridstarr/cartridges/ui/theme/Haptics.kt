// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView

/**
 * Semantic haptic feedback abstraction so screens can honor the live
 * haptics preference without touching platform APIs directly.
 */
@Stable
interface AppHaptics {
    fun click()
    fun toggle(checked: Boolean)
    fun confirm()
    fun reject()
    fun longPress()
}

object NoOpAppHaptics : AppHaptics {
    override fun click() = Unit
    override fun toggle(checked: Boolean) = Unit
    override fun confirm() = Unit
    override fun reject() = Unit
    override fun longPress() = Unit
}

private class ViewAppHaptics(private val view: View) : AppHaptics {
    override fun click() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    override fun toggle(checked: Boolean) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (checked) {
                HapticFeedbackConstants.TOGGLE_ON
            } else {
                HapticFeedbackConstants.TOGGLE_OFF
            }
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }

    override fun confirm() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(constant)
    }

    override fun reject() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(constant)
    }

    override fun longPress() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}

val LocalAppHaptics = staticCompositionLocalOf<AppHaptics> { NoOpAppHaptics }

@Composable
fun ProvideAppHaptics(
    enabled: Boolean,
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    val haptics = remember(view, enabled) {
        if (enabled) ViewAppHaptics(view) else NoOpAppHaptics
    }
    CompositionLocalProvider(
        LocalAppHaptics provides haptics,
        content = content
    )
}
