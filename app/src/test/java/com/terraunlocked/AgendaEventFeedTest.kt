package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class AgendaEventFeedTest {
    @Test fun knownVenueMatchesWithoutGuessingCityCenter() {
        val venues=AgendaEventFeed.venueIndex()
        assertEquals(25.204315,AgendaEventFeed.matchVenue("Coca-Cola Arena, City Walk",venues)!!.lat,0.00001)
        assertEquals("Bohemia",AgendaEventFeed.matchVenue("Bohemia Beach Club | FIVE Palm",venues)?.name)
        assertNull(AgendaEventFeed.matchVenue("Dubai",venues))
        assertNull(AgendaEventFeed.matchVenue("Unmapped rooftop",venues))
    }
    @Test fun parsesDocumentedFeedAndRetainsUnknownVenueWithoutPin() {
        val data=org.json.JSONArray("""[
          {"slug":"dj-night","title":"DJ Night","category":"nightlife","emirate":"dubai","venue":{"name":"Bohemia Beach Club"},"start_at":"2026-12-26T19:00:00+04:00","end_at":null,"status":"confirmed"},
          {"slug":"unknown","title":"Public concert","category":"music","emirate":"dubai","venue":{"name":"Unknown hall"},"start_at":"2026-12-26","all_day":true,"status":"confirmed"},
          {"slug":"cancelled","title":"Cancelled show","category":"music","emirate":"dubai","start_at":"2026-12-26","status":"cancelled"}
        ]""")
        val items=AgendaEventFeed.parse(data,AgendaEventFeed.venueIndex())
        assertEquals(2,items.size)
        assertEquals("EVENT_DJ",items[0].category)
        assertTrue(items[0].lat.isFinite())
        assertTrue(items[0].estimatedEnd)
        assertEquals("https://uaeagenda.com/events/dj-night",items[0].url)
        assertTrue(items[1].lat.isNaN())
        assertTrue(items[1].dateLabel.contains("Time not announced"))
    }
    @Test fun nightlyEventsAreVisibleAtCityZoom() {
        assertTrue(MapMarkerPolicy.eventVisible(11.0,false))
        assertFalse(MapMarkerPolicy.eventVisible(8.0,true))
    }
}
