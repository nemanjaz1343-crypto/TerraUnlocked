package com.terraunlocked

import org.json.JSONObject
import org.maplibre.geojson.Point
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Resolve details only from a building footprint containing the
 * chosen point. Nearby unrelated businesses are never guessed as its name. */
internal object BuildingNameResolver {
    fun details(tags:Map<String,String>,fallback:String):String {
        fun field(key:String)=tags[key]?.trim()?.takeIf{it.isNotBlank()}?.take(80)
        val type=(field("tourism") ?: field("building")?.takeUnless{it=="yes"})
            ?.replace('_',' ')?.replaceFirstChar{it.uppercaseChar()} ?: fallback
        val address=listOfNotNull(field("addr:housenumber"),field("addr:street"),field("addr:city")).joinToString(" ")
        val height=field("height")?.let{if(it.toDoubleOrNull()!=null)"$it m" else it}
        return listOfNotNull(type,address.takeIf{it.isNotBlank()},height,
            field("building:levels")?.let{"$it floors"},field("architect"),
            field("building:architecture") ?: field("architecture"),field("start_date"))
            .distinct().joinToString(" · ").take(300)
    }
    fun resolve(lat:Double,lon:Double):String?=resolvePlace(lat,lon)?.name
    fun resolvePlace(lat:Double,lon:Double):ReconObjective? {
        if(!GpsDisplayPolicy.validCoordinate(lat,lon))return null
        val query="[out:json][timeout:8];way[\"building\"](around:160,$lat,$lon);out geom 180;"
        val conn=URL("https://overpass.private.coffee/api/interpreter?data="+
            URLEncoder.encode(query,"UTF-8")).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout=4000;conn.readTimeout=10000
            conn.setRequestProperty("User-Agent","TerraUnlocked Building Name")
            if(conn.responseCode!=200)return null
            val result=JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
            val elements=result.optJSONArray("elements") ?: return null
            var best:ReconObjective?=null
            var smallest=Double.POSITIVE_INFINITY
            for(i in 0 until elements.length()) {
                val e=elements.optJSONObject(i)?:continue
                val tags=e.optJSONObject("tags")?:continue
                val name=tags.optString("name:en").ifBlank{tags.optString("name")}.trim().take(100)
                val geometry=e.optJSONArray("geometry")?:continue
                if(geometry.length()<4)continue
                val ring=(0 until geometry.length()).mapNotNull{j->
                    val p=geometry.optJSONObject(j)?:return@mapNotNull null
                    val y=p.optDouble("lat");val x=p.optDouble("lon")
                    if(GpsDisplayPolicy.validCoordinate(y,x))Point.fromLngLat(x,y) else null
                }
                if(ring.size!=geometry.length() || ring.first()!=ring.last())continue
                if(!DestinationBuildingPolicy.contains(listOf(ring),lon,lat))continue
                val area=DestinationBuildingPolicy.area(ring)
                val id=e.optLong("id");if(id<=0)continue
                if(area>0 && area<smallest){
                    smallest=area
                    val info=details(PlaceActivities.tags(tags),"Building")
                    val address=listOf(tags.optString("addr:housenumber"),tags.optString("addr:street")).joinToString(" ").trim()
                    val title=name.ifBlank{address.ifBlank{info.substringBefore(" · ")}}
                    best=ReconObjective("osm_way_"+id,title,"ARCH",lat,lon,info,"https://www.openstreetmap.org/way/"+id)
                }
            }
            best
        } catch(_:Exception){null} finally{conn.disconnect()}
    }
}
