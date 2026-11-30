package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

class MarineLightsTest {
    @Test fun deterministicOceanSamplesAvoidHolesEdgesAndDuplicates() {
        fun square(r:Double)=listOf(Point.fromLngLat(-r,-r),Point.fromLngLat(r,-r),
            Point.fromLngLat(r,r),Point.fromLngLat(-r,r),Point.fromLngLat(-r,-r))
        val ocean=Feature.fromGeometry(Polygon.fromLngLats(listOf(square(.022),square(.006))))
        val features=listOf(ocean,ocean)
        val result=MarineLights.sample(features,0.0,0.0,.024,12)
        assertEquals(12,result.size)
        assertEquals(12,result.map {it.id()}.toSet().size)
        assertEquals(result,MarineLights.sample(features,0.0,0.0,.024,12))
        for(feature in result) {
            val point=feature.geometry() as Point
            val distance=maxOf(kotlin.math.abs(point.latitude()),kotlin.math.abs(point.longitude()))
            assertTrue(distance>.0066)
            assertTrue(distance<.0214)
        }
        assertTrue(MarineLights.sample(emptyList(),0.0,0.0,.024,12).isEmpty())
        assertTrue(MarineLights.sample(features,0.0,179.99,.024,12).isEmpty())
    }
}
