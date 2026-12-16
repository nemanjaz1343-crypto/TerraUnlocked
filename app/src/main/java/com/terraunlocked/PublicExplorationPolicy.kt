package com.terraunlocked

/** Map exploration works offline and is independent of catalogue membership. */
internal object PublicExplorationPolicy {
    const val UNAVAILABLE="LOCATION NOT FOUND / CHECK COORDINATES"
    fun allowed(o:ReconObjective):Boolean =
        GpsDisplayPolicy.validCoordinate(o.latitude,o.longitude)
}
