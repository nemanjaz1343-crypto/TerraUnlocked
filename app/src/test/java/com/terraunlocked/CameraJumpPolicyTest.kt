package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class CameraJumpPolicyTest {
    @Test fun zoomsInFromAfarButNotWhenAlreadyClose() {
        assertEquals(18.0, CameraJumpPolicy.targetZoom(13.0, 21.0), 0.0)
        assertEquals(17.5, CameraJumpPolicy.targetZoom(17.5, 21.0), 0.0)
        assertEquals(20.0, CameraJumpPolicy.targetZoom(20.0, 21.0), 0.0)
        assertEquals(17.0, CameraJumpPolicy.targetZoom(13.0, 17.0), 0.0)
    }

    @Test fun tallAndUnknownBuildingsKeepTheCameraFurtherAway() {
        // 400 m above the ground at zoom 17: a 100 m building allows less than one more level.
        assertEquals(17.737, CameraJumpPolicy.zoomForHeight(17.0, 400.0, 100.0), .001)
        assertTrue(CameraJumpPolicy.zoomForHeight(17.0, 400.0, 400.0) < 16.0)
        assertTrue(CameraJumpPolicy.zoomForHeight(17.0, 400.0, null) < 17.0)
        assertEquals(18.0, CameraJumpPolicy.zoomForHeight(17.0, 400.0, 8.0), 0.0)
        assertEquals(15.5, CameraJumpPolicy.zoomForHeight(17.0, 400.0, 2_000.0), 0.0)
        assertEquals(16.0, CameraJumpPolicy.targetZoom(15.7, 21.0, 16.0) + .3, 1e-9)
    }

    @Test fun leavesTheCameraOnlyWhenThePlaceIsCloseAndReadable() {
        assertTrue(CameraJumpPolicy.staysPut(18.2, 18.2, 500f, 900f, 1080, 2000))
        assertFalse(CameraJumpPolicy.staysPut(14.0, 18.0, 500f, 900f, 1080, 2000))
        assertFalse(CameraJumpPolicy.staysPut(18.2, 18.2, 20f, 900f, 1080, 2000))
        assertFalse(CameraJumpPolicy.staysPut(18.2, 18.2, 500f, 1800f, 1080, 2000))
    }

    @Test fun thePlaceMovesSteadilyTowardsTheMiddleWhileZooming() {
        for (change in listOf(0.0, 1.0, 5.0, 12.0)) {
            var last = 1.0
            for (step in 1..100) {
                val t = step / 100.0
                val offset = (1 - CameraJumpPolicy.travel(t, change)) * 2.0.pow(change * t)
                assertTrue("$change $t", offset <= last + 1e-9)
                last = offset
            }
            assertEquals(0.0, last, 1e-9)
        }
    }

    @Test fun theWayBackMirrorsTheWayIn() {
        for (step in 0..10) {
            val t = step / 10.0
            assertEquals(1 - CameraJumpPolicy.travel(1 - t, 4.0), CameraJumpPolicy.travel(t, -4.0), 1e-9)
        }
    }

    @Test fun coordinatesSurviveTheRoundTripAndTheDateLine() {
        assertEquals(25.08, CameraJumpPolicy.latitude(CameraJumpPolicy.mercator(25.08)), 1e-9)
        assertEquals(-179.0, CameraJumpPolicy.longitude(179.0, -179.0, 1.0), 1e-9)
        assertEquals(55.5, CameraJumpPolicy.longitude(55.0, 56.0, .5), 1e-9)
        assertTrue(CameraJumpPolicy.duration(15.0) <= 900)
    }

    @Test fun longFlightsRiseAndShortOnesDoNot() {
        assertEquals(0.0, CameraJumpPolicy.dip(300.0, 25.0, 17.0, 18.0, 400), 0.0)
        val dip = CameraJumpPolicy.dip(5_500_000.0, 48.0, 16.0, 17.0, 400)
        assertTrue("$dip", dip in 8.0..14.0)
        val shares = CameraJumpPolicy.hop(16.0, 17.0, dip)
        assertEquals(0.0, shares.first(), 0.0); assertEquals(1.0, shares.last(), 1e-9)
        assertTrue(shares.toList().zipWithNext().all { (a, b) -> b >= a })
        // Almost all of the distance is covered while the camera is high.
        assertTrue(shares[16] < .05 && shares[48] > .95)
        assertEquals(16.0, CameraJumpPolicy.zoom(0.0, 16.0, 17.0, dip), 0.0)
        assertEquals(17.0, CameraJumpPolicy.zoom(1.0, 16.0, 17.0, dip), 0.0)
        assertTrue(CameraJumpPolicy.hopDuration(14.0) <= 2200)
    }

    @Test fun areasFitTheScreen() {
        val city = CameraJumpPolicy.zoomForBounds(20.2, 45.0, 20.6, 44.6, 400, 800)
        val country = CameraJumpPolicy.zoomForBounds(18.8, 46.2, 23.0, 42.2, 400, 800)
        assertTrue("$city", city in 9.0..12.0); assertTrue("$country", country in 5.0..8.0)
        assertTrue(CameraJumpPolicy.zoomForBounds(179.0, 1.0, -179.0, -1.0, 400, 800) > 6)
    }
}
