package com.terraunlocked

/** Single contract for trusted screen position, recentering and SNAP accuracy. */
internal object GpsDisplayPolicy {
    fun validCoordinate(lat:Double,lon:Double):Boolean =
        lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
    fun validAccuracy(accuracy:Float):Boolean =
        accuracy.isFinite() && accuracy>0f && accuracy<=65f
    fun accepts(weak:Boolean,accuracy:Float,fixTime:Long,now:Long,lastTrusted:Long):Boolean =
        !weak && validAccuracy(accuracy) && fixTime>0L &&
            fixTime>=lastTrusted && now-fixTime in 0L..25000L
    // Preview is independent of trusted position and never authorizes visits.
    const val PREVIEW_MAX_ACCURACY=300f
    const val PREVIEW_MAX_AGE=30000L
    fun previewAccepts(accuracy:Float,fixTime:Long,now:Long,lastTrusted:Long):Boolean =
        accuracy.isFinite() && accuracy>0f && accuracy<=PREVIEW_MAX_ACCURACY &&
            fixTime>0L && now-fixTime in 0L..PREVIEW_MAX_AGE &&
            (lastTrusted<=0L || now-lastTrusted>25000L)
    fun preferPreview(newAccuracy:Float,newTime:Long,oldAccuracy:Float,oldTime:Long,now:Long):Boolean =
        oldTime<=0L || now-oldTime>15000L ||
            (newTime>=oldTime && (newAccuracy<=oldAccuracy*1.15f || newTime-oldTime>=10000L))
    fun impossibleJump(distance:Float,seconds:Double,a:Float,b:Float):Boolean =
        seconds>0.0 && seconds<=45.0 &&
            distance>maxOf(45f,2f*maxOf(a,b)) && distance/seconds>55.0
}
