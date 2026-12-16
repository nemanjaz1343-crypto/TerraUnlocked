package com.terraunlocked

import android.content.Context

internal object ExpeditionThemes {
    data class Palette(
        val id:String,val label:String,
        val dark:Int,val gold:Int,val light:Int,val moss:Int,val muted:Int,
        val surface:Int,val raised:Int,val secondary:Int,val screen:Int,val accent:Int
    )
    private fun rgb(hex:Int)=hex or 0xff000000.toInt()
    private fun palette(id:String,label:String,dark:Int,surface:Int,accent:Int,secondary:Int,raised:Int)=Palette(
        id,label,rgb(dark),rgb(accent),rgb(0xE8F2F5),rgb(surface),rgb(0x9DB5BF),
        rgb(surface),rgb(raised),rgb(secondary),rgb(dark),rgb(accent)
    )
    val expedition=palette("EXPEDITION","Expedition",0x071918,0x10241F,0xF4C66D,0xA5D86C,0x23362B)
    private val classic=palette("VICE_CITY","Vice City",0x081725,0x0B1924,0x4DEEFF,0xEE80CD,0x163650)
    val viceOptions=linkedMapOf(
        "Marina Blue" to palette("VICE_CITY","Vice City",0x080F20,0x101D33,0x56E1DA,0xFF89AE,0x1C3050),
        "Velvet Violet" to palette("VICE_CITY","Vice City",0x100E21,0x211C39,0xBAA2FF,0xFF8DAD,0x342B50),
        "Afterglow" to palette("VICE_CITY","Vice City",0x101023,0x231D31,0xFF9A75,0x66DADB,0x392C42),
        "Classic" to classic
    )
    var viceStyle="Classic"
        private set
    val viceCity:Palette get()=viceOptions[viceStyle] ?: classic
    fun chooseVice(context:Context,style:String) {
        if(style !in viceOptions)return
        viceStyle=style
        context.getSharedPreferences("terra_ui_theme",Context.MODE_PRIVATE).edit().putString("vice_style",style).apply()
    }
    var current=expedition
        private set

    fun canonicalId(id:String?):String = when(id?.trim()?.uppercase()) {
        "VICE_CITY","VICE CITY","VICE","CIVIL","ADVENTURE","URBAN" -> "VICE_CITY"
        else -> "EXPEDITION"
    }

    fun byId(id:String?):Palette=if(canonicalId(id)=="VICE_CITY")viceCity else expedition

    fun select(context:Context,id:String) {
        current=byId(id)
        context.getSharedPreferences("terra_ui_theme",Context.MODE_PRIVATE)
            .edit().putString("selected",current.id).apply()
    }

    fun load(context:Context) {
        val prefs=context.getSharedPreferences("terra_ui_theme",Context.MODE_PRIVATE)
        viceStyle=prefs.getString("vice_style",null)?.takeIf{it in viceOptions} ?: "Classic"
        val saved=prefs.getString("selected",null)
        current=byId(saved)
        if(saved!=current.id)prefs.edit().putString("selected",current.id).apply()
    }

    fun all()=listOf(viceCity,expedition)
}
