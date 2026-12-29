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
internal class Atmosphere(val horizon:Int,val haze:Int,val strength:Float,val fog:Int,val mist:Int,
    /** Above the band at the horizon. */
    val sky:Int=horizon)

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
            glow=.16f, coast=.70f, waves=.30f),
        SceneLight(0xFFE8CB,.54f,262f,54f,contact=.30f,cast=.26f,castLength=15f),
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
            glow=.13f, coast=.72f, waves=.30f),
        SceneLight(0xFFF6E6,.48f,225f,40f,contact=.24f,cast=.18f,castLength=7f),
        ColorGrade(saturation=1.04f),
        Atmosphere(0xBFE0EE,0xDCEBEE,.42f,fog=0x2B4454,mist=0x93AEBA)),
    // Colors follow a photo of Dubai at dusk: deep blue ground, amber roads, dark towers, a peach horizon.
    VICE_CITY_DUSK("VICE CITY DUSK",true,
        LivingWorldStyle(
            land=0x232C3F, residential=0x283247, commercial=0x30374C, industrial=0x262E40, civic=0x2E384E, leisure=0x2A3F4A,
            park=0x2A4F49, grass=0x33594F, wood=0x23443F, beach=0xA8927A, desert=0x4C4A50,
            sea=0x1B3154, shallow=0x44809B, river=0x1F4263, lake=0x265069, pool=0x3FA9B8,
            buildings=listOf(0x47536C,0x3E4A63,0x3A4866,0x4B5066), tall=0x5D6A86,
            motorway=0xD69339, primary=0xAE7738, secondary=0x7A6048, minor=0x465069, casing=0x151B29, path=0x5F6A82, rail=0x4A546B,
            label=0xEEF2FF, warm=0xFFB85E, food=0xFF8E66, nightlife=0xFF5AB0, culture=0xAD86FF,
            glow=.24f, coast=.62f, waves=.16f, mainRoads=.92f, streetLight=.34f),
        SceneLight(0xFFE2CC,.60f,250f,62f,contact=.20f,cast=.20f,castLength=13f),
        ColorGrade(),
        Atmosphere(0xEEB685,0x33486E,.62f,fog=0x0A101C,mist=0x46546E,sky=0x3F66A7)),
    MIDNIGHT("MIDNIGHT",true,
        LivingWorldStyle(
            land=0x1C2434, residential=0x20293B, commercial=0x272D3F, industrial=0x1E2636, civic=0x252E41, leisure=0x20323C,
            park=0x1F403B, grass=0x274A41, wood=0x1A3833, beach=0x7F7163, desert=0x3B3A41,
            sea=0x11233F, shallow=0x2F657D, river=0x15324E, lake=0x1B3E54, pool=0x2F8C9B,
            buildings=listOf(0x37435A,0x303C52,0x2D3A55,0x3A4155), tall=0x485672,
            motorway=0xC4822E, primary=0x9C6A30, secondary=0x65503E, minor=0x394259, casing=0x0F1420, path=0x4E586F, rail=0x3C455A,
            label=0xE8ECFF, warm=0xFFBE62, food=0xFF9066, nightlife=0xFF4FB4, culture=0x9B7BFF,
            glow=.25f, coast=.56f, waves=.14f, mainRoads=.92f, streetLight=.40f),
        SceneLight(0xE6ECF6,.55f,315f,46f,contact=.20f,cast=.18f,castLength=8f),
        ColorGrade(),
        Atmosphere(0x0B1A34,0x1B2C48,1f,fog=0x070C16,mist=0x36455C));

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
    val streetLight get()=this!=LIGHT
    val windows get()=this!=LIGHT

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
