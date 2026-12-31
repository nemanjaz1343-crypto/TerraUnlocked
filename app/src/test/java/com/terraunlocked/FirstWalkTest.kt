package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class FirstWalkTest {
    private fun place(id:String,lat:Double,lon:Double)=ReconObjectives.all.first().copy(id=id,latitude=lat,longitude=lon)

    @Test fun stepFollowsFromTheState() {
        assertEquals(FirstWalk.Step.LOOK,FirstWalk.step(false,0.0,false,false))
        assertEquals(FirstWalk.Step.SEARCH,FirstWalk.step(false,0.0,false,true))
        assertEquals(FirstWalk.Step.FOUND,FirstWalk.step(false,500.0,true,true))
        assertEquals(FirstWalk.Step.WALK,FirstWalk.step(true,59.0,true,false))
        assertEquals(FirstWalk.Step.OPENED,FirstWalk.step(true,60.0,true,false))
    }
    @Test fun nearestPlaceIsWithinAWalkAndStaysUnnamed() {
        val here=place("here",25.0800,55.1400);val near=place("near",25.0822,55.1400);val far=place("far",25.0800,55.1600)
        assertEquals("240 m to the north",FirstWalk.nearest(25.0800,55.1400,listOf(far,near,here)))
        assertEquals("2.0 km to the east",FirstWalk.nearest(25.0800,55.1400,listOf(far)))
        assertNull(FirstWalk.nearest(44.8,20.4,listOf(near,far)))
        assertFalse(FirstWalk.text(FirstWalk.Step.FOUND,"240 m to the north").contains(near.name))
    }
    @Test fun directionsAreRounded() {
        assertEquals("south-west",FirstWalk.direction(25.0,55.0,24.99,54.989))
        assertEquals("north",FirstWalk.direction(25.0,55.0,25.01,54.9995))
    }
    @Test fun everyStepCanBeUnderstoodWithoutAPlaceNearby() {
        FirstWalk.Step.entries.forEach {assertFalse(FirstWalk.text(it,null).contains("null"));assertTrue(FirstWalk.title(it).isNotBlank())}
    }
}
