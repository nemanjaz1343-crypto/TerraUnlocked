package com.terraunlocked

/** Short, grounded invitations; no invented historical facts for live OSM places. */
internal object ObjectiveTeasers {
    private val curated=mapOf(
        "alserkal" to "Discover what happens when industrial spaces become a home for art.",
        "fahidi" to "Follow the narrow lanes and wind towers of old Dubai.",
        "rasalkhor" to "Explore a quiet wetland beyond Dubai’s urban skyline.",
        "future" to "Look for the relationship between calligraphy and the building’s sculptural form.",
        "frame" to "Find the contrast between old and new Dubai through one monumental frame.",
        "jumeirahmosque" to "Discover the details of traditional mosque architecture.",
        "alsafalibrary" to "Explore a public space designed around art, design and reading.",
        "etihad" to "Trace the story of the UAE’s founding through its museum.",
        "alwasl" to "Stand beneath the vast dome and take in its scale.",
        "marinawalk" to "Find a fresh perspective on the skyline from the waterfront.",
        "marinamall" to "Discover how the mall connects with life along the marina.",
        "pier7" to "Look for the circular tower rising beside the water.",
        "jbrwalk" to "Discover where the city meets the sea.",
        "bluewaters" to "Explore the island on foot and discover its coastal views.",
        "marinabeach" to "Leave the towers behind and follow the shoreline.",
        "skydive" to "Find a different viewpoint toward the marina and the Palm.",
        "almas" to "Find a new perspective on the tower rising between the lakes.",
        "palmgateway" to "Explore the gateway to one of Dubai’s distinctive islands.",
        "cinemaakil" to "Discover an independent cinema tucked into a creative district."
    )
    fun forObjective(o:ReconObjective):String {
        curated[o.id]?.let{return it}
        val brief=o.brief.trim()
        if(o.id.startsWith("saved_"))return brief.takeIf{it.isNotBlank()}?.take(130)
            ?: "A place you saved to explore."
        if(!brief.startsWith("OpenStreetMap") && brief.isNotBlank() &&
            !brief.contains("Selected world landmark"))return brief.take(140)
        return when(o.category) {
            "FOOD_FAST" -> "Find a quick stop for a bite along your exploration."
            "FOOD_CLASSIC" -> "Take a break and discover a place to enjoy a meal."
            "FOOD_PREMIUM" -> "Explore a higher-priced dining option; check its menu before visiting."
            "FOOD_UNKNOWN" -> "Discover a local dining spot and check its menu for prices."
            "SPORT" -> "Discover a place to move, train or enjoy an activity."
            "NATURE" -> "Take a closer look at this landscape and notice its natural details."
            "HERITAGE" -> "Explore this place and look for traces of its history."
            "ART" -> "Discover the creative details that make this place worth a closer look."
            else -> "Explore the surroundings and find an interesting architectural detail."
        }
    }
}
