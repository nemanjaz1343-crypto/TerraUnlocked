package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class SpatialLayoutPolicyTest {
    @Test fun snapIsCentralAndEachActionRemainsPresent() {
        val order=SpatialLayoutPolicy.toolbarOrder
        assertEquals(2,order[3])
        assertEquals(4,order[2])
        assertEquals((0..6).toSet(),order.toSet())
    }
    @Test fun expandedSheetReservesUtilityStripAndFooter() {
        for(height in listOf(320f,400f,560f,720f)) {
            assertFalse(SpatialLayoutPolicy.scrollWholeSheet(height))
            val content=SpatialLayoutPolicy.informationHeightDp(height)
            assertTrue(content>0)
            assertTrue(content+SpatialLayoutPolicy.FOOTER_RESERVE_DP+SpatialLayoutPolicy.BOTTOM_RESERVE_DP<=height)
        }
    }
    @Test fun shortLandscapeUsesWholeSheetScrolling() {
        assertTrue(SpatialLayoutPolicy.scrollWholeSheet(280f))
        assertTrue(SpatialLayoutPolicy.scrollWholeSheet(160f))
    }
}
