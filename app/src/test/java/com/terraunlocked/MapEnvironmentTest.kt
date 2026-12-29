package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class MapEnvironmentTest {
    private fun sum(c: Int) = ((c ushr 16) and 255) + ((c ushr 8) and 255) + (c and 255)

    @Test fun everyEnvironmentKeepsReadableLabelsQuietRoadsAndSeparateSurfaces() {
        for (e in MapEnvironment.entries) {
            val s = e.palette
            fun light(raw: Int) = sum(e.color(raw))
            val name = e.name
            assertTrue(name, kotlin.math.abs(sum(s.label) - light(s.land)) > 250)
            assertEquals(name, 4, setOf(s.sea, s.river, s.lake, s.pool).map(e::color).toSet().size)
            assertEquals(name, 4, setOf(s.beach, s.desert, s.land, s.park).map(e::color).toSet().size)
            // Water gets lighter towards the shore.
            assertTrue(name, light(s.shallow) > light(s.sea) + 60)
            assertTrue(name, light(s.tall) > light(s.land))
            // After sunset the lit main roads are the brightest lines and the towers stay darker.
            assertTrue(name, if (e.dark) light(s.motorway) > light(s.tall) else light(s.tall) > light(s.motorway))
            assertEquals(name, e.dark, s.streetLight > 0f)
            if (e.dark) assertTrue(name, light(s.motorway) > light(s.primary) && light(s.primary) > light(s.secondary) && light(s.secondary) > light(s.minor))
            // Unexplored ground is clearly darker than explored ground.
            assertTrue(name, sum(e.atmosphere.fog) < light(s.land) * .6)
            assertTrue(name, e.light.intensity in .45f..0.8f && s.glow <= .25f)
        }
    }

    @Test fun shadowsFallAwayFromTheLight() {
        val (x, y) = SceneLight(0, .7f, 270f, 60f, .3f, .2f, 10f).shadow(10f)
        assertEquals(10f, x, .001f); assertEquals(0f, y, .001f)
        assertEquals(-10f, SceneLight(0, .7f, 180f, 60f, .3f, .2f, 10f).shadow(10f).second, .001f)
    }

    @Test fun gradingKeepsNeutralColorsAndStaysInRange() {
        assertEquals(0x4080C0, ColorGrade().apply(0x4080C0))
        assertEquals(0xFFFFFF, ColorGrade(exposure = 3f).apply(0xA0B0C0))
        assertEquals(0x102030, ColorGrade(tint = 0x102030, tintAmount = 1f).apply(0xFFFFFF))
    }

    @Test fun automaticLightFollowsTheSunOfTheViewedPlace() {
        fun at(time: String, lat: Double, lon: Double) =
            MapEnvironmentChoice.resolve(MapEnvironmentChoice.AUTO, lat, lon, Instant.parse(time))
        // Dubai is UTC+4: noon, shortly before sunset, after sunset and at night.
        assertEquals(MapEnvironment.DAY, at("2026-12-29T08:20:00Z", 25.08, 55.14))
        assertEquals(MapEnvironment.DAY, at("2026-12-29T13:20:00Z", 25.08, 55.14))
        assertEquals(MapEnvironment.VICE_CITY, at("2026-12-29T14:00:00Z", 25.08, 55.14))
        assertEquals(MapEnvironment.VICE_CITY, at("2026-12-29T20:00:00Z", 25.08, 55.14))
        // The same moment is daytime in New York.
        assertEquals(MapEnvironment.DAY, at("2026-12-29T17:00:00Z", 40.71, -74.0))
        assertEquals(0.0, SolarCycle.altitude(25.08, 55.14,
            SolarCycle.snapshot(25.08, 55.14, Instant.parse("2026-12-29T08:00:00Z")).day.sunset!!), 1.2)
    }

    @Test fun savedChoicesOfEarlierVersionsBecomeDayOrNight() {
        fun restore(saved: String?, light: String? = null) = MapEnvironmentChoice.restore(saved, light)
        assertEquals("AUTO", restore(null)); assertEquals("AUTO", restore("REMOVED")); assertEquals("AUTO", restore("AUTO", "DAY"))
        for (old in listOf("DAY", "DAYLIGHT", "GOLDEN_HOUR", "THEME_DAY")) assertEquals("DAY", restore(old))
        for (old in listOf("VICE_CITY", "VICE_CITY_DUSK", "MIDNIGHT", "THEME_NIGHT")) assertEquals("VICE_CITY", restore(old))
        assertEquals("DAY", restore(null, "DAY")); assertEquals("VICE_CITY", restore(null, "NIGHT"))
        for (e in MapEnvironment.entries) assertEquals(e, MapEnvironmentChoice.resolve(e.name, 0.0, 0.0, Instant.EPOCH))
    }

    @Test fun theSwitchReturnsToAutomaticWhenItAgreesWithTheSun() {
        val day = MapEnvironment.DAY; val night = MapEnvironment.VICE_CITY
        assertEquals("VICE_CITY", MapEnvironmentChoice.toggled(day, day))
        assertEquals("AUTO", MapEnvironmentChoice.toggled(night, day))
        assertEquals("DAY", MapEnvironmentChoice.toggled(night, night))
        assertEquals("AUTO", MapEnvironmentChoice.toggled(day, night))
    }

    @Test fun neighbouringBuildingsHaveClearlyDifferentTones() {
        val tones = MapEnvironment.VICE_CITY.palette.buildings.map(::sum)
        assertTrue(tones.toSet().size >= 8 && tones.max() - tones.min() > 150)
    }

    @Test fun dayBuildingsAreGreyWithAFewBeigeOnesAndStandOutFromTheGround() {
        val day = MapEnvironment.DAY
        fun spread(c: Int) = listOf(c ushr 16 and 255, c ushr 8 and 255, c and 255).let { it.max() - it.min() }
        for (look in listOf(day.palette, day.far)) {
            val beige = look.buildings.filter { spread(it) > 20 }
            assertEquals(1, beige.size)
            assertTrue(look.buildings.map(::sum).let { it.max() - it.min() } > 200)
            val ground = sum(look.land)
            assertTrue(look.buildings.count { kotlin.math.abs(sum(it) - ground) > 60 } >= 6)
        }
        assertSame(MapEnvironment.VICE_CITY.palette, MapEnvironment.VICE_CITY.far)
        assertEquals(1f, DayDistance.share(12.0), 0f); assertEquals(0f, DayDistance.share(17.0), 0f)
        assertEquals(.5f, DayDistance.share((DayDistance.FAR + DayDistance.NEAR) / 2), .001f)
    }

    @Test fun detailFollowsTheDevice() {
        assertEquals(RenderDetail.LIGHT, RenderDetail.automatic(false, 8.0, 8, true))
        assertEquals(RenderDetail.LIGHT, RenderDetail.automatic(true, 8.0, 8, false))
        assertEquals(RenderDetail.BALANCED, RenderDetail.automatic(false, 4.0, 8, false))
        assertEquals(RenderDetail.FULL, RenderDetail.automatic(false, 7.6, 8, false))
        assertEquals(RenderDetail.LIGHT, RenderDetail.LIGHT.lower())
        assertFalse(RenderDetail.BALANCED.contactShadows)
    }

    @Test fun denserFogKeepsTheEndsOfTheSlider() {
        assertEquals(0, environmentFog(0)); assertEquals(255, environmentFog(100))
        assertTrue(environmentFog(35) in 120..150 && environmentFog(35) > MistPolicy.alpha(35))
    }
}
