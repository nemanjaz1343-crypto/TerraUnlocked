package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorBasemapPaletteTest {
    @Test fun displayThemesHaveTheirOwnLandAndBuildingColorsInBothLightModes() {
        val themes = listOf("MILITARY", "EXPLORER", "CIVIL", "VICE_CITY")
        for (night in listOf(false, true)) {
            val palettes = themes.map { VectorBasemapPalette.forTheme(it, night) }
            assertEquals(themes.size, palettes.map { it.land }.toSet().size)
            assertEquals(themes.size, palettes.map { it.building }.toSet().size)
        }
    }

    @Test fun nightPalettesUseDarkerLandAndLighterLabels() {
        for (theme in listOf("MILITARY", "EXPLORER", "CIVIL", "VICE_CITY")) {
            val day = VectorBasemapPalette.forTheme(theme, false)
            val night = VectorBasemapPalette.forTheme(theme, true)
            assertTrue(lightness(day.land) > lightness(night.land))
            assertTrue(lightness(night.label) > lightness(day.label))
        }
    }

    private fun lightness(color: Int) =
        ((color ushr 16) and 255) + ((color ushr 8) and 255) + (color and 255)
}
