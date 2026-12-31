// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

enum class MetadataProviderMode(
    val displayName: String,
    val description: String
) {
    DEFAULT_PROXY(
        "Default Proxy",
        "Zero-config IGDB metadata through the Cartridges Cloudflare Worker"
    ),
    CUSTOM_PROXY(
        "Custom Proxy",
        "Use your own self-hosted Cartridges IGDB Cloudflare Worker"
    ),
    BYOK_IGDB(
        "BYOK (Direct IGDB)",
        "Personal Twitch/IGDB credentials with direct IGDB v4 requests"
    )
}
