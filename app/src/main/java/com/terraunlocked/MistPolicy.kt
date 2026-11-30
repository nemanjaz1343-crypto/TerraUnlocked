package com.terraunlocked

import kotlin.math.roundToInt

internal object MistPolicy {
    const val MAX = 100
    const val DEFAULT = 35

    fun restore(saved: Int?, legacy: Int): Int =
        saved?.coerceIn(0, MAX) ?: (legacy.coerceIn(0, 255) * .55 * MAX / 255).roundToInt()

    fun alpha(strength: Int): Int = (strength.coerceIn(0, MAX) * 255.0 / MAX).roundToInt()
}
