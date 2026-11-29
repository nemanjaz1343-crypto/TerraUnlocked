package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HologramCameraTest {
    @Test fun tiltedGroundProjectionMatchesMapOverlayWarpAtDifferentHeadings() {
        val width = 900
        val height = 1400
        for (bearing in listOf(0.0, 40.0, 90.0, 275.0)) {
            val flat = HologramCamera(width, height, 0.0, bearing, 25.0683, 55.1418, 64e6)
            val tilted = HologramCamera(width, height, 48.0, bearing, 25.0683, 55.1418, 64e6)
            val point = checkNotNull(flat.project(25.0678, 55.1431, 0.0))
            val matrix = tilted.groundMatrix()
            val w = matrix[6] * point.x + matrix[7] * point.y + matrix[8]
            val expected = checkNotNull(tilted.project(25.0678, 55.1431, 0.0))
            assertEquals(expected.x, (matrix[0] * point.x + matrix[1] * point.y + matrix[2]) / w, 0.01f)
            assertEquals(expected.y, (matrix[3] * point.x + matrix[4] * point.y + matrix[5]) / w, 0.01f)
        }
    }

    @Test fun roofAndBeamShareOneAnchorAsCameraMovesRotatesAndZooms() {
        for (shift in listOf(-0.0002, 0.0, 0.00025)) {
            for (zoomWorld in listOf(16e6, 64e6, 128e6)) {
                val camera = HologramCamera(900, 1400, 48.0, shift * 100000, 25.0683 + shift,
                    55.1418, zoomWorld)
                val base = checkNotNull(camera.project(25.0683, 55.1418, 0.0))
                val roof = checkNotNull(camera.project(25.0683, 55.1418, 145.0))
                val top = checkNotNull(camera.project(25.0683, 55.1418, 210.0))
                assertTrue(top.y < roof.y && roof.y < base.y)
                val cross = (roof.x - base.x) * (top.y - base.y) -
                    (roof.y - base.y) * (top.x - base.x)
                assertEquals(0f, cross, 0.035f)
            }
        }
        val above = HologramCamera(900, 1400, 0.0, 0.0, 25.0683, 55.1418, 64e6)
        assertNotNull(above.project(25.0683, 55.1418, 145.0))
        assertEquals(above.project(25.0683, 55.1418, 0.0), above.project(25.0683, 55.1418, 145.0))
    }

    @Test fun activationLightsTheRoofThenSendsOnePulseBeforeShowingTheName() {
        assertEquals(HologramPhase(0f, 0f, 0f), HologramPhase.at(0))
        assertTrue(HologramPhase.at(90).roof > 0f)
        assertEquals(0f, HologramPhase.at(90).beam, 0f)
        assertTrue(HologramPhase.at(300).beam in 0.1f..0.9f)
        assertEquals(0f, HologramPhase.at(500).label, 0f)
        assertEquals(HologramPhase(1f, 1f, 1f), HologramPhase.at(700))
        assertEquals(HologramPhase.at(700), HologramPhase.at(30000))
    }
}
