package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class PublicExplorationPolicyTest {
    @Test fun unknownAndSpoofedPlacesAreNotEligible() {
        val place=ReconObjectives.all.single{it.id=="jltpark"}
        assertTrue(PublicExplorationPolicy.allowed(place))
        assertNotNull(PublicExplorationPolicy.approvedPoint(place.latitude,place.longitude))
        assertNull(PublicExplorationPolicy.approvedPoint(0.0,0.0))
        assertNull(PublicExplorationPolicy.approvedPoint(Double.NaN,0.0))
        assertFalse(PublicExplorationPolicy.allowed(place.copy(id="osm_node_qa")))
        assertFalse(PublicExplorationPolicy.allowed(place.copy(latitude=0.0,longitude=0.0)))
        assertFalse(PublicExplorationPolicy.allowed(place.copy(name="QA restricted facility")))
        assertFalse(PublicExplorationPolicy.allowed(place.copy(id="saved_qa",latitude=0.0,longitude=0.0)))
    }
    @Test fun genericMetadataGuardsFailClosed() {
        assertFalse(PublicExplorationPolicy.safeTags(mapOf("government" to "office")))
        assertFalse(PublicExplorationPolicy.safeTags(mapOf("access" to "private")))
        assertFalse(PublicExplorationPolicy.safeTags(mapOf("name" to "QA restricted facility")))
        assertTrue(PublicExplorationPolicy.safeTags(mapOf("leisure" to "park","name" to "QA garden")))
    }
}
