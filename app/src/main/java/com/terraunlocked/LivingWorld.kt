package com.terraunlocked

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** One set of colors and strengths. All Living World looks share the layers and differ only here. */
internal class LivingWorldStyle(
    val land:Int, val residential:Int, val commercial:Int, val industrial:Int, val civic:Int, val leisure:Int,
    val park:Int, val grass:Int, val wood:Int,
    val beach:Int, val desert:Int,
    val sea:Int, val shallow:Int, val river:Int, val lake:Int, val pool:Int,
    val buildings:List<Int>, val tall:Int,
    val motorway:Int, val primary:Int, val secondary:Int, val minor:Int, val casing:Int, val path:Int, val rail:Int,
    val label:Int,
    val warm:Int, val food:Int, val nightlife:Int, val culture:Int,
    /** Strength of the local light pools, of the coast gradient and of the drawn wave marks. */
    val glow:Float, val coast:Float, val waves:Float,
    val light:Int, val lightIntensity:Float
) {
    val base=VectorBasemapPalette(land,sea,park,buildings[0],tall,casing,beach,minor,primary,path,label,warm,nightlife)
}

internal enum class LivingWorldVariant(val title:String,private val day:LivingWorldStyle,private val night:LivingWorldStyle) {
    ARCHITECTURAL("A / Elegant Architectural",
        LivingWorldStyle(
            land=0xE1DDD4, residential=0xE4E0D8, commercial=0xE9DFCB, industrial=0xD5D4D0, civic=0xE2DDD9, leisure=0xD5DCC9,
            park=0xAFC09C, grass=0xBCC9A8, wood=0x95AB88, beach=0xEBDDBE, desert=0xDDD0B8,
            sea=0x4F8499, shallow=0xA3CCCA, river=0x6A9BA8, lake=0x7DA9AE, pool=0x8CC8CC,
            buildings=listOf(0xF0EBE2,0xE0D8CB,0xCFD2D3,0xE8D8C0), tall=0xFAF7F1,
            motorway=0xE3CDA4, primary=0xEBDCC0, secondary=0xF6F0E4, minor=0xFBF9F5, casing=0xB4AC9E, path=0xCDC3B2, rail=0xB4AEA5,
            label=0x3A4147, warm=0xD9A24B, food=0xD98F5C, nightlife=0xB07AB8, culture=0x8D86BE,
            glow=.10f, coast=.70f, waves=.20f, light=0xFFF6E8, lightIntensity=.62f),
        LivingWorldStyle(
            land=0x25282B, residential=0x282B2E, commercial=0x37322A, industrial=0x26292E, civic=0x2D2D31, leisure=0x2B332D,
            park=0x35463A, grass=0x3B4C3D, wood=0x2C3E33, beach=0xA18F70, desert=0x4E483E,
            sea=0x10283A, shallow=0x33677A, river=0x1C3D4C, lake=0x234651, pool=0x3D8790,
            buildings=listOf(0x78756F,0x625F5B,0x59626B,0x827563), tall=0x98938A,
            motorway=0x857A69, primary=0x6E685E, secondary=0x5A5853, minor=0x44464A, casing=0x1A1C1F, path=0x5A5952, rail=0x4C4E52,
            label=0xE6E2D9, warm=0xF0B75E, food=0xE79A62, nightlife=0xB877C4, culture=0x8F8AD0,
            glow=.20f, coast=.62f, waves=.14f, light=0xFFEBD0, lightIntensity=.50f)),
    TROPICAL("B / Tropical Neon",
        LivingWorldStyle(
            land=0xEFE5D3, residential=0xF1E7D8, commercial=0xF6E0C6, industrial=0xDDDADB, civic=0xEFE0DE, leisure=0xD6E4C4,
            park=0x8DC78E, grass=0xA6D29B, wood=0x67B07F, beach=0xF9DFA6, desert=0xEDD6AB,
            sea=0x0E7FA8, shallow=0x52DAD1, river=0x2CA3B4, lake=0x43B4B4, pool=0x5CE0DC,
            buildings=listOf(0xF0EBE2,0xE0D8CB,0xCFD2D3,0xE8D8C0), tall=0xFAF7F1,
            motorway=0xEDB598, primary=0xF4CFB6, secondary=0xFBEBD9, minor=0xFFFBF4, casing=0xC4B09A, path=0xD9C4A6, rail=0xBDB2B4,
            label=0x23405A, warm=0xF0A63C, food=0xF58B58, nightlife=0xE85FA8, culture=0x9A7BE0,
            glow=.13f, coast=.90f, waves=.30f, light=0xFFF3DC, lightIntensity=.60f),
        LivingWorldStyle(
            land=0x1D2236, residential=0x20253A, commercial=0x35283F, industrial=0x1E2334, civic=0x272643, leisure=0x1E3440,
            park=0x1F5548, grass=0x26604E, wood=0x1A493F, beach=0xC4A077, desert=0x4F4447,
            sea=0x062A47, shallow=0x15939C, river=0x0D4A61, lake=0x12596A, pool=0x22BDC4,
            buildings=listOf(0x78756F,0x625F5B,0x59626B,0x827563), tall=0x98938A,
            motorway=0x7A668A, primary=0x625A7D, secondary=0x4B4D6C, minor=0x353A56, casing=0x121628, path=0x4E5674, rail=0x40466A,
            label=0xE8ECFF, warm=0xFFBE62, food=0xFF9066, nightlife=0xFF4FB4, culture=0x9B7BFF,
            glow=.24f, coast=.85f, waves=.22f, light=0xF6EFE6, lightIntensity=.52f)),
    ATLAS("C / Living Atlas",
        LivingWorldStyle(
            land=0xE6DCC4, residential=0xE9DECA, commercial=0xEFD5AE, industrial=0xD3CEC4, civic=0xE8D5C6, leisure=0xCFDBB0,
            park=0x8FB673, grass=0xA9C585, wood=0x6C9A5C, beach=0xF2DDA9, desert=0xDFC797,
            sea=0x3C81A0, shallow=0x88CEC1, river=0x5A9FB3, lake=0x6BB0B0, pool=0x7DD0CC,
            buildings=listOf(0xEDE0CA,0xDDB998,0xC6CBBD,0xF0DFB9), tall=0xF8EFDD,
            motorway=0xE6BE8E, primary=0xEFD5AE, secondary=0xF6E9D0, minor=0xF8F0E0, casing=0xBFAE8E, path=0xC2A97F, rail=0xA9A08F,
            label=0x3E3A2C, warm=0xD9962F, food=0xD4793F, nightlife=0xAE5E9C, culture=0x7F74B8,
            glow=.12f, coast=.85f, waves=.28f, light=0xFFF1D6, lightIntensity=.62f),
        LivingWorldStyle(
            land=0x2A2D28, residential=0x302F2A, commercial=0x4A3A28, industrial=0x2D3134, civic=0x3B302E, leisure=0x33402C,
            park=0x3E6138, grass=0x4A6B40, wood=0x2C5032, beach=0xBDA071, desert=0x5E5039,
            sea=0x0E3047, shallow=0x2F8580, river=0x1C4F62, lake=0x26605F, pool=0x3FA29C,
            buildings=listOf(0x7A7263,0x82604E,0x586864,0x8D7C58), tall=0xA3967B,
            motorway=0x8F7350, primary=0x7A684D, secondary=0x625A49, minor=0x4A483E, casing=0x1C1E1A, path=0x6E6247, rail=0x55534A,
            label=0xEFE6D0, warm=0xF2B24F, food=0xEB8C52, nightlife=0xC96BB0, culture=0x968BD4,
            glow=.20f, coast=.80f, waves=.20f, light=0xFFE7C2, lightIntensity=.54f));

