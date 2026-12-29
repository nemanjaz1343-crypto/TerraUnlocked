package com.terraunlocked

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.light.Position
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
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** One set of colors and strengths. Every environment shares the layers and differs only here. */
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
    /** Share of their own color on main roads, and strength of the warm light along them after sunset. */
    val mainRoads:Float=.72f, val streetLight:Float=0f
)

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
    private var scene=MapEnvironment.DAY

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
        // Mapped beaches reach into the sea. Below the water they end at the real shoreline and the shallows stay visible.
        for(id in listOf("landcover_sand","terra-sand-edge"))style.getLayer(id)?.let {
            style.removeLayer(it)
            style.addLayerBelow(it,water.id)
        }
        // Deep, middle and shallow water as soft bands along the shore. The offset keeps them on the water
        // side; only their faded ends pass the tile buffer, so tile borders do not show.
        put(coastLine(COAST,open,7.5,1.0),water.id)
        put(coastLine(SHELF,open,10.5,1.0),water.id)
        put(coastLine(FOAM,open,.5,1.0),COAST)
        style.addImage(WAVES,waves())
        put(FillLayer("terra-waves",SOURCE).withSourceLayer("water")
            .withFilter(Expression.raw("""["==",["get","class"],"ocean"]"""))
            .withProperties(fillPattern(WAVES)).apply {minZoom=12.5f},COAST)
        style.addSource(GeoJsonSource(EVENTS,FeatureCollection.fromFeatures(emptyList<Feature>())))
        val roof=style.layers.firstOrNull {it is FillExtrusionLayer}?.id ?: return
        // Both sit on the ground below the walls: a short shadow away from the light and a soft dark edge.
        put(FillLayer(CAST,SOURCE).withSourceLayer("building").withFilter(Expression.raw(
            """[">=",["number",["get","render_height"],0],6]""")).apply {minZoom=15f},roof,above=false)
        put(LineLayer(CONTACT,SOURCE).withSourceLayer("building").withProperties(
            lineWidth(Expression.raw("""["interpolate",["exponential",2],["zoom"],15.5,1.5,18,8,20,24]""")),
            lineBlur(Expression.raw("""["interpolate",["exponential",2],["zoom"],15.5,1.5,18,8,20,24]"""))).apply {minZoom=15.5f},roof,above=false)
        // Street lighting: a wide soft band that also reaches the feet of the buildings beside the road.
        put(LineLayer(STREETS,SOURCE).withSourceLayer("transportation").withFilter(Expression.raw(
            """["all",["match",["get","class"],["motorway","trunk","primary","secondary"],true,false],["!=",["get","brunnel"],"tunnel"]]"""))
            .withProperties(lineWidth(Expression.raw(STREET_WIDTH)),lineBlur(Expression.raw(STREET_WIDTH))).apply {minZoom=12.5f},roof,above=false)
        put(CircleLayer(ACTIVITY,SOURCE).withSourceLayer("poi").withFilter(Expression.raw(
            """["all",["<=",["number",["get","rank"],99],$MAX_RANK],["any",${kinds.values.joinToString(",")}]]"""))
            .withProperties(*pool(1.0)).apply {minZoom=13f},roof,above=false)
        put(CircleLayer("terra-glow-events",EVENTS).withProperties(*pool(1.9)).apply {minZoom=12f},roof,above=false)
    }

    /**
     * The wide band reaches deeper into the sea when it is drawn from coarser tiles: their margin covers
     * twice the distance, so it still ends before a tile border could cut it.
     */
    fun deepShore(tiles:String) {
        if(style.getSource(SHORE)!=null)return
        val anchor=style.getLayer(SHELF) ?: return
        style.addSource(VectorSource(SHORE,TileSet("2.2.0",tiles).apply {setMinZoom(0f);setMaxZoom(13f)}))
        style.removeLayer(anchor)
        style.addLayerBelow(coastLine(SHELF,"""["match",["get","class"],["ocean","lake","bay"],true,false]""",20.5,1.0,SHORE),COAST)
    }

    private fun put(layer:Layer,anchor:String,above:Boolean=true) {
        if(above)style.addLayerAbove(layer,anchor) else style.addLayerBelow(layer,anchor)
    }

    private fun coastLine(id:String,filter:String,width:Double,blur:Double,source:String=SOURCE):LineLayer {
        fun scaled(share:Double)=Expression.raw("""["interpolate",["exponential",2],["zoom"],11,${width*share/8},18,${width*share*16}]""")
        return LineLayer(id,source).withSourceLayer("water").withFilter(Expression.raw(filter))
            .withProperties(lineWidth(scaled(1.0)),lineOffset(scaled(.33)),lineBlur(scaled(blur))).apply {minZoom=11f}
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

    fun apply(environment:MapEnvironment,detail:RenderDetail,hour:Int) {
        scene=environment
        val look=environment.palette
        val night=environment.dark
        val sun=environment.light
        style.light?.apply {
            setAnchor("map")
            setPosition(Position.fromPosition(1.35f,sun.azimuth,sun.polar))
            setColor("#%06x".format(sun.color and 0xffffff));setIntensity(sun.intensity)
        }
        fun show(id:String,visible:Boolean)=style.getLayer(id)?.setProperties(
            visibility(if(visible)Property.VISIBLE else Property.NONE))
        show(CAST,detail.castShadows)
        show(CONTACT,detail.contactShadows)
        show(SHELF,detail.waterDepth)
        show(FOAM,detail.waterDepth)
        show(STREETS,detail.streetLight && look.streetLight>0f)
        style.getLayer(STREETS)?.setProperties(lineColor(tone {mix(it.motorway,it.warm,.35f)}),lineOpacity(look.streetLight))
        show("terra-waves",detail.waves)
        show("terra-relief",detail.relief)
        val shadow=tone {mix(it.casing,0x000000,.55f)}
        val (east,south)=sun.shadow(1f)
        fun reach(share:Float)=sun.castLength*share
        style.getLayer(CAST)?.setProperties(fillColor(shadow),fillOpacity(sun.cast),fillAntialias(false),
            fillTranslateAnchor(Property.FILL_TRANSLATE_ANCHOR_MAP),
            fillTranslate(Expression.raw("""["interpolate",["exponential",2],["zoom"],
                15,["literal",[${east*reach(.125f)},${south*reach(.125f)}]],
                18,["literal",[${east*reach(1f)},${south*reach(1f)}]],
                20,["literal",[${east*reach(4f)},${south*reach(4f)}]]]""")))
        style.getLayer(CONTACT)?.setProperties(lineColor(shadow),lineOpacity(sun.contact))
        style.layers.forEach {layer->
            when(layer) {
                is BackgroundLayer -> layer.setProperties(backgroundColor(tone {it.land}))
                is HillshadeLayer -> layer.setProperties(
                    hillshadeIlluminationAnchor(Property.HILLSHADE_ILLUMINATION_ANCHOR_MAP),
                    hillshadeIlluminationDirection(sun.azimuth),
                    hillshadeExaggeration(if(night).30f else .42f),
                    hillshadeShadowColor(shadow),hillshadeHighlightColor(tone {it.beach}),
                    hillshadeAccentColor(tone {it.casing}))
                is FillLayer -> when {
                    layer.id==CAST -> Unit
                    layer.id=="terra-zones" -> layer.setProperties(fillColor(classes {look->listOf("" to look.land,
                        "residential" to look.residential,"suburb" to look.residential,"neighbourhood" to look.residential,
                        "commercial" to look.commercial,"retail" to look.commercial,
                        "industrial" to look.industrial,"garages" to look.industrial,"railway" to look.industrial,
                        "hospital" to look.civic,"school" to look.civic,"university" to look.civic,"college" to look.civic,"kindergarten" to look.civic,"library" to look.civic,
                        "stadium" to look.leisure,"pitch" to look.leisure,"playground" to look.leisure,"theme_park" to look.leisure,"zoo" to look.leisure,"track" to look.leisure)}),
                        fillOpacity(Expression.raw("""["match",["get","class"],["residential","suburb","neighbourhood","commercial","retail","industrial","garages","railway","hospital","school","university","college","kindergarten","library","stadium","pitch","playground","theme_park","zoo","track"],0.9,0]""")))
                    layer.sourceLayer=="building" -> layer.setProperties(fillColor(buildings()),fillOutlineColor(tone {it.casing}))
                    layer.sourceLayer=="park" || layer.id=="landuse_park" -> layer.setProperties(fillColor(tone {it.park}),fillOpacity(.9f))
                    layer.id.contains("wetland") -> layer.setProperties(fillOpacity(if(night).14f else .45f))
                    layer.id=="terra-waves" -> layer.setProperties(fillOpacity(look.waves))
                    layer.id=="water" -> layer.setProperties(fillColor(classes {look->listOf("" to look.river,"ocean" to look.sea,"lake" to look.lake,"pond" to look.lake,"swimming_pool" to look.pool)}))
                    layer.id=="landcover_sand" -> layer.setProperties(fillOpacity(1f),fillColor(blend {look->"""["match",["get","subclass"],["beach"],${rgb(look.beach)},${rgb(look.desert)}]"""}))
                    layer.id=="landcover_wood" || layer.id=="landuse_wood" -> layer.setProperties(fillColor(tone {it.wood}),fillOpacity(.9f))
                    layer.id=="landcover_grass" || layer.id=="landuse_grass" -> layer.setProperties(fillColor(tone {it.grass}),fillOpacity(.85f))
                }
                is LineLayer -> when {
                    layer.id==CONTACT || layer.id==STREETS -> Unit
                    layer.id==COAST -> layer.setProperties(lineColor(tone {mix(it.sea,it.shallow,.8f)}),lineOpacity(look.coast))
                    layer.id==SHELF -> layer.setProperties(lineColor(tone {mix(it.sea,it.shallow,.62f)}),lineOpacity(look.coast))
                    layer.id==FOAM -> layer.setProperties(lineColor(tone {mix(it.shallow,0xFFFFFF,if(night).30f else .62f)}),
                        lineOpacity(if(night).14f else .28f))
                    layer.id=="terra-water-edge" -> layer.setProperties(lineOpacity(0f))
                    layer.id=="terra-sand-edge" -> layer.setProperties(lineColor(tone {it.beach}),lineOpacity(.5f))
                    layer.id.startsWith("waterway") -> layer.setProperties(lineColor(tone {it.river}))
                    layer.sourceLayer!="transportation" || layer.id=="terra-dotted-paths" || layer.id.contains("path") -> Unit
                    layer.id.endsWith("_casing") -> {
                        layer.setProperties(lineColor(tone {mix(it.land,it.casing,.7f)}))
                        quiet(layer,true)
                    }
                    layer.id.contains("rail") -> layer.setProperties(lineColor(tone {it.rail}))
                    else -> {
                        // Main roads stay readable by hierarchy, but lean towards the ground color.
                        layer.setProperties(lineColor(classes {look->
                            fun road(color:Int)=mix(look.land,color,look.mainRoads)
                            listOf("" to look.minor,"motorway" to road(look.motorway),"trunk" to road(look.motorway),"primary" to road(look.primary),
                            "secondary" to look.secondary,"tertiary" to look.secondary)}))
                        quiet(layer,false)
                    }
                }
                is SymbolLayer -> when(layer.sourceLayer) {
                    "water_name" -> layer.setProperties(textHaloColor(tone {if(night)it.sea else it.shallow}))
                    "place","transportation_name","poi" -> layer.setProperties(textHaloColor(tone {it.land}))
                }
                is FillExtrusionLayer -> if(layer.sourceLayer=="building" && layer.id!=WINDOWS)layer.setProperties(fillExtrusionColor(buildings()))
            }
        }
        windows(night)
        style.getLayer(ACTIVITY)?.setProperties(
            circleColor(Expression.raw("""["case",${kinds.entries.joinToString(",") {"${it.value},${rgb(color(look,it.key))}"}},${rgb(look.warm)}]""")),
            circleOpacity(Expression.raw("""["case",${kinds.entries.joinToString(",") {"${it.value},${look.glow*CityRhythm.strength(it.key,hour)}"}},0]""")))
        style.getLayer("terra-glow-events")?.setProperties(
            circleColor(Expression.raw("""["match",["get","kind"],"EVENT_DJ",${rgb(look.nightlife)},"EVENT_CONCERT",${rgb(look.culture)},${rgb(look.warm)}]""")),
            circleOpacity(Expression.raw("""["*",["get","strength"],${look.glow*(if(night)2.2f else 1.5f)}]""")))
    }

    /** Narrower motorways and main roads; smaller streets keep the widths of the base style. */
    private fun quiet(layer:LineLayer,casing:Boolean) {
        val road=layer.id.removeSuffix("_casing")
        if(!road.endsWith("_motorway") && !road.endsWith("_trunk_primary"))return
        layer.setProperties(lineWidth(Expression.raw(
            if(casing)"""["interpolate",["exponential",1.2],["zoom"],5,0.2,7,1.2,20,15]"""
            else """["interpolate",["exponential",1.2],["zoom"],5,0,7,0.8,20,12.5]""")))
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

    /** Buildings drawn a little brighter and warmer, as if floodlit. Ids of the map tiles. */
    private var landmarks:Set<Long> = emptySet()

    fun landmarks(ids:Set<Long>) {
        if(ids==landmarks)return
        landmarks=ids
        val color=buildings()
        for(layer in style.layers)if(layer is FillExtrusionLayer && layer.sourceLayer=="building" && layer.id!=WINDOWS)
            layer.setProperties(fillExtrusionColor(color))
    }

    /** Trial only, see [VectorBasemap.previewWindows]: sparse lit windows on tall buildings seen from close by. */
    /** Chosen by the user; drawn only after sunset and close to the buildings. */
    var litWindows=true

    private fun windows(night:Boolean) {
        val wanted=litWindows && night
        if(wanted && style.getLayer(WINDOWS)==null) {
            val walls=style.layers.lastOrNull {it is FillExtrusionLayer && it.sourceLayer=="building"}?.id ?: return
            // Buildings made of parts also have an outline that is not drawn; without this its windows would float.
            val tall=Expression.raw("""["all",["!",["has","hide_3d"]],[">=",["number",["get","render_height"],0],35]]""")
            for(i in 0 until FACADES)style.addImage("$WINDOWS-$i",windowPattern(i))
            put(FillExtrusionLayer(WINDOWS,SOURCE).withSourceLayer("building").withFilter(tall).withProperties(
                fillExtrusionPattern(Expression.raw("""["match",["%",["floor",["/",["to-number",["id"],0],10]],$FACADES],${(0 until FACADES-1).joinToString(",") {"$it,\"$WINDOWS-$it\""}},"$WINDOWS-${FACADES-1}"]""")),
                fillExtrusionVerticalGradient(false)).apply {minZoom=14f},walls)
            // The pattern would also cover the roofs: a thin plain cap hides it there.
            put(FillExtrusionLayer(ROOFS,SOURCE).withSourceLayer("building").withFilter(tall).withProperties(
                fillExtrusionColor(buildings())).apply {minZoom=14f},WINDOWS)
        }
        style.getLayer(WINDOWS)?.setProperties(visibility(if(wanted)Property.VISIBLE else Property.NONE),fillExtrusionVerticalGradient(false),
            fillExtrusionHeight(Expression.raw("""["number",["get","render_height"],0]""")),
            fillExtrusionBase(Expression.raw("""["number",["get","render_min_height"],0]""")))
        style.getLayer(ROOFS)?.setProperties(visibility(if(wanted)Property.VISIBLE else Property.NONE),
            fillExtrusionHeight(Expression.raw("""["+",["number",["get","render_height"],0],0.5]""")),
            fillExtrusionBase(Expression.raw("""["number",["get","render_height"],0]""")))
    }

    /**
     * Rhythm of real Dubai facades at night: most rooms are dark, apartments are scattered warm lights,
     * a stairwell is a vertical run of cool ones, and offices light up in short horizontal runs.
     * Glass towers have thin mullions, stone ones few lights.
     */
    private fun windowPattern(kind:Int):Bitmap {
        val columns=12;val floors=24;val cell=12
        val width=columns*cell;val height=floors*cell
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val random=java.util.Random(41L+kind)
        val ink=Paint()
        val warm=intArrayOf(0xFFF2BC62.toInt(),0xFFFAD898.toInt(),0xFFE3A24C.toInt(),0xFFFFEBC2.toInt())
        val cool=intArrayOf(0xFFD9EDDC.toInt(),0xFFE6F1F7.toInt(),0xFFC9E3D9.toInt())
        val rare=intArrayOf(0xFF63B8BE.toInt(),0xFFC9B2EE.toInt(),0xFF8FD6B0.toInt())
        fun light(column:Int,floor:Int,color:Int,strength:Int,share:Float=.62f) {
            ink.color=color;ink.alpha=strength
            val x=column*cell+2f;val y=floor*cell+2.5f
            canvas.drawRect(x,y,x+cell*share,y+6.5f,ink)
        }
        val glass=kind==3
        if(glass) {
            // Thin mullions; the wall itself keeps one even color.
            ink.color=0xFFC4DCF2.toInt();ink.alpha=34
            for(column in 0 until columns step 2)canvas.drawRect(column*cell.toFloat(),0f,column*cell+1.5f,height.toFloat(),ink)
        } else if(kind!=1) {
            // Balcony slabs, barely visible.
            ink.color=0xFFAEB6C6.toInt();ink.alpha=if(kind==4)36 else 26
            for(floor in 0 until floors)canvas.drawRect(0f,floor*cell+10.5f,width.toFloat(),(floor+1)*cell.toFloat(),ink)
        }
        if(kind==1 || glass) {
            for(floor in 0 until floors)if(random.nextFloat()<(if(glass).22f else .42f)) {
                var column=random.nextInt(columns)
                repeat(2+random.nextInt(4)) {light(column++%columns,floor,cool[random.nextInt(cool.size)],110+random.nextInt(120),.86f)}
            }
        } else {
            val share=when(kind) {0->.10f;2->.16f;else->.05f}
            for(floor in 0 until floors)for(column in 0 until columns)if(random.nextFloat()<share) {
                val pick=random.nextFloat()
                val tones=if(pick<.72f)warm else if(pick<.92f)cool else rare
                light(column,floor,tones[random.nextInt(tones.size)],170+random.nextInt(86))
            }
            if(kind==0)for(floor in 4..10) {light(5,floor,cool[floor%cool.size],235,.95f);light(6,floor,cool[floor%cool.size],235)}
        }
        return bitmap
    }

    /** Neighbours get their own tone, picked by their map id; tall buildings catch more light but stay different. */
    private fun buildings()=blend(::buildings)

    private fun buildings(look:LivingWorldStyle):String {
        val pick="""["%",["floor",["/",["to-number",["id"],0],10]],${look.buildings.size}]"""
        fun tones(light:Float)="""["match",$pick,"""+look.buildings.dropLast(1).withIndex()
            .joinToString(",") {"${it.index},${rgb(mix(it.value,look.tall,light))}"}+",${rgb(mix(look.buildings.last(),look.tall,light))}]"
        val plain="""["interpolate",["linear"],["number",["get","render_height"],0],30,${tones(0f)},220,${tones(.4f)}]"""
        if(landmarks.isEmpty())return plain
        val lit=mix(look.tall,look.warm,if(scene.dark).42f else .16f)
        return """["case",["in",["to-number",["id"],0],["literal",[${landmarks.joinToString(",")}]]],${rgb(lit)},$plain]"""
    }

    /** The first color is for every class that is not named. */
    private fun classes(colors:(LivingWorldStyle)->List<Pair<String,Int>>)=blend {look->
        val all=colors(look)
        """["match",["get","class"],${all.drop(1).joinToString(",") {"\"${it.first}\",${rgb(it.second)}"}},${rgb(all.first().second)}]"""
    }

    private fun tone(color:(LivingWorldStyle)->Int)=blend {rgb(color(it))}

    /** From afar and from close by the map may have its own colors; the map itself blends them while zooming. */
    private fun blend(color:(LivingWorldStyle)->String):Expression {
        val near=color(scene.palette)
        return Expression.raw(if(scene.far===scene.palette)near
            else """["interpolate",["linear"],["zoom"],${DayDistance.FAR},${color(scene.far)},${DayDistance.NEAR},$near]""")
    }

    private fun mix(from:Int,to:Int,share:Float)=ColorUtils.blendARGB(from,to,share)
    private fun rgb(color:Int)=scene.color(color).let {
        """["rgb",${it ushr 16 and 255},${it ushr 8 and 255},${it and 255}]"""
    }

    private companion object {
        const val SOURCE="openmaptiles"
        const val SHORE="terra-shore"
        const val COAST="terra-coast"
        const val SHELF="terra-shelf"
        const val FOAM="terra-foam"
        const val CAST="terra-cast-shadow"
        const val CONTACT="terra-contact-shadow"
        const val STREETS="terra-street-light"
        /** Apartments, offices, lively apartments, glass, quiet stone. */
        const val FACADES=5
        const val WINDOWS="terra-windows"
        const val ROOFS="terra-window-roofs"
        const val STREET_WIDTH="""["interpolate",["exponential",2],["zoom"],12.5,5,15,18,18,110]"""
        const val ACTIVITY="terra-activity"
        const val MAX_RANK=30
        const val EVENTS="terra-activity-events"
        const val WAVES="terra-wave-marks"
    }
}
