package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class PublicExplorationPolicyTest {
    @Test fun offlineCoordinatesAndNamesAreIndependentOfCatalogue() {
        val pin=ReconObjective("saved_qa","Airport road","SAVED",0.0,0.0,"Private note","")
        assertTrue(PublicExplorationPolicy.allowed(pin))
        assertTrue(PublicExplorationPolicy.allowed(pin.copy(id="osm_way_123",name="Government offices")))
        assertTrue(PublicExplorationPolicy.allowed(pin.copy(latitude=-90.0,longitude=180.0)))
        assertTrue(PublicExplorationPolicy.allowed(pin.copy(latitude=90.0,longitude=-180.0)))
        assertTrue(ReconObjectives.all.all(PublicExplorationPolicy::allowed))
    }
    @Test fun malformedMapCoordinatesAreRejected() {
        val pin=ReconObjectives.all.first()
        for(lat in listOf(Double.NaN,Double.POSITIVE_INFINITY,-90.01,90.01))
            assertFalse(PublicExplorationPolicy.allowed(pin.copy(latitude=lat)))
        for(lon in listOf(Double.NaN,Double.NEGATIVE_INFINITY,-180.01,180.01))
            assertFalse(PublicExplorationPolicy.allowed(pin.copy(longitude=lon)))
    }
}
