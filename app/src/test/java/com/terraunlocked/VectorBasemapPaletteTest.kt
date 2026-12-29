package com.terraunlocked

import org.junit.Assert.assertTrue
import org.junit.Test

class VectorBasemapPaletteTest {
    @Test fun nightUsesDarkerLandAndLighterLabels() {
        val day = VectorBasemapPalette.base(false)
        val night = VectorBasemapPalette.base(true)
        assertTrue(lightness(day.land) > lightness(night.land))
        assertTrue(lightness(night.label) > lightness(day.label))
    }

    private fun lightness(color: Int) =
        ((color ushr 16) and 255) + ((color ushr 8) and 255) + (color and 255)
}
