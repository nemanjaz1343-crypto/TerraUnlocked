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
    val light:SceneLight, val grade:ColorGrade, val atmosphere:Atmosphere,
    /** Colors of the map seen from afar, while buildings are flat. The map blends the two by its zoom. */
    val far:LivingWorldStyle=palette
) {
    // Buildings are grey, dark to light, with a few beige ones. Close by they stand on warm dark ground, from afar on pale paper.
    DAY("DAY",false,
        LivingWorldStyle(
            land=0xB79C78, residential=0xBCA27F, commercial=0xB3936C, industrial=0xA0917F, civic=0xB59A80, leisure=0x7E9A5E,
            park=0x4F8A4E, grass=0x679A55, wood=0x37703F, beach=0xE3C486, desert=0xB5935F,
            sea=0x0A4A70, shallow=0x2F9AA0, river=0x17687C, lake=0x2A7C84, pool=0x38AFB8,
            buildings=listOf(0xE2E4E6,0x868C94,0xC2C6CA,0x5A616A,0xE0D0B2,0xA2A8AF,0x6E757E,0xF0F0EF,0xB3B8BD), tall=0xDDE0E3,
            motorway=0x8A5A38, primary=0x9C7048, secondary=0xD8C2A0, minor=0xD3BE9C, casing=0x6F5337, path=0x86663F, rail=0x75665C,
            label=0x1E1A16, warm=0xF0A63C, food=0xF58B58, nightlife=0xE85FA8, culture=0x9A7BE0,
            glow=.13f, coast=.66f, waves=.22f),
        SceneLight(0xFFF1D8,.60f,225f,48f,contact=.34f,cast=.34f,castLength=11f),
        ColorGrade(saturation=1.05f),
        Atmosphere(0x8AB3C7,0xADC1C7,.34f,fog=0x3A5666,mist=0xA9C0CA),
        far=LivingWorldStyle(
            land=0xE6DAC2, residential=0xE2D4BA, commercial=0xDFCDB0, industrial=0xD3CABB, civic=0xE0D0BC, leisure=0xA9C08A,
            park=0x5E9A5C, grass=0x84B070, wood=0x3F7A48, beach=0xF0D79E, desert=0xDDC79C,
            sea=0x0E5674, shallow=0x3FA9A8, river=0x1F7688, lake=0x318A8C, pool=0x45B8B8,
            buildings=listOf(0x858C94,0x5A616A,0xA3A8AE,0x6E757E,0xBFA97F,0x949AA1,0x4C535C,0xB0B4B8,0x7A8189), tall=0x6A727B,
            motorway=0xD08A4A, primary=0xDDA468, secondary=0xFBF4E4, minor=0xF8F1E0, casing=0xA38B6B, path=0xA58A60, rail=0x9A8C7C,
            label=0x241C16, warm=0xF0A63C, food=0xF58B58, nightlife=0xE85FA8, culture=0x9A7BE0,
            glow=.13f, coast=.66f, waves=.22f)),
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
        Atmosphere(0xEEB685,0x33486E,.62f,fog=0x101826,mist=0x6A80A6,sky=0x3F66A7));

    fun color(raw:Int):Int=grade.apply(raw) or 0xff000000.toInt()

    companion object {
        /** Sun altitude in degrees: the day ends as the sun touches the horizon. */
        fun forSun(altitude:Double)=if(altitude>=-1.0)DAY else VICE_CITY
    }
}

/** Where the map changes from its look from afar to the one from close by: as the buildings rise. Map zoom. */
internal object DayDistance {
    // Short, because light and dark swap between buildings and ground and would meet halfway.
    const val FAR=14.0
    const val NEAR=14.3

    /** 1 from afar, 0 from close by. */
    fun share(zoom:Double)=((NEAR-zoom)/(NEAR-FAR)).coerceIn(0.0,1.0).toFloat()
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
