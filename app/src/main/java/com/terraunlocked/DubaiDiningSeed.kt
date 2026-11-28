package com.terraunlocked

/** Offline starter catalog. Coordinates and node IDs: OpenStreetMap
 * contributors, ODbL. Live OSM records with the same IDs take precedence.
 * No inferred price data. */
internal object DubaiDiningSeed {
    private fun node(id:Long,name:String,category:String,lat:Double,lon:Double,brief:String)=
        ReconObjective("osm_node_"+id,name,category,lat,lon,brief,
            "https://www.openstreetmap.org/node/"+id)
    val all=listOf(
        node(4911325815L,"McDonald's JBR","FOOD_FAST",25.08193,55.13841,"OpenStreetMap • fast_food"),
        node(4367941894L,"Baskent Turkish Kitchen","FOOD_UNKNOWN",25.07846,55.15329,"OpenStreetMap • restaurant"),
        node(2688332738L,"Massimo's Italian Restaurant","FOOD_UNKNOWN",25.0824,55.14253,"OpenStreetMap • restaurant"),
        node(11136999179L,"Babaram","FOOD_UNKNOWN",25.07685,55.1469,"OpenStreetMap • restaurant"),
        node(7309477752L,"Sofreh Kitchen & Grill","FOOD_UNKNOWN",25.08023,55.15248,"OpenStreetMap • restaurant")
    )
    fun nearby(lat:Double,lon:Double,zoom:Double):List<ReconObjective> {
        if(!MapMarkerPolicy.foodVisible(zoom))return emptyList()
        val range=GlobalObjectivePolicy.nearbyRadiusMetres(zoom)
        return all.filter{GlobalObjectivePolicy.distanceMetres(lat,lon,it.latitude,it.longitude)<range}
    }
}
