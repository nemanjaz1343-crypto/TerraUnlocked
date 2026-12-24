package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class LivingWorldTest {
    private fun light(c: Int) = ((c ushr 16) and 255) + ((c ushr 8) and 255) + (c and 255)

    @Test fun everyLookKeepsReadableLabelsQuietRoadsAndSeparateSurfaces() {
        for (variant in LivingWorldVariant.entries) for (night in listOf(false, true)) {
            val s = variant.style(night)
            val name = "$variant $night"
            assertTrue(name, kotlin.math.abs(light(s.label) - light(s.land)) > 250)
            assertEquals(name, 4, setOf(s.sea, s.river, s.lake, s.pool).size)
            assertEquals(name, 4, setOf(s.beach, s.desert, s.land, s.park).size)
            assertTrue(name, light(s.shallow) > light(s.sea) + 60)
            // Roads step down towards minor streets and never outshine tall buildings.
            assertTrue(name, light(s.tall) > light(s.motorway))
            assertEquals(name, 4, setOf(s.motorway, s.primary, s.secondary, s.minor).size)
            if (night) assertTrue(name, light(s.motorway) > light(s.primary) && light(s.primary) > light(s.secondary) && light(s.secondary) > light(s.minor))
            assertTrue(name, s.glow <= .25f)
        }
    }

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

    @Test fun onlyViceCityGetsTheNewLookAndChosenNightStylesStay() {
        for (night in listOf(false, true)) {
            assertEquals(LivingWorldVariant.TROPICAL, LivingWorldVariant.default("VICE_CITY", "Classic", night))
            assertNull(LivingWorldVariant.default("EXPEDITION", "Classic", night))
        }
        assertEquals(LivingWorldVariant.TROPICAL, LivingWorldVariant.default("VICE_CITY", "Marina Blue", false))
        assertNull(LivingWorldVariant.default("VICE_CITY", "Marina Blue", true))
    }

    @Test fun unknownSavedLookFallsBackToTheCurrentOne() {
        assertNull(LivingWorldVariant.restore(null))
        assertNull(LivingWorldVariant.restore("OLD"))
        assertEquals(LivingWorldVariant.ATLAS, LivingWorldVariant.restore("ATLAS"))
    }
}
