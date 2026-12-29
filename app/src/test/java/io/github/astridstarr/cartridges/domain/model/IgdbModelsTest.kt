package io.github.astridstarr.cartridges.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IgdbModelsTest {
    @Test
    fun timeToBeatHoursConversion() {
        val ttb = IgdbTimeToBeat(
            hastilySeconds = 3600,
            normallySeconds = 7200,
            completelySeconds = 36000,
            count = 5
        )
        assertTrue(ttb.hasAnyEstimate)
        assertEquals(1.0f, ttb.hastilyHours!!, 0.001f)
        assertEquals(2.0f, ttb.normallyHours!!, 0.001f)
        assertEquals(10.0f, ttb.completelyHours!!, 0.001f)
        assertEquals(5, ttb.count)
        assertFalse(IgdbTimeToBeat().hasAnyEstimate)
    }

    @Test
    fun homeDiscoveryFeedAndRelatedGameRef() {
        val homeRef = HomeGameRef(
            id = 123L,
            name = "Test Game",
            coverImageId = "co123",
            firstReleaseDateEpochSec = 1000000L
        )
        val relatedRef = RelatedGameRef(
            id = 456L,
            name = "Test DLC",
            coverImageId = "co456",
            firstReleaseDateEpochSec = 1000500L,
            relation = "dlc"
        )
        val feed = HomeDiscoveryFeed(
            trending = listOf(homeRef),
            topRated = emptyList(),
            mostAnticipated = emptyList(),
            generatedAtEpochSec = 2000000L
        )
        assertFalse(feed.isEmpty)
        assertTrue(HomeDiscoveryFeed().isEmpty)
        assertEquals(1, feed.trending.size)
        assertEquals("Test Game", feed.trending[0].name)
        assertEquals("dlc", relatedRef.relation)
    }
}
