package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class LocateZoomPolicyTest {
    @Test fun firstTapMovesWorldAndCityViewsToStreetLevel() {
        for(zoom in listOf(2.0,10.0,15.0,16.0))
            assertEquals(17.5,LocateZoomPolicy.next(zoom,22.0),0.0001)
    }
    @Test fun subsequentTapZoomsCloserAndRespectsMaximum() {
        assertTrue(LocateZoomPolicy.next(18.0,22.0)>18.0)
        assertEquals(19.0,LocateZoomPolicy.next(18.9,19.0),0.0001)
        assertEquals(16.0,LocateZoomPolicy.next(4.0,16.0),0.0001)
    }
    @Test fun approximateFixUsesWiderViewAndNeverZoomsOut() {
        assertEquals(16.0,LocateZoomPolicy.next(3.0,22.0,90f),0.0001)
        assertEquals(15.0,LocateZoomPolicy.next(3.0,22.0,250f),0.0001)
        assertEquals(18.0,LocateZoomPolicy.next(18.0,22.0,250f),0.0001)
    }
}
