package com.terraunlocked

/** Colors for the map itself, matched to the four existing Display palettes. */
internal class VectorBasemapPalette(
    land: Int,
    water: Int,
    green: Int,
    building: Int,
    road: Int,
    majorRoad: Int,
    roadEdge: Int,
    label: Int
) {
    val land = opaque(land)
    val water = opaque(water)
    val green = opaque(green)
    val building = opaque(building)
    val road = opaque(road)
    val majorRoad = opaque(majorRoad)
    val roadEdge = opaque(roadEdge)
    val label = opaque(label)

    companion object {
        private fun opaque(rgb: Int) = rgb or 0xff000000.toInt()

        fun forTheme(theme: String, night: Boolean): VectorBasemapPalette = if (night) {
            when (theme) {
                "EXPLORER" -> VectorBasemapPalette(
                    0x12273A, 0x092E39, 0x24433D, 0x40596C, 0x3F5260, 0x82775E, 0x243B4B, 0xD0E8F1)
                "CIVIL" -> VectorBasemapPalette(
                    0x13283C, 0x093442, 0x243F3B, 0x445D73, 0x425766, 0x897B62, 0x273D4B, 0xD3EAF4)
                "VICE_CITY" -> VectorBasemapPalette(
                    0x14243D, 0x0B2D3D, 0x273F3D, 0x435775, 0x405466, 0x85735E, 0x293B4E, 0xD6E9F8)
                else -> VectorBasemapPalette(
                    0x102639, 0x082E3B, 0x213E39, 0x3E576C, 0x3D5262, 0x81745D, 0x233A4A, 0xD2EAF3)
            }
        } else {
            when (theme) {
                "EXPLORER" -> VectorBasemapPalette(
                    0xE7E4D1, 0x9BBAB6, 0xB4C39C, 0xCCCDB9, 0xF2EBD9, 0xDEC8A0, 0xC9C3A8, 0x33483B)
                "CIVIL" -> VectorBasemapPalette(
                    0xEDE0CC, 0xA5BBC0, 0xBDC39D, 0xD9C7B2, 0xF8EEDD, 0xE7C89F, 0xD1BEA7, 0x534338)
                "VICE_CITY" -> VectorBasemapPalette(
                    0xEBDFEC, 0xA9C5D2, 0xBFCDBF, 0xD9C6DB, 0xF3E9F4, 0xD8AFCD, 0xCDB9D0, 0x55405B)
                else -> VectorBasemapPalette(
                    0xDFDFC9, 0x9CB3B0, 0xACB794, 0xC7CBB6, 0xEEEBD7, 0xD6C498, 0xC2C4A8, 0x3C4A38)
            }
        }
    }
}
