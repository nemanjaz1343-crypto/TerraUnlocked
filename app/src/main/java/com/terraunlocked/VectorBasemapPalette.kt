package com.terraunlocked

/** Semantic colors from Design Kit v1. */
internal class VectorBasemapPalette(
    land:Int,
    water:Int,
    green:Int,
    building:Int,
    roof:Int,
    shadow:Int,
    sand:Int,
    road:Int,
    majorRoad:Int,
    path:Int,
    label:Int,
    selection:Int,
    secondary:Int
) {
    val land=opaque(land)
    val water=opaque(water)
    val green=opaque(green)
    val building=opaque(building)
    val roof=opaque(roof)
    val shadow=opaque(shadow)
    val sand=opaque(sand)
    val road=opaque(road)
    val majorRoad=opaque(majorRoad)
    val path=opaque(path)
    val label=opaque(label)
    val selection=opaque(selection)
    val secondary=opaque(secondary)
    val roadEdge=this.shadow

    companion object {
        private fun opaque(rgb:Int)=rgb or 0xff000000.toInt()
        private val VICE_CITY_DAY=VectorBasemapPalette(
            0xCFD8D8, 0x46B0BB, 0x6F9D78, 0x7895A9, 0xB9CBD3, 0x536F87, 0xF0C99C,
            0xE5E5D8, 0xD5A96E, 0xCFDADE, 0x254458, 0x38CDD9, 0xF59ABF)
        private val VICE_CITY_NIGHT=VectorBasemapPalette(
            0x122337, 0x12536C, 0x315A50, 0x35516D, 0x57768D, 0x1D334B, 0x9C7868,
            0x3C4C59, 0xE4A36E, 0x33495D, 0xC3DCE7, 0x4DEEFF, 0xEE80CD)
        private val EXPEDITION_DAY=VectorBasemapPalette(
            0xB3AA8F, 0x61B5AD, 0x637D46, 0x9C9684, 0xD0C6AA, 0x686C60, 0xE8D2A4,
            0xD5C9AA, 0xA88C61, 0xC4B89D, 0x304339, 0xE7BB62, 0xA9DB71)
        private val EXPEDITION_NIGHT=VectorBasemapPalette(
            0x202C2E, 0x284C53, 0x304B3C, 0x535755, 0x77766A, 0x323A3D, 0x8D7956,
            0x5E6053, 0xC9A15E, 0x525C50, 0xDFE5CF, 0xF4C66D, 0xA5D86C)

        fun forTheme(theme:String,night:Boolean):VectorBasemapPalette =
            if(ExpeditionThemes.canonicalId(theme)=="VICE_CITY") {
                if(night)VICE_CITY_NIGHT else VICE_CITY_DAY
            } else {
                if(night)EXPEDITION_NIGHT else EXPEDITION_DAY
            }
    }
}
