package com.terraunlocked

import kotlin.math.abs

internal enum class TwoFingerGesture { WAIT, ZOOM, ROTATE, TILT }

internal object FreeCameraGesture {
    const val MAX_PITCH = 60.0

    fun classify(spanChange: Float, rotationTravel: Float, dx: Float, dy: Float, slop: Float): TwoFingerGesture {
        val zoom = abs(spanChange)
        val rotate = abs(rotationTravel)
        val tilt = abs(dy)
        return when {
            zoom >= slop && zoom >= rotate && zoom >= tilt * 0.78f -> TwoFingerGesture.ZOOM
            rotate >= slop && rotate >= zoom && rotate >= tilt * 0.92f -> TwoFingerGesture.ROTATE
            tilt >= slop && tilt >= abs(dx) * 1.22f && tilt >= zoom * 1.22f &&
                tilt >= rotate * 1.18f -> TwoFingerGesture.TILT
            else -> TwoFingerGesture.WAIT
        }
    }
}