    fun style(nightMode:Boolean)=if(nightMode)night else day

    companion object {
        const val PREFERENCE="living_world"
        fun restore(value:String?)=entries.find {it.name==value}

        /** The look chosen by the owner. Expedition and the hand-picked Vice City night styles keep their own colors. */
        fun default(theme:String,viceStyle:String,night:Boolean):LivingWorldVariant? =
            TROPICAL.takeIf {ExpeditionThemes.canonicalId(theme)=="VICE_CITY" && (!night || viceStyle=="Classic")}
    }
}

/**
 * Typical rhythm of a kind of place through the day, 0-1. A drawing aid based on map data,
 * never a count of people or live traffic.
 */
internal object CityRhythm {
    enum class Kind { COMMERCE, FOOD, NIGHTLIFE, CULTURE }

    fun strength(kind:Kind,hour:Int):Float=when(kind) {
        Kind.COMMERCE -> when(hour) {in 10..21->1f;22,9->.55f;else->.18f}
        Kind.FOOD -> when(hour) {in 12..14,in 18..22->1f;in 7..11,in 15..17->.65f;23->.55f;else->.2f}
        Kind.NIGHTLIFE -> when(hour) {in 21..23,in 0..2->1f;in 18..20,3->.6f;else->.12f}
        Kind.CULTURE -> when(hour) {in 9..18->1f;in 19..22->.6f;else->.2f}
    }

