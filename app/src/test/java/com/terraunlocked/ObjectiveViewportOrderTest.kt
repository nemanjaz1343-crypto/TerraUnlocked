package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Test

class ObjectiveViewportOrderTest {
    @Test fun rankingWorkIsLinearAndPriorityMatchesThePreviousComparator() {
        val candidates=(0 until 360).map {
            ReconObjective(if(it%2==0)"osm_node_$it" else "seed_$it","Place $it",
                if(it%4==0)"FOOD_PREMIUM" else "ARCH",25.0+it*.00001,55.0,"","")
        }.shuffled(kotlin.random.Random(21))
        val journey=candidates.take(12).map {it.id}.toSet()
        val active=candidates[18].id
        val pending=candidates[15].id
        val done=candidates.drop(40).take(30).map {it.id}.toSet()
        var baselineCalls=0
        val baseline=candidates.sortedWith(compareByDescending<ReconObjective> {it.id==active || it.id==pending}
            .thenByDescending {it.id in journey}.thenByDescending {it.id in done}
            .thenBy {FoodPricePolicy.isFood(it.category)}
            .thenBy {baselineCalls++;it.latitude}
            .thenBy {it.id.startsWith("osm_")})
        var newCalls=0
        val improved=ObjectiveViewportOrder.order(candidates,active,pending,journey,{it in done}) {
            newCalls++
            it.latitude
        }
        assertEquals(baseline,improved)
        assertEquals(candidates.size,newCalls)
        kotlin.io.println("360 candidates: $baselineCalls comparator rank calls -> $newCalls precomputed rank calls")
        org.junit.Assert.assertTrue(baselineCalls>newCalls*3)
    }
}
