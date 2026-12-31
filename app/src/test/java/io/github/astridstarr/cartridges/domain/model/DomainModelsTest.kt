package io.github.astridstarr.cartridges.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DomainModelsTest {
    @Test
    fun gameStatusContainsAllPrdStatusesInOrder() {
        assertEquals(
            listOf("BACKLOG", "PLAYING", "COMPLETED", "ON_HOLD", "DROPPED", "WISHLIST"),
            GameStatus.entries.map { it.name }
        )
    }

    @Test
    fun metadataSourceContainsOnlyIgdbSources() {
        assertEquals(
            listOf("DEFAULT_PROXY", "CUSTOM_PROXY", "BYOK_IGDB"),
            MetadataSource.entries.map { it.name }
        )
    }

    @Test
    fun metadataProviderModeContainsOnlyIgdbModes() {
        assertEquals(
            listOf("DEFAULT_PROXY", "CUSTOM_PROXY", "BYOK_IGDB"),
            MetadataProviderMode.entries.map { it.name }
        )
    }

    @Test
    fun protonDbTierParsesApiValuesCaseInsensitively() {
        assertEquals(ProtonDbTier.PLATINUM, ProtonDbTier.fromApiValue("platinum"))
        assertEquals(ProtonDbTier.GOLD, ProtonDbTier.fromApiValue("  GOLD "))
        assertEquals(ProtonDbTier.SILVER, ProtonDbTier.fromApiValue("Silver"))
        assertEquals(ProtonDbTier.BRONZE, ProtonDbTier.fromApiValue("bronze"))
        assertEquals(ProtonDbTier.BORKED, ProtonDbTier.fromApiValue("borked"))
        assertEquals(ProtonDbTier.NATIVE, ProtonDbTier.fromApiValue("native"))
        assertEquals(ProtonDbTier.PENDING, ProtonDbTier.fromApiValue("pending"))
    }

    @Test
    fun protonDbTierUnknownOrBlankReturnsNull() {
        assertNull(ProtonDbTier.fromApiValue(null))
        assertNull(ProtonDbTier.fromApiValue(""))
        assertNull(ProtonDbTier.fromApiValue("   "))
        assertNull(ProtonDbTier.fromApiValue("unknown"))
    }

    @Test
    fun librarySortContainsAllPrdSortOptions() {
        assertEquals(
            listOf("TITLE", "DATE_ADDED", "RATING", "STATUS"),
            LibrarySort.entries.map { it.name }
        )
    }
}
