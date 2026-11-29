package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

class DestinationBuildingPolicyTest {
    @Test fun picksTheSmallestVisiblePartContainingTheDestination() {
        val exterior = building(1, square(0.0, 0.0, 10.0), 8)
        val tower = building(2, square(2.0, 2.0, 4.0), 70)
        val hidden = building(3, square(3.0, 3.0, 1.0), 4).apply {
            addBooleanProperty("hide_3d", true)
        }
        assertEquals(DestinationBuilding(2, 70.0),
            DestinationBuildingPolicy.find(listOf(exterior, hidden, tower), 3.5, 3.5, true))
        assertEquals(DestinationBuilding(3, 0.0),
            DestinationBuildingPolicy.find(listOf(exterior, hidden, tower), 3.5, 3.5, false))
    }

    @Test fun samplesInACourtyardOrBesideTheFootprintHaveNoBuilding() {
        val geometry = listOf(
            listOf(square(0.0, 0.0, 6.0), square(2.0, 2.0, 2.0)),
            listOf(square(12.0, 0.0, 6.0))
        )
        val feature = Feature.fromGeometry(MultiPolygon.fromLngLats(geometry), null, "419")
        val features = listOf(feature)
        assertNull(DestinationBuildingPolicy.find(features, 3.0, 3.0, true))
        assertNull(DestinationBuildingPolicy.find(features, 7.0, 2.0, true))
        assertEquals(419L, DestinationBuildingPolicy.find(features, 13.0, 2.0, true)?.id)
    }

    @Test fun roofFollowsTheSameHeightCurveAsTheBuilding() {
        assertEquals(0.20, DestinationBuildingPolicy.heightScale(14.0), 1e-9)
        assertEquals(0.34, DestinationBuildingPolicy.heightScale(15.0), 1e-9)
        assertEquals(0.64, DestinationBuildingPolicy.heightScale(20.0), 1e-9)
        assertEquals(1.0, DestinationBuildingPolicy.roofScale(0.0, 18.0, 25.0, 1e8, 1000), 1e-9)
        assertTrue(DestinationBuildingPolicy.roofScale(100.0, 18.0, 25.0, 1e8, 1000) > 1.0)
    }

    private fun building(id: Long, ring: List<Point>, height: Int) =
        Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)), null, id.toString()).apply {
            addNumberProperty("render_height", height)
        }

    private fun square(x: Double, y: Double, width: Double) = listOf(
        Point.fromLngLat(x,y), Point.fromLngLat(x+width,y), Point.fromLngLat(x+width,y+width),
        Point.fromLngLat(x,y+width), Point.fromLngLat(x,y)
    )
}
