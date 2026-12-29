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
        fun forEnvironment(scene:MapEnvironment)=with(scene.palette) {
            VectorBasemapPalette(scene.color(land),scene.color(sea),scene.color(park),scene.color(buildings[0]),scene.color(tall),
                scene.color(casing),scene.color(beach),scene.color(minor),scene.color(primary),scene.color(path),label,warm,nightlife)
        }

        /** Shown only until the map lighting is applied. */
        fun base(night:Boolean)=if(night)VICE_CITY_NIGHT else VICE_CITY_DAY
    }
}
