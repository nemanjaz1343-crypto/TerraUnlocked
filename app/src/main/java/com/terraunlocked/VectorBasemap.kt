package com.terraunlocked

import android.content.Context
import android.graphics.Color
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
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.osmdroid.views.MapView as OverlayMapView
import kotlin.math.log2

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
    private val overlayMap: OverlayMapView,
    private val showVector: (Boolean) -> Unit
) {
    val view: MapView
    private var renderer: MapLibreMap? = null
    private var enabled = false
    private var night = false
    private var labels = BasemapLabels.PUBLIC
    private var style: Style? = null
    private var styleNight: Boolean? = null
    private var styleGeneration = 0
    private var lastCamera: CameraPosition? = null
    private var showing = false
    private var networkBlocked = false
    private var renderedStyle = false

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
                }
            }
            addOnDidFailLoadingMapListener {
                style = null
                styleNight = null
                renderedStyle = false
                updateVisibility(false)
            }
            getMapAsync {
                renderer = it
                syncCamera()
                loadStyle()
            }
        }
    }

    fun configure(selected: Boolean, offline: Boolean, nightMode: Boolean, labelMode: BasemapLabels) {
        val requested = selected && !offline
        val wasEnabled = enabled
        val labelsChanged = labels != labelMode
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
            if (labelsChanged) style?.let(::applyLabels)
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
            .build()
        if (camera == lastCamera) return
        lastCamera = camera
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
    }

    fun retryStyle() {
        if (enabled && styleNight == null) loadStyle()
    }

    fun destroy() {
        if (networkBlocked) MapLibre.setConnected(null)
        view.onDestroy()
    }

    private fun updateVisibility(visible: Boolean) {
        if (showing == visible) return
        showing = visible
        showVector(visible)
    }

    private fun loadStyle() {
        val map = renderer ?: return
        if (!enabled || styleNight == night) return
        val generation = ++styleGeneration
        styleNight = night
        style = null
        renderedStyle = false
        updateVisibility(false)
        val styleName = if (night) "dark" else "liberty"
        map.setStyle(Style.Builder().fromUri("https://tiles.openfreemap.org/styles/$styleName")) { loaded ->
            if (generation != styleGeneration) return@setStyle
            // Use vector features at world zoom as well as street zoom.
            loaded.layers.filterIsInstance<RasterLayer>()
                .forEach { loaded.removeLayer(it.id) }
            addPoiLabels(loaded)
            style = loaded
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
        val ink = if (styleNight == true) Color.rgb(223, 226, 221) else Color.rgb(60, 71, 65)
        val halo = if (styleNight == true) Color.rgb(38, 43, 43) else Color.WHITE
        fun poiLayer(id: String, filter: Expression, text: Expression): SymbolLayer =
            SymbolLayer(id, "openmaptiles").withSourceLayer("poi").withFilter(filter).withProperties(
                textField(text),
                textFont(arrayOf("Noto Sans Regular")),
                textSize(11f),
                textColor(ink),
                textHaloColor(halo),
                textHaloWidth(1.25f)
            ).apply { minZoom = 15f }

        style.addLayer(poiLayer("terra-public-poi", publicPlaces, publicName))
        if (styleNight == true) {
            style.addLayer(poiLayer("terra-other-poi", Expression.not(publicPlaces), name))
            style.addLayer(poiLayer("terra-transit-poi",
                Expression.raw("""["in",["get","class"],["literal",["airport","bus","rail"]]]"""), name))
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
