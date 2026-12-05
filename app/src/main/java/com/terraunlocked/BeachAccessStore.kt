package com.terraunlocked

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.floor

internal enum class BeachAccess(val color:Int,val label:String) {
    PUBLIC(0xff65d7bb.toInt(),"PUBLIC"),
    PAID(0xffe3c776.toInt(),"DAY PASS"),
    PRIVATE(0xffe6a16e.toInt(),"PRIVATE"),
    UNKNOWN(0xff899395.toInt(),"UNKNOWN")
}

internal object BeachAccessPolicy {
    // Missing tags are not evidence of public access. Customer-only access
    // is not a day pass; a fee alone does not override a restriction.
    fun classify(access:String,fee:String,conditional:Boolean=false,foot:String=""):BeachAccess {
        val a=access.trim().lowercase(java.util.Locale.ROOT)
        val f=fee.trim().lowercase(java.util.Locale.ROOT)
        val walking=foot.trim().lowercase(java.util.Locale.ROOT)
        if(a in setOf("private","no","customers","permit","members","residents","destination") ||
            walking in setOf("private","no","customers","permit","members","residents","destination"))
            return BeachAccess.PRIVATE
        if(conditional)return BeachAccess.UNKNOWN
        if(a in setOf("yes","public","permissive") || (a.isEmpty() && walking in setOf("yes","permissive","public"))) {
            if(f=="yes")return BeachAccess.PAID
            if(f=="no")return BeachAccess.PUBLIC
        }
        return BeachAccess.UNKNOWN
    }
    // Official Dubai tourism sources confirm these named public beaches.
    // Match ONLY an explicitly named OSM beach polygon in Dubai, never a
    // nearby unnamed stretch of sand or the entirety of a hotel property.
    fun officialPublic(name:String,lat:Double,lon:Double):String? {
        if(lat !in 24.90..25.40 || lon !in 54.90..55.55)return null
        return when(name.trim().lowercase(java.util.Locale.ROOT)) {
            "kite beach","sunset beach","nessnass beach","jumeirah open beach","jumeirah public beach" ->
                "https://www.visitdubai.com/en/explore-dubai/dubai-neighbourhoods/jumeirah"
            "dubai islands beach" -> "https://www.visitdubai.com/en/places-to-visit/dubai-islands-beach"
            else -> null
        }
    }
    fun cell(lat:Double,lon:Double)=
        "${floor(lat/.10).toInt()}_${floor(lon/.10).toInt()}"
    fun bounds(key:String):DoubleArray {
        val parts=key.split("_")
        val lat=parts[0].toInt()*.10
        val lon=parts[1].toInt()*.10
        return doubleArrayOf((lat-.025).coerceAtLeast(-90.0),(lon-.025).coerceAtLeast(-180.0),
            (lat+.125).coerceAtMost(90.0),(lon+.125).coerceAtMost(180.0))
    }

    // Geometry must be an actual closed OSM ring, not a bounding rectangle.
    internal data class XY(val lon:Double,val lat:Double)
    fun joinRings(parts:List<List<XY>>):List<List<XY>>? {
        val remaining=parts.filter{it.size>=2}.toMutableList()
        if(remaining.size!=parts.size)return null
        val output=mutableListOf<List<XY>>()
        while(remaining.isNotEmpty()) {
            val chain=remaining.removeAt(0).toMutableList()
            while(chain.first()!=chain.last()) {
                val i=remaining.indexOfFirst{it.first()==chain.last() || it.last()==chain.last()}
                if(i<0)return null
                val next=remaining.removeAt(i)
                chain.addAll((if(next.first()==chain.last())next else next.reversed()).drop(1))
            }
            if(chain.size<4 || chain.dropLast(1).distinct().size<3)return null
            output.add(chain)
        }
        return output
    }
    fun contains(ring:List<XY>,p:XY):Boolean {
        var inside=false
        var prev=ring.last()
        for(next in ring) {
            if((next.lat>p.lat)!=(prev.lat>p.lat) &&
                p.lon<(prev.lon-next.lon)*(p.lat-next.lat)/(prev.lat-next.lat)+next.lon)inside=!inside
            prev=next
        }
        return inside
    }
}

/**
 * Regional beach geometry cache, independent of the discovery/route stores.
 * All parsing, disk reads and HTTP run on one worker. No map-frame requests.
 * The only request location is a coarse map cell, never the device GPS fix.
 */
