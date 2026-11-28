package com.terraunlocked
internal object MapMarkerPolicy {
    fun foodVisible(zoom:Double)=zoom>=13.5
    fun spacing(zoom:Double,food:Boolean):Int=if(food) {
        if(zoom>=16.0)24 else 32
    } else if(zoom<15.0)56 else 38
    fun fade(color:Int,opacity:Float):Int =
        (color and 0x00ffffff) or ((((color ushr 24)*opacity.coerceIn(0f,1f)).toInt()) shl 24)
}
