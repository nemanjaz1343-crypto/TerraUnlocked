package com.terraunlocked

/** Public labels shared by both visual themes. Storage keys remain independent. */
internal object ExpeditionWording {
    const val heading="EXPLORE"
    const val single="PLACE"
    const val plural="PLACES"
    const val journey="EXPEDITION"
    const val journeyHeading="EXPEDITIONS"
    const val journal="MY PLACES"
    const val savedPlaces="HOME & WORK"
    const val statistics="MY STATS"
    const val measure="Measure Distance"

    fun noteKind(kind:String):String=when(kind) {
        "CHECKPOINT"->"VISITED PLACE"
        "POI"->"PLACE"
        else->kind
    }
}
