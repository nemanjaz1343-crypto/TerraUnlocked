package com.terraunlocked

import android.content.SharedPreferences
import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.*

internal data class NightLighting(
    val master:Boolean=true,
    val windows:Boolean=true,
    val water:Boolean=true,
    val streets:Boolean=true
) {
    companion object {
        const val MASTER="night_ambient_enabled"
        const val WINDOWS="night_building_windows"
        const val WATER="night_water_lights"
        const val STREETS="night_street_accents"
        const val WINDOWS_SUPPORTED=false

        fun read(prefs:SharedPreferences)=NightLighting(
            prefs.getBoolean(MASTER,true),
            prefs.getBoolean(WINDOWS,true),
            prefs.getBoolean(WATER,true),
            prefs.getBoolean(STREETS,true)
        )
    }
}

internal object MarineLights {
    private const val METRES_PER_DEGREE=111_320.0
    private const val SHORE_BUFFER=75.0
    private val variants=listOf("warm","cool","amber")

    fun sample(features:List<Feature>, latitude:Double, longitude:Double, span:Double,limit:Int,
        spacing:Double=160.0,shoreBuffer:Double=SHORE_BUFFER,density:Int=7,
        visible:(Point)->Boolean={true}):List<Feature> {
        if(abs(latitude)>75 || abs(longitude)+span>=180 || span<=0.0)return emptyList()
        val ocean=features.flatMap(::polygons).filter {polygon->
            polygon.isNotEmpty() && polygon.all { ring ->
                ring.size>=4 && ring.first()==ring.last() &&
                    (1 until ring.size).none {abs(ring[it-1].longitude()-ring[it].longitude())>180}
            }
        }.map {polygon->
            val outer=polygon.first()
            val west=outer.minOf {it.longitude()}
            val east=outer.maxOf {it.longitude()}
            val south=outer.minOf {it.latitude()}
            val north=outer.maxOf {it.latitude()}
            OceanPart(polygon,west,east,south,north)
        }
        if(ocean.isEmpty())return emptyList()
        val candidates=mutableListOf<Pair<Int,Feature>>()
        val latitudeStep=spacing/METRES_PER_DEGREE
        for(row in ceil((latitude-span)/latitudeStep).toInt()..floor((latitude+span)/latitudeStep).toInt()) {
            val lat=row*latitudeStep
            val lonScale=METRES_PER_DEGREE*cos(Math.toRadians(lat))
            val lonStep=spacing/lonScale
            for(column in ceil((longitude-span)/lonStep).toInt()..floor((longitude+span)/lonStep).toInt()) {
                val seed=(row*73_856_093 xor column*19_349_663).ushr(1)
                if(seed%density!=0)continue
                val lon=column*lonStep
                if(ocean.none {part->
                    lon in part.west..part.east && lat in part.south..part.north &&
                        DestinationBuildingPolicy.contains(part.rings,lon,lat) &&
                        part.rings.all {ring->
                            (1 until ring.size).all {index->
                                farFromEdge(ring[index-1],ring[index],lat,lon,lonScale,shoreBuffer)
                            }
                        }
                })continue
                val point=Point.fromLngLat(lon,lat)
                if(!visible(point))continue
                val variant=variants[seed/density%3]
                candidates.add(seed to Feature.fromGeometry(point,null,"water-$spacing-$row-$column").apply {
                    addStringProperty("sprite","terra-water-$variant")
                })
            }
        }
        return candidates.sortedBy {it.first}.take(limit).map {it.second}
    }

    private data class OceanPart(
        val rings:List<List<Point>>, val west:Double, val east:Double, val south:Double, val north:Double
    )

    private fun polygons(feature:Feature):List<List<List<Point>>> = when(val geometry=feature.geometry()) {
        is Polygon -> listOf(geometry.coordinates())
        is MultiPolygon -> geometry.coordinates()
        else -> emptyList()
    }

    private fun farFromEdge(a:Point,b:Point,lat:Double,lon:Double,lonScale:Double,shoreBuffer:Double):Boolean {
        val x=(a.longitude()-lon)*lonScale
        val y=(a.latitude()-lat)*METRES_PER_DEGREE
        val dx=(b.longitude()-a.longitude())*lonScale
        val dy=(b.latitude()-a.latitude())*METRES_PER_DEGREE
        val length=dx*dx+dy*dy
        val t=if(length==0.0)0.0 else (-(x*dx+y*dy)/length).coerceIn(0.0,1.0)
        val east=x+t*dx
        val north=y+t*dy
        return east*east+north*north>shoreBuffer*shoreBuffer
    }
}
