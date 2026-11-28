package com.terraunlocked
import org.junit.Assert.*
import org.junit.Test
class MapOverlayPolicyTest {
    @Test fun foodVisibleAtNeighborhoodZoom() {
        assertFalse(MapMarkerPolicy.foodVisible(12.0))
        assertTrue(MapMarkerPolicy.foodVisible(14.0))
        assertTrue(MapMarkerPolicy.spacing(16.0,true)<MapMarkerPolicy.spacing(16.0,false))
        assertEquals(183,MapMarkerPolicy.fade(0xff000000.toInt(),.72f) ushr 24)
    }
    @Test fun eventsAreTimeLimitedAndClassified() {
        assertEquals("EVENT_DJ",EventPolicy.classify("DJ Night","Music","Electronic"))
        assertEquals("EVENT_CONCERT",EventPolicy.classify("Band live","Music","Rock"))
        assertEquals("EVENT_OTHER",EventPolicy.classify("Exhibition","Arts","Other"))
        val e=TerraEvent("id","Event","EVENT_DJ",0.0,0.0,1000L,2000L,"","","","")
        assertTrue(EventPolicy.upcoming(e,1500L))
        assertFalse(EventPolicy.upcoming(e,2000L))
        assertTrue(EventPolicy.imminent(e,1500L))
        assertTrue(EventPolicy.upcoming(e.copy(start=1500L+EventPolicy.WINDOW_MS,
            end=1600L+EventPolicy.WINDOW_MS),1500L))
        assertFalse(EventPolicy.upcoming(e.copy(start=1501L+EventPolicy.WINDOW_MS,
            end=1600L+EventPolicy.WINDOW_MS),1500L))
        assertEquals("s0000",EventPolicy.geoHash(0.0,0.0))
    }
}
