package com.terraunlocked

/** Evaluate distance, preferences and completion once per candidate, before sorting. */
internal object ObjectiveViewportOrder {
    private data class Ranked(
        val objective: ReconObjective,
        val focused: Boolean,
        val inJourney: Boolean,
        val completed: Boolean,
        val dining: Boolean,
        val rank: Double,
        val mapped: Boolean,
        val genericGreen:Boolean
    )

    fun order(
        candidates: List<ReconObjective>,
        active: String?,
        pending: String?,
        journey: Set<String>,
        completed: (String) -> Boolean,
        rank: (ReconObjective) -> Double
    ): List<ReconObjective> = candidates.map { place ->
        Ranked(place, place.id == active || place.id == pending, place.id in journey,
            completed(place.id), FoodPricePolicy.isFood(place.category), rank(place), place.id.startsWith("osm_"),place.name in setOf("Neighbourhood park","Green area"))
    }.sortedWith(compareByDescending<Ranked> { it.focused }
        .thenByDescending { it.inJourney }
        .thenByDescending { it.completed }
        .thenBy { it.dining }
        .thenBy { it.genericGreen }
        .thenBy { it.rank }
        .thenBy { it.mapped })
        .map { it.objective }
}
