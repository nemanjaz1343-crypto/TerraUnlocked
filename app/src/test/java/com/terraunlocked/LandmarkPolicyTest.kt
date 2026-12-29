package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class LandmarkPolicyTest {
    private fun place(id: String, name: String, brief: String, lat: Double = 25.078, lon: Double = 55.139, category: String = "ARCH") =
        ReconObjective(id, name, category, lat, lon, brief, "")

    @Test fun heightComesFromTheMappedFacts() {
        assertEquals(395.0, LandmarkPolicy.height(place("osm_way_1", "A", "Apartments · Marina Street · 395 m · 89 floors")), 0.0)
        assertEquals(196.8, LandmarkPolicy.height(place("osm_way_1", "A", "Apartments · 196.8 m")), 0.0)
        assertEquals(170.0, LandmarkPolicy.height(place("osm_way_1", "A", "Commercial · 50 floors · 2007")), .001)
        assertEquals(0.0, LandmarkPolicy.height(place("osm_way_1", "A", "Building · 12 Mile Road")), 0.0)
    }

    @Test fun onlyOrdinaryHighRisesLoseTheirMarker() {
        assertTrue(LandmarkPolicy.tower(place("osm_way_1", "A", "Skyscraper")))
        assertTrue(LandmarkPolicy.tower(place("osm_way_1", "A", "Apartments · 180 m")))
        assertFalse(LandmarkPolicy.tower(place("osm_way_1", "A", "Attraction · 828 m")))
        assertFalse(LandmarkPolicy.tower(place("osm_way_1", "A", "OpenStreetMap • theme_park")))
        assertFalse(LandmarkPolicy.tower(place("osm_way_1", "Villa", "Residential · Some Architect")))
        assertFalse(LandmarkPolicy.tower(place("osm_way_1", "A", "Museum · 180 m", category = "ART")))
        assertFalse(LandmarkPolicy.tower(place("saved_1", "Mine", "Apartments · 180 m")))
        assertFalse(LandmarkPolicy.tower(place("almas", "Almas Tower", "Skyscraper")))
    }

    @Test fun aDenseDistrictKeepsItsThreeTallestAndOthersKeepTheirOwn() {
        val dense = (1..40).map { place("osm_way_$it", "Tower $it", "Apartments · ${150 + it} m", 25.078 + it * .00005) }
        val far = place("osm_way_99", "Lone Tower", "Office · 151 m", 25.30, 55.30)
        val choice = LandmarkPolicy.choose((dense + far).shuffled(java.util.Random(4)))
        assertEquals(setOf("osm_way_40", "osm_way_39", "osm_way_38", "osm_way_99"), choice.landmarks)
        assertEquals(37, choice.ordinary.size)
    }

    @Test fun curatedLandmarksTakePartInTheLimitAndHideTheirMappedTwin() {
        val almas = place("almas", "Almas Tower", "Distinctive lakefront tower", 25.0690, 55.1411)
        val twin = place("osm_way_1137607706", "Almas Tower", "Commercial · 360 m", 25.0691, 55.1412)
        val others = (1..5).map { place("osm_way_$it", "Lake $it", "Apartments · ${200 + it} m", 25.0695, 55.1415) }
        val choice = LandmarkPolicy.choose(others + twin + almas)
        assertEquals(setOf("osm_way_5", "osm_way_4"), choice.landmarks)
        assertTrue(twin.id in choice.ordinary && almas.id !in choice.ordinary)
    }

    @Test fun landmarkBuildingsUseTheTileNumbering() {
        val ids = LandmarkPolicy.tileIds(setOf("osm_way_186351097", "osm_relation_5"))
        assertTrue(1863510972L in ids && 11376077062L in ids)
        assertFalse(ids.any { it == 52L || it == 53L })
    }

    @Test fun burjKhalifaPointsAtItsBuilding() {
        val burj = GlobalWorldLandmarks.all.first { it.id == "world_burj_khalifa" }
        assertTrue(GlobalObjectivePolicy.distanceMetres(burj.latitude, burj.longitude, 25.1970336, 55.2741329) < 30)
    }
}
