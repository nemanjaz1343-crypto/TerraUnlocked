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
                    0x23382E, 0x25474B, 0x304B38, 0x384B3F, 0x536459, 0x827658, 0x30443A, 0xEAE0C6)
                "CIVIL" -> VectorBasemapPalette(
                    0x3A322E, 0x33454C, 0x41473A, 0x4D423B, 0x66584D, 0x96806C, 0x4C3F36, 0xF2E2CF)
                "VICE_CITY" -> VectorBasemapPalette(
                    0x272039, 0x193744, 0x303343, 0x3B2C4A, 0x58435E, 0x96628E, 0x372A49, 0xFEE4F8)
                else -> VectorBasemapPalette(
                    0x272F25, 0x263D3F, 0x353F2D, 0x384235, 0x525D49, 0x817959, 0x343D30, 0xE7DFC0)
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
