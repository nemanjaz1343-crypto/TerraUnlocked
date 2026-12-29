package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class FogCachePolicyTest {
    @Test fun cloudsSettleBeforeTheBorderThatIsRepeatedToTheHorizon() {
        for(cloud in listOf(0f,128f,255f)) {
            assertEquals(128f,FogCachePolicy.edgeCloud(cloud,0,100),0f)
            assertEquals(cloud,FogCachePolicy.edgeCloud(cloud,100,100),0f)
        }
        assertTrue(FogCachePolicy.edgeCloud(255f,30,100)<FogCachePolicy.edgeCloud(255f,70,100))
    }
    @org.junit.Test fun maskEdgesDoNotExtrudeRevealedPixels() {
        org.junit.Assert.assertEquals(255,FogCachePolicy.edgeFogAlpha(0,0))
        org.junit.Assert.assertEquals(127,FogCachePolicy.edgeFogAlpha(0,1))
        org.junit.Assert.assertEquals(0,FogCachePolicy.edgeFogAlpha(0,2))
        org.junit.Assert.assertEquals(255,FogCachePolicy.edgeFogAlpha(255,1))
    }
    @Test fun staleMaskFeathersItsBoundaryWithoutRevealingOutside() {
        val edge=(0..12).map {FogCachePolicy.edgeFogAlpha(0,it,12)}
        assertEquals(255,edge.first())
        assertEquals(0,edge.last())
        assertTrue(edge.zipWithNext().all {it.first>=it.second})
        assertTrue(edge.zipWithNext().all {it.first-it.second<40})
        assertEquals(255,FogCachePolicy.edgeFogAlpha(255,6,12))
    }
    @org.junit.Test fun smallRevealsAreNotBlurredAway() {
        org.junit.Assert.assertEquals(0,FogCachePolicy.blurRadius(4f))
        org.junit.Assert.assertEquals(1,FogCachePolicy.blurRadius(12f))
        org.junit.Assert.assertEquals(16,FogCachePolicy.blurRadius(2000f))
    }
    @Test fun smallZoomChangesReuseRasterAndWideZoomOutFadesContinuously() {
        assertFalse(FogCachePolicy.needsCameraRaster(.05,4f,6f,500,1f))
        assertTrue(FogCachePolicy.needsCameraRaster(-.5,0f,0f,500,.7f))
        val confidence=(20..160).map {FogCachePolicy.footprintConfidence(-1.0,it*10f,it*10f,1000,1000)}
        assertEquals(0f,confidence.first(),0f)
        assertEquals(1f,confidence.last(),0f)
        assertTrue(confidence.zipWithNext().all {it.second>=it.first && it.second-it.first<.03f})
        assertTrue(FogCachePolicy.blurRadius(80f,true)>FogCachePolicy.blurRadius(80f))
        assertEquals(0,FogCachePolicy.revealAlpha(0f,80f,true))
        assertEquals(255,FogCachePolicy.revealAlpha(255f,80f,true))
    }
    @Test fun rapidZoomOutNeverShowsTinyCachedRectangle() {
        assertTrue(FogCachePolicy.staleFootprint(-3.0,240f,300f,1080,1920))
        assertFalse(FogCachePolicy.staleFootprint(-.2,1200f,2000f,1080,1920))
        assertFalse(FogCachePolicy.staleFootprint(1.0,2400f,4000f,1080,1920))
    }
    @Test fun cacheKeepsExistingRasterDuringOrdinaryPanAndPinch() {
        assertFalse(FogCachePolicy.needsFreshRaster(false,.01,40f,-30f,500))
        assertFalse(FogCachePolicy.needsFreshRaster(false,0.0,149f,100f,500))
    }
    @Test fun idleRefreshIsNeededForNewExplorationAndBigViewportChanges() {
        assertTrue(FogCachePolicy.needsFreshRaster(true,0.0,0f,0f,500))
        assertTrue(FogCachePolicy.needsFreshRaster(false,.1,0f,0f,500))
        assertTrue(FogCachePolicy.needsFreshRaster(false,0.0,151f,0f,500))
    }
    @Test fun fogProjectionsKeepRouteAndMaskBoundsInSync() {
        val points=listOf(
            FogProjectedPoint(120f,250f,false),
            FogProjectedPoint(123f,259f,true)
        )
        val input=FogRasterInput(1080,1920,960,18f,points,emptyList())
        assertEquals(1080,input.width)
        assertEquals(960,input.pad)
        assertEquals(2,input.points.size)
        assertTrue(input.points.last().joinPrevious)
    }
    @Test fun groundGridIsSubpixelAndWrapsAtDateLine() {
        val world=360000.0
        val grid=FogGroundProjection(0.0,179.999,400f,300f,world)
        val center=grid.project(0.0,179.999)
        assertEquals(400f,center.x,.001f)
        assertEquals(300f,center.y,.001f)
        val east=grid.project(0.0,-179.999)
        assertEquals(402f,east.x,.001f)
        val north=grid.project(.001,179.999)
        assertEquals(299f,north.y,.001f)
    }
    @Test fun heavilyShrunkenMaskCannotDrawAVisibleRectangle() {
        assertEquals(0f,FogCachePolicy.footprintConfidence(-1.5,799f,799f,1000,1000),0f)
        assertEquals(1f,FogCachePolicy.footprintConfidence(-.5,1600f,1600f,1000,1000),0f)
    }
}
