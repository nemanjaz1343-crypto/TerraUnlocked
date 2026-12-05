package com.terraunlocked

import org.json.JSONArray
import org.json.JSONObject

/** Venue access verified on operator websites on 2026-12-05.
 * Coordinates identify the HOTEL, not the beach boundary or entrance.
 * No beach geometry is fabricated when only a hotel point is known.
 */
internal object HotelBeachCatalog {
    data class Site(val id:String,val name:String,val shortName:String,val lat:Double,val lon:Double,
        val access:BeachAccess,val evidence:String,val locationSource:String,val aliases:Set<String>)
    val sites=listOf(
        Site("ritz_jbr","The Ritz-Carlton Dubai","RITZ-CARLTON",25.08288,55.13798,BeachAccess.PRIVATE,
            "https://www.ritzcarlton.com/en/hotels/dxbrz-the-ritz-carlton-dubai/experiences/",
            "https://mapcarta.com/W141041881",setOf("the ritz carlton dubai","hotel the ritz carlton","the ritz carlton")),
        Site("hilton_jbr","Hilton Dubai Jumeirah","HILTON JBR",25.07896,55.13416,BeachAccess.PRIVATE,
            "https://www.hilton.com/en/hotels/dxbjbhi-hilton-dubai-jumeirah/things-to-do/",
            "https://mapcarta.com/32834086",setOf("hilton dubai jumeirah","hilton dubai jumeirah resort")),
        Site("doubletree_jbr","DoubleTree by Hilton Jumeirah Beach","DOUBLETREE",25.07250,55.12797,BeachAccess.PRIVATE,
            "https://www.hilton.com/en/hotels/dxbthdi-doubletree-dubai-jumeirah-beach/",
            "https://mapcarta.com/32119240",setOf("doubletree by hilton hotel dubai jumeirah beach","doubletree by hilton dubai jumeirah beach")),
        Site("address_jbr","Address Beach Resort","ADDRESS BEACH",25.07271,55.12671,BeachAccess.PAID,
            "https://www.addresshotels.com/en/offers/beach-pool-pass/",
            "https://mapcarta.com/W525410182",setOf("address beach resort","address jumeirah resort")),
        Site("royal_meridien","Le Royal Meridien Beach Resort & Spa","ROYAL MERIDIEN",25.08534,55.13960,BeachAccess.PRIVATE,
            "https://www.marriott.com/en-us/hotels/dxbbm-le-royal-meridien-beach-resort-and-spa/overview/",
            "https://mapcarta.com/29285396",setOf("le royal meridien beach resort and spa","le royal meridien beach resort and spa dubai")),
        Site("meridien_mina","Le Meridien Mina Seyahi","LE MERIDIEN",25.090,55.147,BeachAccess.PRIVATE,
            "https://www.marriott.com/en-us/hotels/dxbms-le-meridien-mina-seyahi-beach-resort-and-waterpark/experiences/",
            "https://mapcarta.com/32119304",setOf("le meridien mina seyahi","le meridien mina seyahi beach resort and marina","le meridien mina seyahi beach resort and waterpark")),
        Site("westin_mina","The Westin Dubai Mina Seyahi","WESTIN MINA",25.09217,55.14739,BeachAccess.PAID,
            "https://www.marriott.com/en-gb/offers/westin-dubai-mina-seyahi-pool-and-beach-OFF-227589/dxbmb-the-westin-dubai-mina-seyahi-beach-resort-and-marina",
            "https://mapcarta.com/32119232",setOf("the westin dubai mina seyahi beach resort and marina","westin mina seyahi beach resort and marina")),
        Site("waldorf_palm","Waldorf Astoria Palm Jumeirah","WALDORF ASTORIA",25.13461,55.15045,BeachAccess.PAID,
            "https://www.hilton.com/en/hotels/dxbpdwa-waldorf-astoria-dubai-palm-jumeirah/things-to-do/",
            "https://mapcarta.com/32119332",setOf("waldorf astoria dubai palm jumeirah","waldorf astoria palm jumeirah"))
    )
    private fun normalize(s:String)=java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"),"").lowercase(java.util.Locale.ROOT)
        .replace("&"," and ").replace(Regex("[^a-z0-9]+")," ").trim()
    fun match(name:String,lat:Double,lon:Double):Site? {
        val n=normalize(name)
        return sites.firstOrNull { site ->
            n in site.aliases && GlobalObjectivePolicy.distanceMetres(lat,lon,site.lat,site.lon)<750.0
        }
    }
    val objectives:List<ReconObjective> by lazy {
        sites.map {site->ReconObjective("hotel_beach_"+site.id,site.name+" Beach","NATURE",
            site.lat,site.lon,"Hotel beach · Hotel location, not beach entrance.",site.evidence,
            site.access.name)}
    }

    fun featureCollection():String {
        val features=JSONArray()
        for(site in sites)features.put(JSONObject().put("type","Feature").put("id",site.id)
            .put("geometry",JSONObject().put("type","Point").put("coordinates",JSONArray().put(site.lon).put(site.lat)))
            .put("properties",JSONObject().put("name",site.name).put("access_status",site.access.name)
                .put("label",site.shortName+" / "+if(site.access==BeachAccess.PAID)"DAY PASS" else "HOTEL BEACH")
                .put("location_kind","HOTEL_POINT").put("source",site.evidence)
                .put("location_source",site.locationSource).put("verified_on","2026-12-05")))
        return JSONObject().put("type","FeatureCollection").put("features",features).toString()
    }
}
