package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class MistPolicyTest {
    @Test fun elevatedLayerOnlyInTiltedStreetView() {
        assertEquals(0f,MistPolicy.lift(0.0,18.0,1000),0f)
        assertEquals(0f,MistPolicy.lift(48.0,12.0,1000),0f)
        assertTrue(MistPolicy.lift(48.0,18.0,1000)>0f)
        for(alpha in 0..255) {
            val upper=MistPolicy.upperAlpha(alpha,48.0)
            val base=MistPolicy.baseAlpha(alpha,upper)
            val combined=base+upper-base*upper/255.0
            assertEquals(alpha.toDouble(),combined,1.0)
        }
    }
    @Test fun migratesLegacyFogAndRespectsTheFullNewRange() {
        assertEquals(MistPolicy.DEFAULT, MistPolicy.restore(null, 160))
        assertTrue(MistPolicy.alpha(MistPolicy.DEFAULT) >= 160 * .36 * 1.5)
        assertEquals(0, MistPolicy.alpha(MistPolicy.restore(0, 230)))
        assertEquals(255, MistPolicy.alpha(MistPolicy.restore(100, 90)))
    }
}
