package com.terraunlocked

import org.json.JSONObject
import org.maplibre.geojson.Point
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Resolve a name only from a named building footprint containing the
 * chosen point. Nearby unrelated businesses are never guessed as its name. */
internal object BuildingNameResolver {
    fun resolve(lat:Double,lon:Double):String?=resolvePlace(lat,lon)?.name
    fun resolvePlace(lat:Double,lon:Double):ReconObjective? {
        if(!GpsDisplayPolicy.validCoordinate(lat,lon))return null
        val query="[out:json][timeout:8];way[\"building\"][\"name\"](around:75,$lat,$lon);out geom 60;"
        val conn=URL("https://overpass.private.coffee/api/interpreter?data="+
            URLEncoder.encode(query,"UTF-8")).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout=4000;conn.readTimeout=10000
            conn.setRequestProperty("User-Agent","TerraUnlocked Building Name")
            if(conn.responseCode!=200)return null
            val result=JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
            val elements=result.optJSONArray("elements") ?: return null
            var best:ReconObjective?=null
            var bestTags:Map<String,String> = emptyMap()
            var smallest=Double.POSITIVE_INFINITY
            for(i in 0 until elements.length()) {
                val e=elements.optJSONObject(i)?:continue
                val tags=e.optJSONObject("tags")?:continue
                val metadata=PlaceActivities.tags(tags)
                val name=tags.optString("name:en").ifBlank{tags.optString("name")}.trim().take(100)
                val geometry=e.optJSONArray("geometry")?:continue
                if(name.isBlank() || geometry.length()<4)continue
                val ring=(0 until geometry.length()).mapNotNull{j->
                    val p=geometry.optJSONObject(j)?:return@mapNotNull null
                    val y=p.optDouble("lat");val x=p.optDouble("lon")
                    if(GpsDisplayPolicy.validCoordinate(y,x))Point.fromLngLat(x,y) else null
                }
                if(ring.size!=geometry.length() || ring.first()!=ring.last())continue
                if(!DestinationBuildingPolicy.contains(listOf(ring),lon,lat))continue
                val area=DestinationBuildingPolicy.area(ring)
                // A containing restricted feature is not a candidate for any objective.
                if(!PublicExplorationPolicy.safeTags(metadata))return null
                if(!PublicExplorationPolicy.publicTags(metadata))continue
                val id=e.optLong("id");if(id<=0)continue
                if(area>0 && area<smallest){
                    smallest=area
                    best=ReconObjective("osm_way_"+id,name,"ARCH",lat,lon,"OpenStreetMap • "+tags.optString("building"),"https://www.openstreetmap.org/way/"+id)
                    bestTags=metadata
                }
            }
            val place=best ?: return null
            if(!PublicExplorationPolicy.register(place,bestTags))return null
            PublicExplorationPolicy.persistEvidence()
            place
        } catch(_:Exception){null} finally{conn.disconnect()}
    }
}
