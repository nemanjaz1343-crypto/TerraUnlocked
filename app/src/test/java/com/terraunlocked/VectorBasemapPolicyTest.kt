package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Test

class VectorBasemapPolicyTest {
    @Test fun alignsZoomAcrossScreenDensitiesAndFractionalZooms() {
        val rasterWorld = 256.0 * Math.pow(2.0, 16.5)
        assertEquals(15.5, VectorCameraPolicy.zoom(rasterWorld, 1f), 1e-9)
        assertEquals(14.5, VectorCameraPolicy.zoom(rasterWorld, 2f), 1e-9)
    }

    @Test fun mapBearingTurnsTheBasemapInTheSameDirectionAsOverlays() {
        assertEquals(0.0, VectorCameraPolicy.bearing(0f), 1e-9)
        assertEquals(270.0, VectorCameraPolicy.bearing(90f), 1e-9)
        assertEquals(90.0, VectorCameraPolicy.bearing(-90f), 1e-9)
    }

    @Test fun defaultsToPublicLabelsAndRestoresSavedModes() {
        assertEquals(BasemapLabels.PUBLIC, BasemapLabels.restore(null))
        assertEquals(BasemapLabels.PUBLIC, BasemapLabels.restore("unknown"))
        assertEquals(BasemapLabels.ALL, BasemapLabels.restore("ALL"))
        assertEquals(BasemapLabels.NONE, BasemapLabels.restore("NONE"))
    }
}
