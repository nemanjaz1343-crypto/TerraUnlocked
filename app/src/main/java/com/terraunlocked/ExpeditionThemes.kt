package com.terraunlocked

import android.content.Context
import android.graphics.Color

/**
 * Small, coherent UI palettes: retain the original military look as default.
 * Explorer is deep pine + warm brass/parchment; Civil is Dubai sandstone,
 * warm greige, champagne and muted bronze. Values are in-app designs,
 * not color assets downloaded from third-party sites.
 */
internal object ExpeditionThemes {
    data class Palette(
        val id:String,val label:String,
        val dark:Int,val gold:Int,val light:Int,val moss:Int,val muted:Int,
        val surface:Int,val raised:Int,val secondary:Int,val screen:Int,
        val accent:Int
    )
    private fun rgb(hex:Long):Int=Color.rgb(
        ((hex shr 16) and 255).toInt(),
        ((hex shr 8) and 255).toInt(),
        (hex and 255).toInt()
    )
    val military=Palette("MILITARY","Military",
        rgb(0x0E1410),rgb(0xD5AF6A),rgb(0xF0DAA6),
        rgb(0x2B2F20),rgb(0x69705B),rgb(0x1D241B),
        rgb(0x453F28),rgb(0x9BB586),rgb(0x1F2820),rgb(0xD5AF6A))
    val explorer=Palette("EXPLORER","Explorer",
        rgb(0x162720),rgb(0xD4A66B),rgb(0xF3E3C2),
        rgb(0x334337),rgb(0x849A87),rgb(0x293B31),
        rgb(0x4B4632),rgb(0xADC7AA),rgb(0x1B3027),rgb(0xD4A66B))
    val civil=Palette("CIVIL","Civil",
        rgb(0x302B27),rgb(0xD9BC94),rgb(0xF5EBDE),
        rgb(0x494039),rgb(0xA69889),rgb(0x3C342E),
        rgb(0x655444),rgb(0xD1BEA9),rgb(0x352F29),rgb(0xE0B890))
    val viceCity=Palette("VICE_CITY","Vice City",
        rgb(0x120D20),rgb(0xFF56B8),rgb(0xFFE4F6),
        rgb(0x30213F),rgb(0xA68CB8),rgb(0x21172F),
        rgb(0x43264E),rgb(0x38E8D5),rgb(0x160F25),rgb(0xFF56B8))
    private val all=listOf(military,explorer,civil,viceCity)
    var current:Palette=military
        private set
    fun byId(id:String?):Palette=all.firstOrNull{it.id==id}?:military
    fun select(context:Context,id:String) {
        val palette=byId(id)
        current=palette
        context.getSharedPreferences("terra_ui_theme",Context.MODE_PRIVATE)
            .edit().putString("selected",palette.id).apply()
    }
    fun load(context:Context) {
        current=byId(context.getSharedPreferences("terra_ui_theme",Context.MODE_PRIVATE)
            .getString("selected","MILITARY"))
    }
    fun all():List<Palette> =all
}
