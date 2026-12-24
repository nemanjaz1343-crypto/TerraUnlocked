package com.terraunlocked

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.floor

internal data class GlobalObjectiveItem(val objective:ReconObjective,val tier:Int)
internal data class GlobalObjectiveCell(
    val key:String,val updated:Long,val items:List<GlobalObjectiveItem>
)

/**
 * Small, zoom-keyed regional OSM cache. Each request covers one nearby cell,
 * NEVER the whole earth. User-created and original Dubai objectives remain in
 * ObjectiveStore, completely independent from these temporary OSM entries.
 *
 * Public Overpass calls must run on a worker, never from MapView.draw().
 */
internal object PinEvictionPolicy {
    const val LIMIT=160
    /** Oldest unprotected pins beyond the limit; protected ids never count. */
    fun evict(ids:List<String>,protected:Set<String>,limit:Int=LIMIT):List<String> {
        val open=ids.filter{it !in protected}
        return open.take((open.size-limit).coerceAtLeast(0))
    }
}

internal class GlobalObjectiveStore(context:Context) {
    companion object {
        private val repaired=java.util.concurrent.atomic.AtomicBoolean()
        /** True exactly once per process. */
        fun claimRepair()=repaired.compareAndSet(false,true)
    }
    private val app=context.applicationContext
    private val prefs=context.applicationContext.getSharedPreferences(
        "terra_global_objectives_v1",Context.MODE_PRIVATE)
    private val cells=LinkedHashMap<String,GlobalObjectiveCell>()
    private val pinned=LinkedHashMap<String,GlobalObjectiveItem>()

    init {
        if(!prefs.contains("food_schema_at"))prefs.edit()
            .putLong("food_schema_at",System.currentTimeMillis()).apply()
        runCatching {
            val data=JSONArray(prefs.getString("cells","[]"))
            for(i in 0 until data.length().coerceAtMost(64)) {
                val j=data.optJSONObject(i)?:continue
                val key=j.optString("key")
                val items=decode(j.optJSONArray("items")).filter{ExplorationFocus.suggest(it.objective)}
                if(key.matches(Regex("^(food_)?[2-5]_-?[0-9]+_-?[0-9]+$")) &&
                    (prefs.getInt("dining_schema",0)==2 || !key.startsWith("food_")))
                    cells[key]=GlobalObjectiveCell(key,if(prefs.getInt("public_evidence_schema",0)==4 && (prefs.getInt("green_schema",0)==1 || key.startsWith("food_")))j.optLong("at") else 0L,items)
            }
            val pins=JSONArray(prefs.getString("pinned","[]"))
            decode(pins,Int.MAX_VALUE).forEach{pinned[it.objective.id]=it}
            prefs.edit().putInt("dining_schema",2).putInt("green_schema",1).putInt("public_evidence_schema",4).apply()
        }
    }

    private fun decode(array:JSONArray?,limit:Int=360):List<GlobalObjectiveItem> {
        if(array==null)return emptyList()
        val out=ArrayList<GlobalObjectiveItem>()
        for(i in 0 until array.length().coerceAtMost(limit)) {
            val j=array.optJSONObject(i)?:continue
            val id=j.optString("id")
            val cloud=id.startsWith("cloud_") && CloudCatalogCodec.idPattern.matches(id.removePrefix("cloud_"))
            if(!id.startsWith("osm_") && !id.startsWith("world_") && !cloud)continue
            val name=j.optString("name").take(100)
            val lat=j.optDouble("lat",Double.NaN)
            val lon=j.optDouble("lon",Double.NaN)
            if(name.isBlank() || !lat.isFinite() || !lon.isFinite() ||
                lat !in -90.0..90.0 || lon !in -180.0..180.0)continue
            val tier=j.optInt("tier",5).coerceIn(1,5)
            val category=j.optString("category","ARCH")
            if(category !in setOf("ARCH","HERITAGE","NATURE","ART","SPORT","POI") &&
                !FoodPricePolicy.isFood(category))continue
            val source=if(id.startsWith("osm_")) {
                val parts=id.removePrefix("osm_").split("_")
                if(parts.size!=2||parts[0] !in listOf("node","way","relation") ||
                    parts[1].toLongOrNull()==null)continue
                "https://www.openstreetmap.org/${parts[0]}/${parts[1]}"
            }else if(cloud) {
                val raw=j.optString("source")
                val url=runCatching{URL(raw)}.getOrNull()
                if(url==null || url.protocol!="https" || url.host.isBlank() || url.userInfo!=null)continue
                raw
            }else ""
            out.add(GlobalObjectiveItem(ReconObjective(id,name,category,
                lat,lon,j.optString("brief","Mapped landmark").take(180),
                source,j.optString("beach_access").takeIf{it.isNotBlank()},
                (j.optJSONArray("amenities")?:JSONArray()).let{a->(0 until a.length()).mapNotNull{a.optString(it).takeIf(String::isNotBlank)}.toSet()}),tier))
        }
        return out
    }

