// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

enum class SearchSort(
    val apiValue: String,
    val displayName: String
) {
    RELEVANT("relevant", "Most relevant"),
    POPULAR("popular", "Most popular"),
    NEWEST("newest", "Newest")
}
