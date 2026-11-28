package com.terraunlocked
internal object MapMarkerPolicy {
    const val DEFAULT_OPACITY=82
    var iconOpacity:Int=DEFAULT_OPACITY
        set(value){field=value.coerceIn(10,100)}
    var iconScale:Int=100
        set(value){field=value.coerceIn(50,150)}
    fun passive(color:Int,baseline:Float=.82f):Int =
        fade(color,(baseline/.82f*iconOpacity/100f).coerceIn(0f,1f))
    fun foodVisible(zoom:Double)=zoom>=13.5
    fun spacing(zoom:Double,food:Boolean):Int=if(food) {
        if(zoom>=16.0)24 else 32
    } else if(zoom<15.0)56 else 38
    fun fade(color:Int,opacity:Float):Int =
        (color and 0x00ffffff) or ((((color ushr 24)*opacity.coerceIn(0f,1f)).toInt()) shl 24)
}