    private fun encode(list:List<GlobalObjectiveItem>):JSONArray=JSONArray().also{arr->
        list.forEach{item->
            val o=item.objective
            arr.put(JSONObject().put("id",o.id).put("name",o.name)
                .put("lat",o.latitude).put("lon",o.longitude)
                .put("category",o.category).put("brief",o.brief)
                .put("tier",item.tier).put("source",o.source).put("beach_access",o.beachAccess.orEmpty())
                .put("amenities",JSONArray(o.amenities.toList())))
        }
    }

    private val cellWriteLock=Any()
    private fun persistPins(durable:Boolean=false) {
        val edit=prefs.edit().putString("pinned",encode(pinned.values.toList()).toString())
        if(durable)check(edit.commit()) {"Global objective pins could not be saved"}
        else edit.apply()
    }
    private fun persistCells(snapshot:List<GlobalObjectiveCell>) {
        val arr=JSONArray()
        snapshot.forEach{cell->
            arr.put(JSONObject().put("key",cell.key).put("at",cell.updated)
                .put("items",encode(cell.items)))
        }
        prefs.edit().putString("cells",arr.toString()).apply()
    }

    @Synchronized fun exportPinned():String=encode(pinned.values.toList()).toString()
    @Synchronized fun savedObjectives():List<ReconObjective> =
        pinned.values.map{it.objective}
    @Synchronized fun savedForZoom(zoom:Double):List<ReconObjective> =
        pinned.values.filter{it.tier<=GlobalObjectivePolicy.visibleTier(zoom)}
            .map{it.objective}
    /** [keep] protects ids whose completion or plan is restored right after. */
    @Synchronized fun importPinned(raw:String,keep:Set<String> = emptySet(),replace:Boolean=false) {
        val valid=decode(JSONArray(raw),Int.MAX_VALUE)
        // A rollback restores the previous list exactly; an import adds to it.
        if(replace)pinned.clear()
        valid.forEach{pinned[it.objective.id]=it}
        if(!replace)trim(keep)
        persistPins(durable=true)
    }

    /**
     * Completed places evicted by older releases: restore only from cached map
     * cells or from the check-in photo note. Returns the number restored.
     */
    @Synchronized fun restoreCompletedPins(notes:List<FieldNote>):Int {
        val done=app.getSharedPreferences("terra_objectives_v1",Context.MODE_PRIVATE).all
            .filter{it.key.startsWith("done_osm_") && it.value==true}
            .map{it.key.removePrefix("done_")}
        var restored=0
        for(id in done) {
            if(id in pinned)continue
            val item=cells.values.asSequence().flatMap{it.items.asSequence()}
                .firstOrNull{it.objective.id==id}
                ?: ObjectivePhotoPolicy.restoredObjective(id,notes)?.let{GlobalObjectiveItem(it,3)}
                ?: continue
            pinned[id]=item
            restored++
        }
        if(restored>0)persistPins()
        return restored
    }

    private fun protectedIds():Set<String> {
        val objectives=app.getSharedPreferences("terra_objectives_v1",Context.MODE_PRIVATE)
        val result=pinned.keys.filterTo(HashSet()){objectives.getBoolean("done_"+it,false)}
        objectives.getString("active",null)?.let{result.add(it)}
        result.addAll(JourneyStore(app).ids())
        return result
    }

