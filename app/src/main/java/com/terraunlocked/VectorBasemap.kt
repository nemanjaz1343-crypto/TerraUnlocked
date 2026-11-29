package com.terraunlocked

import android.content.Context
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
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.android.style.light.Position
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
    context: Context,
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
    private var style: Style? = null
    private var styleNight: Boolean? = null
    private var styleGeneration = 0
    private var lastCamera: CameraPosition? = null
    private var showing = false
    private var networkBlocked = false
    private var renderedStyle = false
    private var destination: ReconObjective? = null
    private var matchedDestination: ReconObjective? = null
    private var destinationBuilding: DestinationBuilding? = null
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
                }
            }
            addOnDidFailLoadingMapListener {
                style = null
                styleNight = null
                destinationBuilding = null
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

    fun configure(selected: Boolean, offline: Boolean, nightMode: Boolean, labelMode: BasemapLabels) {
        val requested = selected && !offline
        val wasEnabled = enabled
        val labelsChanged = labels != labelMode
        val selectedTheme = ExpeditionThemes.current.id
        val themeChanged = theme != selectedTheme
        theme = selectedTheme
        enabled = requested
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
        if (styleNight != night) {
            loadStyle()
        } else {
            if (!wasEnabled || themeChanged) style?.let(::applyPalette)
            if (!wasEnabled || labelsChanged) style?.let(::applyLabels)
            if (!wasEnabled && renderedStyle) updateVisibility(true)
        }
    }

    fun syncCamera() {
        val map = renderer ?: return
        if (!enabled || overlayMap.width == 0 || overlayMap.height == 0) return
        val center = overlayMap.mapCenter
        val zoom = VectorCameraPolicy.zoom(overlayMap.projection.worldMapSize, view.pixelRatio)
        val camera = CameraPosition.Builder()
            .target(LatLng(center.latitude, center.longitude))
            .zoom(zoom.coerceIn(0.0, 24.0))
            .bearing(VectorCameraPolicy.bearing(overlayMap.mapOrientation))
            .tilt(if(showing) requestedPitch else 0.0)
            .build()
        overlayMap.setPitchProjection(camera.tilt)
        if (camera == lastCamera) return
        val crossedBuildingZoom = (lastCamera?.zoom ?: 0.0) >= DestinationBuildingPolicy.MIN_ZOOM &&
            camera.zoom < DestinationBuildingPolicy.MIN_ZOOM
        lastCamera = camera
        if (crossedBuildingZoom) scheduleBuildingQuery()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
    }

    fun retryStyle() {
        if (enabled && styleNight == null) loadStyle()
    }

    fun destroy() {
        view.removeCallbacks(buildingQuery)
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
        if (!enabled || styleNight == night) return
        val generation = ++styleGeneration
        styleNight = night
        style = null
        destinationBuilding = null
        matchedDestination = null
        renderedStyle = false
        updateVisibility(false)
        val styleName = if (night) "dark" else "liberty"
        map.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/$styleName")) { loaded ->
            if (generation != styleGeneration) return@setStyle
            // Use vector features at world zoom as well as street zoom.
            loaded.layers.filterIsInstance<RasterLayer>()
                .forEach { loaded.removeLayer(it.id) }
            if (night && loaded.getLayer("building") != null) {
                loaded.addLayerAbove(FillExtrusionLayer("terra-night-buildings", "openmaptiles")
                    .withSourceLayer("building")
                    .withFilter(Expression.not(Expression.has("hide_3d")))
                    .apply { minZoom = DestinationBuildingPolicy.MIN_ZOOM.toFloat() }, "building")
            }
            if(night) {
                loaded.light?.apply {
                    setAnchor("map")
                    setPosition(Position.fromPosition(1.35f, 305f, 45f))
                    setColor("#d0e3f1")
                    setIntensity(.34f)
                }
                val streets=LineLayer("terra-warm-street-lights","openmaptiles")
                    .withSourceLayer("transportation")
                    .withFilter(Expression.raw("""["match",["get","class"],["path","primary","secondary","trunk"],true,false]"""))
                    .withProperties(lineColor("#e5bd79"),lineWidth(1f),lineOpacity(.30f),
                        lineDasharray(arrayOf(.45f,12f)),lineCap(Property.LINE_CAP_ROUND))
                    .apply {minZoom=15f}
                if(loaded.getLayer("building")!=null)loaded.addLayerBelow(streets,"building")
                else loaded.addLayer(streets)
            }
            addPoiLabels(loaded)
            style = loaded
            applyPalette(loaded)
            applyLabels(loaded)
        }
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

        style.addLayer(poiLayer("terra-public-poi", publicPlaces, publicName))
        if (styleNight == true) {
            style.addLayer(poiLayer("terra-other-poi", Expression.not(publicPlaces), name))
            style.addLayer(poiLayer("terra-transit-poi",
                Expression.raw("""["in",["get","class"],["literal",["airport","bus","rail"]]]"""), name))
        }
    }

    private fun applyPalette(style: Style) {
        val palette = VectorBasemapPalette.forTheme(theme, night)
        style.layers.forEach { layer ->
            when (layer) {
                is BackgroundLayer -> layer.setProperties(backgroundColor(palette.land))
                is FillLayer -> when {
                    layer.sourceLayer == "water" -> layer.setProperties(fillColor(palette.water))
                    layer.id == "landuse_residential" -> layer.setProperties(
                        fillColor(palette.roadEdge), fillOpacity(0.25f)
                    )
                    layer.sourceLayer == "park" || layer.id == "landuse_park" -> layer.setProperties(
                        fillColor(palette.green), fillOutlineColor(palette.green)
                    )
                    layer.id in setOf("landcover_wood", "landcover_grass") &&
                        layer.fillPattern.isNull -> layer.setProperties(fillColor(palette.green))
                }
                is FillExtrusionLayer -> if (layer.sourceLayer == "building") {
                    layer.setProperties(
                        fillExtrusionHeight(softenedHeight("render_height")),
                        fillExtrusionBase(softenedHeight("render_min_height")),
                        fillExtrusionVerticalGradient(true),
                        fillExtrusionOpacity(1f)
                    )
                }
                is LineLayer -> when {
                    layer.id.startsWith("waterway") -> layer.setProperties(lineColor(palette.water))
                    layer.id == "park_outline" -> layer.setProperties(lineColor(palette.green))
                    layer.id == "highway_path" || layer.id.contains("path_pedestrian") ->
                        layer.setProperties(lineColor(palette.majorRoad))
                    layer.sourceLayer == "transportation" && isRoad(layer.id) -> {
                        val color = when {
                            layer.id.endsWith("_casing") || layer.id.endsWith("_subtle") -> palette.roadEdge
                            listOf("motorway", "trunk", "primary", "major").any(layer.id::contains) ->
                                palette.majorRoad
                            else -> palette.road
                        }
                        layer.setProperties(lineColor(color))
                    }
                }
                is SymbolLayer -> if (layer.sourceLayer in setOf("place", "transportation_name", "poi")) {
                    layer.setProperties(textColor(palette.label), textHaloColor(palette.land))
                }
            }
        }
        applyBuildingColors(style)
    }

    private fun isRoad(id: String): Boolean =
        (id.startsWith("road_") || id.startsWith("bridge_") ||
            id.startsWith("tunnel_") || id.startsWith("highway_")) &&
            !id.contains("rail") && !id.contains("pedestrian") &&
            !id.contains("path") && !id.contains("pier")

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
        return HologramCamera(overlayMap.width, overlayMap.height, camera.tilt, camera.bearing,
            center.latitude, center.longitude, 512.0 * view.pixelRatio * 2.0.pow(camera.zoom),
            DestinationBuildingPolicy.heightScale(camera.zoom))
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
        if (projected.x !in 0f..overlayMap.width.toFloat() || projected.y !in 0f..overlayMap.height.toFloat()) return null
        return BuildingHologram(objective, building)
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
        if ((!canResolve || target == null) && destinationBuilding == null) return
        buildingQueryPosted = true
        val delay = if (target == null || target != matchedDestination && destinationBuilding != null) 0L
            else (450L - (SystemClock.uptimeMillis() - lastBuildingQueryAt)).coerceAtLeast(0L)
        view.postDelayed(buildingQuery, delay)
    }

    private fun resolveDestinationBuilding() {
        val loaded = style ?: return
        val target = destination?.takeIf {
            showing && (lastCamera?.zoom ?: 0.0) >= DestinationBuildingPolicy.MIN_ZOOM
        }
        if (matchedDestination != target && destinationBuilding != null) {
            destinationBuilding = null
            matchedDestination = null
            overlayMap.invalidate()
        }
        if (target == null || target == matchedDestination) return
        lastBuildingQueryAt = SystemClock.uptimeMillis()
        val center = renderer?.projection?.toScreenLocation(LatLng(target.latitude,target.longitude)) ?: return
        if(center.x !in -64f..(overlayMap.width+64f) ||
            center.y !in -64f..(overlayMap.height*1.55f))return
        val source = loaded.getSourceAs<VectorSource>("openmaptiles") ?: return
        val features = source.querySourceFeatures(arrayOf("building"), null)
        destinationBuilding = DestinationBuildingPolicy.find(features, target.longitude, target.latitude, true)
            ?.takeIf { it.height > 0.0 }
        if (destinationBuilding != null) {
            matchedDestination = target
            overlayMap.invalidate()
            onBuildingResolved()
        }
    }

    private fun applyBuildingColors(style: Style) {
        val color = VectorBasemapPalette.forTheme(theme, night).building
        style.layers.forEach { layer ->
            when {
                layer is FillLayer && layer.sourceLayer == "building" ->
                    layer.setProperties(fillColor(color),fillOutlineColor(color))
                layer is FillExtrusionLayer && layer.sourceLayer == "building" ->
                    layer.setProperties(fillExtrusionColor(color))
            }
        }
    }

    private fun applyLabels(style: Style) {
        style.layers.filterIsInstance<SymbolLayer>().forEach { layer ->
            val visible = when {
                layer.sourceLayer == "transportation" -> true // One-way arrows.
                labels == BasemapLabels.NONE -> false
                layer.id == "terra-public-poi" -> labels == BasemapLabels.PUBLIC || styleNight == true
                layer.id == "terra-transit-poi" || layer.id == "poi_transit" -> true
                layer.sourceLayer == "poi" -> labels == BasemapLabels.ALL
                else -> true
            }
            val value = if (visible) Property.VISIBLE else Property.NONE
            if (layer.visibility.value != value) layer.setProperties(visibility(value))
        }
    }
}
