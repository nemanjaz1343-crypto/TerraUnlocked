package com.terraunlocked

import android.content.Context

data class ReconObjective(val id:String,val name:String,val category:String,val latitude:Double,val longitude:Double,val brief:String,val source:String,
    val beachAccess:String?,val amenities:Set<String>) {
    // The signed upgrade companion also runs against v0.5.31. Keep the
    // original JVM constructor instead of compiling seven-argument calls
    // into Kotlin's new synthetic default-argument constructor.
    constructor(id:String,name:String,category:String,latitude:Double,longitude:Double,brief:String,source:String):
        this(id,name,category,latitude,longitude,brief,source,null,emptySet())
    constructor(id:String,name:String,category:String,latitude:Double,longitude:Double,brief:String,source:String,beachAccess:String?):
        this(id,name,category,latitude,longitude,brief,source,beachAccess,emptySet())
}

object ReconObjectives {
    // Curated Dubai destinations. Coordinates locate the destination area;
    // users should verify entrances and accessibility before travelling.
    val all=listOf(
        ReconObjective("alserkal","Alserkal Avenue","ART",25.1415,55.2265,"Creative district: galleries, architecture, design and cinema.","https://www.visitdubai.com/en/places-to-visit/alserkal-avenue"),
        ReconObjective("fahidi","Al Fahidi Historical Neighbourhood","HERITAGE",25.2637,55.2972,"Wind towers, historic lanes and the old Dubai Creek neighbourhood.","https://www.visitdubai.com/en/places-to-visit/al-fahidi-historical-neighbourhood"),
        ReconObjective("rasalkhor","Ras Al Khor Wildlife Sanctuary","NATURE",25.1954,55.3555,"Wildlife habitat and birdwatching hides overlooking the wetlands.","https://www.visitdubai.com/en/explore-dubai"),
        ReconObjective("future","Museum of the Future","ARCH",25.21911,55.28180,"Distinctive contemporary architectural landmark on Sheikh Zayed Road.","https://www.visitdubai.com/articles/unique-things-to-do-in-dubai"),
        ReconObjective("frame","Dubai Frame","ARCH",25.2355,55.3004,"Frame-shaped architecture and panoramic views by Zabeel Park.","https://www.visitdubai.com/articles/unique-things-to-do-in-dubai"),
        ReconObjective("jumeirahmosque","Jumeirah Mosque","HERITAGE",25.2335,55.2651,"Cultural landmark with guided visitor experiences.","https://artsandculture.google.com/story/ugWBALMS6kwZvg"),
        ReconObjective("alsafalibrary","Al Safa Art & Design Library","ART",25.1768,55.2295,"Explore a design-focused public library and its architecture.","https://www.dubai.ae/web/dubai.ae/living/sports-culture/culture-arts"),
        ReconObjective("etihad","Etihad Museum","HERITAGE",25.2291,55.2650,"Museum documenting the UAE's foundation and architectural context.","https://www.dubai.ae/web/dubai.ae/living/sports-culture/culture-arts"),
        ReconObjective("alwasl","Al Wasl Plaza","ARCH",24.9617,55.1511,"Large immersive dome and public architecture at Expo City.","https://www.visitdubai.com/articles/unique-things-to-do-in-dubai"),
        ReconObjective("marinawalk","Dubai Marina Walk","NATURE",25.0803,55.1417,"Waterside promenade, public art and marina skyline.","https://www.visitdubai.com/en/places-to-visit/dubai-marina"),
        ReconObjective("marinamall","Dubai Marina Mall","ARCH",25.07665,55.14021,"Retail complex beside the marina waterfront.","https://www.dubaimarinamall.com/"),
        ReconObjective("pier7","Pier 7","ARCH",25.07623,55.13883,"Circular waterfront tower with restaurants overlooking the marina.","https://www.visitdubai.com/en/places-to-visit/dubai-marina"),
        ReconObjective("jbrwalk","The Walk at JBR","HERITAGE",25.0787,55.1343,"Walkable coastal district with outdoor cafes and public space.","https://www.visitdubai.com/en/places-to-visit/the-walk-at-jbr"),
        ReconObjective("bluewaters","Bluewaters Island","ARCH",25.0808,55.1230,"Pedestrian island with views of Ain Dubai and the coast.","https://www.visitdubai.com/en/places-to-visit/bluewaters-island"),
        ReconObjective("marinabeach","Marina Beach / JBR","NATURE",25.0778,55.1301,"Public beach and coastal walk next to JBR.","https://www.visitdubai.com/en/places-to-visit/jumeirah-beach-residence"),
        ReconObjective("skydive","Skydive Dubai Drop Zone","ARCH",25.0901,55.1367,"Airfield peninsula with views over Dubai Marina and the Palm.","https://www.skydivedubai.ae/"),
        ReconObjective("jltpark","Jumeirah Lakes Towers Park","NATURE",25.07486672,55.1460069,"Lakeside paths and open lawns near Cluster Q.","https://www.openstreetmap.org/way/177431206"),
        ReconObjective("almas","Almas Tower","ARCH",25.0690127,55.1411068,"Distinctive lakefront tower in Jumeirah Lakes Towers.","https://www.visitdubai.com/en/places-to-visit/jumeirah-lakes-towers"),
        ReconObjective("palmgateway","Palm Jumeirah Gateway","ARCH",25.1003,55.1545,"Gateway to Palm Jumeirah and monorail interchange.","https://www.visitdubai.com/en/places-to-visit/palm-jumeirah"),
        ReconObjective("cayantower","Cayan Tower","ARCH",25.08685,55.14517,"Twisting architectural landmark; admire from the public marina promenade.","https://www.openstreetmap.org/way/195527255"),
        ReconObjective("aindubai","Ain Dubai","ARCH",25.08005,55.12379,"Giant observation wheel on Bluewaters Island.","https://www.openstreetmap.org/way/1047288986"),
        ReconObjective("dubaiopera","Dubai Opera","ART",25.19567,55.27198,"Dhow-inspired performance venue in Downtown Dubai.","https://www.openstreetmap.org/way/475848632"),
        ReconObjective("cinemaakil","Cinema Akil","ART",25.1414,55.2264,"Independent cinema in Alserkal's cultural district.","https://artsandculture.google.com/story/ugWBALMS6kwZvg")
    )
}
class ObjectiveStore(private val context:Context) {
    private val prefs=context.getSharedPreferences("terra_objectives_v1",Context.MODE_PRIVATE)
    var enabled:Boolean
        get()=prefs.getBoolean("enabled",false)
        set(v){prefs.edit().putBoolean("enabled",v).apply()}
    var active:String?
        get()=prefs.getString("active",null)
        set(v){prefs.edit().putString("active",v).apply()}
    // A user can hide a catalogue item locally without altering the catalogue.
    private var removed=prefs.getStringSet("removed_catalog",emptySet()).orEmpty().toSet()
    fun hasRemoved()=removed.isNotEmpty()
    fun removeLocal(id:String):Boolean {
        if(id.startsWith("saved_"))return deleteCustom(id)
        removed=removed+id
        prefs.edit().putStringSet("removed_catalog",removed).apply()
        if(active==id)active=null
        return true
    }
    fun restoreRemoved(){
        removed=emptySet()
        prefs.edit().remove("removed_catalog").apply()
    }
    fun isHidden(id:String)=id in removed || id.startsWith("saved_") && prefs.getBoolean("hidden_"+id,false)
    fun hide(id:String,hidden:Boolean=true){
        if(!hidden && id in removed) {
            removed=removed-id
            prefs.edit().putStringSet("removed_catalog",removed).apply()
        }
        if(hidden && !id.startsWith("saved_"))return
        prefs.edit().putBoolean("hidden_"+id,hidden).apply()
    }
    fun restorePublicDestinations() {
        val keys=prefs.all.keys.filter{it.startsWith("hidden_") && !it.startsWith("hidden_saved_")}
        if(keys.isEmpty())return
        val edit=prefs.edit()
        keys.forEach{edit.remove(it)}
        edit.apply()
    }
    fun completed(id:String)=prefs.getBoolean("done_"+id,false)
    fun complete(id:String){prefs.edit().putBoolean("done_"+id,true).apply()}
    // Map draw reads SAVED places many times per second. Parse the JSON only
    // when it actually changes (including after an import or pin move).
    private var lastCustomRaw:String?=null
    private var lastCustomList:List<ReconObjective> = emptyList()
    fun customPlaces():List<ReconObjective> {
        val raw=prefs.getString("custom_places","[]")?:"[]"
        if(raw==lastCustomRaw)return lastCustomList
        val places=JsonSalvage.decode(raw) {j->
            ReconObjective(j.getString("id"),j.getString("name"),"SAVED",
                j.getDouble("lat"),j.getDouble("lon"),
                j.optString("brief","Want to visit"),"")
        }.first
        lastCustomRaw=raw
        lastCustomList=places
        return places
    }
    /** Null when unreadable records could not be preserved before rewriting. */
    private fun editablePlaces():org.json.JSONArray? {
        val raw=prefs.getString("custom_places","[]")?:"[]"
        val result=JsonSalvage.read(raw)
        if(result.damaged && !DamagedData.keep(context,"places",raw))return null
        val array=org.json.JSONArray()
        result.objects.forEach{array.put(it)}
        return array
    }
    fun addPlace(name:String,lat:Double,lon:Double,address:String):ReconObjective {
        require(GpsDisplayPolicy.validCoordinate(lat,lon)) {PublicExplorationPolicy.UNAVAILABLE}
        require(name.isNotBlank())
        val item=ReconObjective("saved_"+System.currentTimeMillis(),name,"SAVED",lat,lon,address,"")
        val arr=checkNotNull(editablePlaces()) {"Saved places could not be preserved"}
        arr.put(org.json.JSONObject().put("id",item.id).put("name",name).put("lat",item.latitude).put("lon",item.longitude).put("brief",address))
        prefs.edit().putString("custom_places",arr.toString()).apply()
        return item
    }
    fun enrich(pin:ReconObjective,place:ReconObjective,autoName:Boolean):ReconObjective? {
        val arr=editablePlaces() ?: return null
        for(i in 0 until arr.length()) {
            val item=arr.getJSONObject(i)
            if(item.optString("id")!=pin.id)continue
            if(item.optDouble("lat")!=pin.latitude || item.optDouble("lon")!=pin.longitude)return null
            if(autoName && item.optString("name")==pin.name)item.put("name",place.name)
            item.put("brief",place.brief)
            prefs.edit().putString("custom_places",arr.toString()).apply()
            return pin.copy(name=item.getString("name"),brief=place.brief)
        }
        return null
    }
    fun moveCustom(id:String,lat:Double,lon:Double):Boolean {
        if(!GpsDisplayPolicy.validCoordinate(lat,lon))return false
        val arr=editablePlaces() ?: return false
        for(i in 0 until arr.length()){
            val item=arr.getJSONObject(i)
            if(item.optString("id")==id){
                item.put("lat",lat);item.put("lon",lon)
                item.put("brief","Saved from map")
                prefs.edit().putString("custom_places",arr.toString()).apply()
                return true
            }
        }
        return false
    }
    /** Only personal entries are physically deleted. */
    fun deleteCustom(id:String):Boolean {
        if(!id.startsWith("saved_"))return false
        val source=editablePlaces() ?: return false
        val remaining=org.json.JSONArray()
        var found=false
        for(i in 0 until source.length()) {
            val entry=source.optJSONObject(i) ?: continue
            if(entry.optString("id")==id) found=true else remaining.put(entry)
        }
        if(!found)return false
        val edit=prefs.edit()
            .putString("custom_places",remaining.toString())
            .remove("done_"+id)
            .remove("hidden_"+id)
        if(active==id)edit.remove("active")
        edit.apply()
        return true
    }
    fun resetHiding(){ReconObjectives.all.forEach{hide(it.id,false)}}
}
