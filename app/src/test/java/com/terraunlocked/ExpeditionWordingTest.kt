package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpeditionWordingTest {
    @Test fun publicWordingMatchesTheExplorationNavigation() {
        assertEquals("EXPLORE",ExpeditionWording.heading)
        assertEquals("PLACES",ExpeditionWording.plural)
        assertEquals("EXPEDITIONS",ExpeditionWording.journeyHeading)
        assertEquals("MY PLACES",ExpeditionWording.journal)
    }

    @Test fun existingNoteKindsHaveConsumerFacingLabels() {
        assertEquals("VISITED PLACE",ExpeditionWording.noteKind("CHECKPOINT"))
        assertEquals("PLACE",ExpeditionWording.noteKind("POI"))
        assertEquals("PHOTO",ExpeditionWording.noteKind("PHOTO"))
    }
}
