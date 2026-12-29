package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class RevealedGroundTest {
    private val lat = 25.0800
    private val lon = 55.1400
    private fun north(metres: Double) = lat + metres / 111320
    private fun fix(metres: Double, time: Long, manual: Boolean = false) =
        DiscoveryPoint(north(metres), lon, manual, time, 6f, 1.4f, 90)
    private fun place(id: String, metres: Double) = ReconObjective(id, id, "ARCH", north(metres), lon, "", "")

    @Test fun placesAppearOnlyBesideUncoveredGround() {
        val ground = RevealedGround()
        assertFalse(ground.near(lat, lon))
        ground.add(lat, lon)
        assertTrue(ground.near(lat, lon))
        // The grid is accurate to one 20 m cell.
        assertTrue(ground.near(north(75.0), lon))
        assertFalse(ground.near(north(130.0), lon))
    }

    @Test fun areaIsCountedOnce() {
        val ground = RevealedGround()
        ground.add(lat, lon)
        val once = ground.squareMetres
        assertEquals(Math.PI * 60 * 60, once, 1200.0)
        repeat(20) { ground.add(lat, lon) }
        assertEquals(once, ground.squareMetres, 0.0)
        ground.addLine(lat, lon, north(500.0), lon)
        assertEquals(500 * 120 + Math.PI * 60 * 60, ground.squareMetres, 5000.0)
    }

    @Test fun walkCountsOnlyWhatIsNew() {
        val earlier = (0..20).map { fix(it * 15.0, 1_000L + it * 10_000L) }
        val since = 1_000_000L
        val walk = (0..60).map { fix(it * 15.0, since + it * 10_000L) }
        val places = listOf(place("known", 100.0), place("found", 700.0), place("far", 1500.0))
        val result = WalkSummary.of(earlier + walk, emptyList(), since, places) { 900.0 }
        assertEquals(listOf("found"), result.places.map { it.id })
        assertEquals(600 * 120.0, result.newSquareMetres, 6000.0)
        assertEquals(1, result.trail.size)
        assertEquals("You lit up part of Dubai Marina", result.title("Dubai Marina"))
    }

    @Test fun groundDrawnByHandIsNotCreditedToTheWalk() {
        val since = 1_000_000L
        val walk = (0..20).map { fix(it * 15.0, since + it * 10_000L) }
        val drawn = (0..60).map { fix(it * 15.0, since + 500_000L, true) }
        val result = WalkSummary.of(walk + drawn, emptyList(), since, listOf(place("drawn", 700.0))) { 300.0 }
        assertEquals(0.0, result.newSquareMetres, 0.0)
        assertTrue(result.places.isEmpty())
        assertTrue(result.title("Dubai Marina").startsWith("A familiar walk"))
    }

    @Test fun cloudsStayOnTheGroundWhileZooming() {
        val world = 256.0 * 65536
        for (i in 0..50) {
            val x = .6532 * world + i * 31
            val y = .4271 * world + i * 17
            val here = FogClouds.at(x, y, world)
            assertTrue(here in 0f..1f)
            // Passing a whole zoom level must not make the pattern jump.
            assertEquals(here, FogClouds.at(x * 1.0005, y * 1.0005, world * 1.0005), .02f)
            assertEquals(here, FogClouds.at(x * .9995, y * .9995, world * .9995), .02f)
        }
    }
}
