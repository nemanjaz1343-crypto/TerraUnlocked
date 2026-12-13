package com.terraunlocked

import java.util.Locale

/**
 * Conservative release policy. A public map listing is not a legal
 * boundary or a government authorization. No restricted-site catalogue, no
 * sensitive polygons, no boundary probing, no client override.
 * Public civilian map records may be admitted from positive source metadata.
 */
internal object PublicExplorationPolicy {
    const val UNAVAILABLE="LOCATION NOT AVAILABLE FOR EXPLORATION"
    private val visitorIds=setOf(
        "alserkal","fahidi","frame","jumeirahmosque","alwasl","marinawalk",
        "marinamall","pier7","jbrwalk","bluewaters","marinabeach","jltpark",
        "almas","palmgateway","cayantower","aindubai","dubaiopera","cinemaakil",
        "world_eiffel","world_liberty","world_sydney_opera","world_taj",
        "world_machu","world_giza","world_colosseum","world_petra","world_chichen",
        "world_redeemer","world_angkor","world_sagrada","world_louvre",
        "world_pisa","world_acropolis","world_central_park","world_burj_khalifa",
        "world_gardens_bay","world_van_gogh_museum"
    )
    private val forbidden=Regex(
        """(?iu)(?:\b(?:military|defen[cs]e|armed forces|police|intelligence|security|government|embass(?:y|ies)|consulat[e]s?|ministry|minist[ée]re|prison|detention|border control|royal palace|presidential|restricted|critical infrastructure|power plant|substation|water treatment|airport|airfield)\b|عسكري|الجيش|وزارة|شرطة|أمن|حكومي|سفارة|قنصلية|دفاع|مخابرات|استخبارات|سجن|مطار|војн|полициј|безбеднос|државн)"""
    )
    fun safeText(text:String)=!forbidden.containsMatchIn(text.replace('_',' ').replace('-',' '))
    fun safeTags(tags:Map<String,String>):Boolean {
        val normalized=tags.mapKeys{it.key.lowercase(Locale.ROOT)}
        if(normalized.keys.any{it in setOf("military","government","diplomatic","aeroway","security","power")})return false
        if(normalized["access"]?.lowercase(Locale.ROOT) in setOf("no","private","permit","military","restricted"))return false
        return normalized.values.all(::safeText)
    }
    private val curated:List<ReconObjective> by lazy {
        (ReconObjectives.all+GlobalWorldLandmarks.all).filter{it.id in visitorIds}+
            HotelBeachCatalog.objectives+DubaiDiningSeed.all.filter{it.id!="dining_sky"}
    }
    private val byId by lazy {curated.associateBy{it.id}}
    private val transportPoints by lazy {DubaiMetroCatalog.rows.map{(code,station)->
        ReconObjective("metro_"+code,station.name+" Metro","POI",station.lat,station.lon,"Public transit station","")
    }.filter{safeText(it.name)}}
    // Positive civilian categories, not just absence of a sensitive word.
    // Publicly listed does not mean the premises are open to visitors.
    fun publicTags(tags:Map<String,String>):Boolean {
        if(!safeTags(tags) || tags.keys.any{it.startsWith("access:conditional") || it.startsWith("foot:conditional")})return false
        if(tags["foot"] in setOf("private","no","permit"))return false
        return tags["tourism"] in setOf("hotel","attraction","museum","gallery","viewpoint","zoo","theme_park","artwork","camp_site","caravan_site","guest_house") ||
            tags["amenity"] in setOf("restaurant","cafe","fast_food","food_court","cinema","theatre","library","place_of_worship","marketplace","community_centre","arts_centre") ||
            tags["leisure"] in setOf("park","garden","nature_reserve","recreation_ground","sports_centre","stadium","playground","fitness_station") ||
            tags["natural"] in setOf("beach","peak","waterfall","cave_entrance") ||
            tags["historic"] in setOf("monument","memorial","archaeological_site","castle","fort") ||
            tags["landuse"] in setOf("village_green","recreation_ground","grass") ||
            tags["building"] in setOf("apartments","residential","commercial","retail","office","hotel","mall","tower","church","mosque","museum") ||
            tags["shop"]?.let{it.isNotBlank() && it!="no"}==true ||
            tags["railway"] in setOf("station","halt","tram_stop")
    }

    private val mallPoints by lazy {MallCatalog.bundledDubaiLandmarks.map{m->ReconObjective("mall_"+m.id,m.name,"POI",m.latitude,m.longitude,"Public shopping centre","")}}
    private var prefs:android.content.SharedPreferences?=null
    private val verified=LinkedHashMap<String,ReconObjective>()
    @Synchronized fun initialize(context:android.content.Context) {
        if(prefs!=null)return
        prefs=context.applicationContext.getSharedPreferences("terra_public_evidence_v1",android.content.Context.MODE_PRIVATE)
        runCatching {
            val a=org.json.JSONArray(prefs?.getString("points","[]")?:"[]")
            for(i in 0 until a.length().coerceAtMost(12000)) {
                val j=a.getJSONObject(i)
                val o=ReconObjective(j.getString("id"),j.getString("name"),j.getString("category"),
                    j.getDouble("lat"),j.getDouble("lon"),j.getString("brief"),j.getString("source"))
                if(valid(o.latitude,o.longitude) && safeText(o.name) && safeText(o.brief))verified[o.id]=o
            }
        }
    }
    private fun valid(lat:Double,lon:Double)=lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
    @Synchronized fun register(o:ReconObjective,tags:Map<String,String>):Boolean {
        if(!publicTags(tags) || !valid(o.latitude,o.longitude) || o.name.isBlank() ||
            !safeText(o.name) || !safeText(o.brief) ||
            !o.id.matches(Regex("osm_(node|way|relation)_[0-9]+")))return false
        if(verified[o.id]==o)return true
        verified[o.id]=o
        while(verified.size>12000)verified.remove(verified.keys.first())
        return true
    }
    @Synchronized fun persistEvidence() {
        val a=org.json.JSONArray()
        for(o in verified.values)a.put(org.json.JSONObject().put("id",o.id).put("name",o.name)
            .put("category",o.category).put("lat",o.latitude).put("lon",o.longitude)
            .put("brief",o.brief).put("source",o.source))
        prefs?.edit()?.putString("points",a.toString())?.apply()
    }
    @Synchronized fun approvedPoint(lat:Double,lon:Double):ReconObjective? {
        if(!valid(lat,lon))return null
        return (curated.asSequence()+transportPoints.asSequence()+mallPoints.asSequence()+verified.values.asSequence()).firstOrNull {
            safeText(it.name) && safeText(it.brief) &&
            kotlin.math.abs(lat-it.latitude)<.00004 && kotlin.math.abs(lon-it.longitude)<.00005 &&
            GlobalObjectivePolicy.distanceMetres(lat,lon,it.latitude,it.longitude)<=2.0
        }
    }
    @Synchronized fun allowed(o:ReconObjective):Boolean {
        if(!valid(o.latitude,o.longitude)||!safeText(o.name)||!safeText(o.brief))return false
        if(o.id.startsWith("saved_"))return approvedPoint(o.latitude,o.longitude)!=null
        val known=byId[o.id] ?: verified[o.id] ?: transportPoints.firstOrNull{it.id==o.id} ?: mallPoints.firstOrNull{it.id==o.id}
        return known?.let{it.latitude==o.latitude && it.longitude==o.longitude && it.name==o.name}==true
    }
    fun approvedPlaces():List<ReconObjective> =curated.filter(::allowed)
}
