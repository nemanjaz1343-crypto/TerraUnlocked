package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class MistPolicyTest {
    @Test fun migratesLegacyFogAndRespectsTheFullNewRange() {
        assertEquals(MistPolicy.DEFAULT, MistPolicy.restore(null, 160))
        assertTrue(MistPolicy.alpha(MistPolicy.DEFAULT) >= 160 * .36 * 1.5)
        assertEquals(0, MistPolicy.alpha(MistPolicy.restore(0, 230)))
        assertEquals(255, MistPolicy.alpha(MistPolicy.restore(100, 90)))
    }
}
