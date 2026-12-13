package com.terraunlocked

import java.util.Locale

/**
 * Conservative release policy. A curated visitor destination is not a legal
 * boundary or a government authorization. No restricted-site catalogue, no
 * sensitive polygons, no boundary probing, no client override.
 * Unknown places are ineligible for game objectives until separately reviewed.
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
    // Very small tolerance for map-coordinate rounding, not a boundary buffer.
    // New objectives are snapped to this catalogue point before storing.
    fun approvedPoint(lat:Double,lon:Double):ReconObjective? {
        if(!lat.isFinite()||!lon.isFinite()||lat !in -90.0..90.0||lon !in -180.0..180.0)return null
        return (curated+transportPoints).firstOrNull {safeText(it.name) && safeText(it.brief) &&
            GlobalObjectivePolicy.distanceMetres(lat,lon,it.latitude,it.longitude)<=2.0}
    }
    fun allowed(o:ReconObjective):Boolean {
        if(!safeText(o.name)||!safeText(o.brief))return false
        if(o.id.startsWith("saved_"))return approvedPoint(o.latitude,o.longitude)!=null
        return byId[o.id]?.let{it.latitude==o.latitude && it.longitude==o.longitude && it.name==o.name}==true
    }
    fun approvedPlaces():List<ReconObjective> =curated.filter(::allowed)
}
