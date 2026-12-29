// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class IgdbTimeToBeat(
    val hastilySeconds: Int? = null,
    val normallySeconds: Int? = null,
    val completelySeconds: Int? = null,
    val count: Int? = null
) {
    val hastilyHours: Float? get() = hastilySeconds?.let { it / 3600f }
    val normallyHours: Float? get() = normallySeconds?.let { it / 3600f }
    val completelyHours: Float? get() = completelySeconds?.let { it / 3600f }

    val hasAnyEstimate: Boolean
        get() = hastilySeconds != null || normallySeconds != null || completelySeconds != null
}

/**
 * Lightweight game reference shown in Home discovery carousels. It only
 * carries the fields needed to render a cover card before the user opens the
 * full detail screen.
 */
@Serializable
data class HomeGameRef(
    val id: Long,
    val name: String,
    val coverImageId: String? = null,
    val firstReleaseDateEpochSec: Long? = null
)

@Serializable
data class RelatedGameRef(
    val id: Long,
    val name: String,
    val coverImageId: String? = null,
    val firstReleaseDateEpochSec: Long? = null,
    val relation: String
)

@Serializable
data class HomeDiscoveryFeed(
    val trending: List<HomeGameRef> = emptyList(),
    val topRated: List<HomeGameRef> = emptyList(),
    val mostAnticipated: List<HomeGameRef> = emptyList(),
    val generatedAtEpochSec: Long? = null
) {
    val isEmpty: Boolean
        get() = trending.isEmpty() &&
            topRated.isEmpty() &&
            mostAnticipated.isEmpty()
}
