// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

enum class ProtonDbTier(val apiValue: String, val displayName: String) {
    PLATINUM("platinum", "Platinum"),
    GOLD("gold", "Gold"),
    SILVER("silver", "Silver"),
    BRONZE("bronze", "Bronze"),
    BORKED("borked", "Borked"),
    NATIVE("native", "Native"),
    PENDING("pending", "Pending");

    companion object {
        fun fromApiValue(value: String?): ProtonDbTier? {
            val normalized = value?.trim()?.lowercase() ?: return null
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { it.apiValue == normalized }
        }
    }
}