    @Synchronized fun remember(objective:ReconObjective) {
        val cloud=objective.id.startsWith("cloud_") &&
            CloudCatalogCodec.idPattern.matches(objective.id.removePrefix("cloud_"))
        if((!objective.id.startsWith("osm_") && !cloud) || !PublicExplorationPolicy.allowed(objective))return
        if(pinned[objective.id]?.objective==objective)return
        val matched=cells.values.asSequence().flatMap{it.items.asSequence()}
            .firstOrNull{it.objective.id==objective.id}
        pinned[objective.id]=matched?:GlobalObjectiveItem(objective,3)
        trim()
        persistPins()
    }

    private fun trim(keep:Set<String> = emptySet()) {
        for(food in listOf(false,true)) {
            val keys=cells.keys.filter{it.startsWith("food_")==food}
            keys.take((keys.size-32).coerceAtLeast(0)).forEach{cells.remove(it)}
        }
        if(pinned.size>PinEvictionPolicy.LIMIT)
            PinEvictionPolicy.evict(pinned.keys.toList(),protectedIds()+keep).forEach{pinned.remove(it)}
    }

    /** Cached + pinned map facts only; no network, safe for the UI thread. */
    @Synchronized fun nearby(lat:Double,lon:Double,zoom:Double):List<ReconObjective> {
        val tier=GlobalObjectivePolicy.visibleTier(zoom)
        val range=GlobalObjectivePolicy.nearbyRadiusMetres(zoom)
        val seed=GlobalWorldLandmarks.visible(zoom).filter{
            GlobalObjectivePolicy.distanceMetres(lat,lon,
                it.latitude,it.longitude)<range
        }
        val collected=ArrayList<GlobalObjectiveItem>()
        for(cell in cells.values.sortedByDescending{it.updated})for(item in cell.items) {
            val o=item.objective
            if(item.tier>tier)continue
            if(GlobalObjectivePolicy.distanceMetres(lat,lon,
                    o.latitude,o.longitude)<range)
                collected.add(item)
        }
        for(item in pinned.values)if(item.tier<=tier) {
            val o=item.objective
            if(ExplorationFocus.suggest(o) && GlobalObjectivePolicy.distanceMetres(lat,lon,
                    o.latitude,o.longitude)<range)collected.add(item)
        }
        val distinct=GlobalObjectivePolicy.distinct(seed,
            collected.sortedWith(compareBy<GlobalObjectiveItem>{it.tier}
                .thenBy{it.objective.name}).map{it.objective})
        return (seed+distinct).take(300)
    }

    @Synchronized fun needsFetch(lat:Double,lon:Double,zoom:Double,now:Long,
        foodOnly:Boolean=false):Boolean {
        if(GlobalObjectivePolicy.fetchBand(zoom)==0)return false
        val key=(if(foodOnly)"food_" else "")+GlobalObjectivePolicy.cellKey(lat,lon,zoom)
        val previous=cells[key]?:return true
        val ttl=if(foodOnly && previous.items.isEmpty())5L*60000L else 6L*60L*60L*1000L
        return now-previous.updated>ttl
    }

