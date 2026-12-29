package com.terraunlocked

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/** Ground the user has uncovered, as a grid of 20 m cells. Answers what is still in the fog. */
internal class RevealedGround(private val radius:Double=RADIUS) {
    private val cells=HashSet<Long>()
    private val centres=HashSet<Long>()

    private fun row(latitude:Double)=floor(latitude*METRES/CELL).toInt()
    private fun metresPerDegree(row:Int)=METRES*cos(Math.toRadians(row*CELL/METRES)).coerceAtLeast(.01)
    private fun column(longitude:Double,row:Int)=floor(longitude*metresPerDegree(row)/CELL).toInt()
    private fun key(row:Int,column:Int)=(row.toLong() shl 32) xor (column.toLong() and 0xffffffffL)

    val squareMetres get()=cells.size*CELL*CELL

    fun add(latitude:Double,longitude:Double) {
        val middle=row(latitude)
        // Many fixes on the same spot uncover the same ground.
        if(!centres.add(key(middle,column(longitude,middle))))return
        visit(latitude,longitude,radius) {cells.add(it);false}
    }

    fun addLine(aLat:Double,aLon:Double,bLat:Double,bLon:Double) {
        val length=hypot((bLat-aLat)*METRES,(bLon-aLon)*metresPerDegree(row(aLat)))
        val steps=ceil(length/CELL).toInt().coerceIn(1,5000)
        for(i in 0..steps)add(aLat+(bLat-aLat)*i/steps,aLon+(bLon-aLon)*i/steps)
    }

    fun addTrace(points:List<DiscoveryPoint>,from:Int=0) {
        for(i in from until points.size) {
            val p=points[i]
            if(i>0 && joinsTrace(points,i))addLine(points[i-1].latitude,points[i-1].longitude,p.latitude,p.longitude)
            else add(p.latitude,p.longitude)
        }
    }

    /** Whether uncovered ground lies within the given distance: a building stands beside the street that was walked. */
    fun near(latitude:Double,longitude:Double,metres:Double=REACH)=visit(latitude,longitude,metres) {it in cells}

    /** Cells whose centre is within reach. Stops at the first one the action accepts. */
    private inline fun visit(latitude:Double,longitude:Double,metres:Double,action:(Long)->Boolean):Boolean {
        val middle=row(latitude)
        val span=ceil(metres/CELL).toInt()
        for(r in middle-span..middle+span) {
            val scale=metresPerDegree(r)
            val c=floor(longitude*scale/CELL).toInt()
            for(q in c-span..c+span)
                if(hypot((r+.5)*CELL-latitude*METRES,(q+.5)*CELL-longitude*scale)<=metres && action(key(r,q)))return true
        }
        return false
    }

    companion object {
        const val CELL=20.0
        const val RADIUS=60.0
        const val REACH=40.0
        private const val METRES=111320.0
    }
}

/** Whether the ground between two consecutive fixes was really crossed. Shared by the fog and the statistics. */
internal fun joinsTrace(points:List<DiscoveryPoint>,index:Int):Boolean {
    val a=points[index-1]
    val b=points[index]
    if(a.manual || b.manual)return false
    fun converted(p:DiscoveryPoint)=TraceReconstruction.Fix(p.latitude,p.longitude,p.timestamp,p.accuracy,p.speed)
    val before=if(index>=2 && !points[index-2].manual)converted(points[index-2]) else null
    val after=if(index+1<points.size && !points[index+1].manual)converted(points[index+1]) else null
    return TraceReconstruction.shouldJoin(converted(a),converted(b),before,after)
}
