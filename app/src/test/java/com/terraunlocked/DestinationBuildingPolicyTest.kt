package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

class DestinationBuildingPolicyTest {
    @Test fun anchorAvoidsAnOpenCourtyard() {
        val rings=listOf(square(0.0,0.0,10.0),square(2.0,2.0,6.0))
        val anchor=requireNotNull(DestinationBuildingPolicy.interior(rings))
        assertEquals(true,DestinationBuildingPolicy.contains(rings,anchor.longitude(),anchor.latitude()))
        assertNull(DestinationBuildingPolicy.interior(emptyList()))
    }

    @Test fun picksTheSmallestVisiblePartContainingTheDestination() {
        val exterior = building(1, square(0.0, 0.0, 10.0), 8)
        val tower = building(2, square(2.0, 2.0, 4.0), 70)
        val hidden = building(3, square(3.0, 3.0, 1.0), 4).apply {
            addBooleanProperty("hide_3d", true)
        }
        val selected = DestinationBuildingPolicy.find(listOf(exterior, hidden, tower), 3.5, 3.5, true)
        assertEquals(2L, selected?.id)
        assertEquals(70.0, selected?.height ?: -1.0, 1e-9)
        assertEquals(1, selected?.rings?.size)
        val flat = DestinationBuildingPolicy.find(listOf(exterior, hidden, tower), 3.5, 3.5, false)
        assertEquals(3L, flat?.id)
        assertEquals(0.0, flat?.height ?: -1.0, 1e-9)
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

    @Test fun visualAnchorUsesInteriorRoofCentreWithoutMovingUnmatchedPoint() {
        val ring=listOf(square(55.145,25.086,.0003))
        val anchor=DestinationBuildingPolicy.visualAnchor(ring,55.14505,25.08605)
        assertEquals(55.14515,anchor.longitude(),1e-8)
        assertEquals(25.08615,anchor.latitude(),1e-8)
        val unmatched=DestinationBuildingPolicy.visualAnchor(ring,55.146,25.087)
        assertEquals(55.146,unmatched.longitude(),1e-8)
    }
    @Test fun roofFollowsTheSameHeightCurveAsTheBuilding() {
        assertEquals(0.20, DestinationBuildingPolicy.heightScale(14.0), 1e-9)
        assertEquals(0.34, DestinationBuildingPolicy.heightScale(15.0), 1e-9)
        assertEquals(0.64, DestinationBuildingPolicy.heightScale(20.0), 1e-9)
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
