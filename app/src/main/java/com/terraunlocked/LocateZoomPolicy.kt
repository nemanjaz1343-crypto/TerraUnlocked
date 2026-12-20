package com.terraunlocked

/** Camera-only locate targets. Approximate fixes remain display-only. */
internal object LocateZoomPolicy {
    const val STEP=0.5849625007211562 // log2(1.5)
    const val STREET_ZOOM=17.5
    fun next(current:Double,maxZoom:Double,previewAccuracy:Float?=null):Double {
        val cap=if(maxZoom.isFinite()) maxZoom.coerceAtLeast(1.0) else 19.0
        val start=if(current.isFinite())current.coerceAtLeast(1.0) else 14.5
        if(previewAccuracy!=null) {
            // Show the uncertainty region, rather than falsely implying a precise position.
            val floor=if(previewAccuracy.isFinite() && previewAccuracy<=100f)16.0 else 15.0
            return maxOf(start,floor).coerceAtMost(cap)
        }
        return maxOf(STREET_ZOOM,start+STEP).coerceAtMost(cap)
    }
}
