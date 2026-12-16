package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorBasemapPaletteTest {
    @Test fun nightVariantsHaveDistinctLandAndLegibleLabels() {
        val palettes=ExpeditionThemes.viceOptions.keys.map{VectorBasemapPalette.viceNight(it)}
        assertEquals(4,palettes.map{it.land}.distinct().size)
        palettes.forEach{assertTrue(lightness(it.label)>lightness(it.land)+100)}
    }
    @Test fun displayThemesHaveTheirOwnLandAndBuildingColorsInBothLightModes() {
        val themes = listOf("EXPEDITION", "VICE_CITY")
        for (night in listOf(false, true)) {
            val palettes = themes.map { VectorBasemapPalette.forTheme(it, night) }
            assertEquals(themes.size, palettes.map { it.land }.toSet().size)
            assertEquals(themes.size, palettes.map { it.building }.toSet().size)
        }
    }

    @Test fun nightPalettesUseDarkerLandAndLighterLabels() {
        for (theme in listOf("EXPEDITION", "VICE_CITY")) {
            val day = VectorBasemapPalette.forTheme(theme, false)
            val night = VectorBasemapPalette.forTheme(theme, true)
            assertTrue(lightness(day.land) > lightness(night.land))
            assertTrue(lightness(night.label) > lightness(day.label))
        }
    }

    @Test fun designKitMigratesLegacyThemesToTwoIdentities() {
        assertEquals(listOf("VICE_CITY","EXPEDITION"),ExpeditionThemes.all().map{it.id})
        for(id in listOf("CIVIL","ADVENTURE","VICE_CITY"))assertEquals("VICE_CITY",ExpeditionThemes.canonicalId(id))
        for(id in listOf(null,"MILITARY","EXPLORER","NATURE"))assertEquals("EXPEDITION",ExpeditionThemes.canonicalId(id))
    }

    private fun lightness(color: Int) =
        ((color ushr 16) and 255) + ((color ushr 8) and 255) + (color and 255)
}
