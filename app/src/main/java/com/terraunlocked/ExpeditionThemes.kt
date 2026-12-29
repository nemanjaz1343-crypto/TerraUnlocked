package com.terraunlocked

/** Colors of the interface. There is one set; day and night change the map. */
internal object ExpeditionThemes {
    data class Palette(
        val id:String,
        val dark:Int,val gold:Int,val light:Int,val moss:Int,val muted:Int,
        val surface:Int,val raised:Int,val secondary:Int,val screen:Int,val accent:Int
    )
    private fun rgb(hex:Int)=hex or 0xff000000.toInt()
    val current=Palette("VICE_CITY",
        dark=rgb(0x081725),gold=rgb(0x4DEEFF),light=rgb(0xE8F2F5),moss=rgb(0x0B1924),muted=rgb(0x9DB5BF),
        surface=rgb(0x0B1924),raised=rgb(0x163650),secondary=rgb(0xEE80CD),screen=rgb(0x081725),accent=rgb(0x4DEEFF))
}
