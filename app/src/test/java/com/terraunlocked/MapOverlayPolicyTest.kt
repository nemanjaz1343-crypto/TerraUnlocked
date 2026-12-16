package com.terraunlocked
import org.junit.Assert.*
import org.junit.Test
class MapOverlayPolicyTest {
    @Test fun localCalendarDrivesSignalsAndGroupPriority() {
        fun at(time:String)=java.time.OffsetDateTime.parse(time+"+04:00").toInstant().toEpochMilli()
        val now=at("2026-12-17T00:10")
        val e=TerraEvent("x","Show","EVENT_OTHER",25.0,55.0,at("2026-12-18T21:00"),at("2026-12-18T23:00"),
            "","","","",zoneId="Asia/Dubai")
        assertEquals(EventPolicy.Signal.TOMORROW,EventPolicy.signal(e,now))
        assertEquals(EventPolicy.Signal.STATIC,EventPolicy.signal(e,at("2026-12-16T23:59")))
        assertEquals(EventPolicy.Signal.STATIC,EventPolicy.signal(e,at("2026-12-18T00:00")))
        assertEquals(EventPolicy.Signal.LIVE,EventPolicy.signal(e,e.start))
        assertEquals(EventPolicy.Signal.EXPIRED,EventPolicy.signal(e,e.end))
        val ongoing=e.copy(id="live",start=now-1,end=now+1)
        assertEquals(ongoing,EventPolicy.ordered(listOf(e,ongoing),now).first())
    }
    @Test fun servicesAreNotDiscoveriesButPersonalPinsAndEventsSurvive() {
        val item=ReconObjective("osm_node_1","Hotel","ARCH",25.0,55.0,"","")
        assertFalse(ExplorationFocus.suggest(item))
        assertTrue(ExplorationFocus.suggest(item.copy(category="EVENT_DJ")))
        assertTrue(ExplorationFocus.suggest(item.copy(id="saved_1")))
        assertFalse(ExplorationFocus.searchable("amenity","dentist","Dental"))
        assertFalse(ExplorationFocus.mapped(mapOf("tourism" to "hotel","height" to "200"),"Example"))
        assertTrue(ExplorationFocus.mapped(mapOf("tourism" to "aquarium"),"Aquarium"))
        assertTrue(ExplorationFocus.mapped(mapOf("sport" to "climbing"),"Climbing wall"))
    }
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
        val end=EventPolicy.windowEnd(1500L)
        assertTrue(EventPolicy.upcoming(e.copy(start=end,end=end+1000L),1500L))
        assertFalse(EventPolicy.upcoming(e.copy(start=end+1L,end=end+1000L),1500L))
        assertEquals("s0000",EventPolicy.geoHash(0.0,0.0))
    }
}
