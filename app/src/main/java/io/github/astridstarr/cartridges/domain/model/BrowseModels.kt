// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.domain.model

/**
 * Home discovery sections that can be expanded into a full paginated browse
 * screen.
 */
enum class HomeSection(
    val apiValue: String,
    val displayName: String
) {
    TRENDING("trending", "Trending"),
    TOP_RATED("top_rated", "Top Rated"),
    MOST_ANTICIPATED("most_anticipated", "Most Anticipated");

    companion object {
        fun fromApiValue(raw: String?): HomeSection? {
            val normalized = raw?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.apiValue == normalized }
        }
    }
}

/**
 * Sort orders supported by the reusable Browse screen.
 */
enum class BrowseSort(
    val apiValue: String,
    val displayName: String
) {
    POPULAR("popular", "Most popular"),
    RATING("rating", "Highest rated"),
    NEWEST("newest", "Newest")
}

data class FilterOption(
    val id: Int,
    val name: String
)

/**
 * Active search/browse filters. Name filters are used by future tag, studio,
 * genre, and platform browsing via deep links, while ID filters power the
 * Search filter sheet.
 */
data class SearchFilters(
    val platformIds: Set<Int> = emptySet(),
    val genreIds: Set<Int> = emptySet(),
    val platformName: String? = null,
    val genreName: String? = null,
    val companyName: String? = null,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val minRating: Int? = null
) {
    val isEmpty: Boolean
        get() = platformIds.isEmpty() &&
            genreIds.isEmpty() &&
            platformName.isNullOrBlank() &&
            genreName.isNullOrBlank() &&
            companyName.isNullOrBlank() &&
            yearFrom == null &&
            yearTo == null &&
            minRating == null

    val activeFilterCount: Int
        get() {
            val normalized = normalized()
            var count = normalized.platformIds.size + normalized.genreIds.size
            if (normalized.yearFrom != null || normalized.yearTo != null) count += 1
            if (normalized.minRating != null) count += 1
            if (!normalized.platformName.isNullOrBlank()) count += 1
            if (!normalized.genreName.isNullOrBlank()) count += 1
            if (!normalized.companyName.isNullOrBlank()) count += 1
            return count
        }

    fun normalized(): SearchFilters {
        val trimmedPlatform = platformName?.trim()?.takeIf { it.isNotEmpty() }
        val trimmedGenre = genreName?.trim()?.takeIf { it.isNotEmpty() }
        val trimmedCompany = companyName?.trim()?.takeIf { it.isNotEmpty() }
        var from = yearFrom?.takeIf { it in MIN_SEARCH_YEAR..MAX_SEARCH_YEAR }
        var to = yearTo?.takeIf { it in MIN_SEARCH_YEAR..MAX_SEARCH_YEAR }
        if (from != null && to != null && to < from) {
            val swap = from
            from = to
            to = swap
        }
        return copy(
            platformName = trimmedPlatform,
            genreName = trimmedGenre,
            companyName = trimmedCompany,
            yearFrom = from,
            yearTo = to
        )
    }

    fun cacheKey(): String {
        val normalized = normalized()
        return listOf(
            "platforms=${normalized.platformIds.sorted().joinToString(",")}",
            "genres=${normalized.genreIds.sorted().joinToString(",")}",
            "platform=${normalized.platformName.orEmpty()}",
            "genre=${normalized.genreName.orEmpty()}",
            "company=${normalized.companyName.orEmpty()}",
            "yearFrom=${normalized.yearFrom?.toString().orEmpty()}",
            "yearTo=${normalized.yearTo?.toString().orEmpty()}",
            "minRating=${normalized.minRating?.toString().orEmpty()}"
        ).joinToString("|")
    }

    private companion object {
        const val MIN_SEARCH_YEAR = 1970
        const val MAX_SEARCH_YEAR = 2100
    }
}

/**
 * Static catalog of common IGDB platform and genre filter options.
 */
object IgdbFilterCatalog {
    val platforms: List<FilterOption> = listOf(
        FilterOption(6, "PC"),
        FilterOption(167, "PlayStation 5"),
        FilterOption(48, "PlayStation 4"),
        FilterOption(169, "Xbox Series X|S"),
        FilterOption(49, "Xbox One"),
        FilterOption(130, "Nintendo Switch"),
        FilterOption(3, "Linux"),
        FilterOption(14, "macOS")
    )

    val genres: List<FilterOption> = listOf(
        FilterOption(12, "RPG"),
        FilterOption(31, "Adventure"),
        FilterOption(5, "Shooter"),
        FilterOption(32, "Indie"),
        FilterOption(8, "Platform"),
        FilterOption(15, "Strategy"),
        FilterOption(13, "Simulator"),
        FilterOption(9, "Puzzle"),
        FilterOption(10, "Racing"),
        FilterOption(14, "Sport"),
        FilterOption(4, "Fighting"),
        FilterOption(25, "Hack & Slash"),
        FilterOption(34, "Visual Novel")
    )
}
