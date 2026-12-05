package com.terraunlocked

import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.Polygon

/** Only valid mapped polygons may produce a spatial estimate.
 * The intersection is evidence of overlap, NOT of legal ownership or access.
 */
internal object HotelBeachGeometry {
    private val factory=GeometryFactory()
    fun intersection(beach:List<List<BeachAccessPolicy.XY>>,resort:List<List<BeachAccessPolicy.XY>>):
        List<List<List<BeachAccessPolicy.XY>>> = runCatching {
        val b=polygon(beach)
        val r=polygon(resort)
        if(!b.isValid || !r.isValid || !b.envelopeInternal.intersects(r.envelopeInternal))return emptyList()
        val result=b.intersection(r)
        val parts=mutableListOf<List<List<BeachAccessPolicy.XY>>>()
        fun collect(g:Geometry) {
            if(g is Polygon && !g.isEmpty && g.area>1e-10) {
                fun ring(a:Array<Coordinate>)=a.map{BeachAccessPolicy.XY(it.x,it.y)}
                parts.add(listOf(ring(g.exteriorRing.coordinates))+
                    (0 until g.numInteriorRing).map{ring(g.getInteriorRingN(it).coordinates)})
            } else if(g is org.locationtech.jts.geom.GeometryCollection) {
                for(i in 0 until g.numGeometries)collect(g.getGeometryN(i))
            }
        }
        collect(result)
        parts
    }.getOrDefault(emptyList())

    private fun polygon(rings:List<List<BeachAccessPolicy.XY>>):Polygon {
        require(rings.isNotEmpty())
        fun ring(points:List<BeachAccessPolicy.XY>)=factory.createLinearRing(
            points.map{Coordinate(it.lon,it.lat)}.toTypedArray())
        return factory.createPolygon(ring(rings.first()),rings.drop(1).map(::ring).toTypedArray())
    }
}
