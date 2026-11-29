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
                    0x10273A, 0x092F39, 0x29453E, 0x4B687C, 0x465D69, 0x786B54, 0x2D4452, 0xD0E8F1)
                "CIVIL" -> VectorBasemapPalette(
                    0x11283C, 0x093441, 0x2A453F, 0x506D83, 0x4A606C, 0x7D715A, 0x304655, 0xD3EAF4)
                "VICE_CITY" -> VectorBasemapPalette(
                    0x102439, 0x0B303D, 0x293F3B, 0x4E6780, 0x465E6E, 0x786853, 0x2C4254, 0xD6E9F8)
                else -> VectorBasemapPalette(
                    0x0D2335, 0x082C37, 0x26433C, 0x486579, 0x435966, 0x756952, 0x2B4351, 0xD2EAF3)
            }
        } else {
            when (theme) {
                "EXPLORER" -> VectorBasemapPalette(
                    0xD9E0E1, 0x8BB0B2, 0x9CAF9F, 0x97ABB7, 0xE9EDEF, 0xC4CFD3, 0xA0B1B6, 0x233D48)
                "CIVIL" -> VectorBasemapPalette(
                    0xDBE2E5, 0x8FB5B8, 0xA3B5A8, 0xA0B1BE, 0xEDF0F1, 0xC8D3D9, 0xA6B5BD, 0x253D4A)
                "VICE_CITY" -> VectorBasemapPalette(
                    0xD9E1E6, 0x86AEB7, 0x9AAEA5, 0x95A9BB, 0xE8EDF0, 0xC0CED8, 0xA3B2BF, 0x263E51)
                else -> VectorBasemapPalette(
                    0xD5DFE2, 0x83ADAF, 0x97AD9F, 0x91A7B6, 0xE6EBED, 0xC2CFD5, 0xA1B2BA, 0x213B49)
            }
        }
    }
}
