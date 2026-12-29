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
    val inlandWater=mix(this.water,opaque(0x348D72),.29f)
    val waterEdge=mix(this.water,opaque(0x79D9B6),.58f)
    val sandEdge=mix(this.sand,opaque(0xFFE8BA),.63f)
    val dottedPath=mix(this.path,this.label,.50f)

    companion object {
        private fun opaque(rgb:Int)=rgb or 0xff000000.toInt()

        private fun mix(first:Int,second:Int,weight:Float):Int {
            fun channel(shift:Int):Int {
                val from=(first ushr shift) and 255
                val to=(second ushr shift) and 255
                return (from+(to-from)*weight).toInt() shl shift
            }
            return opaque(channel(16) or channel(8) or channel(0))
        }
        private val VICE_CITY_DAY=VectorBasemapPalette(
            0xCFD8D8, 0x46B0BB, 0x6F9D78, 0x7895A9, 0xB9CBD3, 0x536F87, 0xF0C99C,
            0xE5E5D8, 0xD5A96E, 0xCFDADE, 0x254458, 0x38CDD9, 0xF59ABF)
        private val VICE_CITY_NIGHT=VectorBasemapPalette(
            0x25394A, 0x153B51, 0x34594E, 0x4A657D, 0x698397, 0x1C2D40, 0xB79D7D,
            0x526573, 0xB89A70, 0x587685, 0xD6E3E8, 0x63E4E6, 0xE8A0DA)
        private val viceVariants=mapOf(
            "Marina Blue" to VectorBasemapPalette(
                0x15243C,0x082F45,0x194349,0x304967,0x577593,0x0B162C,0x987F86,
                0x405876,0xD396AA,0x6490AC,0xD6E8F9,0x56E1DA,0xFF89AE),
            "Velvet Violet" to VectorBasemapPalette(
                0x251E3C,0x101C3E,0x23414E,0x453660,0x726295,0x151329,0x9D798D,
                0x534768,0xD492BD,0x8480AE,0xE9E2FF,0xBAA2FF,0xFF8DAD),
            "Afterglow" to VectorBasemapPalette(
                0x292337,0x0D3042,0x214448,0x503D56,0x866586,0x171527,0xB18372,
                0x624F64,0xF69E79,0x987F93,0xFFE6DE,0xFF9A75,0x66DADB)
        )
        fun viceNight(style:String)=viceVariants[style] ?: VICE_CITY_NIGHT
        private val EXPEDITION_DAY=VectorBasemapPalette(
            0xB3AA8F, 0x61B5AD, 0x637D46, 0x9C9684, 0xD0C6AA, 0x686C60, 0xE8D2A4,
            0xD5C9AA, 0xA88C61, 0xC4B89D, 0x304339, 0xE7BB62, 0xA9DB71)
        private val EXPEDITION_NIGHT=VectorBasemapPalette(
            0x26352F, 0x294C50, 0x3D5944, 0x51594F, 0x777E69, 0x273630, 0x95815B,
            0x626958, 0xB39966, 0x6B735E, 0xDFE5CF, 0xF4C66D, 0xA5D86C)

        fun forEnvironment(scene:MapEnvironment)=with(scene.palette) {
            VectorBasemapPalette(scene.color(land),scene.color(sea),scene.color(park),scene.color(buildings[0]),scene.color(tall),
                scene.color(casing),scene.color(beach),scene.color(minor),scene.color(primary),scene.color(path),label,warm,nightlife)
        }

        fun forTheme(theme:String,night:Boolean):VectorBasemapPalette =
            if(ExpeditionThemes.canonicalId(theme)=="VICE_CITY") {
                if(night)viceNight(ExpeditionThemes.viceStyle) else VICE_CITY_DAY
            } else {
                if(night)EXPEDITION_NIGHT else EXPEDITION_DAY
            }
    }
}
