package com.terraunlocked

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class MarinaTowersTest {
    @After fun restoreScale() { DestinationBuildingPolicy.fixedHeight = null }

    @Test fun everyTowerIsSolidFromTheGroundToItsRealHeight() {
        for (near in listOf(true, false)) MarinaTowers.prisms(near).groupBy { it.tower }.let { towers ->
            assertEquals(MarinaTowers.all.size, towers.size)
            towers.forEach { (index, prisms) ->
                val tower = MarinaTowers.all[index]
                var reached = 0.0
                prisms.sortedBy { it.base }.forEach {
                    assertTrue("${tower.name} has a gap at $reached", it.base <= reached + 1e-6)
                    assertTrue(it.top > it.base)
                    assertEquals(it.ring.first(), it.ring.last())
                    reached = maxOf(reached, it.top)
                }
                assertEquals(tower.name, tower.height, reached, 1e-6)
            }
        }
    }

    @Test fun distantShapesAreMuchLighter() {
        val near = MarinaTowers.prisms(true).size
        assertTrue("$near", near < 400)
        assertTrue(MarinaTowers.prisms(false).size * 2 < near)
    }

    @Test fun cayanTurnsClockwiseAndDamacPeaksOnTheSouthWestSide() {
        val cayan = MarinaTowers.prisms(true).filter { it.tower == 0 }
        fun bearing(p: MarinaTowers.Prism): Double {
            val lon = p.ring.dropLast(1).map { it.longitude() }.average(); val lat = p.ring.dropLast(1).map { it.latitude() }.average()
            return Math.toDegrees(Math.atan2((p.ring[0].longitude() - lon) * Math.cos(Math.toRadians(lat)), p.ring[0].latitude() - lat))
        }
        assertEquals(90.0 / 72, (bearing(cayan[1]) - bearing(cayan[0]) + 360) % 360, .01)
        val damac = MarinaTowers.all.indexOfFirst { it.name.startsWith("DAMAC") }
        val slices = MarinaTowers.prisms(true).filter { it.tower == damac }
        assertTrue(slices.last().ring.map { it.longitude() }.average() < slices.first().ring.map { it.longitude() }.average())
    }

    @Test fun tappingOneLayerSelectsTheWholeTower() {
        val slice = MarinaTowers.geoJson(true).features()!!.first()
        val whole = MarinaTowers.whole(slice)
        assertEquals("Cayan Tower", whole.getStringProperty("name"))
        assertEquals(306.4, whole.getNumberProperty("render_height").toDouble(), 1e-9)
        assertEquals("1955272552", whole.id())
    }

    @Test fun fixedHeightReplacesTheZoomCurve() {
        DestinationBuildingPolicy.fixedHeight = 1.0
        assertEquals(1.0, DestinationBuildingPolicy.heightScale(14.0), 0.0)
        assertEquals(1.0, DestinationBuildingPolicy.heightScale(20.0), 0.0)
        assertNull(BuildingHeightSetting.fraction(BuildingHeightSetting.AUTO))
        assertEquals(1.0, BuildingHeightSetting.fraction(BuildingHeightSetting.MAX)!!, 0.0)
        assertEquals("100% / REAL HEIGHT", BuildingHeightSetting.title(BuildingHeightSetting.MAX))
    }
}
