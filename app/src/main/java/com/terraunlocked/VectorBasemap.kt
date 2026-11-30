package com.terraunlocked

import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.graphics.ColorUtils
import android.graphics.PointF
import android.os.SystemClock
import android.view.View
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterDemSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.android.style.light.Position
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import kotlin.math.log2
import kotlin.math.pow

internal enum class BasemapLabels(val title: String) {
    PUBLIC("Public only"), ALL("All labels"), NONE("No labels");

    companion object {
        fun restore(value: String?) = entries.find { it.name == value } ?: PUBLIC
    }
}

internal object VectorCameraPolicy {
    fun zoom(worldPixels: Double, pixelRatio: Float): Double =
        log2(worldPixels / (512.0 * pixelRatio))

    fun bearing(overlayAngle: Float): Double = ((-overlayAngle % 360.0) + 360.0) % 360.0
}

/** The base and TERRA's overlays share the camera controlled by the overlay view. */
internal class VectorBasemap(
    private val context: Context,
    private val overlayMap: FreeRotationMapView,
    private val onBuildingResolved: () -> Unit,
    private val showVector: (Boolean) -> Unit
) {
    val view: MapView
    private var renderer: MapLibreMap? = null
    private var enabled = false
    private var night = false
    private var theme = ExpeditionThemes.current.id
    private var labels = BasemapLabels.PUBLIC
    private var diningVisible = true
    private var buildingOpacity = 1f
    private var footpathsVisible=true
    private var nightLighting=NightLighting()
    private var fogEnabled=true
    private var marineReady=false
    private var renderedMarineIds=emptyList<String>()
    private val oceanFilter=Expression.raw("""["==",["get","class"],"ocean"]""")
    private val pathFilter=Expression.raw("""["all",["==",["get","class"],"path"],
        ["!",["in",["get","subclass"],["literal",["steps","track"]]]]]""")
    private val sampleWater=Runnable {refreshWaterLights()}

    private val nativePoiFilters=HashMap<String,Expression?>()
    private val withoutDining=Expression.raw("""["!",["any",
        ["in",["get","class"],["literal",["restaurant","fast_food","cafe","food","food_court","bar","pub","biergarten","ice_cream"]]],
        ["in",["get","subclass"],["literal",["restaurant","fast_food","cafe","food_court","bar","pub","biergarten","ice_cream"]]]
    ]]""".trimIndent())
    private var style: Style? = null
    private var styleRequested = false
    private var styleGeneration = 0
    private var lastCamera: CameraPosition? = null
    private var projectedCamera: HologramCamera? = null
    private var projectedFrom: CameraPosition? = null
    private var lastRoofCamera: CameraPosition? = null
    private val probedRoofs=HashSet<String>()
    private var showing = false
    private var networkBlocked = false
    private var renderedStyle = false
    private var destination: ReconObjective? = null
    private var matchedDestination: ReconObjective? = null
    private var destinationBuilding: DestinationBuilding? = null
    private var destinationArea: DestinationArea? = null
    private val jltPark by lazy {
        runCatching { context.assets.open("jlt-park.geojson").bufferedReader().use {Feature.fromJson(it.readText())} }.getOrNull()
    }
    private var floatingCandidates:List<ReconObjective> = emptyList()
    private val roofs=object:LinkedHashMap<String,DestinationBuilding>(256,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,DestinationBuilding>?) = size>256
    }
    private var lastRoofQueryAt=0L
    private val roofQuery=Runnable {resolveFloatingRoofs()}
    private var requestedPitch = 0.0
    private var lastBuildingQueryAt = 0L
    private var buildingQueryPosted = false
    private val buildingQuery = Runnable {
        buildingQueryPosted = false
        resolveDestinationBuilding()
    }

    init {
        MapLibre.getInstance(context.applicationContext)
        view = MapView(context, MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionEnabled(false)).apply {
            importantForAccessibility = MapView.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            onCreate(null)
            addOnDidFinishRenderingFrameListener { fully, _, _ ->
                if (fully && enabled && style != null) {
                    renderedStyle = true
                    updateVisibility(true)
                    scheduleBuildingQuery()
                    scheduleFloatingRoofs()
                    if(!marineReady && marineAllowed()) {
                        marineReady=true
                        scheduleWaterLights()
                    }
                }
            }
            addOnDidFailLoadingMapListener {
                style = null
                styleRequested = false
                destinationBuilding = null
                destinationArea = null
                matchedDestination = null
                renderedStyle = false
                updateVisibility(false)
            }
            getMapAsync {
                renderer = it
                it.setMaxPitchPreference(FreeCameraGesture.MAX_PITCH)
                syncCamera()
                loadStyle()
            }
        }
    }

    fun configure(selected:Boolean,offline:Boolean,nightMode:Boolean,labelMode:BasemapLabels,showDining:Boolean=true) {
        val requested = selected && !offline
        val wasEnabled = enabled
        val labelsChanged = labels != labelMode || diningVisible != showDining
        diningVisible=showDining
        val selectedTheme = ExpeditionThemes.current.id
        val themeChanged = theme != selectedTheme
        theme = selectedTheme
        enabled = requested
        val lightChanged = night != nightMode
        night = nightMode
        labels = labelMode
        if (networkBlocked != offline) {
            networkBlocked = offline
            MapLibre.setConnected(if (offline) false else null)
        }
        if (!requested) {
            style?.let(::applyNightLighting)
            updateVisibility(false)
            view.visibility = View.INVISIBLE
            return
        }
        view.visibility = View.VISIBLE
        if (!wasEnabled) syncCamera()
        if (!styleRequested) loadStyle()
        if (!wasEnabled || themeChanged || lightChanged) style?.let(::applyPalette)
        if (!wasEnabled || labelsChanged || lightChanged) style?.let(::applyLabels)
        if (!wasEnabled && renderedStyle) updateVisibility(true)
        if (!wasEnabled || themeChanged || lightChanged) style?.let(::applyNightLighting)
    }

    fun syncCamera() {
        val map = renderer ?: return
        if (!enabled || overlayMap.width == 0 || overlayMap.height == 0) return
        val center = overlayMap.mapCenter
        val zoom = VectorCameraPolicy.zoom(overlayMap.projection.worldMapSize, view.pixelRatio)
        val zoomLevel=zoom.coerceIn(0.0,24.0)
        val bearing=VectorCameraPolicy.bearing(overlayMap.mapOrientation)
        val tilt=if(showing)requestedPitch else 0.0
        overlayMap.setPitchProjection(tilt)
        val last=lastCamera
        if(last!=null && last.zoom==zoomLevel && last.bearing==bearing && last.tilt==tilt &&
            last.target?.latitude==center.latitude && last.target?.longitude==center.longitude)return
        val camera = CameraPosition.Builder()
            .target(LatLng(center.latitude,center.longitude))
            .zoom(zoomLevel).bearing(bearing).tilt(tilt).build()
        val crossedBuildingZoom = (last?.zoom ?: 0.0) >= DestinationBuildingPolicy.MIN_ZOOM &&
            zoomLevel < DestinationBuildingPolicy.MIN_ZOOM
        lastCamera = camera
        if (crossedBuildingZoom) scheduleBuildingQuery()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
        if(marineAllowed()) {
            marineReady=false
            scheduleWaterLights()
        } else {
            view.removeCallbacks(sampleWater)
            if(marineReady || renderedMarineIds.isNotEmpty())style?.let(::clearWaterLights)
            marineReady=false
        }
    }

    fun retryStyle() {
        if (enabled && !styleRequested) loadStyle()
    }

    fun destroy() {
        view.removeCallbacks(buildingQuery)
        view.removeCallbacks(roofQuery)
        view.removeCallbacks(sampleWater)
        if (networkBlocked) MapLibre.setConnected(null)
        view.onDestroy()
    }

    private fun updateVisibility(visible: Boolean) {
        if (showing == visible) return
        showing = visible
        if (visible) scheduleBuildingQuery() else overlayMap.setPitchProjection(0.0)
        syncCamera()
        showVector(visible)
    }

    private fun loadStyle() {
        val map = renderer ?: return
        if (!enabled || styleRequested) return
        val generation = ++styleGeneration
        marineReady=false
        renderedMarineIds=emptyList()
        view.removeCallbacks(sampleWater)
        lastRoofCamera=null
        probedRoofs.clear()
        styleRequested = true
        style = null
        destinationBuilding = null
        destinationArea = null
        matchedDestination = null
        renderedStyle = false
        updateVisibility(false)
        map.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")) { loaded ->
            if (generation != styleGeneration) return@setStyle
            // Use vector features at world zoom as well as street zoom.
            loaded.layers.filterIsInstance<RasterLayer>()
                .forEach { loaded.removeLayer(it.id) }
            footpathFilters.clear()
            addStreetAndPathLayers(loaded)
            addWaterLights(loaded)
            addTerrainRelief(loaded)
            addCoastalShading(loaded)
            addPoiLabels(loaded)
            nativePoiFilters.clear()
            loaded.layers.filterIsInstance<SymbolLayer>().filter {it.sourceLayer=="poi"}
                .forEach {nativePoiFilters[it.id]=it.filter}
            style = loaded
            applyPalette(loaded)
            applyLabels(loaded)
            applyNightLighting(loaded)
        }
    }

    private fun addStreetAndPathLayers(style:Style) {
        val streets=LineLayer("terra-warm-street-lights","openmaptiles")
            .withSourceLayer("transportation")
            .withFilter(Expression.raw("""["match",["get","class"],["primary","secondary","tertiary","trunk"],true,false]"""))
            .withProperties(visibility(Property.NONE),lineWidth(1f),lineCap(Property.LINE_CAP_ROUND))
            .apply {minZoom=15f}
        val dotted=LineLayer("terra-dotted-paths","openmaptiles")
            .withSourceLayer("transportation").withFilter(pathFilter)
            .withProperties(lineWidth(1.8f),lineDasharray(arrayOf(.20f,2.8f)),lineCap(Property.LINE_CAP_ROUND))
            .apply {minZoom=14f}
        val upperLayer=style.layers.firstOrNull {it is FillExtrusionLayer || it is SymbolLayer}
        if(upperLayer!=null) {
            style.addLayerBelow(streets,upperLayer.id)
            style.addLayerBelow(dotted,upperLayer.id)
        } else {
            style.addLayer(streets)
            style.addLayer(dotted)
        }
        applyFootpaths(style)
    }

    fun setFootpathsVisible(visible:Boolean) {
        if(footpathsVisible==visible)return
        footpathsVisible=visible
        style?.let(::applyFootpaths)
    }

    private fun applyFootpaths(style:Style) {
        val dotted=style.getLayer("terra-dotted-paths")
        dotted?.setProperties(visibility(if(footpathsVisible)Property.VISIBLE else Property.NONE))
        // Keep the source pedestrian streets, trails and steps separately from the dotted overlay.
        style.layers.filterIsInstance<LineLayer>().filter {it.id=="highway_path"}.forEach {
            val filter=it.filter
            if(footpathFilters[it.id]==null && filter!=null)footpathFilters[it.id]=filter
            footpathFilters[it.id]?.let {original->it.setFilter(Expression.all(original,Expression.not(pathFilter)))}
        }
    }

    private val footpathFilters=mutableMapOf<String,Expression>()

    fun setNightLighting(lighting:NightLighting,fog:Boolean) {
        if(nightLighting==lighting && fogEnabled==fog)return
        nightLighting=lighting
        fogEnabled=fog
        style?.let(::applyNightLighting)
    }

    private fun applyNightLighting(style:Style) {
        val vice=theme=="VICE_CITY"
        style.getLayer("terra-warm-street-lights")?.setProperties(
            visibility(if(enabled && night && nightLighting.master && nightLighting.streets)
                Property.VISIBLE else Property.NONE),
            lineColor(if(vice)"#E4B57B" else "#D0AB75"),
            lineOpacity(if(vice).30f else .16f))
        if(marineAllowed())scheduleWaterLights()
        else {
            view.removeCallbacks(sampleWater)
            marineReady=false
            clearWaterLights(style)
        }
    }

    private fun addWaterLights(style:Style) {
        for(name in listOf("warm","cool","amber")) {
            val bitmap=context.assets.open("night-lighting/water_light_$name.png").use {BitmapFactory.decodeStream(it)}
            if(bitmap!=null)style.addImage("terra-water-$name",bitmap)
        }
        style.addSource(GeoJsonSource("terra-water-lights"))
        val lights=SymbolLayer("terra-decorative-water-lights","terra-water-lights").withProperties(
            visibility(Property.NONE),iconImage(Expression.get("sprite")),iconSize(.23f),
            iconAllowOverlap(false),iconIgnorePlacement(true),iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT))
        val roof=style.layers.firstOrNull {
            (it is FillLayer && it.sourceLayer=="building") || it is FillExtrusionLayer
        }
        if(roof==null)style.addLayer(lights) else style.addLayerBelow(lights,roof.id)
    }

    private fun marineAllowed():Boolean {
        val camera=lastCamera ?: return false
        return enabled && showing && night && nightLighting.master && nightLighting.water &&
            !fogEnabled && camera.zoom in 13.0..17.5 && camera.tilt<=25.0
    }

    private fun scheduleWaterLights() {
        view.removeCallbacks(sampleWater)
        view.postDelayed(sampleWater,250L)
    }

    private fun clearWaterLights(style:Style) {
        val layer=style.getLayer("terra-decorative-water-lights") ?: return
        if(layer.visibility.value!=Property.NONE)layer.setProperties(visibility(Property.NONE))
        if(renderedMarineIds.isEmpty())return
        renderedMarineIds=emptyList()
        style.getSourceAs<GeoJsonSource>("terra-water-lights")
            ?.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
    }

    private fun refreshWaterLights() {
        if(!marineAllowed())return
        val loaded=style ?: return
        val map=renderer ?: return
        val source=loaded.getSourceAs<VectorSource>("openmaptiles") ?: return
        val camera=lastCamera ?: return
        val center=camera.target ?: return
        val corner=map.projection.fromScreenLocation(PointF(0f,0f))
        val other=map.projection.fromScreenLocation(PointF(view.width.toFloat(),view.height.toFloat()))
        val span=maxOf(kotlin.math.abs(corner.latitude-center.latitude),
            kotlin.math.abs(corner.longitude-center.longitude),
            kotlin.math.abs(other.latitude-center.latitude),
            kotlin.math.abs(other.longitude-center.longitude)).coerceAtMost(.035)
        val vice=theme=="VICE_CITY"
        val candidates=MarineLights.sample(source.querySourceFeatures(arrayOf("water"),oceanFilter),
            center.latitude,center.longitude,span,if(vice)20 else 12)
        val features=candidates.filter {feature->
            val point=feature.geometry() as org.maplibre.geojson.Point
            val pixel=map.projection.toScreenLocation(LatLng(point.latitude(),point.longitude()))
            pixel.x in 0f..view.width.toFloat() && pixel.y in 0f..view.height.toFloat()
        }.take(if(vice)12 else 6)
        val ids=features.mapNotNull {it.id()}
        if(ids!=renderedMarineIds) {
            loaded.getSourceAs<GeoJsonSource>("terra-water-lights")
                ?.setGeoJson(FeatureCollection.fromFeatures(features))
            renderedMarineIds=ids
        }
        loaded.getLayer("terra-decorative-water-lights")?.setProperties(
            visibility(if(features.isNotEmpty())Property.VISIBLE else Property.NONE),
            iconOpacity(if(vice).72f else .49f))
    }

    private fun addTerrainRelief(style:Style) {
        val water=style.layers.filterIsInstance<FillLayer>().firstOrNull {it.sourceLayer=="water"} ?: return
        val tiles=TileSet("2.2.0","https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png").apply {
            encoding="terrarium"
            setMaxZoom(14f)
        }
        style.addSource(RasterDemSource("terra-elevation",tiles,256))
        style.addLayerBelow(HillshadeLayer("terra-relief","terra-elevation").apply {minZoom=8f},water.id)
    }

    private fun addCoastalShading(style:Style) {
        val water=style.layers.filterIsInstance<FillLayer>().firstOrNull {it.sourceLayer=="water"} ?: return
        val coast=LineLayer("terra-water-edge","openmaptiles").withSourceLayer("water")
            .withFilter(Expression.raw("""["==",["get","class"],"ocean"]"""))
            .withProperties(lineBlur(1.5f),lineWidth(3.5f))
            .apply {minZoom=12f}
        style.addLayerAbove(coast,water.id)
        val sand=style.getLayer("landcover_sand") ?: return
        val beach=LineLayer("terra-sand-edge","openmaptiles").withSourceLayer("landcover")
            .withFilter(Expression.raw("""["==",["get","class"],"sand"]"""))
            .withProperties(lineBlur(2f),lineWidth(5f))
            .apply {minZoom=14f}
        style.addLayerAbove(beach,sand.id)
    }

    private fun addPoiLabels(style: Style) {
        val publicPlaces = Expression.raw("""["any",
            ["in",["get","class"],["literal",["parking","hospital","school","library","town_hall","police","fire_station","post","toilet","toilets","drinking_water"]]],
            ["in",["get","subclass"],["literal",["parking","bus_station","bus_stop","community_centre","townhall","post_office","toilets","police","fire_station","library","public_building","drinking_water"]]]
        ]""".trimIndent())
        val parking = Expression.raw("""["any",["==",["get","class"],"parking"],["==",["get","subclass"],"parking"]]""")
        val name = Expression.coalesce(Expression.get("name:en"), Expression.get("name"))
        val publicName = Expression.switchCase(parking, Expression.coalesce(name, Expression.literal("P")), name)
        fun poiLayer(id: String, filter: Expression, text: Expression): SymbolLayer =
            SymbolLayer(id, "openmaptiles").withSourceLayer("poi").withFilter(filter).withProperties(
                textField(text),
                textFont(arrayOf("Noto Sans Regular")),
                textSize(11f),
                textHaloWidth(1.25f)
            ).apply { minZoom = 15f }

        style.addLayer(poiLayer("terra-public-poi", Expression.all(publicPlaces,Expression.not(parking)), name))
        style.addLayer(poiLayer("terra-parking", parking, publicName).apply {minZoom=17f})
    }

    private fun applyPalette(style: Style) {
        val palette = VectorBasemapPalette.forTheme(theme, night)
        style.light?.apply {
            setAnchor("map")
            setPosition(Position.fromPosition(1.35f,305f,if(night)45f else 52f))
            setColor(if(night)"#d0e3f1" else "#edf6fc")
            setIntensity(if(night).58f else .72f)
        }
        style.layers.forEach { layer ->
            when (layer) {
                is BackgroundLayer -> layer.setProperties(backgroundColor(palette.land))
                is HillshadeLayer -> if(layer.id=="terra-relief") layer.setProperties(
                    visibility(if(theme=="EXPEDITION")Property.VISIBLE else Property.NONE),
                    hillshadeIlluminationAnchor(Property.HILLSHADE_ILLUMINATION_ANCHOR_MAP),
                    hillshadeIlluminationDirection(305f),
                    hillshadeExaggeration(if(night).27f else .48f),
                    hillshadeShadowColor(palette.shadow),
                    hillshadeHighlightColor(palette.sand),
                    hillshadeAccentColor(palette.roadEdge)
                )
                is FillLayer -> when {
                    layer.sourceLayer == "water" -> layer.setProperties(fillColor(Expression.switchCase(
                        oceanFilter,Expression.color(palette.water),Expression.color(palette.inlandWater))))
                    layer.id.contains("sand") || layer.id.contains("beach") ->
                        layer.setProperties(fillColor(palette.sand))
                    layer.sourceLayer == "transportation" && layer.fillPattern.isNull ->
                        layer.setProperties(fillColor(palette.road))
                    layer.sourceLayer == "landuse" && layer.id !in setOf("landuse_park","landuse_pitch","landuse_track",
                        "landuse_cemetery","landuse_wood","landuse_grass") && layer.fillPattern.isNull ->
                        layer.setProperties(fillColor(palette.roadEdge), fillOpacity(if(night).22f else .18f))
                    layer.sourceLayer == "park" || layer.id == "landuse_park" -> layer.setProperties(
                        fillColor(palette.green), fillOutlineColor(palette.green)
                    )
                    ((layer.sourceLayer=="landcover" && setOf("grass","wood","shrub","wetland").any(layer.id::contains)) ||
                        layer.id in setOf("landuse_pitch","landuse_cemetery",
                        "landuse_wood","landuse_grass")) &&
                        layer.fillPattern.isNull -> layer.setProperties(fillColor(palette.green))
                }
                is FillExtrusionLayer -> if (layer.sourceLayer == "building") {
                    layer.setProperties(
                        fillExtrusionHeight(softenedHeight("render_height")),
                        fillExtrusionBase(softenedHeight("render_min_height")),
                        fillExtrusionVerticalGradient(true)
                    )
                }
                is LineLayer -> when {
                    layer.id=="terra-warm-street-lights" -> Unit
                    layer.id=="terra-dotted-paths" ->
                        layer.setProperties(lineColor(palette.dottedPath),lineOpacity(if(night).83f else .92f))
                    layer.id=="terra-water-edge" -> layer.setProperties(
                        lineColor(palette.waterEdge),
                        lineOpacity(if(night).24f else .38f))
                    layer.id=="terra-sand-edge" -> layer.setProperties(
                        lineColor(palette.sandEdge),
                        lineOpacity(if(night).25f else .42f))
                    layer.id.startsWith("waterway") -> layer.setProperties(lineColor(palette.water))
                    layer.id == "park_outline" -> layer.setProperties(lineColor(palette.green))
                    layer.id == "highway_path" || layer.id.contains("path_pedestrian") ->
                        layer.setProperties(lineColor(palette.path))
                    layer.sourceLayer == "transportation" -> {
                        val color = when {
                            layer.id.endsWith("_casing") || layer.id.endsWith("_subtle") -> palette.roadEdge
                            listOf("motorway", "trunk", "primary", "major").any(layer.id::contains) ->
                                if(night) roadLighting(palette.road,palette.majorRoad) else palette.majorRoad
                            else -> palette.road
                        }
                        layer.setProperties(lineColor(color))
                    }
                }
                is SymbolLayer -> if (layer.sourceLayer in setOf("place", "transportation_name", "poi", "water_name")) {
                    layer.setProperties(textColor(palette.label),
                        textHaloColor(if(layer.sourceLayer=="water_name")palette.water else palette.land),
                        textHaloWidth(if(night).85f else 1f))
                }
            }
        }
        applyBuildingColors(style)
        applyBuildingOpacity(style)
    }

    fun setBuildingTransparency(percent:Int) {
        val opacity=1f-percent.coerceIn(0,100)/100f
        if(buildingOpacity==opacity)return
        buildingOpacity=opacity
        style?.let(::applyBuildingOpacity)
    }

    private fun applyBuildingOpacity(style:Style) {
        for(layer in style.layers)when {
            layer is FillExtrusionLayer && layer.sourceLayer=="building" ->
                layer.setProperties(fillExtrusionOpacity(buildingOpacity))
            layer is FillLayer && layer.sourceLayer=="building" ->
                layer.setProperties(fillOpacity(buildingOpacity))
        }
    }

    private fun roadLighting(base:Int,light:Int):Int =
        androidx.core.graphics.ColorUtils.blendARGB(base,light,.56f)

    private fun softenedHeight(attribute: String): Expression = Expression.raw(
        """["interpolate",["linear"],["zoom"],
            ${DestinationBuildingPolicy.MIN_ZOOM},["*",["number",["get","$attribute"],0],${DestinationBuildingPolicy.FAR_HEIGHT}],
            ${DestinationBuildingPolicy.MID_ZOOM},["*",["number",["get","$attribute"],0],${DestinationBuildingPolicy.MID_HEIGHT}],
            ${DestinationBuildingPolicy.NEAR_ZOOM},["*",["number",["get","$attribute"],0],${DestinationBuildingPolicy.NEAR_HEIGHT}]
        ]""".trimIndent()
    )

    fun selectDestination(objective: ReconObjective?) {
        if (destination == objective) return
        destination = objective
        scheduleBuildingQuery()
    }

    fun isAvailable() = showing

    fun setPitch(pitch: Double) {
        requestedPitch = pitch.coerceIn(0.0, FreeCameraGesture.MAX_PITCH)
        syncCamera()
        overlayMap.invalidate()
    }

    fun hologramCamera(): HologramCamera? {
        val camera = lastCamera ?: return null
        val center = camera.target ?: return null
        if (!showing) return null
        val width=overlayMap.width
        val height=overlayMap.height
        projectedCamera?.let {if(projectedFrom===camera && it.width==width && it.height==height)return it}
        return HologramCamera(width,height,camera.tilt,camera.bearing,
            center.latitude,center.longitude,512.0*view.pixelRatio*2.0.pow(camera.zoom),
            DestinationBuildingPolicy.heightScale(camera.zoom)).also {
            projectedFrom=camera
            projectedCamera=it
        }
    }

    fun hologramFor(objective: ReconObjective?): BuildingHologram? {
        if(objective==null || !showing)return null
        val building=destinationBuilding?.takeIf {
            objective==destination && objective==matchedDestination &&
                (lastCamera?.zoom ?: 0.0)>=DestinationBuildingPolicy.MIN_ZOOM
        }
        val camera = hologramCamera() ?: return null
        val projected = camera.project(objective.latitude, objective.longitude,
            (building?.height ?: 0.0) * camera.extrusionScale) ?: return null
        val margin=36f*overlayMap.resources.displayMetrics.density
        if(projected.x !in -margin..(overlayMap.width+margin) ||
            projected.y !in -margin..(overlayMap.height+margin))return null
        return BuildingHologram(objective, building,destinationArea?.takeIf {objective==matchedDestination})
    }

    fun prepareFloatingObjectives(objectives:List<ReconObjective>) {
        if(floatingCandidates==objectives)return
        floatingCandidates=objectives
        scheduleFloatingRoofs()
    }

    private fun roofKey(o:ReconObjective) = "${o.id}:${o.latitude}:${o.longitude}"

    fun floatingObjective(o:ReconObjective,important:Boolean):FloatingObjective {
        val camera=lastCamera
        val roof=if(camera!=null && camera.zoom>=DestinationBuildingPolicy.MIN_ZOOM)roofs[roofKey(o)] else null
        val height=(roof?.height ?: 0.0) *
            DestinationBuildingPolicy.heightScale(camera?.zoom ?: 0.0)
        return FloatingObjective(o,height,important)
    }

    private fun scheduleFloatingRoofs() {
        if(!showing || (lastCamera?.zoom ?: 0.0)<DestinationBuildingPolicy.MIN_ZOOM ||
            floatingCandidates.none(::needsRoofProbe))return
        view.removeCallbacks(roofQuery)
        view.postDelayed(roofQuery,(650L-(SystemClock.uptimeMillis()-lastRoofQueryAt)).coerceAtLeast(120L))
    }

    private fun needsRoofProbe(place:ReconObjective):Boolean {
        if(place.category=="NATURE")return false
        val key=roofKey(place)
        return !roofs.containsKey(key) && (lastRoofCamera!==lastCamera || key !in probedRoofs)
    }

    private fun resolveFloatingRoofs() {
        val camera=hologramCamera() ?: return
        val source=style?.getSourceAs<VectorSource>("openmaptiles") ?: return
        if((lastCamera?.zoom ?: 0.0)<DestinationBuildingPolicy.MIN_ZOOM)return
        val candidates=floatingCandidates.filter {
            needsRoofProbe(it) &&
                camera.project(it.latitude,it.longitude,0.0)?.let {p->
                    p.x in 0f..camera.width.toFloat() && p.y in 0f..(camera.height*1.35f)
                }==true
        }.take(40)
        if(candidates.isEmpty())return
        lastRoofQueryAt=SystemClock.uptimeMillis()
        if(lastRoofCamera!==lastCamera)probedRoofs.clear()
        lastRoofCamera=lastCamera
        val features=source.querySourceFeatures(arrayOf("building"),null)
        var changed=false
        candidates.forEach {o->
            probedRoofs.add(roofKey(o))
            DestinationBuildingPolicy.find(features,o.longitude,o.latitude,true)?.takeIf {it.height>0}?.let {
                roofs[roofKey(o)]=it
                changed=true
            }
        }
        if(changed)overlayMap.invalidate()
        if(candidates.size==40)scheduleFloatingRoofs()
    }

    fun objectiveAtBuilding(screen: PointF, objectives: List<ReconObjective>): ReconObjective? {
        if (!showing || (lastCamera?.zoom ?: 0.0) < DestinationBuildingPolicy.MIN_ZOOM) return null
        val hits = renderer?.queryRenderedFeatures(screen, "building-3d", "terra-night-buildings") ?: return null
        return hits.firstNotNullOfOrNull { feature ->
            objectives.firstOrNull { DestinationBuildingPolicy.contains(feature, it.longitude, it.latitude) }
        }
    }

    private fun scheduleBuildingQuery() {
        if (buildingQueryPosted) return
        val target = destination
        val canResolve = showing && (lastCamera?.zoom ?: 0.0) >= DestinationBuildingPolicy.MIN_ZOOM
        if (target == matchedDestination && (target == null || canResolve)) return
        if ((!canResolve || target == null) && destinationBuilding == null && destinationArea == null) return
        buildingQueryPosted = true
        val delay = if (target == null || target != matchedDestination && (destinationBuilding != null || destinationArea!=null)) 0L
            else (450L - (SystemClock.uptimeMillis() - lastBuildingQueryAt)).coerceAtLeast(0L)
        view.postDelayed(buildingQuery, delay)
    }

    private fun resolveDestinationBuilding() {
        val loaded = style ?: return
        val target = destination?.takeIf {
            showing && (lastCamera?.zoom ?: 0.0) >= DestinationBuildingPolicy.MIN_ZOOM
        }
        if (matchedDestination != target && (destinationBuilding != null || destinationArea!=null)) {
            destinationBuilding = null
            destinationArea = null
            matchedDestination = null
            overlayMap.invalidate()
        }
        if (target == null || target == matchedDestination || target.category in EventPolicy.categories) return
        lastBuildingQueryAt = SystemClock.uptimeMillis()
        val center = renderer?.projection?.toScreenLocation(LatLng(target.latitude,target.longitude)) ?: return
        if(center.x !in -64f..(overlayMap.width+64f) ||
            center.y !in -64f..(overlayMap.height*1.55f))return
        val source = loaded.getSourceAs<VectorSource>("openmaptiles") ?: return
        val category=KitObjectiveCategory.of(target)
        if(target.category=="NATURE" || category=="park" || category=="beach" || category=="water") {
            val areas=when {
                target.id=="jltpark" -> listOfNotNull(jltPark)
                category=="water" -> source.querySourceFeatures(arrayOf("water"),null)
                category=="beach" -> source.querySourceFeatures(arrayOf("landcover","park"),
                    Expression.raw("""["any",["==",["get","class"],"sand"],["==",["get","subclass"],"beach"],["==",["get","class"],"beach"]]"""))
                else -> source.querySourceFeatures(arrayOf("park"),null)
            }
            destinationArea=DestinationAreaPolicy.find(areas,target.longitude,target.latitude)
        } else {
            destinationBuilding=roofs[roofKey(target)] ?: DestinationBuildingPolicy.find(
                source.querySourceFeatures(arrayOf("building"), null),target.longitude,target.latitude,true
            )?.takeIf {it.height>0.0}
        }
        if (destinationBuilding != null || destinationArea!=null) {
            matchedDestination = target
            overlayMap.invalidate()
            onBuildingResolved()
        }
    }

    private fun applyBuildingColors(style: Style) {
        val palette=VectorBasemapPalette.forTheme(theme,night)
        val color=palette.building
        style.layers.forEach { layer ->
            when {
                layer is FillLayer && layer.sourceLayer == "building" ->
                    layer.setProperties(fillColor(VectorBasemapPalette.forTheme(theme,night).roof),fillOutlineColor(color))
                layer is FillExtrusionLayer && layer.sourceLayer == "building" ->
                    layer.setProperties(fillExtrusionColor(Expression.switchCase(
                        Expression.raw("""["all",["has","render_height"],[">=",["number",["get","render_height"],0],35]]"""),
                        Expression.color(ColorUtils.blendARGB(color,palette.roof,if(night).14f else .10f)),
                        Expression.color(color))))
            }
        }
    }

    private fun applyLabels(style: Style) {
        style.layers.filterIsInstance<SymbolLayer>().forEach { layer ->
            val visible = when {
                layer.id == "terra-decorative-water-lights" -> return@forEach
                layer.sourceLayer == "transportation" -> true // One-way arrows.
                labels == BasemapLabels.NONE -> false
                layer.id == "terra-public-poi" || layer.id == "terra-parking" ->
                    labels == BasemapLabels.PUBLIC || night || layer.id == "terra-parking"
                layer.id == "poi_transit" -> true
                layer.sourceLayer == "poi" -> labels == BasemapLabels.ALL
                else -> true
            }
            val value = if (visible) Property.VISIBLE else Property.NONE
            if (layer.visibility.value != value) layer.setProperties(visibility(value))
            if(layer.sourceLayer=="poi") {
                val original=nativePoiFilters[layer.id] ?: Expression.literal(true)
                layer.setFilter(if(diningVisible)original else Expression.all(original,withoutDining))
            }
        }
    }
}
