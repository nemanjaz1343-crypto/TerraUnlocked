package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class MistPolicyTest {
    @Test fun zoomTransitionPreservesUnexploredOpacity() {
        for(alpha in listOf(0,64,128,255))for(step in 0..10) {
            val uniform=MistPolicy.uniformAlpha(alpha,step/10f)
            val remaining=MistPolicy.remainingAlpha(alpha,uniform)
            assertEquals(alpha.toDouble(),uniform+remaining-uniform*remaining/255.0,1.0)
        }
    }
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
        // Thin fog of earlier versions becomes denser; no fog and dense fog stay as chosen.
        assertEquals(listOf(0, MistPolicy.DEFAULT, MistPolicy.DEFAULT, 90), listOf(0, 1, 35, 90).map(MistPolicy::denser))
        assertTrue(MistPolicy.alpha(MistPolicy.DEFAULT) >= 160 * .36 * 1.5)
        assertEquals(0, MistPolicy.alpha(MistPolicy.restore(0, 230)))
        assertEquals(255, MistPolicy.alpha(MistPolicy.restore(100, 90)))
    }
}
