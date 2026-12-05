package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class IndoorPositionPreviewTest {
    @Test fun weakFixesShowWithoutBecomingTrusted() {
        val now=100000L
        for(accuracy in listOf(83.2f,100f,131.5f,141.8f,250f)) {
            assertTrue(GpsDisplayPolicy.previewAccepts(accuracy,now-1000L,now,0L))
            assertFalse(GpsDisplayPolicy.accepts(true,accuracy,now-1000L,now,0L))
            assertFalse(GpsDisplayPolicy.accepts(false,accuracy,now-1000L,now,0L))
        }
        assertFalse(GpsDisplayPolicy.previewAccepts(100f,now-1000L,now,now-10000L))
        assertFalse(GpsDisplayPolicy.previewAccepts(100f,now-31000L,now,0L))
        assertFalse(GpsDisplayPolicy.previewAccepts(301.5f,now-1000L,now,0L))
        assertFalse(GpsDisplayPolicy.previewAccepts(Float.NaN,now-1000L,now,0L))
        assertTrue(GpsDisplayPolicy.accepts(false,15f,now-1000L,now,0L))
    }
    @Test fun preferUsefulNetworkPreviewAndExpireOldEstimates() {
        assertTrue(GpsDisplayPolicy.preferPreview(100f,99900L,140f,99000L,100000L))
        assertFalse(GpsDisplayPolicy.preferPreview(140f,99900L,100f,99000L,100000L))
        assertTrue(NetworkEstimatePolicy.showIndoorPreview(100f,50L,26000L))
        assertFalse(NetworkEstimatePolicy.showIndoorPreview(100f,50L,1000L))
        assertFalse(NetworkEstimatePolicy.showIndoorPreview(100f,31000L,26000L))
    }
}
