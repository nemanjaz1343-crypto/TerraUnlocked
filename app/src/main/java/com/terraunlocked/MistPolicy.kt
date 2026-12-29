package com.terraunlocked

import kotlin.math.roundToInt

internal object MistPolicy {
    const val MAX = 100
    const val DEFAULT = 80
    private const val LEGACY_DEFAULT = 160.0

    fun restore(saved: Int?, legacy: Int): Int =
        saved?.coerceIn(0, MAX) ?: (legacy.coerceIn(0, 255) / LEGACY_DEFAULT * DEFAULT).roundToInt().coerceAtMost(MAX)

    /** Earlier versions drew thin fog by default. Raised once; switched off stays off. */
    fun denser(saved: Int): Int = if (saved in 1 until DEFAULT) DEFAULT else saved

    fun alpha(strength: Int): Int = (strength.coerceIn(0, MAX) * 255.0 / MAX).roundToInt()

    // Screen-space height proxy; zero in 2D and at city/world overview.
    fun lift(pitch:Double,zoom:Double,height:Int):Float {
        if(pitch<8.0 || zoom<13.0 || height<=0)return 0f
        val angle=((pitch-8.0)/50.0).coerceIn(0.0,1.0)
        val scale=((zoom-13.0)/3.0).coerceIn(0.0,1.0)
        return (height*.025*angle*scale).toFloat()
    }
    fun upperAlpha(alpha:Int,pitch:Double):Int =
        (alpha.coerceIn(0,255)*.18*((pitch-8.0)/50.0).coerceIn(0.0,1.0)).roundToInt()

    // Keep the combined opacity of two fully covered layers equal to the
    // classic fog; only the silhouette and colour vary with height.
    fun baseAlpha(alpha:Int,upper:Int):Int {
        val a=alpha.coerceIn(0,255)
        val u=upper.coerceIn(0,a.coerceAtMost(254))
        return ((a-u)*255.0/(255-u)).roundToInt().coerceIn(0,255)
    }
    fun uniformAlpha(alpha:Int,confidence:Float):Int =
        (alpha.coerceIn(0,255)*(1f-confidence.coerceIn(0f,1f))).roundToInt()

    fun remainingAlpha(alpha:Int,uniform:Int):Int =
        if(uniform>=255)0 else baseAlpha(alpha,uniform)
}
