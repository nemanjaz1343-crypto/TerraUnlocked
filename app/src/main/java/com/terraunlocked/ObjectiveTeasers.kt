package com.terraunlocked

/**
 * One sentence that makes you want to go. It asks or invites and never states a fact about a live
 * OpenStreetMap place that is not in its data.
 */
internal object ObjectiveTeasers {
    private val curated=mapOf(
        "alserkal" to "Warehouses on the outside. What are they hiding inside?",
        "fahidi" to "Get lost in the narrow lanes. The wind towers will lead you out.",
        "rasalkhor" to "The city goes quiet here. Who lives in the wetland?",
        "future" to "The building is covered in writing. How close must you stand to see it?",
        "frame" to "Old Dubai on one side, new on the other. Which one do you see first?",
        "jumeirahmosque" to "The closer you come, the more the stone reveals.",
        "alsafalibrary" to "A library made for the curious. What will you open first?",
        "etihad" to "A country began its story here.",
        "alwasl" to "Stand in the middle, look up and stay a while.",
        "marinawalk" to "Best when the lights come on. How far does the water take you?",
        "marinamall" to "Somewhere behind it, the city meets the water.",
        "pier7" to "A round tower at the edge of the water. What does it look out on?",
        "jbrwalk" to "Follow it until you hear the sea.",
        "bluewaters" to "An island a short walk away. What does the city look like from there?",
        "marinabeach" to "Leave the towers behind you and follow the shoreline.",
        "skydive" to "Look up. Someone may be on the way down.",
        "almas" to "It rises between the lakes. Can you find its reflection?",
        "palmgateway" to "This is where the island begins.",
        "cinemaakil" to "Somewhere among the galleries, a screen is waiting in the dark."
    )
    private val invitations=mapOf(
        "FOOD" to listOf("Follow the smell. What would you order first?","Every walk needs a pause. Maybe this one?","Someone is cooking in there. Curious?"),
        "SPORT" to listOf("Still have some energy left?","Who will you meet here today?"),
        "NATURE" to listOf("Slow down here. What do you hear?","The city is quieter somewhere around here.","Come once by day and once after dark."),
        "HERITAGE" to listOf("These walls remember something. Can you find the clue?","How many people stood here before you?"),
        "ART" to listOf("Somebody left a thought here. Can you read it?","Look twice. What did you miss the first time?"),
        "WATER" to listOf("Go down to the water. What does it reflect?","Where does the shore lead from here?"),
        "TOWER" to listOf("Stand at its foot and look up.","You can see it from far away. What is it like up close?"),
        "VIEWPOINT" to listOf("What can be seen only from here?","Climb up and find your street."),
        "PLACE" to listOf("The fog has been hiding this one. Why not take a look?","You have probably passed by. Have you ever stopped?","Something is glowing here. Go and see what it is.","What is around the corner?")
    )
    fun forObjective(o:ReconObjective):String {
        curated[o.id]?.let{return it}
        val brief=o.brief.trim()
        if(o.id.startsWith("saved_"))return brief.takeIf{it.isNotBlank()}?.take(130)
            ?: "You left a light here. Time to come back?"
        if(o.category.startsWith("EVENT_") && brief.isNotBlank())return brief.take(140)
        val kind=when(KitObjectiveCategory.of(o)) {
            "food"->"FOOD"
            "beach","water"->"WATER"
            "park","camp"->"NATURE"
            "tower"->"TOWER"
            "viewpoint"->"VIEWPOINT"
            else->if(LandmarkPolicy.tower(o))"TOWER" else o.category
        }
        val lines=invitations[kind] ?: invitations.getValue("PLACE")
        return lines[Math.floorMod(o.id.hashCode(),lines.size)]
    }
    /** What the place is, in one or two plain words. */
    fun kind(o:ReconObjective):String=when(KitObjectiveCategory.of(o)) {
        "beach"->PlaceActivities.beachLabel(o) ?: "Beach"
        "park"->"Park"
        "camp"->"Campsite"
        "tower"->"Tower"
        "viewpoint"->"Viewpoint"
        "water"->"Water"
        "landmark"->"Landmark"
        "event"->"Event"
        "food"->"Food & drink"
        else->if(LandmarkPolicy.tower(o))"Tower" else when(o.category) {
            "ART"->"Art"
            "SPORT"->"Sport"
            "NATURE"->"Nature"
            "ARCH"->"Architecture"
            else->"Place"
        }
    }
}
