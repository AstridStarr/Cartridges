// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

/**
 * User-selected app theme override. [SYSTEM] follows the device dark theme
 * setting, while [LIGHT] and [DARK] force the corresponding scheme.
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}
