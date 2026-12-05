package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class PlaceActivitiesTest {
    @Test fun explicitTagsOnly() {
        assertEquals(setOf("GYM"),PlaceActivities.fromTags(mapOf("leisure" to "fitness_station")))
        assertEquals(setOf("COURT"),PlaceActivities.fromTags(mapOf("leisure" to "pitch","sport" to "soccer")))
        assertEquals(setOf("PLAY"),PlaceActivities.fromTags(mapOf("leisure" to "playground")))
        assertTrue(PlaceActivities.fromTags(mapOf("leisure" to "park")).isEmpty())
        assertTrue(PlaceActivities.isGreen(mapOf("landuse" to "grass")))
        assertTrue(PlaceActivities.isGreen(mapOf("leisure" to "garden")))
    }
    @Test fun hotelBeachesReuseStandardPalmAndRetainAccess() {
        assertEquals(8,HotelBeachCatalog.objectives.size)
        HotelBeachCatalog.objectives.forEach {
            assertEquals("beach",KitObjectiveCategory.of(it))
            assertNotNull(PlaceActivities.beachLabel(it))
        }
    }
    @Test fun separateUnnamedParksKeepStableIds() {
        val a=ReconObjective("osm_way_1","Green area","NATURE",25.08,55.13,"OpenStreetMap • grass","")
        val b=a.copy(id="osm_way_2",latitude=25.0801)
        assertEquals("park",KitObjectiveCategory.of(a))
        assertFalse(GlobalObjectivePolicy.overlapping(a,b))
        assertEquals(2,GlobalObjectivePolicy.distinct(emptyList(),listOf(a,b)).size)
    }
}
