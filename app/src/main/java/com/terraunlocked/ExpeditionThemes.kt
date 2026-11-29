package com.terraunlocked

import android.content.Context
import android.graphics.Color

/** Common night HUD materials with a distinct accent for each activity style. */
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
    private fun palette(id:String,label:String,accent:Long)=Palette(id,label,
        rgb(0x071525),rgb(accent),rgb(0xE0F3FA),rgb(0x112B3D),rgb(0x66899D),
        rgb(0x0B2032),rgb(0x163B4D),rgb(0x82BFCD),rgb(0x0E2A3E),rgb(accent))

    val military=palette("MILITARY","Military",0x5ADDE9)
    val explorer=palette("EXPLORER","Explorer",0x72D9C7)
    val civil=palette("CIVIL","Civil",0x9DDCEE)
    val viceCity=palette("VICE_CITY","Vice City",0xA1BEF5)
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
