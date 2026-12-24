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
    private var theme = ExpeditionThemes.current.id
    private var labels = BasemapLabels.ALL
    private var buildingOpacity = 1f
    private var footpathsVisible=true
    private var beachAccessVisible=false
    private val beachStore=BeachAccessStore(context)
    private var beachJson=BeachAccessStore.EMPTY
    var beachStatus="BEACH ACCESS / ZOOM IN"
        private set
    private val beachRefresh=Runnable {refreshBeaches()}
    private val beachSourceId="terra-beach-access"
    private val beachPatternId="terra-beach-hatch"
    private val oceanFilter=Expression.raw("""["==",["get","class"],"ocean"]""")
    private val pathFilter=Expression.raw("""["all",["==",["get","class"],"path"],
        ["!=",["get","brunnel"],"tunnel"],
        ["!",["in",["get","subclass"],["literal",["steps","track"]]]]]""")

    private var detailedTowers = false
    private var buildingFilter: Expression? = null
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
                if (BuildConfig.LOCAL_TEST) frameMillis[frameCount++ % frameMillis.size] = ((encoding + rendering) * 1000).toFloat()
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

    private var lastViceStyle=""
    fun configure(selected:Boolean,offline:Boolean,nightMode:Boolean,labelMode:BasemapLabels) {
        val requested = selected && !offline
        val wasEnabled = enabled
        val labelsChanged = labels != labelMode
        val selectedTheme = ExpeditionThemes.current.id
        val themeChanged = theme != selectedTheme || lastViceStyle!=ExpeditionThemes.viceStyle
        lastViceStyle=ExpeditionThemes.viceStyle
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
            view.removeCallbacks(beachRefresh)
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
        if(!wasEnabled) scheduleBeaches()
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
        scheduleBeaches()
    }

    fun retryStyle() {
        if (enabled && !styleRequested) loadStyle()
    }

    fun destroy() {
        view.removeCallbacks(buildingQuery)
        view.removeCallbacks(roofQuery)
        view.removeCallbacks(beachRefresh)
        beachStore.close()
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
            loaded.getSourceAs<VectorSource>("openmaptiles")?.setPrefetchZoomDelta(1)
            addDottedPaths(loaded)
            addTerrainRelief(loaded)
            addCoastalShading(loaded)
            addBeachAccess(loaded)
            buildingFilter = (loaded.getLayer("building-3d") as? FillExtrusionLayer)?.filter
            applyDetailedTowers(loaded)
            style = loaded
            applyPalette(loaded)
            applyLabels(loaded)
            scheduleBeaches()
        }
    }

    private fun addDottedPaths(style:Style) {
        val dotted=LineLayer("terra-dotted-paths","openmaptiles")
            .withSourceLayer("transportation").withFilter(pathFilter)
            .withProperties(lineWidth(1.8f),lineDasharray(arrayOf(.20f,2.8f)),lineCap(Property.LINE_CAP_ROUND))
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

    fun setBeachAccessVisible(visible:Boolean) {
        if(beachAccessVisible==visible)return
        beachAccessVisible=visible
        style?.let(::applyBeachVisibility)
        if(visible)scheduleBeaches() else {view.removeCallbacks(beachRefresh);beachStatus="BEACH ACCESS / OFF"}
    }

    private fun scheduleBeaches() {
        view.removeCallbacks(beachRefresh)
        if(!enabled || !beachAccessVisible || networkBlocked)return
        if((lastCamera?.zoom ?: 0.0)<12.0){beachStatus="BEACH ACCESS / ZOOM IN";return}
        view.postDelayed(beachRefresh,650L)
    }
    private fun refreshBeaches() {
        val center=lastCamera?.target ?: return
        if(!enabled || networkBlocked || !beachAccessVisible)return
        beachStore.request(center.latitude,center.longitude) { json, state ->
            if(enabled && beachAccessVisible && !networkBlocked) {
                beachStatus="BEACH ACCESS / "+state
                if(json!=beachJson) {
                    val features=runCatching { org.maplibre.geojson.FeatureCollection.fromJson(json) }.getOrNull()
                    if(features!=null) {
                        beachJson=json
                        style?.getSourceAs<GeoJsonSource>(beachSourceId)?.setGeoJson(features)
                    }
                }
            }
        }
    }

    private fun applyBeachVisibility(style:Style) {
        BeachAccess.entries.forEach {status->
            val prefix="terra-beach-"+status.name.lowercase(java.util.Locale.ROOT)
            for(id in listOf(prefix+"-fill",prefix+"-edge"))
                style.getLayer(id)?.setProperties(visibility(if(beachAccessVisible)Property.VISIBLE else Property.NONE))
        }
        for(id in listOf("terra-beach-private-hatch","terra-beach-fallback-fill","terra-beach-fallback-edge",
            "terra-beach-hotel-private-dot","terra-beach-hotel-private-label","terra-beach-hotel-paid-dot","terra-beach-hotel-paid-label",
            "terra-beach-hotel-overlap-private-fill","terra-beach-hotel-overlap-private-edge",
            "terra-beach-hotel-overlap-paid-fill","terra-beach-hotel-overlap-paid-edge"))
            style.getLayer(id)?.setProperties(visibility(if(beachAccessVisible)Property.VISIBLE else Property.NONE))
    }

    private fun addBeachAccess(style:Style) {
        style.addSource(GeoJsonSource(beachSourceId,org.maplibre.geojson.FeatureCollection.fromJson(beachJson)))
        // Put the access polygons ABOVE the complete basemap surface stack.
        // The first symbol layer can occur BEFORE landcover in Liberty.
        // In that case inserting below it hides the polygons under the sand.
        // Preserve the vector building/label stack when it is above landcover.
        val stack=style.layers
        val lastSurface=stack.indexOfLast{it is FillLayer || it is BackgroundLayer || it is HillshadeLayer}
        val upper=stack.drop(lastSurface+1).firstOrNull{it is FillExtrusionLayer || it is SymbolLayer}
        fun add(layer:org.maplibre.android.style.layers.Layer) {
            if(upper!=null)style.addLayerBelow(layer,upper.id) else style.addLayer(layer)
        }
        // Native tile fallback is restricted to actual beach-tagged features.
        // Generic sand (e.g. desert) must not be presented as a beach.
        val nativeBeach=Expression.raw("""["any",["==",["get","class"],"beach"],["==",["get","subclass"],"beach"]]""")
        add(FillLayer("terra-beach-fallback-fill","openmaptiles").withSourceLayer("landcover")
            .withFilter(nativeBeach).withProperties(fillColor(BeachAccess.UNKNOWN.color),fillOpacity(.06f)).apply {minZoom=12f})
        add(LineLayer("terra-beach-fallback-edge","openmaptiles").withSourceLayer("landcover")
            .withFilter(nativeBeach).withProperties(lineColor(BeachAccess.UNKNOWN.color),lineWidth(1f),lineOpacity(.30f)).apply {minZoom=12f})
        // A tiny repeatable transparent hatch texture, rendered on the
        // polygon by the GPU. No additional geometry or frame callbacks.
        val hatch=android.graphics.Bitmap.createBitmap(16,16,android.graphics.Bitmap.Config.ARGB_8888)
        val hc=android.graphics.Canvas(hatch)
        val ink=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color=0xbbe6a16e.toInt();strokeWidth=2f
        }
        for(x in -16..16 step 16)hc.drawLine(x.toFloat(),16f,(x+16).toFloat(),0f,ink)
        style.addImage(beachPatternId,hatch)
        for(status in BeachAccess.entries) {
            val prefix="terra-beach-"+status.name.lowercase(java.util.Locale.ROOT)
            val filter=Expression.all(Expression.eq(Expression.get("access_status"),Expression.literal(status.name)),
                Expression.not(Expression.has("hotel_overlap")))
            add(FillLayer(prefix+"-fill",beachSourceId).withFilter(filter)
                .withProperties(fillColor(status.color),fillOpacity(if(status==BeachAccess.UNKNOWN).06f else .13f))
                .apply {minZoom=12f})
            if(status==BeachAccess.PRIVATE)add(FillLayer("terra-beach-private-hatch",beachSourceId)
                .withFilter(filter).withProperties(fillPattern(beachPatternId),fillOpacity(.12f)).apply {minZoom=13f})
            val edge=LineLayer(prefix+"-edge",beachSourceId).withFilter(filter)
                .withProperties(lineColor(status.color),lineWidth(1.1f),lineOpacity(.45f)).apply {minZoom=12f}
            if(status==BeachAccess.PRIVATE)edge.setProperties(lineDasharray(arrayOf(2f,2f)))
            add(edge)
        }
        // Only inferred overlaps get a dashed outline and lighter fill.
        // Hotel point labels are on a separate bundled source: no HTTP required.
        for(status in listOf(BeachAccess.PRIVATE,BeachAccess.PAID)) {
            val suffix=status.name.lowercase(java.util.Locale.ROOT)
            val filter=Expression.eq(Expression.get("hotel_overlap"),Expression.literal(status.name))
            add(FillLayer("terra-beach-hotel-overlap-$suffix-fill",beachSourceId).withFilter(filter)
                .withProperties(fillColor(status.color),fillOpacity(.12f)).apply {minZoom=13f})
            add(LineLayer("terra-beach-hotel-overlap-$suffix-edge",beachSourceId).withFilter(filter)
                .withProperties(lineColor(status.color),lineWidth(1.2f),lineOpacity(.50f),lineDasharray(arrayOf(2f,2f))).apply {minZoom=13f})

        }
        applyBeachVisibility(style)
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
            if(layer.id.startsWith("terra-beach-"))return@forEach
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
                is LineLayer -> when {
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
        applyBuildingOpacity(style)
    }

    private fun isBuilding(layer: org.maplibre.android.style.layers.Layer) =
        layer is FillExtrusionLayer && (layer.sourceLayer == "building" || layer.id in TOWER_LAYERS)

    private fun applyBuildingHeights(style: Style) {
        for (layer in style.layers) if (isBuilding(layer)) layer.setProperties(
            fillExtrusionHeight(softenedHeight("render_height")),
            fillExtrusionBase(softenedHeight("render_min_height")),
            // On stacked prisms the gradient would restart at every layer.
            fillExtrusionVerticalGradient(layer.id !in TOWER_LAYERS)
        )
    }

    fun setHeightScale(fraction: Double?) {
        if (DestinationBuildingPolicy.fixedHeight == fraction) return
        DestinationBuildingPolicy.fixedHeight = fraction
        projectedCamera = null
        style?.let(::applyBuildingHeights)
        overlayMap.invalidate()
    }

    fun setDetailedTowers(enabled: Boolean) {
        if (detailedTowers == enabled) return
        detailedTowers = enabled
        style?.let {
            applyDetailedTowers(it)
            applyPalette(it)
        }
    }

    private fun applyDetailedTowers(style: Style) {
        val buildings = style.getLayer("building-3d") as? FillExtrusionLayer ?: return
        if (detailedTowers && style.getLayer(TOWER_LAYERS.first()) == null) TOWER_LAYERS.forEach { id ->
            val near = id == TOWER_LAYERS.first()
            style.addSource(GeoJsonSource(id, MarinaTowers.geoJson(near)))
            style.addLayerAbove(FillExtrusionLayer(id, id).apply {
                minZoom = if (near) TOWER_DETAIL_ZOOM else DestinationBuildingPolicy.MIN_ZOOM.toFloat()
                if (!near) maxZoom = TOWER_DETAIL_ZOOM
            }, buildings.id)
        }
        TOWER_LAYERS.forEach {
            style.getLayer(it)?.setProperties(visibility(if (detailedTowers) Property.VISIBLE else Property.NONE))
        }
        // The Android API passes numbers as floats, so large ids are compared in two exact halves.
        val replaced = MarinaTowers.replacedTileIds.joinToString(",") {
            """["all",["==",["%",["to-number",["id"]],100000],${it % 100000}],["==",["floor",["/",["to-number",["id"]],100000]],${it / 100000}]]"""
        }
        val original = buildingFilter ?: return
        buildings.setFilter(if (detailedTowers) Expression.all(original, Expression.raw("""["!",["any",$replaced]]""")) else original)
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

    private fun softenedHeight(attribute: String): Expression = Expression.raw(
        DestinationBuildingPolicy.fixedHeight?.let { """["*",["number",["get","$attribute"],0],$it]""" } ?: """["interpolate",["linear"],["zoom"],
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
        val height=(roof?.height ?: 0.0) *
            DestinationBuildingPolicy.heightScale(camera?.zoom ?: 0.0)
        return FloatingObjective(o,height,important,roof?.anchor)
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
        renderer?.queryRenderedFeatures(screen, "building-3d", "terra-night-buildings", *TOWER_LAYERS.toTypedArray())
            ?.map(MarinaTowers::whole)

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
        val palette=VectorBasemapPalette.forTheme(theme,night)
        val color=palette.building
        style.layers.forEach { layer ->
            when {
                layer is FillLayer && layer.sourceLayer == "building" ->
                    layer.setProperties(fillColor(VectorBasemapPalette.forTheme(theme,night).roof),fillOutlineColor(color))
                layer is FillExtrusionLayer && layer.id in TOWER_LAYERS ->
                    layer.setProperties(fillExtrusionColor(ColorUtils.blendARGB(color,palette.roof,if(night).14f else .10f)))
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
        /** Close detail first, then the lighter version for distant views. */
        val TOWER_LAYERS = listOf("terra-towers-near", "terra-towers-far")
        const val TOWER_DETAIL_ZOOM = 15.5f
    }
}
