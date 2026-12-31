package com.terraunlocked

import android.content.Context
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
import org.maplibre.android.style.sources.RasterDemSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.light.Position
import org.maplibre.geojson.Feature
import kotlin.math.log2
import kotlin.math.pow

internal enum class BasemapLabels(val title: String) {
    PUBLIC("Natural features"), ALL("Places & streets"), NONE("No labels");

    companion object {
        fun restore(value: String?) = entries.find { it.name == value } ?: ALL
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
    private val showVector: (Boolean) -> Unit
) {
    val view: MapView
    private var renderer: MapLibreMap? = null
    private var enabled = false
    private var night = false
    private var labels = BasemapLabels.ALL
    private var buildingOpacity = 1f
    private var footpathsVisible=true
    private val oceanFilter=Expression.raw("""["==",["get","class"],"ocean"]""")
    private val pathFilter=Expression.raw("""["all",["==",["get","class"],"path"],
        ["!=",["get","brunnel"],"tunnel"],
        ["!",["in",["get","subclass"],["literal",["steps","track"]]]]]""")

    private var environment:MapEnvironment? = null
    private var detail=RenderDetail.BALANCED
    private var adaptive=true
    /** Set once per session when frames stay slow; the level chosen by the device never goes back up. */
    private var detailCeiling=RenderDetail.FULL
    private var livingLayers:LivingWorldLayers? = null
    private var livingHour=-1
    private var livingEvents:List<TerraEvent> = emptyList()
    private val frameMillis = FloatArray(120)
    private var frameCount = 0
    private var pickedRoof:DestinationBuilding?=null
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
            addOnDidFinishRenderingFrameListener { fully, encoding, rendering ->
                recordFrame(((encoding + rendering) * 1000).toFloat())
                if (fully && enabled && style != null) {
                    renderedStyle = true
                    updateVisibility(true)
                    scheduleBuildingQuery()
                    scheduleFloatingRoofs()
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

    fun configure(selected:Boolean,offline:Boolean,nightMode:Boolean,labelMode:BasemapLabels) {
        val requested = selected && !offline
        val wasEnabled = enabled
        val labelsChanged = labels != labelMode
        enabled = requested
        val lightChanged = night != nightMode
        night = nightMode
        labels = labelMode
        if (networkBlocked != offline) {
            networkBlocked = offline
            MapLibre.setConnected(if (offline) false else null)
        }
        if (!requested) {
            updateVisibility(false)
            view.visibility = View.INVISIBLE
            return
        }
        view.visibility = View.VISIBLE
        if (!wasEnabled) syncCamera()
        if (!styleRequested) loadStyle()
        if (!wasEnabled || lightChanged || environment!=null && livingHour!=currentHour()) style?.let(::applyPalette)
        if (!wasEnabled || labelsChanged || lightChanged) style?.let(::applyLabels)
        if (!wasEnabled && renderedStyle) updateVisibility(true)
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
        if(last!=null && kotlin.math.abs(last.zoom-zoomLevel)<.0001 &&
            kotlin.math.abs(last.bearing-bearing)<.02 && kotlin.math.abs(last.tilt-tilt)<.02) {
            val target=last.target
            if(target!=null) {
                val world=overlayMap.projection.worldMapSize
                val lonDelta=kotlin.math.abs(target.longitude-center.longitude)
                val dx=minOf(lonDelta,360.0-lonDelta)*world/360.0
                val dy=kotlin.math.abs(target.latitude-center.latitude)*world/
                    (360.0*kotlin.math.cos(Math.toRadians(center.latitude)).coerceAtLeast(.01))
                // Suppress camera churn from subpixel center/zoom jitter only.
                if(dx<.15 && dy<.15)return
            }
        }
        val camera = CameraPosition.Builder()
            .target(LatLng(center.latitude,center.longitude))
            .zoom(zoomLevel).bearing(bearing).tilt(tilt).build()
        val crossedBuildingZoom = (last?.zoom ?: 0.0) >= DestinationBuildingPolicy.MIN_ZOOM &&
            zoomLevel < DestinationBuildingPolicy.MIN_ZOOM
        lastCamera = camera
        if (crossedBuildingZoom) scheduleBuildingQuery()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
    }

    fun retryStyle() {
        if (enabled && !styleRequested) loadStyle()
    }

    fun destroy() {
        view.removeCallbacks(buildingQuery)
        view.removeCallbacks(roofQuery)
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
            // A few coarse tiles are loaded ahead, so that zooming out shows land and water at once.
            loaded.getSourceAs<VectorSource>("openmaptiles")?.setPrefetchZoomDelta(3)
            addDottedPaths(loaded)
            addTerrainRelief(loaded)
            addCoastalShading(loaded)
            livingLayers = null
            style = loaded
            applyPalette(loaded)
            applyLabels(loaded)
        }
    }

    private fun addDottedPaths(style:Style) {
        val dotted=LineLayer("terra-dotted-paths","openmaptiles")
            .withSourceLayer("transportation").withFilter(pathFilter)
            .withProperties(lineWidth(1.5f),lineDasharray(arrayOf(.20f,3.2f)),lineCap(Property.LINE_CAP_ROUND))
            .apply {minZoom=14f}
        val upperLayer=style.layers.firstOrNull {it is FillExtrusionLayer || it is SymbolLayer}
        if(upperLayer!=null) {
            style.addLayerBelow(dotted,upperLayer.id)
        } else {
            style.addLayer(dotted)
        }
        style.layers.filterIsInstance<LineLayer>().filter {
            it.id in setOf("highway_path","road_path_pedestrian","bridge_path_pedestrian")
        }.forEach {layer->
            layer.filter?.let {layer.setFilter(Expression.all(it,Expression.not(pathFilter)))}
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

    /** Null keeps the map colors of the interface theme. */
    fun setEnvironment(next:MapEnvironment?) {
        if(environment==next)return
        environment=next
        // Back to the theme colors: start from the original style instead of undoing every property.
        if(next==null && livingLayers!=null){livingLayers=null;styleRequested=false;loadStyle()}
        else style?.let {applyPalette(it);applyLabels(it)}
        overlayMap.invalidate()
    }

    /** [automatic] lets the level step down when this device cannot keep frames short. */
    fun setDetail(next:RenderDetail,automatic:Boolean) {
        adaptive=automatic
        val level=if(automatic && next>detailCeiling)detailCeiling else next
        if(detail==level)return
        detail=level
        if(environment!=null)style?.let(::applyLivingWorld)
    }

    private fun recordFrame(millis:Float) {
        frameMillis[frameCount++ % frameMillis.size]=millis
        if(!adaptive || environment==null || detail==RenderDetail.LIGHT || frameCount % frameMillis.size!=0)return
        if(frameMillis.sortedArray()[frameMillis.size/2]<=RenderDetail.SLOW_FRAME)return
        detailCeiling=detail.lower()
        view.post {setDetail(detailCeiling,true)}
    }

    fun setLivingEvents(events:List<TerraEvent>) {
        if(livingEvents==events)return
        livingEvents=events
        if(environment!=null)livingLayers?.events(events,System.currentTimeMillis())
    }

    /** Fixed hour for comparable screenshots; null follows the clock. */
    internal var previewHour:Int? = null

    private var litWindows=true

    fun setLitWindows(on:Boolean) {
        if(litWindows==on)return
        litWindows=on
        if(environment!=null)style?.let(::applyLivingWorld)
    }

    private var shoreRequested=false

    /** The address of the current map tiles, asked once per run. Without it the coast keeps the narrower band. */
    private fun requestShoreTiles() {
        if(shoreRequested)return
        shoreRequested=true
        Thread {
            val address=runCatching {
                val connection=TerraNetwork.open(java.net.URL("https://tiles.openfreemap.org/planet")).apply {
                    connectTimeout=7000;readTimeout=9000
                }
                try {
                    org.json.JSONObject(connection.inputStream.bufferedReader().use {it.readText()})
                        .getJSONArray("tiles").getString(0).takeIf {it.startsWith("https://tiles.openfreemap.org/")}
                } finally {connection.disconnect()}
            }.getOrNull()
            view.post {
                if(address==null)shoreRequested=false
                else {shoreTiles=address;style?.let(::applyLivingWorld)}
            }
        }.apply {isDaemon=true}.start()
    }

    /** Landmarks modelled in parts: the parts carry their own ids, so they are found inside the footprint. */
    private fun lightLandmarkParts(features:List<org.maplibre.geojson.Feature>) {
        fun id(f:org.maplibre.geojson.Feature)=f.id()?.toDoubleOrNull()?.toLong()
        val outlines=features.filter {it.hasProperty("hide_3d") && id(it) in landmarkBuildings}
        if(outlines.isEmpty())return
        val parts=features.filter {!it.hasProperty("hide_3d") && it.hasProperty("render_height")}.filter {part->
            val ring=when(val shape=part.geometry()) {
                is org.maplibre.geojson.Polygon -> shape.coordinates().firstOrNull()
                is org.maplibre.geojson.MultiPolygon -> shape.coordinates().firstOrNull()?.firstOrNull()
                else -> null
            }
            !ring.isNullOrEmpty() && ring.map {it.longitude()}.average().let {lon->
                val lat=ring.map {it.latitude()}.average()
                outlines.any {DestinationBuildingPolicy.contains(it,lon,lat)}
            }
        }.mapNotNull(::id).toSet()
        setLandmarkBuildings(landmarkBuildings+parts)
    }

    private var landmarkBuildings:Set<Long> = emptySet()

    /** Seen landmarks stay lit while the map moves on, so tiles are not colored again at every step. */
    fun setLandmarkBuildings(ids:Set<Long>) {
        if(landmarkBuildings.containsAll(ids))return
        landmarkBuildings=if(landmarkBuildings.size+ids.size>400)ids else landmarkBuildings+ids
        if(environment!=null)livingLayers?.landmarks(landmarkBuildings)
    }

    private fun currentHour()=previewHour ?: CityRhythm.localHour(System.currentTimeMillis(),overlayMap.mapCenter.longitude)

    private fun applyLivingWorld(style:Style) {
        val scene=environment ?: return
        val layers=livingLayers ?: LivingWorldLayers(style).also {it.install();livingLayers=it}
        livingHour=currentHour()
        if(detail.waterDepth) {
            val tiles=shoreTiles
            if(tiles!=null)layers.deepShore(tiles) else requestShoreTiles()
        }
        layers.litWindows=litWindows
        layers.landmarks(landmarkBuildings)
        layers.apply(scene,detail,livingHour)
        layers.events(livingEvents,System.currentTimeMillis())
    }

    private fun applyPalette(style: Style) {
        val palette = environment?.let(VectorBasemapPalette::forEnvironment) ?: VectorBasemapPalette.base(night)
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
                    visibility(Property.NONE),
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
                is LineLayer -> when {
                    layer.id=="terra-dotted-paths" ->
                        layer.setProperties(lineColor(palette.dottedPath),lineOpacity(if(night).55f else .65f))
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
                    if(layer.sourceLayer=="transportation_name") {
                        val shield=layer.id.lowercase().let{it.contains("shield") || it.contains("ref") || it.contains("highway-number")}
                        // Remove the white shield sprite, retain the subtle route number on close views.
                        layer.minZoom=maxOf(layer.minZoom,if(shield)14f else 12.5f)
                        layer.setProperties(iconOpacity(0f),textOpacity(if(shield).48f else .68f))
                        if(shield)layer.setProperties(textSize(10f))
                    }
                    layer.setProperties(textColor(palette.label),
                        textHaloColor(if(layer.sourceLayer=="water_name")palette.water else palette.land),
                        textHaloWidth(if(night).85f else 1f))
                }
            }
        }
        applyBuildingHeights(style)
        applyBuildingColors(style)
        applyLivingWorld(style)
        applyBuildingOpacity(style)
    }

    private fun isBuilding(layer: org.maplibre.android.style.layers.Layer) =
        layer is FillExtrusionLayer && layer.sourceLayer == "building"

    /** Mapped heights at every zoom. Buildings without a mapped height carry the tile default. */
    private fun applyBuildingHeights(style: Style) {
        for (layer in style.layers) if (isBuilding(layer)) layer.setProperties(
            fillExtrusionHeight(Expression.raw("""["number",["get","render_height"],0]""")),
            fillExtrusionBase(Expression.raw("""["number",["get","render_min_height"],0]""")),
            fillExtrusionVerticalGradient(false)
        )
    }

    /** Local test builds only: time spent on the last map frames. */
    fun frameReport(): String {
        val times = frameMillis.copyOf(minOf(frameCount, frameMillis.size)).apply { sort() }
        if (times.size < 20) return "3D FRAME TIME / MOVE THE MAP FIRST"
        return "3D FRAME TIME / median %.1f ms / slowest 5%% %.1f ms".format(java.util.Locale.US,
            times[times.size / 2], times[times.size * 95 / 100])
    }

    fun setBuildingTransparency(percent:Int) {
        val opacity=1f-percent.coerceIn(0,100)/100f
        if(buildingOpacity==opacity)return
        buildingOpacity=opacity
        style?.let(::applyBuildingOpacity)
    }

    private fun applyBuildingOpacity(style:Style) {
        for(layer in style.layers)when {
            isBuilding(layer) ->
                layer.setProperties(fillExtrusionOpacity(buildingOpacity))
            layer is FillLayer && layer.sourceLayer=="building" ->
                layer.setProperties(fillOpacity(buildingOpacity))
        }
    }

    private fun roadLighting(base:Int,light:Int):Int =
        androidx.core.graphics.ColorUtils.blendARGB(base,light,.56f)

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
            center.latitude,center.longitude,512.0*view.pixelRatio*2.0.pow(camera.zoom)).also {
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
        val projected = camera.project(building?.anchor?.latitude() ?: objective.latitude, building?.anchor?.longitude() ?: objective.longitude,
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
        val height=roof?.height ?: 0.0
        return FloatingObjective(o,height,important,roof?.anchor)
    }

    /** Mapped height of the building at a place, or null when it is not loaded or not mapped. */
    fun buildingHeight(o:ReconObjective):Double? {
        if(!showing || (lastCamera?.zoom ?: 0.0)<DestinationBuildingPolicy.MIN_ZOOM)return null
        roofs[roofKey(o)]?.let {return it.height}
        val source=style?.getSourceAs<VectorSource>("openmaptiles") ?: return null
        return DestinationBuildingPolicy.find(source.querySourceFeatures(arrayOf("building"),null),
            o.longitude,o.latitude,true)?.height?.takeIf {it>0}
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
        lightLandmarkParts(features)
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

    /** Name of the neighbourhood around a point, from the tiles on screen. */
    fun districtNear(latitude:Double,longitude:Double):String? {
        val source=style?.getSourceAs<VectorSource>("openmaptiles") ?: return null
        return source.querySourceFeatures(arrayOf("place"),null).mapNotNull {feature->
            val reach=when(runCatching {feature.getStringProperty("class")}.getOrNull()) {
                "neighbourhood","quarter"->1200.0;"suburb"->2500.0;"village"->2000.0;"town"->4000.0;else->return@mapNotNull null
            }
            val at=feature.geometry() as? org.maplibre.geojson.Point ?: return@mapNotNull null
            val name=listOf("name:en","name:latin","name").firstNotNullOfOrNull {key->
                if(feature.hasProperty(key))feature.getStringProperty(key)?.takeIf(String::isNotBlank) else null
            } ?: return@mapNotNull null
            val away=GlobalObjectivePolicy.distanceMetres(latitude,longitude,at.latitude(),at.longitude())
            if(away>reach)null else name to away/reach
        }.minByOrNull {it.second}?.first
    }

    fun groundAt(screen:PointF):org.osmdroid.util.GeoPoint? {
        if(!showing)return null
        val location=renderer?.projection?.fromScreenLocation(screen) ?: return null
        if(!GpsDisplayPolicy.validCoordinate(location.latitude,location.longitude))return null
        return org.osmdroid.util.GeoPoint(location.latitude,location.longitude)
    }

    // Use a point inside the actual picked roof footprint, not an unprojected
    // screen coordinate that may fall on a different building at high pitch.
    fun pickedBuilding(screen:PointF):Pair<org.osmdroid.util.GeoPoint,String?>? {
        pickedRoof=null
        if(!showing || (lastCamera?.zoom ?: 0.0)<DestinationBuildingPolicy.MIN_ZOOM)return null
        val hits=buildingsAt(screen) ?: return null
        for(feature in hits) {
            val polygons=when(val g=feature.geometry()) {
                is org.maplibre.geojson.Polygon->listOf(g.coordinates())
                is org.maplibre.geojson.MultiPolygon->g.coordinates()
                else->continue
            }
            for(rings in polygons) {
                val inside=DestinationBuildingPolicy.interior(rings) ?: continue
                val lat=inside.latitude();val lon=inside.longitude()
                val height=runCatching{feature.getNumberProperty("render_height")?.toDouble()}.getOrNull()
                pickedRoof=DestinationBuilding(feature.id()?.toLongOrNull() ?: 0L,
                    height?.takeIf{it.isFinite() && it>0.0} ?: 3.0,rings,inside)
                val name=runCatching {feature.getStringProperty("name:en") ?: feature.getStringProperty("name")}.getOrNull()
                return org.osmdroid.util.GeoPoint(lat,lon) to name
            }
        }
        return null
    }

    private fun buildingsAt(screen: PointF): List<Feature>? =
        renderer?.queryRenderedFeatures(screen, "building-3d", "terra-night-buildings")

    fun objectiveAtBuilding(screen: PointF, objectives: List<ReconObjective>): ReconObjective? {
        if (!showing || (lastCamera?.zoom ?: 0.0) < DestinationBuildingPolicy.MIN_ZOOM) return null
        val hits = buildingsAt(screen) ?: return null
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
            destinationBuilding=pickedRoof?.takeIf {roof->
                roof.anchor?.let{it.latitude()==target.latitude && it.longitude()==target.longitude}==true
            } ?: roofs[roofKey(target)] ?: DestinationBuildingPolicy.find(
                source.querySourceFeatures(arrayOf("building"), null),target.longitude,target.latitude,true
            )?.takeIf {it.height>0.0}
        }
        if (destinationBuilding != null || destinationArea!=null) {
            matchedDestination = target
            overlayMap.invalidate()
        }
    }

    private fun applyBuildingColors(style: Style) {
        val palette=VectorBasemapPalette.base(night)
        val color=palette.building
        style.layers.forEach { layer ->
            when {
                layer is FillLayer && layer.sourceLayer == "building" ->
                    layer.setProperties(fillColor(VectorBasemapPalette.base(night).roof),fillOutlineColor(color))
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
                // TERRA owns markers. Keep only geographic context from the tile style.
                labels == BasemapLabels.NONE -> false
                layer.sourceLayer in setOf("water_name","waterway","mountain_peak") -> true
                layer.sourceLayer=="place" -> labels==BasemapLabels.ALL
                else -> labels==BasemapLabels.ALL && layer.sourceLayer=="transportation_name"
            }
            val value = if (visible) Property.VISIBLE else Property.NONE
            if (layer.visibility.value != value) layer.setProperties(visibility(value))
        }
    }

    private companion object {
        /** Template of the map tiles; the same for every map view of this run. */
        var shoreTiles:String?=null
    }
}
