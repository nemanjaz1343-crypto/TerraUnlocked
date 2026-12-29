package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class ExpeditionPlannerTest {
    private val lat = 25.0790
    private val lon = 55.1400
    private fun far(a: ReconObjective, b: ReconObjective) = GlobalObjectivePolicy.distanceMetres(a.latitude, a.longitude, b.latitude, b.longitude)

    @Test fun marinaGivesAWalkForEveryAmountOfTime() {
        for (time in ExpeditionTime.entries) for (seed in 0..20) {
            val route = ExpeditionPlanner.compose(lat, lon, ReconObjectives.all, time, seed)!!
            assertTrue(route.stops.size in 2..time.stops)
            assertEquals(route.stops.size, route.stops.map { it.id }.toSet().size)
            assertTrue("${route.metres}", route.metres <= time.metres + 1)
            assertTrue(route.stops.zipWithNext().all { (a, b) -> far(a, b) >= 120 })
        }
    }

    @Test fun anotherWalkIsReallyAnother() {
        val walks = (0..12).map { seed -> ExpeditionPlanner.compose(lat, lon, ReconObjectives.all, ExpeditionTime.TWO_HOURS, seed)!!.stops.map { it.id } }
        assertTrue(walks.toSet().size >= 3)
        assertEquals(walks[4], ExpeditionPlanner.compose(lat, lon, ReconObjectives.all, ExpeditionTime.TWO_HOURS, 4)!!.stops.map { it.id })
    }

    @Test fun nothingWithinReachGivesNoWalk() {
        assertNull(ExpeditionPlanner.compose(10.0, 10.0, ReconObjectives.all, ExpeditionTime.HALF_DAY, 1))
        assertNull(ExpeditionPlanner.compose(lat, lon, emptyList(), ExpeditionTime.HOUR, 1))
    }

    @Test fun journalTextKeepsFactsAndPlaces() {
        val body = ExpeditionPlanner.record(listOf("Pier 7", "Marina Beach / JBR"), "2.4 km", 70 * 60_000L)
        assertEquals("2 places · 2.4 km · 1 h 10 min", ExpeditionPlanner.facts(body))
        assertEquals(listOf("Pier 7", "Marina Beach / JBR"), ExpeditionPlanner.names(body))
        assertEquals("1 place · 300 m", ExpeditionPlanner.facts(ExpeditionPlanner.record(listOf("Pier 7"), "300 m", 3 * 86_400_000L)))
    }

    @Test fun titleFollowsTheClock() {
        assertEquals("Dubai Marina after dark", ExpeditionPlanner.title("Dubai Marina", 22))
        assertEquals("The city at dusk", ExpeditionPlanner.title(null, 17))
    }
}
