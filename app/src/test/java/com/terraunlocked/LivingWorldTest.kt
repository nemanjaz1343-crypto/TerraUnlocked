package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class LivingWorldTest {
    @Test fun rhythmFollowsTheTimeAtTheViewedPlace() {
        val noonUtc = 12 * 3_600_000L
        assertEquals(12, CityRhythm.localHour(noonUtc, 0.0))
        assertEquals(15, CityRhythm.localHour(noonUtc, 55.0))
        assertEquals(4, CityRhythm.localHour(noonUtc, -118.0))
        val nightlife = CityRhythm.Kind.NIGHTLIFE
        assertTrue(CityRhythm.strength(nightlife, 23) > CityRhythm.strength(nightlife, 11))
        for (kind in CityRhythm.Kind.entries) for (hour in 0..23) assertTrue(CityRhythm.strength(kind, hour) in 0f..1f)
    }

    @Test fun onlyRunningOrNearEventsGlow() {
        val hour = 3_600_000L
        assertEquals(1f, CityRhythm.event(0, 2 * hour, hour), 0f)
        assertEquals(.5f, CityRhythm.event(4 * hour, 6 * hour, hour), 0f)
        assertEquals(0f, CityRhythm.event(24 * hour, 26 * hour, hour), 0f)
        assertEquals(0f, CityRhythm.event(0, hour, hour), 0f)
    }

}
