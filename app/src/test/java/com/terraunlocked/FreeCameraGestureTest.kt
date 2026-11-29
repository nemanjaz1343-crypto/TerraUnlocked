package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Test

class FreeCameraGestureTest {
    @Test fun symmetricPinchZoomsEvenWhenTheCenterDrifts() {
        assertEquals(TwoFingerGesture.ZOOM,FreeCameraGesture.classify(38f,4f,4f,21f,9f))
    }

    @Test fun aTwistWithSmallSpanAndCenterChangesRotatesOnly() {
        assertEquals(TwoFingerGesture.ROTATE,FreeCameraGesture.classify(4f,-26f,3f,13f,9f))
    }

    @Test fun parallelVerticalMotionTiltsAndHorizontalMotionDoesNot() {
        assertEquals(TwoFingerGesture.TILT,FreeCameraGesture.classify(4f,2f,6f,-31f,9f))
        assertEquals(TwoFingerGesture.WAIT,FreeCameraGesture.classify(3f,2f,21f,12f,9f))
        assertEquals(TwoFingerGesture.WAIT,FreeCameraGesture.classify(2f,3f,1f,5f,9f))
    }
}