    /**
     * Call ONLY from a dedicated background executor. One cell and at most
     * 240 named objects per request, with strict timeouts and fallback host.
     */
    fun fetchCell(lat:Double,lon:Double,zoom:Double,foodOnly:Boolean=false):List<GlobalObjectiveItem> {
        val band=GlobalObjectivePolicy.fetchBand(zoom)
        if(band==0)return emptyList()
        val size=GlobalObjectivePolicy.cellSize(zoom)
        val south=(floor(lat/size)*size-.004).coerceAtLeast(-89.9)
        val west=(floor(lon/size)*size-.004).coerceAtLeast(-179.9)
        val north=(south+size+.008).coerceAtMost(89.9)
        val east=(west+size+.008).coerceAtMost(179.9)
        val box="${south},${west},${north},${east}"
        val highlights="""nwr["tourism"~"^(aquarium|museum)$"]["name"]($box);
            nwr["amenity"~"^(aquarium|museum|theatre|arts_centre|planetarium)$"]["name"]($box);
            nwr["leisure"~"^(water_park|escape_game)$"]["name"]($box);
            nwr["sport"~"^(climbing|scuba_diving|surfing|kayaking)$"]["name"]($box);
            nwr["building"~"^(museum|skyscraper)$"]["name"]($box);
            way["building"]["architect"]["name"]($box);
            way["building"]["building:architecture"]["name"]($box);
            way["building"]["architecture"]["name"]($box);
            way["building"]["heritage"]["name"]($box);
            way["building"]["height"]["name"]($box)(if:number(t["height"])>=150);"""
        val query=if(foodOnly)"""[out:json][timeout:20];(
            nwr["amenity"~"^(restaurant|fast_food|cafe|food_court)$"]["name"]($box);
        );out center 220;""".trimIndent() else when(band) {
            2->"""[out:json][timeout:22];(
                $highlights
                nwr["tourism"~"^(attraction|gallery|zoo|theme_park)$"]["name"]($box);
                nwr["historic"~"^(castle|monument|archaeological_site|fort)$"]["name"]($box);
                nwr["natural"~"^(peak|waterfall)$"]["name"]($box);
            );out center 240;""".trimIndent()
            3->"""[out:json][timeout:22];(
                $highlights
                nwr["tourism"~"^(attraction|gallery|viewpoint|camp_site|caravan_site)$"]["name"]($box);
                nwr["historic"]["name"]($box);
                nwr["natural"~"^(peak|waterfall|cave_entrance)$"]["name"]($box);
                nwr["leisure"~"^(nature_reserve|park|garden)$"]["name"]($box);
            );out center 240;""".trimIndent()
            else->"""[out:json][timeout:22];(
                $highlights
                nwr["tourism"~"^(attraction|gallery|viewpoint|camp_site|picnic_site|theme_park|zoo|artwork)$"]["name"]($box);
                nwr["historic"]["name"]($box);
                nwr["natural"~"^(peak|waterfall|cave_entrance|beach)$"]["name"]($box);
                nwr["leisure"~"^(nature_reserve|park|garden|sports_centre|stadium)$"]["name"]($box);
                nwr["amenity"="cinema"]["name"]($box);
                ${if(band==5)"""nwr["leisure"~"^(fitness_centre|swimming_pool|pitch)$"]["name"]($box);
                nwr["sport"~"^(swimming|tennis|basketball|football|soccer|fitness|padel|volleyball)$"]["name"]($box);""" else ""}
             );out center 260;""".trimIndent()
        }
        val payload="data="+URLEncoder.encode(query,"UTF-8")
        var body:String?=null
        var last:Throwable?=null
        for(host in listOf("https://overpass.private.coffee/api/interpreter",
            "https://overpass-api.de/api/interpreter")) {
            try {
                val conn=TerraNetwork.open(URL(host))
                try {
                    conn.requestMethod="POST"
                    conn.doOutput=true
                    conn.connectTimeout=8000
                    conn.readTimeout=26000
                    conn.setRequestProperty("Content-Type",
                        "application/x-www-form-urlencoded; charset=UTF-8")
                    conn.setRequestProperty("User-Agent","TerraUnlocked Global Objectives")
                    conn.outputStream.use{it.write(payload.toByteArray(Charsets.UTF_8))}
                    if(conn.responseCode!=200)
                        throw java.io.IOException("Overpass ${conn.responseCode}")
                    val candidate=conn.inputStream.bufferedReader(Charsets.UTF_8).use{
                        it.readText()
                    }
                    val parsed=JSONObject(candidate)
                    if(parsed.optString("remark").isNotBlank() ||
                        parsed.optJSONArray("elements")==null)
                        throw java.io.IOException("Incomplete OSM response")
                    body=candidate
                } finally {conn.disconnect()}
                break
            } catch(error:Exception){
                last=error
                if(foodOnly)try{
                    val fallback=TerraNetwork.open(URL(host+"?"+payload))
                    try{
                        fallback.connectTimeout=7000;fallback.readTimeout=24000
                        fallback.setRequestProperty("User-Agent","TerraUnlocked Global Objectives")
                        if(fallback.responseCode!=200)throw java.io.IOException("Overpass HTTP "+fallback.responseCode)
                        val candidate=fallback.inputStream.bufferedReader(Charsets.UTF_8).use{it.readText()}
                        val parsed=JSONObject(candidate)
                        if(parsed.optString("remark").isNotBlank() || parsed.optJSONArray("elements")==null)
                            throw java.io.IOException("Incomplete OSM response")
                        body=candidate
                    }finally{fallback.disconnect()}
                    break
                }catch(other:Exception){last=other}
            }
        }
        val response=body?:throw java.io.IOException("OSM objectives unavailable",last)
        val parsed=JSONObject(response)
        if(parsed.optString("remark").isNotBlank())
            throw java.io.IOException("Incomplete OpenStreetMap response")
        val elements=parsed.getJSONArray("elements")
        val found=ArrayList<GlobalObjectiveItem>()
        for(i in 0 until elements.length().coerceAtMost(360)) {
            val item=elements.optJSONObject(i)?:continue
            val tags=item.optJSONObject("tags")?:continue
            val type=item.optString("type")
            val osmId=item.optLong("id",0L)
            if(type !in listOf("node","way","relation") || osmId<=0L)continue
            val metadata=PlaceActivities.tags(tags)
            val green=PlaceActivities.isGreen(metadata)
            val named=tags.optString("name:en").ifBlank{tags.optString("name")}.trim().take(80)
            if(!foodOnly && !ExplorationFocus.mapped(metadata,named))continue
            val name=named
            if(name.isBlank())continue
            val center=item.optJSONObject("center")
            val y=if(item.has("lat"))item.optDouble("lat",Double.NaN)
                else center?.optDouble("lat",Double.NaN)?:Double.NaN
            val x=if(item.has("lon"))item.optDouble("lon",Double.NaN)
                else center?.optDouble("lon",Double.NaN)?:Double.NaN
            if(!x.isFinite() || !y.isFinite() ||
                x !in -180.0..180.0 || y !in -90.0..90.0)continue
            val labels=mutableMapOf<String,String>()
            for(key in listOf("historic","heritage","heritage:operator","tourism",
                "sport","building","height","architect","building:architecture","architecture","natural","leisure","wikidata","wikipedia","amenity","price:range","price")) {
                val value=tags.optString(key)
                if(value.isNotBlank())labels[key]=value
            }
            val tier=GlobalObjectivePolicy.tier(labels)
            val category=if(green)"NATURE" else GlobalObjectivePolicy.category(labels)
            if(foodOnly && !FoodPricePolicy.isFood(category))continue
            val id=GlobalObjectivePolicy.stableId(type,osmId)
            val baseBrief="OpenStreetMap • "+(tags.optString("amenity")
                .ifBlank{tags.optString("historic")}
                .ifBlank{tags.optString("tourism")}
                .ifBlank{tags.optString("natural")}
                .ifBlank{tags.optString("leisure")}
                .ifBlank{tags.optString("landuse")}
                .ifBlank{tags.optString("sport")}
                .ifBlank{"Mapped destination"}).take(65)
            val brief=if(tags.has("building") && !foodOnly)
                BuildingNameResolver.details(metadata,baseBrief) else baseBrief
            val access=if(tags.optString("natural")=="beach") {
                val conditional=tags.has("access:conditional")||tags.has("foot:conditional")||tags.has("fee:conditional")
                val status=BeachAccessPolicy.classify(tags.optString("access"),tags.optString("fee"),conditional,tags.optString("foot"))
                if(status==BeachAccess.UNKNOWN && !conditional && tags.optString("access") in setOf("","yes","public","permissive") &&
                    tags.optString("foot") in setOf("","yes","public","permissive") && tags.optString("fee") in setOf("","no") &&
                    BeachAccessPolicy.officialPublic(name,y,x)!=null)BeachAccess.PUBLIC.name else status.name
            }else null
            val objective=ReconObjective(id,name,category,y,x,brief,
                "https://www.openstreetmap.org/${type}/${osmId}",access,PlaceActivities.fromTags(metadata))
            if(foodOnly || ExplorationFocus.suggest(objective))found.add(GlobalObjectiveItem(objective,tier))
        }
        return found.distinctBy{it.objective.id}
    }

    /** Commit a region independently so old cached regions survive failures. */
    fun put(lat:Double,lon:Double,zoom:Double,items:List<GlobalObjectiveItem>,
        foodOnly:Boolean=false) = synchronized(cellWriteLock) {
        val snapshot=synchronized(this) {
            val key=(if(foodOnly)"food_" else "")+GlobalObjectivePolicy.cellKey(lat,lon,zoom)
            cells.remove(key)
            cells[key]=GlobalObjectiveCell(key,System.currentTimeMillis(),items.take(360))
            trim()
            cells.values.toList()
        }
        // Large regional-cache encoding runs on the worker without holding
        // the monitor used by visible map lookups and destination selection.
        persistCells(snapshot)
    }
}
