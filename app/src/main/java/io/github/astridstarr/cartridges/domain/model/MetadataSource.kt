// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

enum class MetadataSource(val displayName: String) {
    DEFAULT_PROXY("Default Proxy"),
    CUSTOM_PROXY("Custom Proxy"),
    BYOK_IGDB("BYOK IGDB")
}
