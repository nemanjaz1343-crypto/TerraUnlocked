package com.terraunlocked

import java.time.Instant
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The one directional light of the scene. MapLibre keeps `1 - intensity` as ambient light, so a
 * stronger light also separates the sides of a building more. [contact] darkens the ground next
 * to walls and [cast] is the short shadow on the side away from the light.
 */
internal class SceneLight(
    val color:Int, val intensity:Float, val azimuth:Float, val polar:Float,
    val contact:Float, val cast:Float, val castLength:Float
) {
    /** Direction of the cast shadow on a north-up map: x to the east, y to the south. */
    fun shadow(length:Float):Pair<Float,Float> {
        val away=Math.toRadians(azimuth+180.0)
        return (sin(away)*length).toFloat() to (-cos(away)*length).toFloat()
    }
}

/** Applied once to every map color when a style is set, so it costs nothing per frame. */
internal class ColorGrade(val exposure:Float=1f,val contrast:Float=1f,val saturation:Float=1f,
    val tint:Int=0,val tintAmount:Float=0f) {
    fun apply(color:Int):Int {
        val source=floatArrayOf((color ushr 16 and 255)/255f,(color ushr 8 and 255)/255f,(color and 255)/255f)
        val target=floatArrayOf((tint ushr 16 and 255)/255f,(tint ushr 8 and 255)/255f,(tint and 255)/255f)
        val grey=source[0]*.2126f+source[1]*.7152f+source[2]*.0722f
        var result=0
        for(i in 0..2) {
            var value=grey+(source[i]-grey)*saturation
            value=((value-.5f)*contrast+.5f)*exposure
            value+=(target[i]-value)*tintAmount
            result=result shl 8 or (value.coerceIn(0f,1f)*255).roundToInt()
        }
        return result
    }
}

/** Haze towards the horizon in the tilted view, and the colors of unexplored ground. */
internal class Atmosphere(val horizon:Int,val haze:Int,val strength:Float,val fog:Int,val mist:Int)

/** Lighting and colors of the map. Independent of the interface theme. */
internal enum class MapEnvironment(
    val title:String, val dark:Boolean, val palette:LivingWorldStyle,
    val light:SceneLight, val grade:ColorGrade, val atmosphere:Atmosphere
) {
    GOLDEN_HOUR("GOLDEN HOUR",false,
        LivingWorldStyle(
            land=0xEADBC5, residential=0xEDDFCB, commercial=0xF1D8B2, industrial=0xD2C6BC, civic=0xE6CDC1, leisure=0xCACB9C,
            park=0x8FA968, grass=0xA8B97A, wood=0x6C8F5A, beach=0xF8D898, desert=0xE6C28E,
            sea=0x1B6785, shallow=0x6ACBBE, river=0x3C8C9A, lake=0x529F9F, pool=0x78D4CC,
            buildings=listOf(0xF8EEE1,0xEEE0CD,0xE0DBD8,0xF4E1C7), tall=0xFFF9EE,
            motorway=0xD9AE84, primary=0xE3C39E, secondary=0xEDD7B8, minor=0xF3E4CC, casing=0xBB9E80, path=0xCBAE86, rail=0xB6A596,
            label=0x3B2C24, warm=0xF09A2E, food=0xEE7F45, nightlife=0xD8609A, culture=0x9870C8,
            glow=.16f, coast=.88f, waves=.30f),
        SceneLight(0xFFE8CB,.70f,262f,54f,contact=.30f,cast=.26f,castLength=15f),
        ColorGrade(contrast=1.04f,saturation=1.05f,tint=0xFFB060,tintAmount=.03f),
        Atmosphere(0xFFC487,0xF6D9B4,.48f,fog=0x35344A,mist=0xBFA79A)),
    DAYLIGHT("DAYLIGHT",false,
        LivingWorldStyle(
            land=0xEFE5D3, residential=0xF1E7D8, commercial=0xF6E0C6, industrial=0xDDDADB, civic=0xEFE0DE, leisure=0xD6E4C4,
            park=0x8DC78E, grass=0xA6D29B, wood=0x67B07F, beach=0xF9DFA6, desert=0xEDD6AB,
            sea=0x0E7FA8, shallow=0x52DAD1, river=0x2CA3B4, lake=0x43B4B4, pool=0x5CE0DC,
            buildings=listOf(0xF4EFE7,0xE4DCD0,0xD3D7D9,0xECDDC6), tall=0xFDFAF5,
            motorway=0xE9B99E, primary=0xF1D0BA, secondary=0xF8EADA, minor=0xFFFBF4, casing=0xC9B7A3, path=0xD9C4A6, rail=0xBDB2B4,
            label=0x23405A, warm=0xF0A63C, food=0xF58B58, nightlife=0xE85FA8, culture=0x9A7BE0,
            glow=.13f, coast=.90f, waves=.30f),
        SceneLight(0xFFF6E6,.68f,225f,40f,contact=.24f,cast=.18f,castLength=7f),
        ColorGrade(saturation=1.04f),
        Atmosphere(0xBFE0EE,0xDCEBEE,.42f,fog=0x2B4454,mist=0x93AEBA)),
    VICE_CITY_DUSK("VICE CITY DUSK",true,
        LivingWorldStyle(
            land=0x3A3050, residential=0x403556, commercial=0x5A3C5A, industrial=0x35314C, civic=0x4A3859, leisure=0x3A4A58,
            park=0x2F6A5A, grass=0x3A7862, wood=0x265A4A, beach=0xDDAA8C, desert=0x705658,
            sea=0x0F355E, shallow=0x30B6B6, river=0x1B5A78, lake=0x226C80, pool=0x3AD0D2,
            buildings=listOf(0xACA4B8,0x958DA6,0x8791AC,0xC2A9A8), tall=0xDFD0DA,
            motorway=0x9C7896, primary=0x82698A, secondary=0x685A7E, minor=0x51486B, casing=0x231C36, path=0x6E628A, rail=0x5A5278,
            label=0xF6E9FF, warm=0xFFB25E, food=0xFF8E66, nightlife=0xFF5AB0, culture=0xAD86FF,
            glow=.24f, coast=.88f, waves=.24f),
        SceneLight(0xFFE0DA,.70f,285f,55f,contact=.40f,cast=.30f,castLength=13f),
        ColorGrade(contrast=1.03f,saturation=1.06f,tint=0xE0508C,tintAmount=.03f),
        Atmosphere(0xD85F92,0x6A4A8C,.62f,fog=0x141026,mist=0x5E4E7C)),
    MIDNIGHT("MIDNIGHT",true,
        LivingWorldStyle(
            land=0x2A3049, residential=0x2D334D, commercial=0x413250, industrial=0x2B3046, civic=0x353354, leisure=0x1E3440,
            park=0x1F5548, grass=0x26604E, wood=0x1A493F, beach=0xC4A077, desert=0x4F4447,
            sea=0x062A47, shallow=0x15939C, river=0x0D4A61, lake=0x12596A, pool=0x22BDC4,
            buildings=listOf(0x7F7C76,0x696661,0x606A74,0x8A7C69), tall=0xA39E94,
            motorway=0x7B6A8E, primary=0x676084, secondary=0x54577A, minor=0x434A6A, casing=0x121628, path=0x4E5674, rail=0x40466A,
            label=0xE8ECFF, warm=0xFFBE62, food=0xFF9066, nightlife=0xFF4FB4, culture=0x9B7BFF,
            glow=.24f, coast=.85f, waves=.22f),
        SceneLight(0xF6EFE6,.62f,315f,46f,contact=.42f,cast=.26f,castLength=8f),
        ColorGrade(),
        Atmosphere(0x0B203C,0x1B4161,1f,fog=0x081020,mist=0x36576D));

    fun color(raw:Int):Int=grade.apply(raw) or 0xff000000.toInt()

    companion object {
        /** Sun altitude in degrees. The same light serves sunrise and sunset. */
        fun forSun(altitude:Double):MapEnvironment=when {
            altitude>=9.0 -> DAYLIGHT
            altitude>=-1.0 -> GOLDEN_HOUR
            altitude>=-9.0 -> VICE_CITY_DUSK
            else -> MIDNIGHT
        }
    }
}

