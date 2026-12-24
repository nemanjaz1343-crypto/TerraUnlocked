package com.terraunlocked

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/** Camera rules for opening a place from afar and returning when its popup closes. */
internal object CameraJumpPolicy {
    const val CLOSE_ZOOM = 18.0
    private const val NEAR_ENOUGH = 0.6
    private const val WIDEST_ZOOM = 15.5
    private const val HEADROOM = 2.4
    private const val UNKNOWN_HEIGHT = 180.0

    /** A camera that is already close keeps its zoom. */
    fun targetZoom(current: Double, maximum: Double, limit: Double = CLOSE_ZOOM): Double {
        val close = minOf(CLOSE_ZOOM, limit, maximum)
        return if (current >= close - NEAR_ENOUGH) current else close
    }

    /**
     * Closest zoom that keeps the whole building in view, from the camera's present altitude in metres.
     * Without a known height a tall building is assumed, so the camera never lands inside a tower.
     */
    fun zoomForHeight(current: Double, altitude: Double, height: Double?): Double {
        if (!(altitude > 0)) return CLOSE_ZOOM
        val needed = (height ?: UNKNOWN_HEIGHT).coerceAtLeast(10.0) * HEADROOM
        return (current + ln(altitude / needed) / ln(2.0)).coerceIn(WIDEST_ZOOM, CLOSE_ZOOM)
    }

    /** Close to the place, with the place in the readable part of the screen: leave the camera alone. */
    fun staysPut(current: Double, target: Double, x: Float, y: Float, width: Int, height: Int): Boolean =
        abs(target - current) < 0.01 && x in width * .15f..width * .85f && y in height * .18f..height * .62f

    fun duration(zoomChange: Double): Long = (380 + 95 * abs(zoomChange)).toLong().coerceAtMost(900)

    /**
     * Share of the ground distance covered at [progress]. Weighted by the scale, so that the place
     * moves steadily towards the middle of the screen instead of leaving it while the map zooms.
     */
    fun travel(progress: Double, zoomChange: Double): Double = when {
        progress <= 0.0 -> 0.0
        progress >= 1.0 -> 1.0
        zoomChange >= 0 -> 1 - (1 - progress) * 2.0.pow(-zoomChange * progress)
        else -> progress * 2.0.pow(zoomChange * (1 - progress))
    }

    fun mercator(latitude: Double): Double =
        ln(tan(PI / 4 + Math.toRadians(latitude.coerceIn(-85.05, 85.05)) / 2))

    fun latitude(mercator: Double): Double = Math.toDegrees(atan(sinh(mercator)))

    fun longitude(from: Double, to: Double, share: Double): Double {
        val turn = ((to - from + 540) % 360 + 360) % 360 - 180
        return ((from + turn * share + 540) % 360 + 360) % 360 - 180
    }
}
