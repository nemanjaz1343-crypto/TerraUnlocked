package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class BeachAccessPolicyTest {
    @Test fun accessIsConservative() {
        assertEquals(BeachAccess.PUBLIC,BeachAccessPolicy.classify("yes","no"))
        assertEquals(BeachAccess.PAID,BeachAccessPolicy.classify("yes","yes"))
        assertEquals(BeachAccess.PRIVATE,BeachAccessPolicy.classify("customers","yes"))
        assertEquals(BeachAccess.PRIVATE,BeachAccessPolicy.classify("private","no"))
        assertEquals(BeachAccess.PRIVATE,BeachAccessPolicy.classify("yes","no",false,"no"))
        assertEquals(BeachAccess.UNKNOWN,BeachAccessPolicy.classify("",""))
        assertEquals(BeachAccess.UNKNOWN,BeachAccessPolicy.classify("","yes"))
        assertEquals(BeachAccess.UNKNOWN,BeachAccessPolicy.classify("yes","no",true))
        assertNotNull(BeachAccessPolicy.officialPublic("Kite Beach",25.17,55.20))
        assertNull(BeachAccessPolicy.officialPublic("Kite Beach",36.0,25.0))
        assertNull(BeachAccessPolicy.officialPublic("Unnamed beach",25.17,55.20))
        assertNull(BeachAccessPolicy.officialPublic("JBR Beach",25.08,55.13))
    }
    @Test fun multipolygonRingsAreJoinedWithoutInventingEdges() {
        val a=BeachAccessPolicy.XY(0.0,0.0)
        val b=BeachAccessPolicy.XY(1.0,0.0)
        val c=BeachAccessPolicy.XY(1.0,1.0)
        val d=BeachAccessPolicy.XY(0.0,1.0)
        val ring=BeachAccessPolicy.joinRings(listOf(listOf(a,b),listOf(c,b),listOf(c,d,a)))!!.single()
        assertEquals(listOf(a,b,c,d,a),ring)
        assertTrue(BeachAccessPolicy.contains(ring,BeachAccessPolicy.XY(.5,.5)))
        assertFalse(BeachAccessPolicy.contains(ring,BeachAccessPolicy.XY(2.0,.5)))
        assertNull(BeachAccessPolicy.joinRings(listOf(listOf(a,b),listOf(c,d))))
    }
}