/** What the user chose: automatic light, one preset, or the earlier map colors of the interface theme. */
internal object MapEnvironmentChoice {
    const val PREFERENCE="map_environment"
    const val AUTO="AUTO"
    const val THEME_DAY="THEME_DAY"
    const val THEME_NIGHT="THEME_NIGHT"
    val order=listOf(AUTO)+MapEnvironment.entries.map {it.name}+listOf(THEME_DAY,THEME_NIGHT)

    fun title(choice:String)=when(choice) {
        AUTO->"AUTO / LOCAL TIME"
        THEME_DAY->"THEME COLORS / DAY"
        THEME_NIGHT->"THEME COLORS / NIGHT"
        else->MapEnvironment.valueOf(choice).title
    }

    /**
     * Without a saved choice, an earlier explicit day or night setting is kept, and so are
     * the hand-picked Vice City night palettes.
     */
    fun restore(saved:String?,earlierLight:String?,viceStyle:String):String=when {
        saved in order -> saved!!
        earlierLight=="DAY" -> MapEnvironment.DAYLIGHT.name
        viceStyle!="Classic" && earlierLight!="AUTO" -> THEME_NIGHT
        earlierLight=="NIGHT" -> MapEnvironment.MIDNIGHT.name
        else -> AUTO
    }

    /** Null means the earlier map colors that belong to the interface theme. */
    fun resolve(choice:String,latitude:Double,longitude:Double,now:Instant):MapEnvironment?=when(choice) {
        THEME_DAY,THEME_NIGHT -> null
        AUTO -> MapEnvironment.forSun(SolarCycle.altitude(latitude,longitude,now))
        else -> MapEnvironment.entries.find {it.name==choice}
    }
}

/** How much of the optional drawing is used. Heights, colors and light are the same at every level. */
internal enum class RenderDetail(val title:String) {
    LIGHT("LIGHT"), BALANCED("BALANCED"), FULL("FULL");

    val castShadows get()=this!=LIGHT
    val contactShadows get()=this==FULL
    val waterDepth get()=this!=LIGHT
    val waves get()=this!=LIGHT
    val relief get()=this!=LIGHT

    fun lower()=entries[(ordinal-1).coerceAtLeast(0)]

    companion object {
        const val PREFERENCE="render_detail"
        /** Milliseconds per map frame above which the automatic level steps down. */
        const val SLOW_FRAME=30f

        fun restore(value:String?)=entries.find {it.name==value}

        fun automatic(lowMemoryDevice:Boolean,memoryGb:Double,cores:Int,powerSaving:Boolean)=when {
            lowMemoryDevice || powerSaving || memoryGb<3.0 -> LIGHT
            memoryGb>=7.0 && cores>=8 -> FULL
            else -> BALANCED
        }
    }
}

/** Unexplored ground is drawn denser than the plain slider value; 0 and 100 stay exact. */
internal fun environmentFog(strength:Int):Int =
    ((strength.coerceIn(0,MistPolicy.MAX)/100.0).pow(.62)*255).roundToInt()
