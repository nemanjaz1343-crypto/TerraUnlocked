package com.terraunlocked
internal object MapMarkerPolicy {
    const val DEFAULT_OPACITY=82
    var iconOpacity:Int=DEFAULT_OPACITY
        set(value){field=value.coerceIn(10,100)}
    var iconScale:Int=100
        set(value){field=value.coerceIn(50,150)}
    var mapZoom=16.0
    var night=false
    /** 1 while the day map shows its look from afar, 0 from close by. */
    var dayDistance=0f
    var moving=false
    var focusEnabled=true
    var pulseEnabled=true
    fun priority(kind:String):Float {
        val evening=kind.startsWith("EVENT_") || kind.startsWith("FOOD") && kind!="FOOD_FAST"
        val daytime=kind=="NATURE" || kind=="SPORT" || kind=="CAFE" || kind=="HERITAGE" || kind=="ART"
        val time=if(!pulseEnabled)1f else if(night && daytime || !night && evening).88f else 1f
        return time*(if(focusEnabled && moving && kind!="TRANSIT" && kind!="HOME" && kind!="OFFICE").84f else 1f)
    }
    fun passive(color:Int,baseline:Float=.82f):Int =
        fade(color,(baseline/.82f*iconOpacity/100f).coerceIn(0f,1f))
    // City overview, district, then walking distance. Metro never crowds the city overview.
    fun metroVisible(zoom:Double,transfer:Boolean)=zoom>=if(transfer)12.5 else 14.0
    fun metroGap(zoom:Double)=when { zoom<14.0->78;zoom<15.5->58;else->40 }
    fun eventVisible(zoom:Double,imminent:Boolean)=zoom>=if(imminent)9.5 else 10.5
    fun objectiveVisible(zoom:Double,id:String,priority:Boolean)=when {
        priority->true
        id.startsWith("cloud_")->true // Pack controls its own minimum zoom
        id.startsWith("world_")->zoom>=5.5
        id.startsWith("saved_")->zoom>=11.0
        id.startsWith("osm_")->zoom>=13.5
        else->zoom>=12.5
    }
    fun budget(zoom:Double)=when {zoom<11->4;zoom<12.5->7;zoom<14->12;zoom<15.5->24;else->64}
    fun foodVisible(zoom:Double)=zoom>=13.5
    fun spacing(zoom:Double,food:Boolean):Int=if(food) {
        if(zoom>=16.0)24 else 32
    } else when {zoom<12.5->80;zoom<14.0->64;zoom<15.0->56;else->38}
    fun fade(color:Int,opacity:Float):Int =
        (color and 0x00ffffff) or ((((color ushr 24)*opacity.coerceIn(0f,1f)).toInt()) shl 24)
}
