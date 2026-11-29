package com.terraunlocked

import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.abs

internal data class DestinationBuilding(val id: Long, val height: Double, val rings: List<List<Point>>)
internal data class DestinationArea(val polygons: List<List<List<Point>>>)
internal data class BuildingHologram(
    val objective: ReconObjective,
    val building: DestinationBuilding?,
    val area: DestinationArea? = null
)
internal data class FloatingObjective(val objective: ReconObjective, val elevation: Double, val important: Boolean)

internal object DestinationAreaPolicy {
    fun find(features: List<Feature>, longitude: Double, latitude: Double): DestinationArea? {
        val match = features.asSequence().flatMap { feature ->
            polygons(feature).asSequence()
                .filter { DestinationBuildingPolicy.contains(it, longitude, latitude) }
                .map { feature to DestinationBuildingPolicy.area(it.first()) }
        }.filter { it.second > 0 }.minByOrNull { it.second }?.first ?: return null
        val id = match.id()?.takeUnless { it.isBlank() || it=="0" }
        val parts = if (id==null) polygons(match) else
            features.filter { it.id()==id }.flatMap(::polygons).distinct()
        return DestinationArea(parts)
    }

    private fun polygons(feature: Feature): List<List<List<Point>>> = when (val geometry=feature.geometry()) {
        is Polygon -> listOf(geometry.coordinates())
        is MultiPolygon -> geometry.coordinates()
        else -> emptyList()
    }
}

internal object DestinationBuildingPolicy {
    const val MIN_ZOOM = 14.0
    const val MID_ZOOM = 16.0
    const val NEAR_ZOOM = 18.0
    const val FAR_HEIGHT = 0.20
    const val MID_HEIGHT = 0.48
    const val NEAR_HEIGHT = 0.64

    fun find(features: List<Feature>, longitude: Double, latitude: Double, extruded: Boolean): DestinationBuilding? =
        features.asSequence().mapNotNull { feature ->
            val id = feature.id()?.toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
            if (extruded && feature.hasProperty("hide_3d")) return@mapNotNull null
            val polygons = when (val geometry = feature.geometry()) {
                is Polygon -> listOf(geometry.coordinates())
                is MultiPolygon -> geometry.coordinates()
                else -> return@mapNotNull null
            }
            val part = polygons.asSequence()
                .filter { contains(it, longitude, latitude) }
                .map { it to area(it.first()) }
                .filter { it.second > 0 }
                .minByOrNull { it.second } ?: return@mapNotNull null
            val height = if (extruded && feature.hasProperty("render_height")) {
                feature.getNumberProperty("render_height").toDouble().coerceAtLeast(0.0)
            } else 0.0
            DestinationBuilding(id, height, part.first) to part.second
        }.minByOrNull { it.second }?.first

    fun contains(polygon: List<List<Point>>, longitude: Double, latitude: Double): Boolean =
        polygon.isNotEmpty() && inside(polygon.first(), longitude, latitude) &&
            polygon.drop(1).none { inside(it, longitude, latitude) }

    private fun inside(ring: List<Point>, longitude: Double, latitude: Double): Boolean {
        if (ring.size < 4) return false
        var hit = false
        var a = ring.last()
        for (b in ring) {
            val ay = a.latitude()
            val by = b.latitude()
            if ((ay > latitude) != (by > latitude) &&
                longitude < (b.longitude() - a.longitude()) * (latitude - ay) / (by - ay) + a.longitude()
            ) hit = !hit
            a = b
        }
        return hit
    }

    fun area(ring: List<Point>): Double {
        val origin = ring.first()
        return abs(ring.zipWithNext().sumOf { (a, b) ->
            (a.longitude() - origin.longitude()) * (b.latitude() - origin.latitude()) -
                (b.longitude() - origin.longitude()) * (a.latitude() - origin.latitude())
        }) / 2.0
    }

    fun heightScale(zoom: Double): Double = when {
        zoom <= MIN_ZOOM -> FAR_HEIGHT
        zoom < MID_ZOOM -> FAR_HEIGHT + (MID_HEIGHT - FAR_HEIGHT) * (zoom - MIN_ZOOM) / (MID_ZOOM - MIN_ZOOM)
        zoom < NEAR_ZOOM -> MID_HEIGHT + (NEAR_HEIGHT - MID_HEIGHT) * (zoom - MID_ZOOM) / (NEAR_ZOOM - MID_ZOOM)
        else -> NEAR_HEIGHT
    }

    fun contains(feature: Feature, longitude: Double, latitude: Double): Boolean =
        when (val geometry = feature.geometry()) {
            is Polygon -> contains(geometry.coordinates(), longitude, latitude)
            is MultiPolygon -> geometry.coordinates().any { contains(it, longitude, latitude) }
            else -> false
        }
}
