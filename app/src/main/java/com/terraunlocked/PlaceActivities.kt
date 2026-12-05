package com.terraunlocked

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Only explicit mapped tags count as amenities. A nearby facility is not
 * necessarily part of the selected venue or accessible to its guests. */
internal object PlaceActivities {
    enum class Item(val glyph:String,val title:String) {
        GYM("🏋","Workout"), COURT("⚽","Sports court"), PLAY("🛝","Playground"),
        SWIM("🏊","Swimming"), BIKE("🚲","Cycling"), WALK("🚶","Walking"),
        DOG("🐕","Dogs allowed"), PICNIC("🧺","Picnic"), BBQ("♨","BBQ"),
        WC("🚻","Toilet"), WATER("💧","Drinking water"), SHOWER("🚿","Shower"),
        FOOD("🍴","Food"), PARKING("P","Parking"), LIFEGUARD("✚","Lifeguard"),
        SEATING("▰","Seating"), SUNBEDS("☀","Sunbeds"), ACCESSIBLE("♿","Accessible")
    }
    fun fromTags(tags:Map<String,String>):Set<String> {
        val out=linkedSetOf<Item>()
        val leisure=tags["leisure"]
        val sports=tags["sport"].orEmpty().split(";").map{it.trim()}
        if(leisure in setOf("fitness_station","fitness_centre") || sports.any{it in setOf("fitness","exercise","weightlifting","gymnastics")})out.add(Item.GYM)
        if(leisure in setOf("pitch","sports_centre","stadium","track") || sports.any{it in setOf("soccer","football","basketball","tennis","volleyball","padel","badminton","cricket")})out.add(Item.COURT)
        if(leisure=="playground")out.add(Item.PLAY)
        if(leisure in setOf("swimming_pool","bathing_place") || "swimming" in sports)out.add(Item.SWIM)
        if(tags["highway"]=="cycleway" || tags["bicycle"]=="designated" || "cycling" in sports)out.add(Item.BIKE)
        if(tags["highway"] in setOf("footway","pedestrian") || tags["foot"]=="designated")out.add(Item.WALK)
        if(tags["dog"]=="yes" || leisure=="dog_park")out.add(Item.DOG)
        if(tags["tourism"]=="picnic_site" || leisure=="picnic_table")out.add(Item.PICNIC)
        if(tags["amenity"]=="bbq" || tags["bbq"]=="yes")out.add(Item.BBQ)
        when(tags["amenity"]) {
            "toilets"->out.add(Item.WC)
            "drinking_water"->out.add(Item.WATER)
            "shower"->out.add(Item.SHOWER)
            "restaurant","cafe","fast_food","food_court"->out.add(Item.FOOD)
            "parking"->out.add(Item.PARKING)
            "bench"->out.add(Item.SEATING)
        }
        if(tags["toilets"]=="yes")out.add(Item.WC)
        if(tags["drinking_water"]=="yes")out.add(Item.WATER)
        if(tags["shower"]=="yes")out.add(Item.SHOWER)
        if(tags["lifeguard"]=="yes" || tags["emergency"]=="lifeguard" || tags["emergency"]=="lifeguard_tower")out.add(Item.LIFEGUARD)
        if(tags["sunbeds"]=="yes")out.add(Item.SUNBEDS)
        if(tags["wheelchair"]=="yes")out.add(Item.ACCESSIBLE)
        return out.mapTo(linkedSetOf()){it.name}
    }
    fun items(ids:Set<String>)=Item.entries.filter{it.name in ids}
    fun tags(json:JSONObject):Map<String,String> = json.keys().asSequence().associateWith{json.optString(it)}
    fun isGreen(tags:Map<String,String>)=tags["leisure"] in setOf("park","garden","nature_reserve","recreation_ground") ||
        tags["landuse"] in setOf("village_green","recreation_ground","grass")
    fun greenName(tags:Map<String,String>)=if(tags["leisure"]=="park")"Neighbourhood park" else "Green area"
    fun beachLabel(o:ReconObjective):String? {
        if(KitObjectiveCategory.of(o)!="beach")return null
        return when(o.beachAccess) {
            "PUBLIC"->"PUBLIC"
            "PRIVATE"->"PRIVATE / HOTEL BEACH"
            "PAID"->"DAY PASS"
            else->if(o.id=="marinabeach")"PUBLIC SECTIONS / CHECK LOCAL ACCESS" else "ACCESS UNKNOWN"
        }
    }

    data class Scan(val items:Set<String>,val inside:Boolean)

    /** On expansion, prefer the actual mapped park area over a proximity guess.
     * If OSM has no usable area, label the fallback explicitly as nearby. */
    fun scan(o:ReconObjective):Scan {
        val source=Regex("^https://www\\.openstreetmap\\.org/(way|relation)/([0-9]+)$").matchEntire(o.source)
        if(source!=null && KitObjectiveCategory.of(o)=="park") {
            val (type,id)=source.destructured
            val inside=runCatching{query("$type($id);map_to_area->.venue;","(area.venue)")}.getOrNull()
            if(!inside.isNullOrEmpty())return Scan(inside,true)
        }
        return Scan(query("","(around:150,${o.latitude},${o.longitude})"),false)
    }

    private fun query(prefix:String,around:String):Set<String> {
        val query="""[out:json][timeout:15];$prefix(
            nwr["leisure"~"^(fitness_station|fitness_centre|pitch|sports_centre|playground|swimming_pool|bathing_place|dog_park|picnic_table)$"]$around;
            nwr["amenity"~"^(toilets|drinking_water|shower|restaurant|cafe|fast_food|parking|bbq|bench)$"]$around;
            nwr["tourism"="picnic_site"]$around;
            nwr["emergency"~"^lifeguard"]$around;
            way["highway"="cycleway"]$around;
        );out tags 120;""".trimIndent()
        val url="https://overpass.private.coffee/api/interpreter?data="+URLEncoder.encode(query,"UTF-8")
        val conn=URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout=5000;conn.readTimeout=18000
            conn.setRequestProperty("User-Agent","TerraUnlocked Place Activities")
            if(conn.responseCode!=200)throw java.io.IOException("Amenities unavailable")
            val body=JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
            if(body.optString("remark").isNotBlank())throw java.io.IOException("Incomplete amenities")
            val elements=body.getJSONArray("elements")
            val result=linkedSetOf<String>()
            for(i in 0 until elements.length()) {
                val t=elements.optJSONObject(i)?.optJSONObject("tags")?:continue
                // Do not advertise explicitly private/restricted nearby equipment.
                if(t.optString("access") in setOf("no","private","customers","permit","members"))continue
                result.addAll(fromTags(tags(t)))
            }
            return result
        } finally {conn.disconnect()}
    }
}
