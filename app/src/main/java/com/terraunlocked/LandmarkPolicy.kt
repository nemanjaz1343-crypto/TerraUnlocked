package com.terraunlocked

/**
 * Which tall buildings carry a marker of their own. Mapped data calls almost every tower of a dense
 * district notable, so only a few per district are landmarks; the others stay discoverable by walking
 * up to them, by tapping the building and in the search.
 */
internal object LandmarkPolicy {
    /** At most [PER_AREA] landmarks within this distance of each other. */
    const val AREA_METRES=1200.0
    const val PER_AREA=3
    /** Physical distance at which an ordinary tower shows its marker. */
    const val REVEAL_METRES=150.0

    /** Hand-picked landmarks with the OpenStreetMap way of their building, where one is mapped. */
    val curated:Map<String,Long?> = mapOf(
        "cayantower" to 195527255L,"almas" to 1137607706L,"aindubai" to null,
        "world_burj_khalifa" to 446646206L,"future" to 1054289435L,"dubaiopera" to 475848632L,
        "frame" to 386649647L,"alwasl" to null,"world_burj_al_arab" to null)

    private val metres=Regex("""(?:^| · )(\d{1,4}(?:\.\d+)?) ?m(?: · |$)""")
    private val floors=Regex("""(?:^| · )(\d{1,3}) floors(?: · |$)""")

    /** Height from the map facts kept with the place; floors are used when no height is mapped. */
    fun height(o:ReconObjective):Double =
        metres.find(o.brief)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: floors.find(o.brief)?.groupValues?.get(1)?.toDoubleOrNull()?.times(3.4) ?: 0.0

    /** An ordinary high-rise, not a museum, attraction, viewpoint or a place the user saved. */
    fun tower(o:ReconObjective):Boolean {
        if(!o.id.startsWith("osm_") || o.category!="ARCH")return false
        val kind=o.brief.substringBefore(" · ").substringAfter("• ").trim().lowercase()
        if(kind in setOf("attraction","viewpoint","museum","gallery","theme park","theme_park","zoo"))return false
        return kind=="skyscraper" || height(o)>=100
    }

    class Choice(val landmarks:Set<String>,val ordinary:Set<String>)

    fun choose(places:List<ReconObjective>):Choice {
        val towers=places.filter(::tower)
        val accepted=places.filter {it.id in curated}.toMutableList()
        val landmarks=HashSet<String>()
        for(o in towers.sortedWith(compareByDescending<ReconObjective> {height(it)}.thenBy {it.id})) {
            if(accepted.any {GlobalObjectivePolicy.overlapping(it,o)})continue
            if(accepted.count {GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,o.latitude,o.longitude)<AREA_METRES}>=PER_AREA)continue
            accepted.add(o)
            landmarks.add(o.id)
        }
        return Choice(landmarks,towers.mapTo(HashSet()) {it.id}.apply {removeAll(landmarks)})
    }

    /** Ids of the same buildings in the map tiles, which number OpenStreetMap ways as id * 10 + 2. */
    fun tileIds(landmarks:Set<String>):Set<Long> =
        (curated.values.filterNotNull()+landmarks.mapNotNull {
            it.takeIf {id->id.startsWith("osm_way_")}?.removePrefix("osm_way_")?.toLongOrNull()
        }).mapTo(HashSet()) {it*10+2}
}
