package com.terraunlocked
import android.content.Context

internal object DiscoveryPreferences {
    val interests=linkedMapOf("ARCH" to "Architecture","NATURE" to "Nature",
        "HERITAGE" to "History","ART" to "Art & culture","FOOD" to "Dining adventures",
        "SPORT" to "Sport & activity","ADVENTURE" to "Adventure","HIDDEN" to "Hidden gems")
    val travelModes=listOf("WALKING","CYCLING / SCOOTER","DRIVING")
    val motivations=listOf("DISCOVERY","CHALLENGES","PHOTOGRAPHY","FITNESS","CULTURE")
    data class Profile(val enabled:Boolean=false,val interests:Set<String> = emptySet(),
        val travel:String="WALKING",val motivation:String="DISCOVERY") {
        fun matches(o:ReconObjective):Boolean {
            if(!enabled || interests.isEmpty() || o.category=="SAVED")return true
            if(o.category in interests || (FoodPricePolicy.isFood(o.category) && "FOOD" in interests))return true
            if("ADVENTURE" in interests && o.category in setOf("NATURE","SPORT"))return true
            return "HIDDEN" in interests && o.id.startsWith("osm_") &&
                o.category in setOf("ARCH","HERITAGE","ART","NATURE")
        }
        fun rank(o:ReconObjective,metres:Double):Double {
            if(!enabled)return metres
            val range=when(travel){"DRIVING"->20000.0;"CYCLING / SCOOTER"->7000.0;else->2500.0}
            val preferred=when(motivation){
                "PHOTOGRAPHY"->o.category in setOf("ARCH","NATURE","ART")
                "FITNESS"->o.category in setOf("NATURE","SPORT")
                "CULTURE"->o.category in setOf("HERITAGE","ART")
                "CHALLENGES"->o.category in setOf("SPORT","NATURE")
                else->false
            }
            return metres-(if(preferred)range*.25 else 0.0)
        }
    }
    fun load(context:Context):Profile {
        val p=context.getSharedPreferences("terra_discovery_profile_v1",Context.MODE_PRIVATE)
        return Profile(p.getBoolean("enabled",false),
            p.getStringSet("interests",emptySet()).orEmpty().intersect(interests.keys),
            p.getString("travel","WALKING").orEmpty(),p.getString("motivation","DISCOVERY").orEmpty())
    }
    fun save(context:Context,profile:Profile) {
        context.getSharedPreferences("terra_discovery_profile_v1",Context.MODE_PRIVATE).edit()
            .putBoolean("enabled",profile.enabled).putStringSet("interests",profile.interests)
            .putString("travel",profile.travel).putString("motivation",profile.motivation).apply()
    }
}
internal object FoodPricePolicy {
    val categories=setOf("FOOD_FAST","FOOD_CLASSIC","FOOD_PREMIUM","FOOD_UNKNOWN")
    fun isFood(category:String)=category in categories
    fun category(tags:Map<String,String>):String? {
        val amenity=tags["amenity"]
        if(amenity !in setOf("restaurant","fast_food","cafe","food_court"))return null
        val price=(tags["price:range"]?:tags["price"]?:"").trim().lowercase()
        val service=tags["service"]?.trim()?.lowercase()
        val dining=tags["restaurant"]?.trim()?.lowercase()
        val brand=(tags["brand"]?:tags["name"]?:"").lowercase().replace(Regex("[^a-z0-9]"),"")
        val fastBrands=setOf("mcdonalds","kfc","burgerking","subway","wendys","fiveguys","popeyes","hardees","jollibee","tacobell","shake shack".replace(" ",""))
        if(amenity=="fast_food" || amenity=="food_court" || service=="counter" || brand in fastBrands)return "FOOD_FAST"
        if(amenity=="restaurant" && (dining=="fine_dining" || tags["fine_dining"]=="yes" || tags["michelin:stars"]?.toIntOrNull()?.let{it in 1..3}==true))return "FOOD_PREMIUM"
        return when(price) {
            "high","expensive","very_expensive","$$$","$$$$"->if(amenity=="restaurant")"FOOD_PREMIUM" else "FOOD_UNKNOWN"
            "medium","moderate","$$","low","cheap","budget","$"->"FOOD_CLASSIC"
            else->if(service=="table" || tags["table_service"]=="yes" || dining=="casual")"FOOD_CLASSIC" else "FOOD_UNKNOWN"
        }
    }
    fun label(category:String):String=when(category){
        "FOOD_FAST"->"FAST FOOD"
        "FOOD_CLASSIC"->"CLASSIC / CASUAL"
        "FOOD_PREMIUM"->"DINING ADVENTURE"
        "FOOD_UNKNOWN"->"UNCLASSIFIED"
        else->category
    }
}
