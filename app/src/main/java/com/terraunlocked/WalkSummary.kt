package com.terraunlocked

import java.util.Locale

/** What one recorded walk added to the map. */
internal class WalkSummary(val metres:Double,val newSquareMetres:Double,val places:List<ReconObjective>,val trail:List<List<DiscoveryPoint>>) {
    val worthShowing get()=metres>=50 || newSquareMetres>=2000

    val areaValue get()=if(newSquareMetres<100_000)"%,d".format(Locale.US,newSquareMetres.toInt()) else "%.2f".format(Locale.US,newSquareMetres/1e6)
    val areaUnit get()=if(newSquareMetres<100_000)"m²" else "km²"
    val distanceValue get()=if(metres<1000)"${metres.toInt()}" else "%.1f".format(Locale.US,metres/1000)
    val distanceUnit get()=if(metres<1000)"m" else "km"

    fun title(area:String?)=when {
        newSquareMetres<=0 -> if(area==null)"A walk on familiar ground" else "A familiar walk in $area"
        area==null -> "You lit up new ground"
        else -> "You lit up part of $area"
    }

    companion object {
        fun of(records:List<DiscoveryPoint>,segments:List<ManualSegment>,since:Long,places:List<ReconObjective>,
            distance:(List<DiscoveryPoint>)->Double):WalkSummary {
            val walk=records.filter {!it.manual && it.timestamp>=since}.sortedBy {it.timestamp}
            val ground=RevealedGround()
            // Ground opened by hand was already visible and is not a result of the walk.
            ground.addTrace(records.filter {it.manual || it.timestamp<since})
            segments.forEach {ground.addLine(it.aLat,it.aLon,it.bLat,it.bLon)}
            val earlier=ground.squareMetres
            val hidden=places.filterNot {ground.near(it.latitude,it.longitude)}
            ground.addTrace(walk)
            val trail=ArrayList<MutableList<DiscoveryPoint>>()
            walk.forEachIndexed {i,p->
                if(i==0 || !joinsTrace(walk,i))trail.add(ArrayList())
                trail.last().add(p)
            }
            return WalkSummary(distance(walk),ground.squareMetres-earlier,
                hidden.filter {ground.near(it.latitude,it.longitude)},trail)
        }
    }
}
