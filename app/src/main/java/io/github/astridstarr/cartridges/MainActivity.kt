// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.astridstarr.cartridges.ui.navigation.CartridgesApp
import io.github.astridstarr.cartridges.ui.theme.CartridgesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CartridgesApplication).container
        setContent {
            CartridgesTheme {
                CartridgesApp(container = container)
            }
        }
    }
}
