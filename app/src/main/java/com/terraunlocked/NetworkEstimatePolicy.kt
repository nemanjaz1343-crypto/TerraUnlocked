package com.terraunlocked

/**
 * Cell/Wi-Fi estimates are useful for a live position hint, but cannot
 * establish visited streets or remove discovery fog without a GNSS fix.
 */
internal object NetworkEstimatePolicy {
    fun showIndoorPreview(accuracy:Float,ageMs:Long,ageSinceVerifiedMs:Long):Boolean =
        accuracy.isFinite() && accuracy>0f && accuracy<=GpsDisplayPolicy.PREVIEW_MAX_ACCURACY &&
            ageMs in 0L..GpsDisplayPolicy.PREVIEW_MAX_AGE && ageSinceVerifiedMs>=25000L

    fun showEstimate(
        accuracyMeters:Float,ageMs:Long,ageSinceVerifiedMs:Long
    ):Boolean =
        accuracyMeters.isFinite() && accuracyMeters>0f &&
        accuracyMeters<=120f && ageMs in 0..15000L &&
        ageSinceVerifiedMs>=12000L
}
