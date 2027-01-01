// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.LibrarySort
import io.github.astridstarr.cartridges.domain.model.MetadataProviderMode
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.SearchSort
import io.github.astridstarr.cartridges.domain.model.ThemeMode
import java.util.Locale

@StringRes
fun GameStatus.labelRes(): Int = when (this) {
    GameStatus.BACKLOG -> R.string.status_backlog
    GameStatus.PLAYING -> R.string.status_playing
    GameStatus.COMPLETED -> R.string.status_completed
    GameStatus.ON_HOLD -> R.string.status_on_hold
    GameStatus.DROPPED -> R.string.status_dropped
    GameStatus.WISHLIST -> R.string.status_wishlist
}

@Composable
fun GameStatus.localizedLabel(): String = stringResource(labelRes())

@StringRes
fun LibrarySort.labelRes(): Int = when (this) {
    LibrarySort.TITLE -> R.string.sort_library_title
    LibrarySort.DATE_ADDED -> R.string.sort_library_date_added
    LibrarySort.RATING -> R.string.sort_library_rating
    LibrarySort.STATUS -> R.string.sort_library_status
}

@Composable
fun LibrarySort.localizedLabel(): String = stringResource(labelRes())

@StringRes
fun SearchSort.labelRes(): Int = when (this) {
    SearchSort.RELEVANT -> R.string.sort_search_relevant
    SearchSort.POPULAR -> R.string.sort_search_popular
    SearchSort.NEWEST -> R.string.sort_search_newest
}

@Composable
fun SearchSort.localizedLabel(): String = stringResource(labelRes())

@StringRes
fun BrowseSort.labelRes(): Int = when (this) {
    BrowseSort.POPULAR -> R.string.sort_browse_popular
    BrowseSort.RATING -> R.string.sort_browse_rating
    BrowseSort.NEWEST -> R.string.sort_browse_newest
}

@Composable
fun BrowseSort.localizedLabel(): String = stringResource(labelRes())

@StringRes
fun HomeSection.labelRes(): Int = when (this) {
    HomeSection.TRENDING -> R.string.home_section_trending
    HomeSection.TOP_RATED -> R.string.home_section_top_rated
    HomeSection.MOST_ANTICIPATED -> R.string.home_section_most_anticipated
}

@Composable
fun HomeSection.localizedLabel(): String = stringResource(labelRes())

@StringRes
fun MetadataProviderMode.labelRes(): Int = when (this) {
    MetadataProviderMode.DEFAULT_PROXY -> R.string.provider_default_proxy_title
    MetadataProviderMode.CUSTOM_PROXY -> R.string.provider_custom_proxy_title
    MetadataProviderMode.BYOK_IGDB -> R.string.provider_byok_title
}

@StringRes
fun MetadataProviderMode.descriptionRes(): Int = when (this) {
    MetadataProviderMode.DEFAULT_PROXY -> R.string.provider_default_proxy_description
    MetadataProviderMode.CUSTOM_PROXY -> R.string.provider_custom_proxy_description
    MetadataProviderMode.BYOK_IGDB -> R.string.provider_byok_description
}

@Composable
fun MetadataProviderMode.localizedLabel(): String = stringResource(labelRes())

@Composable
fun MetadataProviderMode.localizedDescription(): String = stringResource(descriptionRes())

@StringRes
fun MetadataSource.labelRes(): Int = when (this) {
    MetadataSource.DEFAULT_PROXY -> R.string.provider_default_proxy_title
    MetadataSource.CUSTOM_PROXY -> R.string.provider_custom_proxy_title
    MetadataSource.BYOK_IGDB -> R.string.provider_byok_title
}

@Composable
fun MetadataSource.localizedLabel(): String = stringResource(labelRes())

@StringRes
fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
fun ThemeMode.localizedLabel(): String = stringResource(labelRes())

@StringRes
fun ProtonDbTier.labelRes(): Int = when (this) {
    ProtonDbTier.PLATINUM -> R.string.protondb_platinum
    ProtonDbTier.GOLD -> R.string.protondb_gold
    ProtonDbTier.SILVER -> R.string.protondb_silver
    ProtonDbTier.BRONZE -> R.string.protondb_bronze
    ProtonDbTier.BORKED -> R.string.protondb_borked
    ProtonDbTier.NATIVE -> R.string.protondb_native
    ProtonDbTier.PENDING -> R.string.protondb_pending
}

@Composable
fun ProtonDbTier.localizedLabel(): String = stringResource(labelRes())

@Composable
fun localizedRelationBadge(raw: String): String = when (raw.trim().lowercase(Locale.US)) {
    "dlc" -> stringResource(R.string.relation_dlc)
    "expansion" -> stringResource(R.string.relation_expansion)
    "parent" -> stringResource(R.string.relation_parent)
    "remake" -> stringResource(R.string.relation_remake)
    "remaster" -> stringResource(R.string.relation_remaster)
    "edition" -> stringResource(R.string.relation_edition)
    "series" -> stringResource(R.string.relation_series)
    else -> raw.trim().replaceFirstChar { it.uppercase(Locale.US) }
}

@Composable
fun localizedGenreFilterName(genreId: Int, fallback: String): String {
    val resId = when (genreId) {
        12 -> R.string.genre_rpg
        31 -> R.string.genre_adventure
        5 -> R.string.genre_shooter
        32 -> R.string.genre_indie
        8 -> R.string.genre_platform
        15 -> R.string.genre_strategy
        13 -> R.string.genre_simulator
        9 -> R.string.genre_puzzle
        10 -> R.string.genre_racing
        14 -> R.string.genre_sport
        4 -> R.string.genre_fighting
        25 -> R.string.genre_hack_and_slash
        34 -> R.string.genre_visual_novel
        else -> null
    }
    return if (resId != null) stringResource(resId) else fallback
}