    /** Hour at the viewed place from its longitude, so a distant city follows its own day. */
    fun localHour(utcMillis:Long,longitude:Double):Int {
        val hours=utcMillis/3_600_000.0+longitude/15.0
        return Math.floorMod(Math.floor(hours).toLong(),24L).toInt()
    }

    /** Only confirmed event times count: running now is full, starting within six hours is half. */
    fun event(start:Long,end:Long,now:Long):Float=when {
        now in start until end -> 1f
        start-now in 0..6*3_600_000L -> .5f
        else -> 0f
    }
}

/** Adds and colors the Living World layers. Everything is drawn from the tiles already loaded for the map. */
internal class LivingWorldLayers(private val style:Style) {
    /** Kinds of places in the order they are tested. One layer draws them all, to keep frames cheap. */
    private val kinds=linkedMapOf(
        CityRhythm.Kind.NIGHTLIFE to """["any",["match",["get","class"],["bar","beer"],true,false],["match",["get","subclass"],["nightclub","bar","pub","casino"],true,false]]""",
        CityRhythm.Kind.COMMERCE to """["any",["match",["get","class"],["shop","clothing_store","grocery"],true,false],["match",["get","subclass"],["mall","department_store","marketplace"],true,false]]""",
        CityRhythm.Kind.FOOD to """["match",["get","class"],["restaurant","cafe","fast_food","ice_cream"],true,false]""",
        CityRhythm.Kind.CULTURE to """["match",["get","class"],["attraction","museum","art_gallery","theatre","cinema","castle","stadium","zoo"],true,false]"""
    )

    fun install() {
        val fills=style.layers.filterIsInstance<FillLayer>()
        val water=fills.firstOrNull {it.id=="water"} ?: return
        val open="""["match",["get","class"],["ocean","lake","river","bay"],true,false]"""
        // Zones are the ground tint: parks, greens, sand and water stay above them.
        put(FillLayer("terra-zones",SOURCE).withSourceLayer("landuse"),fills.first().id,above=false)
        // Offsets keep the gradient on the water side. The width follows the ground scale and
        // stays inside the tile buffer, so tile borders do not show.
        put(coastLine(COAST,open,7.0,.85),water.id)
        style.addImage(WAVES,waves())
        put(FillLayer("terra-waves",SOURCE).withSourceLayer("water")
            .withFilter(Expression.raw("""["==",["get","class"],"ocean"]"""))
            .withProperties(fillPattern(WAVES)).apply {minZoom=12.5f},COAST)
        style.addSource(GeoJsonSource(EVENTS,FeatureCollection.fromFeatures(emptyList<Feature>())))
        val roof=style.layers.firstOrNull {it is FillExtrusionLayer}?.id ?: return
        put(CircleLayer(ACTIVITY,SOURCE).withSourceLayer("poi").withFilter(Expression.raw(
            """["all",["<=",["number",["get","rank"],99],$MAX_RANK],["any",${kinds.values.joinToString(",")}]]"""))
            .withProperties(*pool(1.0)).apply {minZoom=13f},roof,above=false)
        put(CircleLayer("terra-glow-events",EVENTS).withProperties(*pool(1.9)).apply {minZoom=12f},roof,above=false)
    }

    private fun put(layer:Layer,anchor:String,above:Boolean=true) {
        if(above)style.addLayerAbove(layer,anchor) else style.addLayerBelow(layer,anchor)
    }

