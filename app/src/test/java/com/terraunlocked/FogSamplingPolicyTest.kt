package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class FogSamplingPolicyTest {
    @Test fun wideZoomUsesFinerSamplesWithBoundedAllocation() {
        val wide=FogCachePolicy.rasterDivisor(4f,1080,1920,960)
        val close=FogCachePolicy.rasterDivisor(70f,1080,1920,960)
        assertTrue(wide<6f)
        assertTrue(wide<=close)
        val large=FogCachePolicy.rasterDivisor(4f,2400,3200,1600)
        assertTrue(((2400+3200.0)*(3200+3200.0)/(large*large))<=1_100_001)
    }
    @Test fun coverageIsMonotoneAndSmallRevealsDoNotBecomeHardEdges() {
        val values=(0..255).map{FogCachePolicy.revealAlpha(it.toFloat(),3f,false)}
        assertEquals(0,values.first())
        assertTrue(values[64] in 1..254)
        assertTrue(values.zipWithNext().all{it.first<=it.second})
    }
}
