// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.astridstarr.cartridges.domain.model.ThemeMode
import io.github.astridstarr.cartridges.ui.navigation.CartridgesApp
import io.github.astridstarr.cartridges.ui.theme.CartridgesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CartridgesApplication).container
        setContent {
            val themeMode by container.preferences.themeMode.collectAsStateWithLifecycle(
                initialValue = ThemeMode.SYSTEM
            )
            val dynamicColorEnabled by container.preferences.dynamicColorEnabled
                .collectAsStateWithLifecycle(initialValue = true)
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(lightScrim, darkScrim) { darkTheme }
                )
                onDispose {}
            }
            CartridgesTheme(
                darkTheme = darkTheme,
                dynamicColor = dynamicColorEnabled
            ) {
                CartridgesApp(container = container)
            }
        }
    }

    private companion object {
        val lightScrim: Int = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val darkScrim: Int = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
