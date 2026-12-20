package com.terraunlocked

/** Shared eligibility for the visible check-in control and authoritative camera gate. */
internal object CheckInPolicy {
    const val RADIUS_METRES = 200f
    const val MAX_ACCURACY_METRES = 35f
    const val MAX_FIX_AGE_MS = 30_000L

    enum class State { WAITING_FOR_GPS, OUT_OF_RANGE, READY, VISITED }

    fun state(distance:Float?, accuracy:Float, ageMs:Long, visited:Boolean=false):State {
        if(visited)return State.VISITED
        if(distance==null || !distance.isFinite() || distance<0f ||
            !accuracy.isFinite() || accuracy<=0f || accuracy>MAX_ACCURACY_METRES ||
            ageMs !in 0L..MAX_FIX_AGE_MS)return State.WAITING_FOR_GPS
        return if(distance<=RADIUS_METRES)State.READY else State.OUT_OF_RANGE
    }
}
