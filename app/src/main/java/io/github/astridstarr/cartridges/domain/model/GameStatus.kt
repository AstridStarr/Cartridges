// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

enum class GameStatus(val displayName: String) {
    BACKLOG("Backlog"),
    PLAYING("Playing"),
    COMPLETED("Completed"),
    ON_HOLD("On Hold"),
    DROPPED("Dropped"),
    WISHLIST("Wishlist")
}
