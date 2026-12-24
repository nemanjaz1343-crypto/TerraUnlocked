package com.terraunlocked

import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.abs

internal data class DestinationBuilding(val id: Long, val height: Double, val rings: List<List<Point>>, val anchor:Point?=null)
internal data class DestinationArea(val polygons: List<List<List<Point>>>)
internal data class BuildingHologram(
    val objective: ReconObjective,
    val building: DestinationBuilding?,
    val area: DestinationArea? = null
)
internal data class FloatingObjective(val objective: ReconObjective, val elevation: Double, val important: Boolean, val anchor:Point?=null)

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

/** Steps of the Building Height Scale setting: AUTO follows the zoom, the rest are fixed shares of real height. */
internal object BuildingHeightSetting {
    const val AUTO = 0
    const val MAX = 16
    fun percent(step: Int) = 20 + step.coerceIn(1, MAX) * 5
    fun fraction(step: Int): Double? = if (step == AUTO) null else percent(step) / 100.0
    fun title(step: Int) = when (step) {
        AUTO -> "AUTO"
        MAX -> "100% / REAL HEIGHT"
        else -> "${percent(step)}%"
    }
}

internal object DestinationBuildingPolicy {
    /** Share of real height at every zoom, or null for the zoom curve below. */
    @Volatile var fixedHeight: Double? = null
    const val MIN_ZOOM = 14.0
    const val MID_ZOOM = 16.0
    const val NEAR_ZOOM = 18.0
    const val FAR_HEIGHT = 0.20
    const val MID_HEIGHT = 0.48
    const val NEAR_HEIGHT = 0.64

    // Scan across the footprint when its centre is outside or in a courtyard.
    fun interior(rings:List<List<Point>>):Point? {
        val outer=rings.firstOrNull()?.takeIf{it.size>=4} ?: return null
        val south=outer.minOf{it.latitude()}
        val north=outer.maxOf{it.latitude()}
        val lon=(outer.minOf{it.longitude()}+outer.maxOf{it.longitude()})*.5
        val lat=(north+south)*.5
        if(contains(rings,lon,lat))return visualAnchor(rings,lon,lat)
        var best:Point?=null
        var width=0.0
        for(i in 1..9) {
            val y=south+(north-south)*i/10.0
            val xs=mutableListOf<Double>()
            for(ring in rings)for(j in 1 until ring.size) {
                val a=ring[j-1];val b=ring[j]
                if((a.latitude()>y)!=(b.latitude()>y))
                    xs.add(a.longitude()+(y-a.latitude())*(b.longitude()-a.longitude())/(b.latitude()-a.latitude()))
            }
            xs.sort()
            for(j in 1 until xs.size step 2) {
                val x=(xs[j-1]+xs[j])*.5
                if(xs[j]-xs[j-1]>width && contains(rings,x,y)) {
                    width=xs[j]-xs[j-1];best=Point.fromLngLat(x,y)
                }
            }
        }
        return best
    }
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
            DestinationBuilding(id, height, part.first,visualAnchor(part.first,longitude,latitude)) to part.second
        }.minByOrNull { it.second }?.first

    // For the visual marker only: use an interior footprint centre when it
    // is close to the mapped destination. Never move the GPS check-in target
    // or snap a pin onto an unrelated neighbouring building.
    fun visualAnchor(rings:List<List<Point>>,lon:Double,lat:Double):Point {
        val fallback=Point.fromLngLat(lon,lat)
        if(!contains(rings,lon,lat))return fallback
        val ring=rings.first()
        if(ring.size<4)return fallback
        var sum=0.0;var x=0.0;var y=0.0
        for((p,q) in ring.zipWithNext()) {
            val px=p.longitude()-lon;val py=p.latitude()-lat
            val qx=q.longitude()-lon;val qy=q.latitude()-lat
            val cross=px*qy-qx*py
            sum+=cross;x+=(px+qx)*cross;y+=(py+qy)*cross
        }
        if(kotlin.math.abs(sum)<1e-16)return fallback
        val cx=lon+x/(3*sum);val cy=lat+y/(3*sum)
        if(!cx.isFinite() || !cy.isFinite() || !contains(rings,cx,cy))return fallback
        val metres=GlobalObjectivePolicy.distanceMetres(lat,lon,cy,cx)
        return if(metres<=45.0)Point.fromLngLat(cx,cy) else fallback
    }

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

    fun heightScale(zoom: Double): Double = fixedHeight ?: when {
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
