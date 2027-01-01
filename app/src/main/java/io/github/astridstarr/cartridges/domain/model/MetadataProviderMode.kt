// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

enum class MetadataProviderMode(
    val displayName: String,
    val description: String
) {
    DEFAULT_PROXY(
        "Default Proxy",
        "Zero-config hosted IGDB proxy"
    ),
    CUSTOM_PROXY(
        "Custom Proxy",
        "Self-hosted Cartridges IGDB proxy"
    ),
    BYOK_IGDB(
        "BYOK (Direct IGDB)",
        "Direct IGDB with your own Twitch keys"
    )
}
