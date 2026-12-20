package com.terraunlocked
import org.junit.Assert.*
import org.junit.Test
class SpatialActivitiesTest {
    @Test fun publicMappedActivitiesAreDiscoverableAtNeighbourhoodZoom() {
        for(tags in listOf(mapOf("leisure" to "fitness_centre"),mapOf("leisure" to "swimming_pool"),mapOf("sport" to "padel"),mapOf("leisure" to "pitch"))) {
            assertTrue(ExplorationFocus.mapped(tags,"City activity"))
            assertEquals("SPORT",GlobalObjectivePolicy.category(tags))
            assertEquals(5,GlobalObjectivePolicy.tier(tags))
        }
    }
    @Test fun hotelAndOfficeActivitiesNotSuggestedByDefault() {
        assertFalse(ExplorationFocus.mapped(mapOf("building" to "hotel","sport" to "swimming"),"Hotel pool"))
        assertFalse(ExplorationFocus.mapped(mapOf("office" to "company","sport" to "fitness"),"Company gym"))
    }
}