internal class BeachAccessStore(context:Context) {
    companion object { const val EMPTY="{\"type\":\"FeatureCollection\",\"features\":[]}" }
    private val prefs=context.applicationContext.getSharedPreferences("terra_beach_access_v3",Context.MODE_PRIVATE)
    private val worker=Executors.newSingleThreadExecutor()
    private val main=Handler(Looper.getMainLooper())
    private var closed=false
    private var running=false
    private var wanted:String?=null
    private var delivered:String?=null
    private val attempted=HashMap<String,Long>()
    private var callback:((String,String)->Unit)?=null
    fun request(lat:Double,lon:Double,receive:(String,String)->Unit) {
        if(closed || !lat.isFinite() || !lon.isFinite())return
        val key=BeachAccessPolicy.cell(lat,lon)
        callback=receive
        wanted=key
        if(running)return
        load(key)
    }
    private fun load(key:String) {
        if(closed || running)return
        val now=System.currentTimeMillis()
        val recentlyAttempted=now-(attempted[key]?:0L)<300000L
        if(recentlyAttempted && delivered==key)return
        // A return to a recently visited cell must still deliver its disk cache.
        val retryAllowed=!recentlyAttempted
        if(retryAllowed)attempted[key]=now
        callback?.invoke(EMPTY,"LOADING")
        running=true
        worker.execute {
            val cached=prefs.getString("cell_"+key,null)
            if(cached!=null)main.post {
                if(!closed && wanted==key) {delivered=key;callback?.invoke(cached,"CACHED · "+count(cached)+" AREAS")}
            }
            val fresh=now-prefs.getLong("at_"+key,0L)<86400000L
            val result=if(!retryAllowed || (fresh && cached!=null))null else runCatching{fetch(key)}.getOrNull()
            if(result!=null) {
                val keys=(prefs.getString("keys","")?:"").split(",").filter{it.isNotBlank() && it!=key}.toMutableList()
                keys.add(key)
                val edit=prefs.edit().putString("cell_"+key,result).putLong("at_"+key,now)
                while(keys.size>12) {
                    val old=keys.removeAt(0)
                    edit.remove("cell_"+old).remove("at_"+old)
                }
                edit.putString("keys",keys.joinToString(",")).apply()
            }
            main.post {
                running=false
                if(closed)return@post
                if(wanted==key && result!=null) {delivered=key;callback?.invoke(result,"OSM · "+count(result)+" AREAS")}
                else if(wanted==key && cached==null) {delivered=key;callback?.invoke(EMPTY,"DATA UNAVAILABLE · RETRY LATER")}
                else if(wanted==key && cached!=null && !fresh) callback?.invoke(cached,"CACHED · UPDATE UNAVAILABLE")
                val next=wanted
                if(next!=null && next!=key)load(next)
            }
        }
    }
    fun close() {closed=true;callback=null;worker.shutdownNow()}

    private fun count(json:String)=runCatching{JSONObject(json).getJSONArray("features").length()}.getOrDefault(0)

    private fun fetch(key:String):String {
        val box=BeachAccessPolicy.bounds(key).joinToString(",")
        val query="[out:json][timeout:22];(way[\"natural\"=\"beach\"]($box);relation[\"natural\"=\"beach\"][\"type\"=\"multipolygon\"]($box);way[\"leisure\"~\"^(resort|beach_resort)$\"][\"name\"]($box);relation[\"leisure\"~\"^(resort|beach_resort)$\"][\"name\"][\"type\"=\"multipolygon\"]($box);way[\"tourism\"=\"hotel\"][!\"building\"][\"name\"]($box);relation[\"tourism\"=\"hotel\"][!\"building\"][\"name\"][\"type\"=\"multipolygon\"]($box););out geom;"
        val data="data="+URLEncoder.encode(query,"UTF-8")
        for((host,post) in listOf(
            "https://overpass.private.coffee/api/interpreter" to false,
            "https://overpass-api.de/api/interpreter" to true,
            "https://overpass.kumi.systems/api/interpreter" to false)) {
            val result=runCatching {
                val conn=URL(if(post)host else "$host?$data").openConnection() as HttpURLConnection
                try {
                    conn.requestMethod=if(post)"POST" else "GET"
                    conn.doOutput=post
                    conn.connectTimeout=8000
                    conn.readTimeout=28000
                    conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=UTF-8")
                    conn.setRequestProperty("User-Agent","TerraUnlocked Beach Access")
                    if(post)conn.outputStream.use{it.write(data.toByteArray(Charsets.UTF_8))}
                    if(conn.responseCode!=200)throw java.io.IOException("Overpass HTTP "+conn.responseCode)
                    val raw=conn.inputStream.bufferedReader(Charsets.UTF_8).use{it.readText()}
                    if(raw.length>8_000_000)throw java.io.IOException("Beach region too large")
                    val json=JSONObject(raw)
                    if(json.optString("remark").isNotBlank())throw java.io.IOException("Incomplete OSM data")
                    decode(json.getJSONArray("elements"))
                } finally {conn.disconnect()}
            }.getOrNull()
            if(result!=null && count(result)>0)return result
        }
        // The documented beach way IDs are a limited fallback for Dubai,
        // using OSM's actual node geometry rather than guessed boundaries.
        val bounds=BeachAccessPolicy.bounds(key)
        val known=listOf(Triple(320162564L,25.08078,55.13210),
            Triple(89659245L,25.14821,55.19428),
            Triple(682854626L,25.17549,55.21681))
        val elements=JSONArray()
        for((id,lat,lon) in known) {
            if(lat !in bounds[0]..bounds[2] || lon !in bounds[1]..bounds[3])continue
            val item=runCatching {fetchKnownWay(id)}.getOrNull()
            if(item!=null)elements.put(item)
        }
        if(elements.length()>0)return decode(elements)
        throw java.io.IOException("Beach geometry unavailable")
    }

