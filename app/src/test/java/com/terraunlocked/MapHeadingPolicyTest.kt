package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class MapHeadingPolicyTest {
    @Test fun rotationModesCycleAndMigrate() {
        assertEquals(MapRotationMode.COMPASS,MapRotationMode.NORTH.next(true))
        assertEquals(MapRotationMode.FREE,MapRotationMode.COMPASS.next(true))
        assertEquals(MapRotationMode.NORTH,MapRotationMode.FREE.next(true))
        assertEquals(MapRotationMode.FREE,MapRotationMode.NORTH.next(false))
        assertEquals(MapRotationMode.COMPASS,MapRotationMode.restore(null,true,true))
        assertEquals(MapRotationMode.FREE,MapRotationMode.restore("FREE",true,false))
        assertEquals(MapRotationMode.NORTH,MapRotationMode.restore("COMPASS",true,false))
    }
    @Test fun responsiveFilterAndBoundedRedraw() {
        val angle=MapHeadingPolicy.filteredSample(359f,1f,40)
        assertTrue(MapHeadingPolicy.shortestTurn(359f,angle)>0f)
        assertTrue(MapHeadingPolicy.shortestTurn(359f,angle)<2f)
        assertTrue(MapHeadingPolicy.shouldRender(359f,1f,33))
        assertFalse(MapHeadingPolicy.shouldRender(0f,90f,16))
        assertFalse(MapHeadingPolicy.shouldRender(0f,.3f,100))
        assertTrue(MapHeadingPolicy.filteredSample(0f,90f,50)>45f)
    }
    @Test fun headingUpPointsForward() {
        assertEquals(0f,MapHeadingPolicy.headingUpOrientation(0f),0.01f)
        assertEquals(270f,MapHeadingPolicy.headingUpOrientation(90f),0.01f)
        assertEquals(180f,MapHeadingPolicy.headingUpOrientation(180f),0.01f)
        assertEquals(90f,MapHeadingPolicy.headingUpOrientation(270f),0.01f)
    }
    @Test fun shortestTurnCrossesNorthWithoutSpinning() {
        assertEquals(2f,MapHeadingPolicy.shortestTurn(359f,1f),0.01f)
        assertEquals(-2f,MapHeadingPolicy.shortestTurn(1f,359f),0.01f)
        assertEquals(0f,MapHeadingPolicy.shortestTurn(0f,360f),0.01f)
    }
    @Test fun headingFramesEaseContinuouslyAcrossNorth() {
        val first=MapHeadingPolicy.frameAngle(359f,1f,16L)
        assertTrue(MapHeadingPolicy.shortestTurn(359f,first)>0f)
        assertTrue(MapHeadingPolicy.shortestTurn(359f,first)<2f)
        assertEquals(0f,MapHeadingPolicy.shortestTurn(359f,
            MapHeadingPolicy.frameAngle(359f,359.15f,16L)),0.01f)
        assertFalse(MapHeadingPolicy.needsFrame(359f,359.1f))
        assertTrue(MapHeadingPolicy.needsFrame(359f,10f))
    }
    @Test fun dampingAndSmallAngleThresholdPreventJitter() {
        assertEquals(0f,MapHeadingPolicy.normalize(720f),0.01f)
        assertEquals(0f,MapHeadingPolicy.easeTowards(359f,1f,.5f),.01f)
        assertFalse(MapHeadingPolicy.shouldUpdate(0f,1f,200))
        assertFalse(MapHeadingPolicy.shouldUpdate(0f,3.5f,600))
        assertFalse(MapHeadingPolicy.shouldUpdate(0f,45f,100))
        assertTrue(MapHeadingPolicy.shouldUpdate(0f,5f,130))
        assertFalse(MapHeadingPolicy.shouldUpdate(0f,10f,40))
        assertTrue(MapHeadingPolicy.shouldUpdate(0f,10f,180))
    }
}
