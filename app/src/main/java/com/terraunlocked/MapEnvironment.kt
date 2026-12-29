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
    // Muted, so that the ground does not glare in sunlight; buildings differ clearly from each other.
    DAY("DAY",false,
        LivingWorldStyle(
            land=0xC9BEAC, residential=0xCDC3B2, commercial=0xD0BDA4, industrial=0xB6B3B2, civic=0xC9BBB4, leisure=0xADBF9C,
            park=0x6C9F70, grass=0x82AB79, wood=0x4E8A62, beach=0xD6BB86, desert=0xC4AD85,
            sea=0x0C5F82, shallow=0x3BA5A5, river=0x1F7B8D, lake=0x32898D, pool=0x45B3B4,
            buildings=listOf(0xC2BCB3,0xA19A8F,0x89939D,0xB6A690,0xAFB6BB,0x79858F,0xCCC5BA,0x958A7B,0xB1A9A0), tall=0xD2CDC5,
            motorway=0xC39171, primary=0xCDAA8E, secondary=0xD6C6B2, minor=0xDDD5C7, casing=0x9B8A76, path=0xBBA688, rail=0x9F9495,
            label=0x1B3448, warm=0xF0A63C, food=0xF58B58, nightlife=0xE85FA8, culture=0x9A7BE0,
            glow=.13f, coast=.66f, waves=.22f),
        SceneLight(0xFFF6E6,.48f,225f,40f,contact=.24f,cast=.18f,castLength=7f),
        ColorGrade(saturation=1.04f),
        Atmosphere(0x8AB3C7,0xADC1C7,.34f,fog=0x2B4454,mist=0x93AEBA)),
    // Colors follow a photo of Dubai at dusk: deep blue ground, amber roads, dark towers, a peach horizon.
    VICE_CITY("VICE CITY",true,
        LivingWorldStyle(
            land=0x232C3F, residential=0x283247, commercial=0x30374C, industrial=0x262E40, civic=0x2E384E, leisure=0x2A3F4A,
            park=0x2A4F49, grass=0x33594F, wood=0x23443F, beach=0x867562, desert=0x3D3B40,
            sea=0x1B3154, shallow=0x44809B, river=0x1F4263, lake=0x265069, pool=0x3FA9B8,
            buildings=listOf(0x2E374B,0x4A566E,0x34425F,0x626B80,0x3E4A63,0x555362,0x2D4259,0x6C7286,0x434C5E), tall=0x586480,
            motorway=0xA0743B, primary=0x86613A, secondary=0x605045, minor=0x3D465C, casing=0x151B29, path=0x5F6A82, rail=0x4A546B,
            label=0xEEF2FF, warm=0xFFB85E, food=0xFF8E66, nightlife=0xFF5AB0, culture=0xAD86FF,
            glow=.24f, coast=.62f, waves=.16f, mainRoads=.92f, streetLight=.24f),
        SceneLight(0xFFE2CC,.60f,250f,62f,contact=.20f,cast=.20f,castLength=13f),
        ColorGrade(),
        Atmosphere(0xEEB685,0x33486E,.62f,fog=0x0A101C,mist=0x46546E,sky=0x3F66A7));

    fun color(raw:Int):Int=grade.apply(raw) or 0xff000000.toInt()

    companion object {
        /** Sun altitude in degrees: the day ends as the sun touches the horizon. */
        fun forSun(altitude:Double)=if(altitude>=-1.0)DAY else VICE_CITY
    }
}

/** What the user chose: day and night by the sun, or one of the two kept on. */
internal object MapEnvironmentChoice {
    const val PREFERENCE="map_environment"
    const val AUTO="AUTO"
    val order=listOf(AUTO)+MapEnvironment.entries.map {it.name}

    fun title(choice:String)=if(choice==AUTO)"AUTO / SUNRISE AND SUNSET" else MapEnvironment.valueOf(choice).title

    /** Choices of earlier versions become the closest of today's. */
    fun restore(saved:String?,earlierLight:String?):String=when(saved ?: earlierLight) {
        "DAY","DAYLIGHT","GOLDEN_HOUR","THEME_DAY" -> MapEnvironment.DAY.name
        "VICE_CITY","NIGHT","VICE_CITY_DUSK","MIDNIGHT","THEME_NIGHT" -> MapEnvironment.VICE_CITY.name
        else -> AUTO
    }

    fun resolve(choice:String,latitude:Double,longitude:Double,now:Instant):MapEnvironment=
        MapEnvironment.entries.find {it.name==choice}
            ?: MapEnvironment.forSun(SolarCycle.altitude(latitude,longitude,now))

    /** The other mode. Back to automatic when that is what the sun asks for anyway. */
    fun toggled(shown:MapEnvironment,bySun:MapEnvironment):String {
        val next=if(shown==MapEnvironment.DAY)MapEnvironment.VICE_CITY else MapEnvironment.DAY
        return if(next==bySun)AUTO else next.name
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
