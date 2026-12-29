package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceGuardianTest {
    private fun place(category: String, brief: String, id: String = "osm_way_1") = ReconObjective(id, "Place", category, 25.0, 55.0, brief, "")

    @Test fun everyKindMeetsItsGuardianAndOtherPlacesHaveNoCard() {
        assertEquals(PlaceGuardian.LAMPLIGHTER, PlaceGuardian.of(place("ARCH", "OpenStreetMap • Residential · 221 m · 54 floors · 2007")))
        assertEquals(PlaceGuardian.LAMPLIGHTER, PlaceGuardian.of(place("ARCH", "", "almas")))
        assertEquals(PlaceGuardian.TIDE_KEEPER, PlaceGuardian.of(place("NATURE", "OpenStreetMap • beach")))
        assertEquals(PlaceGuardian.QUIET_STAG, PlaceGuardian.of(place("NATURE", "OpenStreetMap • park")))
        assertEquals(PlaceGuardian.POT_SPIRIT, PlaceGuardian.of(place("FOOD_CLASSIC", "")))
        assertNull(PlaceGuardian.of(place("HERITAGE", "OpenStreetMap • museum")))
        assertNull(PlaceGuardian.of(place("ART", "")))
        assertNull(PlaceGuardian.of(place("EVENT_MUSIC", "")))
    }
}
