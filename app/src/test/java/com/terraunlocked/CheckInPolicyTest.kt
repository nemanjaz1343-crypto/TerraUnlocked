package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class CheckInPolicyTest {
    @Test fun radiusIncludes200Metres() {
        assertEquals(CheckInPolicy.State.READY,CheckInPolicy.state(199.9f,12f,1000))
        assertEquals(CheckInPolicy.State.READY,CheckInPolicy.state(200f,35f,30000))
        assertEquals(CheckInPolicy.State.OUT_OF_RANGE,CheckInPolicy.state(200.1f,12f,1000))
    }
    @Test fun invalidAndStaleFixesNeverUnlock() {
        for(a in listOf(Float.NaN,0f,-1f,35.1f))
            assertEquals(CheckInPolicy.State.WAITING_FOR_GPS,CheckInPolicy.state(10f,a,1000))
        for(age in listOf(-1L,30001L))
            assertEquals(CheckInPolicy.State.WAITING_FOR_GPS,CheckInPolicy.state(10f,12f,age))
        assertEquals(CheckInPolicy.State.WAITING_FOR_GPS,CheckInPolicy.state(null,12f,1))
        assertEquals(CheckInPolicy.State.WAITING_FOR_GPS,CheckInPolicy.state(Float.NaN,12f,1))
    }
    @Test fun completedPlaceRemainsVisitedWithoutGps() {
        assertEquals(CheckInPolicy.State.VISITED,CheckInPolicy.state(null,Float.NaN,Long.MAX_VALUE,true))
    }
}
