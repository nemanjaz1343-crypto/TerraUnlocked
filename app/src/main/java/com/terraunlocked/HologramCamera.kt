package com.terraunlocked

import kotlin.math.*

internal data class HologramPoint(val x: Float, val y: Float)

/** The same Mercator world plane and 1.5 viewport-height focal distance as MapLibre. */
internal class HologramCamera(
    val width: Int,
    val height: Int,
    val pitch: Double,
    bearing: Double,
    private val latitude: Double,
    private val longitude: Double,
    private val worldPixels: Double,
    val extrusionScale: Double = 1.0
) {
    private val cx = width / 2.0
    private val cy = height / 2.0
    private val focal = height * 1.5
    private val sinPitch = sin(Math.toRadians(pitch))
    private val cosPitch = cos(Math.toRadians(pitch))
    private val sinBearing = sin(Math.toRadians(-bearing))
    private val cosBearing = cos(Math.toRadians(-bearing))
    private val centerMercator = mercator(latitude)
    private val cameraMercator = centerMercator + focal * sinPitch * cosBearing / worldPixels
    private val cameraLatitude = atan(sinh(-2.0 * PI * cameraMercator))
    private val pixelsPerMetre = worldPixels / (2.0 * PI * 6_378_137.0 * cos(cameraLatitude))

    /** Metres between the camera and the ground. */
    val altitude get() = focal * cosPitch / pixelsPerMetre

    private fun mercator(lat: Double): Double {
        val sine = sin(Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878)))
        return -ln((1.0 + sine) / (1.0 - sine)) / (4.0 * PI)
    }

    fun project(lat: Double, lon: Double, elevation: Double): HologramPoint? {
        val dx = ((lon - longitude + 540.0) % 360.0 - 180.0) * worldPixels / 360.0
        val dy = (mercator(lat) - centerMercator) * worldPixels
        return projectPlane(dx * cosBearing - dy * sinBearing,
            dx * sinBearing + dy * cosBearing, elevation * pixelsPerMetre)
    }

    private fun projectPlane(x: Double, y: Double, z: Double): HologramPoint? {
        val depth = focal - y * sinPitch - z * cosPitch
        if (depth < focal * 0.035 || focal <= 0) return null
        return HologramPoint((cx + x * focal / depth).toFloat(),
            (cy + (y * cosPitch - z * sinPitch) * focal / depth).toFloat())
    }

    fun groundMatrix(): FloatArray {
        val k = sinPitch / focal
        return floatArrayOf(
            1f, (-cx * k).toFloat(), (cx * k * cy).toFloat(),
            0f, (cosPitch - cy * k).toFloat(), (cy * (1.0 - cosPitch + cy * k)).toFloat(),
            0f, -k.toFloat(), (1.0 + k * cy).toFloat()
        )
    }
}

internal data class HologramPhase(val roof: Float, val beam: Float, val label: Float) {
    companion object {
        const val DURATION = 240L
        const val FADE_OUT = 130L
        fun at(ms: Long): HologramPhase = HologramPhase(
            (ms / 95f).coerceIn(0f, 1f),
            ((ms - 48f) / 105f).coerceIn(0f, 1f),
            ((ms - 153f) / 87f).coerceIn(0f, 1f)
        )
    }
}

/** One immutable projection per visible camera pose, shared by all overlays on that map. */
internal class HologramProjectionCache {
    private var projection:HologramCamera?=null
    private var latitude=Double.NaN
    private var longitude=Double.NaN
    private var worldPixels=Double.NaN
    private var bearing=Double.NaN

    fun get(width:Int,height:Int,pitch:Double,bearing:Double,latitude:Double,longitude:Double,
        worldPixels:Double,extrusionScale:Double=1.0):HologramCamera {
        projection?.let {
            if(it.width==width && it.height==height && it.pitch==pitch && it.extrusionScale==extrusionScale &&
                this.latitude==latitude && this.longitude==longitude &&
                this.worldPixels==worldPixels && this.bearing==bearing)return it
        }
        return HologramCamera(width,height,pitch,bearing,latitude,longitude,worldPixels,extrusionScale).also {
            projection=it
            this.latitude=latitude
            this.longitude=longitude
            this.worldPixels=worldPixels
            this.bearing=bearing
        }
    }
}
