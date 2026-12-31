package com.terraunlocked

import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

/** Leads a new explorer from the first start to the first uncovered ground. The step follows from what is already true. */
internal object FirstWalk {
    enum class Step {LOOK, SEARCH, FOUND, WALK, OPENED}

    /** Enough new ground to be seen on the map at once. */
    const val OPENED_METRES=60.0
    private const val CLOSEST=90.0
    private const val FURTHEST=2500.0

    fun step(tracking:Boolean,walked:Double,position:Boolean,searching:Boolean)=when {
        tracking && walked>=OPENED_METRES -> Step.OPENED
        tracking -> Step.WALK
        position -> Step.FOUND
        searching -> Step.SEARCH
        else -> Step.LOOK
    }

    /** The place is not named: only where it waits. Null when nothing hidden is within a walk. */
    fun nearest(latitude:Double,longitude:Double,hidden:List<ReconObjective>):String? {
        val (place,metres)=hidden.map {it to GlobalObjectivePolicy.distanceMetres(latitude,longitude,it.latitude,it.longitude)}
            .filter {it.second in CLOSEST..FURTHEST}.minByOrNull {it.second} ?: return null
        return distance(metres)+" to the "+direction(latitude,longitude,place.latitude,place.longitude)
    }

    fun distance(metres:Double)=if(metres<950)"${(metres/10).roundToInt()*10} m" else "%.1f km".format(Locale.US,metres/1000)

    fun direction(latitude:Double,longitude:Double,toLatitude:Double,toLongitude:Double):String {
        val east=(toLongitude-longitude)*cos(Math.toRadians(latitude))
        val angle=(Math.toDegrees(kotlin.math.atan2(east,toLatitude-latitude))+360)%360
        return listOf("north","north-east","east","south-east","south","south-west","west","north-west")[(angle/45).roundToInt()%8]
    }

    fun title(step:Step)=when(step) {
        Step.LOOK -> "A city under fog"
        Step.SEARCH -> "Looking for you"
        Step.FOUND -> "You are here"
        Step.WALK -> "Now walk"
        Step.OPENED -> "Your first ground"
    }

    fun text(step:Step,nearest:String?)=when(step) {
        Step.LOOK -> "Streets and places appear only where you have walked. Start from where you are."
        Step.SEARCH -> "It is faster near a window or outside."
        Step.FOUND -> "Everything beyond this light is still unknown."+(nearest?.let {" The nearest hidden place is $it."} ?: "")
        Step.WALK -> "The fog opens where you pass. You can lock the phone."+(nearest?.let {" Something waits $it."} ?: "")
        Step.OPENED -> "It stays open for good. Go on as long as you like, then tap STOP to see what you found."
    }

    fun button(step:Step)=when(step) {
        Step.LOOK -> "FIND ME"
        Step.FOUND -> "START WALKING"
        Step.OPENED -> "GOT IT"
        else -> null
    }
}
