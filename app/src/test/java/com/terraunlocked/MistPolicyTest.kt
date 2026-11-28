package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class MistPolicyTest {
    @Test fun defaultAndCycleRemainValid() {
        assertEquals(160,MistPolicy.DEFAULT)
        assertEquals(160,MistPolicy.restore(999))
        assertEquals(195,MistPolicy.next(160))
        assertEquals(230,MistPolicy.next(195))
        assertEquals(90,MistPolicy.next(230))
        assertEquals(125,MistPolicy.next(90))
        assertEquals(160,MistPolicy.next(125))
    }
}