    private fun fetchKnownWay(id:Long):JSONObject? {
        val conn=URL("https://api.openstreetmap.org/api/0.6/way/$id/full.json").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout=5000
            conn.readTimeout=9000
            conn.setRequestProperty("User-Agent","TerraUnlocked Beach Access")
            if(conn.responseCode!=200)return null
            val all=JSONObject(conn.inputStream.bufferedReader().use{it.readText()}).getJSONArray("elements")
            val nodes=HashMap<Long,JSONObject>()
            var way:JSONObject?=null
            for(i in 0 until all.length()) {
                val e=all.getJSONObject(i)
                if(e.optString("type")=="node")nodes[e.getLong("id")]=e
                if(e.optString("type")=="way" && e.optLong("id")==id)way=e
            }
            val w=way?:return null
            if(w.optJSONObject("tags")?.optString("natural")!="beach")return null
            val geometry=JSONArray()
            val ids=w.getJSONArray("nodes")
            for(i in 0 until ids.length()) {
                val n=nodes[ids.getLong(i)]?:return null
                geometry.put(JSONObject().put("lat",n.getDouble("lat")).put("lon",n.getDouble("lon")))
            }
            return w.put("geometry",geometry)
        } finally {conn.disconnect()}
    }
    private fun points(a:JSONArray?):List<BeachAccessPolicy.XY>? {
        if(a==null || a.length()>20000)return null
        return (0 until a.length()).map {i->
            val item=a.optJSONObject(i)?:return null
            val lon=item.optDouble("lon");val lat=item.optDouble("lat")
            if(!lon.isFinite() || !lat.isFinite() || lon !in -180.0..180.0 || lat !in -90.0..90.0)return null
            BeachAccessPolicy.XY(lon,lat)
        }
    }
    private fun ringJson(ring:List<BeachAccessPolicy.XY>)=JSONArray().apply {
        ring.forEach{put(JSONArray().put(it.lon).put(it.lat))}
    }
    private fun polygons(e:JSONObject):List<List<List<BeachAccessPolicy.XY>>>? {
        val type=e.optString("type")
            val polygons=mutableListOf<MutableList<List<BeachAccessPolicy.XY>>>()
            if(type=="way") {
                val ring=points(e.optJSONArray("geometry"))?:return null
                if(ring.size<4 || ring.first()!=ring.last())return null
                polygons.add(mutableListOf(ring))
            } else if(type=="relation") {
                val members=e.optJSONArray("members")?:return null
                val outer=mutableListOf<List<BeachAccessPolicy.XY>>()
                val inner=mutableListOf<List<BeachAccessPolicy.XY>>()
                var complete=true
                for(j in 0 until members.length()) {
                    val m=members.optJSONObject(j)?:return null
                    if(m.optString("type")!="way")continue
                    val p=points(m.optJSONArray("geometry"))
                    if(p==null) {complete=false;break}
                    if(m.optString("role")=="inner")inner.add(p)
                    else if(m.optString("role")=="outer" || m.optString("role").isEmpty())outer.add(p)
                    else {complete=false;break}
                }
                if(!complete)return null
                val outs=BeachAccessPolicy.joinRings(outer)?:return null
                val ins=BeachAccessPolicy.joinRings(inner)?:return null
                if(outs.isEmpty())return null
                outs.forEach{polygons.add(mutableListOf(it))}
                for(hole in ins) {
                    val owner=polygons.firstOrNull{BeachAccessPolicy.contains(it.first(),hole.first())}
                    if(owner==null) {complete=false;break}
                    owner.add(hole)
                }
                if(!complete)return null
            } else return null

        return polygons
    }
    private fun geometryJson(polygons:List<List<List<BeachAccessPolicy.XY>>>)=
        JSONObject().put("type","MultiPolygon").put("coordinates",JSONArray().apply {
            polygons.forEach{poly->put(JSONArray().apply{poly.forEach{put(ringJson(it))}})}
        })

    private fun decode(elements:JSONArray):String {
        val features=JSONArray()
        val resorts=mutableListOf<Triple<HotelBeachCatalog.Site,List<List<List<BeachAccessPolicy.XY>>>,String>>()
        for(i in 0 until elements.length().coerceAtMost(1500)) {
            val e=elements.optJSONObject(i)?:continue
            val tags=e.optJSONObject("tags")?:continue
            if(tags.has("building") || tags.optString("natural")=="beach")continue
            if(tags.optString("leisure") !in setOf("resort","beach_resort") && tags.optString("tourism")!="hotel")continue
            val polygons=polygons(e)?:continue
            val first=polygons.firstOrNull()?.firstOrNull()?.firstOrNull()?:continue
            val site=HotelBeachCatalog.match(tags.optString("name:en",tags.optString("name")),first.lat,first.lon)?:continue
            resorts.add(Triple(site,polygons,"https://www.openstreetmap.org/"+e.optString("type")+"/"+e.optLong("id")))
        }
        for(i in 0 until elements.length().coerceAtMost(1500)) {
            val e=elements.optJSONObject(i)?:continue
            val tags=e.optJSONObject("tags")?:continue
            if(tags.optString("natural")!="beach")continue
            val type=e.optString("type")
            val id=e.optLong("id")
            if(id<=0)continue
            val polygons=polygons(e)?:continue
            val conditional=tags.has("access:conditional") || tags.has("foot:conditional") || tags.has("fee:conditional")
            var access=BeachAccessPolicy.classify(tags.optString("access"),tags.optString("fee"),conditional,tags.optString("foot"))
            val name=tags.optString("name:en",tags.optString("name"))
            val first=polygons.first().first().first()
            val evidence=if(access==BeachAccess.UNKNOWN && !conditional &&
                tags.optString("access") in setOf("","yes","public","permissive") &&
                tags.optString("foot") in setOf("","yes","public","permissive") &&
                tags.optString("fee") in setOf("","no")) BeachAccessPolicy.officialPublic(name,first.lat,first.lon) else null
            if(evidence!=null)access=BeachAccess.PUBLIC
            val geometry=geometryJson(polygons)
            features.put(JSONObject().put("type","Feature").put("id","${type}_$id")
                .put("geometry",geometry).put("properties",JSONObject()
                    .put("access_status",access.name).put("name",name)
                    .put("evidence",evidence ?: "OSM access/fee tags")
                    .put("source","https://www.openstreetmap.org/$type/$id")))
            // Never override an explicit access or fee tag or official public status.
            if(access==BeachAccess.UNKNOWN && !conditional &&
                tags.optString("access").isBlank() && tags.optString("foot").isBlank() && tags.optString("fee").isBlank()) {
                for((site,grounds,source) in resorts) {
                    val overlap=polygons.flatMap{b->grounds.flatMap{g->HotelBeachGeometry.intersection(b,g)}}
                    if(overlap.isEmpty())continue
                    features.put(JSONObject().put("type","Feature").put("id","overlap_"+site.id+"_"+type+"_"+id)
                        .put("geometry",geometryJson(overlap)).put("properties",JSONObject()
                            .put("hotel_overlap",site.access.name).put("name",site.name)
                            .put("confidence","MAPPED_OVERLAP_NOT_ACCESS_BOUNDARY")
                            .put("source",source).put("beach_source","https://www.openstreetmap.org/$type/$id")
                            .put("evidence",site.evidence)))
                }
            }
        }
        return JSONObject().put("type","FeatureCollection").put("features",features).toString()
    }
}
