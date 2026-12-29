package io.github.astridstarr.cartridges.data.local

import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConvertersTest {
    private val converters = Converters()

    @Test
    fun stringListRoundTripsThroughJson() {
        val values = listOf("Action", "Role-playing (RPG)", "Sci-Fi \"Space\"", "Café")

        val encoded = converters.stringListToJson(values)

        assertEquals(values, converters.jsonToStringList(encoded))
    }

    @Test
    fun emptyListRoundTrips() {
        val encoded = converters.stringListToJson(emptyList())

        assertEquals("[]", encoded)
        assertEquals(emptyList<String>(), converters.jsonToStringList(encoded))
    }

    @Test
    fun blankJsonDecodesToEmptyList() {
        assertEquals(emptyList<String>(), converters.jsonToStringList(""))
        assertEquals(emptyList<String>(), converters.jsonToStringList("   "))
    }

    @Test
    fun malformedJsonFallsBackToEmptyList() {
        assertEquals(emptyList<String>(), converters.jsonToStringList("not-json"))
        assertEquals(emptyList<String>(), converters.jsonToStringList("{\"unexpected\":true}"))
    }

    @Test
    fun timeToBeatRoundTripsAndHandlesNullBlankAndMalformedJson() {
        val ttb = IgdbTimeToBeat(
            hastilySeconds = 18_000,
            normallySeconds = 36_000,
            completelySeconds = 72_000,
            count = 42
        )
        val encoded = converters.timeToBeatToJson(ttb)
        assertEquals(ttb, converters.jsonToTimeToBeat(encoded))

        assertNull(converters.timeToBeatToJson(null))
        assertNull(converters.jsonToTimeToBeat(null))
        assertNull(converters.jsonToTimeToBeat(""))
        assertNull(converters.jsonToTimeToBeat("   "))
        assertNull(converters.jsonToTimeToBeat("{bad-json"))
    }

    @Test
    fun relatedGameRefListRoundTripsAndHandlesNullBlankAndMalformedJson() {
        val refs = listOf(
            RelatedGameRef(
                id = 250001L,
                name = "Shadow of the Erdtree",
                coverImageId = "co8abc",
                firstReleaseDateEpochSec = 1718928000L,
                relation = "expansion"
            ),
            RelatedGameRef(
                id = 11133L,
                name = "Dark Souls III",
                coverImageId = null,
                firstReleaseDateEpochSec = null,
                relation = "similar"
            )
        )
        val encoded = converters.relatedGameRefListToJson(refs)
        assertEquals(refs, converters.jsonToRelatedGameRefList(encoded))
        assertEquals("[]", converters.relatedGameRefListToJson(emptyList()))

        assertEquals(emptyList<RelatedGameRef>(), converters.jsonToRelatedGameRefList(null))
        assertEquals(emptyList<RelatedGameRef>(), converters.jsonToRelatedGameRefList(""))
        assertEquals(emptyList<RelatedGameRef>(), converters.jsonToRelatedGameRefList("   "))
        assertEquals(emptyList<RelatedGameRef>(), converters.jsonToRelatedGameRefList("not-json"))
    }
}
