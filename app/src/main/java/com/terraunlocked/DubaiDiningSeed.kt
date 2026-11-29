package com.terraunlocked

/** Curated experiences; coordinates locate the venue area, not the entrance. */
internal object DubaiDiningSeed {
    private fun venue(id:String,name:String,lat:Double,lon:Double,brief:String,source:String)=
        ReconObjective("dining_"+id,name,"FOOD_PREMIUM",lat,lon,brief,source)
    val all=listOf(
        venue("ossiano","Ossiano",25.1305,55.1171,"Descend into an aquarium-facing dining room and watch marine life glide past your table.","https://guide.michelin.com/en/dubai-emirate/dubai/restaurant/ossiano"),
        venue("sky","Dinner in the Sky",25.0897,55.1373,"Dine on a suspended platform high above the Marina skyline.","https://www.visitdubai.com/en/restaurants/dinner-in-the-sky"),
        venue("atmosphere","At.mosphere",25.1972,55.2744,"Experience the city from the 122nd floor of Burj Khalifa.","https://www.atmosphereburjkhalifa.com/")
    )
    fun nearby(lat:Double,lon:Double,zoom:Double):List<ReconObjective> {
        if(!MapMarkerPolicy.foodVisible(zoom))return emptyList()
        val range=GlobalObjectivePolicy.nearbyRadiusMetres(zoom)
        return all.filter{GlobalObjectivePolicy.distanceMetres(lat,lon,it.latitude,it.longitude)<range}
    }
}