    private fun coastLine(id:String,filter:String,width:Double,blur:Double):LineLayer {
        fun scaled(share:Double)=Expression.raw("""["interpolate",["exponential",2],["zoom"],11,${width*share/8},18,${width*share*16}]""")
        return LineLayer(id,SOURCE).withSourceLayer("water").withFilter(Expression.raw(filter))
            .withProperties(lineWidth(scaled(1.0)),lineOffset(scaled(.5)),lineBlur(scaled(blur))).apply {minZoom=11f}
    }

    private fun pool(size:Double)=arrayOf(
        circleRadius(Expression.raw("""["interpolate",["linear"],["zoom"],13,${5*size},15,${17*size},18,${44*size}]""")),
        circleBlur(1f),circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
        circlePitchScale(Property.CIRCLE_PITCH_SCALE_MAP))

    /** Long, faint, tapering swells: a drawn water surface without per-frame work. */
    private fun waves():Bitmap {
        val size=256
        val bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xffffffff.toInt();style=Paint.Style.FILL}
        for((index,mark) in listOf(14 to 34,138 to 74,48 to 128,150 to 176,20 to 222).withIndex()) {
            val length=74f+index%3*12
            val x=mark.first.toFloat()
            val y=mark.second.toFloat()
            ink.alpha=80+index%2*50
            canvas.drawPath(android.graphics.Path().apply {
                moveTo(x,y)
                cubicTo(x+length*.3f,y-4f,x+length*.6f,y+4f,x+length,y)
                cubicTo(x+length*.6f,y+6.5f,x+length*.3f,y-1.5f,x,y)
            },ink)
        }
        return bitmap
    }

    fun apply(look:LivingWorldStyle,night:Boolean,hour:Int) {
        style.light?.apply {setColor(css(look.light));setIntensity(look.lightIntensity)}
        style.layers.forEach {layer->
            when(layer) {
                is FillLayer -> when {
                    layer.id=="terra-zones" -> layer.setProperties(fillColor(classes(look.land,
                        "residential" to look.residential,"suburb" to look.residential,"neighbourhood" to look.residential,
                        "commercial" to look.commercial,"retail" to look.commercial,
                        "industrial" to look.industrial,"garages" to look.industrial,"railway" to look.industrial,
                        "hospital" to look.civic,"school" to look.civic,"university" to look.civic,"college" to look.civic,"kindergarten" to look.civic,"library" to look.civic,
                        "stadium" to look.leisure,"pitch" to look.leisure,"playground" to look.leisure,"theme_park" to look.leisure,"zoo" to look.leisure,"track" to look.leisure)),
                        fillOpacity(Expression.raw("""["match",["get","class"],["residential","suburb","neighbourhood","commercial","retail","industrial","garages","railway","hospital","school","university","college","kindergarten","library","stadium","pitch","playground","theme_park","zoo","track"],0.9,0]""")))
                    layer.sourceLayer=="building" -> layer.setProperties(fillColor(buildings(look)),fillOutlineColor(argb(look.casing)))
                    layer.sourceLayer=="park" || layer.id=="landuse_park" -> layer.setProperties(fillColor(argb(look.park)),fillOpacity(.9f))
                    layer.id.contains("wetland") -> layer.setProperties(fillOpacity(if(night).14f else .45f))
                    layer.id=="terra-waves" -> layer.setProperties(fillOpacity(look.waves))
                    layer.id=="water" -> layer.setProperties(fillColor(classes(look.river,
                        "ocean" to look.sea,"lake" to look.lake,"pond" to look.lake,"swimming_pool" to look.pool)))
                    layer.id=="landcover_sand" -> layer.setProperties(fillOpacity(1f),fillColor(Expression.raw(
                        """["match",["get","subclass"],["beach"],${rgb(look.beach)},${rgb(look.desert)}]""")))
                    layer.id=="landcover_wood" || layer.id=="landuse_wood" -> layer.setProperties(fillColor(argb(look.wood)),fillOpacity(.9f))
                    layer.id=="landcover_grass" || layer.id=="landuse_grass" -> layer.setProperties(fillColor(argb(look.grass)),fillOpacity(.85f))
                }
                is LineLayer -> when {
                    layer.id==COAST -> layer.setProperties(lineColor(argb(look.shallow)),lineOpacity(look.coast))
                    layer.id=="terra-water-edge" -> layer.setProperties(lineOpacity(0f))
                    layer.id=="terra-sand-edge" -> layer.setProperties(lineColor(argb(look.beach)),lineOpacity(.5f))
                    layer.id.startsWith("waterway") -> layer.setProperties(lineColor(argb(look.river)))
                    layer.sourceLayer!="transportation" || layer.id=="terra-dotted-paths" || layer.id.contains("path") -> Unit
                    layer.id.endsWith("_casing") -> layer.setProperties(lineColor(argb(look.casing)))
                    layer.id.contains("rail") -> layer.setProperties(lineColor(argb(look.rail)))
                    else -> layer.setProperties(lineColor(classes(look.minor,
                        "motorway" to look.motorway,"trunk" to look.motorway,"primary" to look.primary,
                        "secondary" to look.secondary,"tertiary" to look.secondary)))
                }
                is SymbolLayer -> if(layer.sourceLayer=="water_name")layer.setProperties(textHaloColor(argb(if(night)look.sea else look.shallow)))
                is FillExtrusionLayer -> if(layer.sourceLayer=="building")layer.setProperties(fillExtrusionColor(buildings(look)))
            }
        }
        style.getLayer(ACTIVITY)?.setProperties(
            circleColor(Expression.raw("""["case",${kinds.entries.joinToString(",") {"${it.value},${rgb(color(look,it.key))}"}},${rgb(look.warm)}]""")),
            circleOpacity(Expression.raw("""["case",${kinds.entries.joinToString(",") {"${it.value},${look.glow*CityRhythm.strength(it.key,hour)}"}},0]""")))
        style.getLayer("terra-glow-events")?.setProperties(
            circleColor(Expression.raw("""["match",["get","kind"],"EVENT_DJ",${rgb(look.nightlife)},"EVENT_CONCERT",${rgb(look.culture)},${rgb(look.warm)}]""")),
            circleOpacity(Expression.raw("""["*",["get","strength"],${look.glow*(if(night)2.2f else 1.5f)}]""")))
    }

    fun events(items:List<TerraEvent>,now:Long) {
        val source=style.getSourceAs<GeoJsonSource>(EVENTS) ?: return
        source.setGeoJson(FeatureCollection.fromFeatures(items.mapNotNull {event->
            val strength=if(event.estimatedEnd && now>=event.start)0f else CityRhythm.event(event.start,event.end,now)
            if(strength==0f)null else Feature.fromGeometry(Point.fromLngLat(event.lon,event.lat)).apply {
                addStringProperty("kind",event.category);addNumberProperty("strength",strength)
            }
        }))
    }

    private fun color(look:LivingWorldStyle,kind:CityRhythm.Kind)=when(kind) {
        CityRhythm.Kind.COMMERCE->look.warm
        CityRhythm.Kind.FOOD->look.food
        CityRhythm.Kind.NIGHTLIFE->look.nightlife
        CityRhythm.Kind.CULTURE->look.culture
    }

    /** Neighbours get one of a few close tones, picked by their map id; tall buildings catch more light. */
    private fun buildings(look:LivingWorldStyle):Expression {
        val tone=look.buildings.dropLast(1).withIndex().joinToString(",") {"${it.index},${rgb(it.value)}"}
        return Expression.raw("""["interpolate",["linear"],["number",["get","render_height"],0],
            30,["match",["%",["floor",["/",["to-number",["id"],0],10]],${look.buildings.size}],$tone,${rgb(look.buildings.last())}],
            220,${rgb(look.tall)}]""")
    }

    private fun classes(other:Int,vararg colors:Pair<String,Int>):Expression = Expression.raw(
        """["match",["get","class"],${colors.joinToString(",") {"\"${it.first}\",${rgb(it.second)}"}},${rgb(other)}]""")

    private fun argb(color:Int)=color or 0xff000000.toInt()
    private fun css(color:Int)="#%06x".format(color and 0xffffff)
    private fun rgb(color:Int)="""["rgb",${color ushr 16 and 255},${color ushr 8 and 255},${color and 255}]"""

    private companion object {
        const val SOURCE="openmaptiles"
        const val COAST="terra-coast"
        const val ACTIVITY="terra-activity"
        const val MAX_RANK=30
        const val EVENTS="terra-activity-events"
        const val WAVES="terra-wave-marks"
    }
}
