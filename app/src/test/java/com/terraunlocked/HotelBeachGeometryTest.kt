package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class HotelBeachGeometryTest {
    private fun rect(x:Double,y:Double,w:Double,h:Double)=listOf(listOf(
        BeachAccessPolicy.XY(x,y),BeachAccessPolicy.XY(x+w,y),
        BeachAccessPolicy.XY(x+w,y+h),BeachAccessPolicy.XY(x,y+h),BeachAccessPolicy.XY(x,y)
    ))

    @Test fun catalogMatchesOnlyNamedNearbyHotel() {
        assertEquals(8,HotelBeachCatalog.sites.size)
        assertEquals("address_jbr",HotelBeachCatalog.match("Address Beach Resort",25.07271,55.12671)?.id)
        assertEquals("royal_meridien",HotelBeachCatalog.match("Le Royal Méridien Beach Resort & Spa",25.08534,55.13960)?.id)
        assertNull(HotelBeachCatalog.match("Address Beach Resort",25.5,55.5))
        assertNull(HotelBeachCatalog.match("Unnamed hotel",25.07271,55.12671))
    }

    @Test fun clipOnlyActualSharedArea() {
        val beach=rect(55.13,25.08,.002,.001)
        val hotel=rect(55.131,25.0805,.002,.002)
        val parts=HotelBeachGeometry.intersection(beach,hotel)
        assertEquals(1,parts.size)
        val ring=parts.single().first()
        assertEquals(55.131,ring.minOf{it.lon},1e-8)
        assertEquals(55.132,ring.maxOf{it.lon},1e-8)
        assertEquals(25.0805,ring.minOf{it.lat},1e-8)
        assertEquals(25.081,ring.maxOf{it.lat},1e-8)
        assertTrue(HotelBeachGeometry.intersection(beach,rect(55.14,25.08,.002,.001)).isEmpty())
        assertTrue(HotelBeachGeometry.intersection(emptyList(),hotel).isEmpty())
    }
}
