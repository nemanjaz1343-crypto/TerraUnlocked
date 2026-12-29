package com.terraunlocked

import java.util.Locale
import kotlin.random.Random

/** How long somebody wants to be out. Walking and a stop of about ten minutes at every place are counted in. */
internal enum class ExpeditionTime(val label:String,val metres:Double,val stops:Int) {
    HOUR("1 h",2_000.0,3),
    TWO_HOURS("2 h",4_500.0,4),
    HALF_DAY("half a day",8_000.0,6)
}

/** Composes a walk from places nearby. Distances are estimates: the app has no street routing. */
internal object ExpeditionPlanner {
    /** Streets are longer than a straight line. */
    const val STREETS=1.35
    private const val SHORTEST_LEG=120.0
    private const val ATTEMPTS=90
    const val ARROW=" → "

    class Route(val stops:List<ReconObjective>,val metres:Double)

    private fun metres(a:ReconObjective,b:ReconObjective)=
        GlobalObjectivePolicy.distanceMetres(a.latitude,a.longitude,b.latitude,b.longitude)

    private val chosen by lazy {ReconObjectives.all.map {it.id}.toSet()}
    /** What is worth a detour. The strongest place is kept for the end of the walk. */
    fun worth(o:ReconObjective):Double=when {
        o.id in LandmarkPolicy.curated -> 3.0
        o.id in chosen || o.id.startsWith("world_") -> 2.2
        KitObjectiveCategory.of(o) in setOf("viewpoint","beach","landmark") -> 1.8
        o.category=="ART" || o.category=="HERITAGE" -> 1.7
        KitObjectiveCategory.of(o)=="park" -> 1.3
        o.category=="SPORT" -> .6
        else -> 1.0
    }

    /** Null when there are not at least two places within reach. Another [seed] gives another walk. */
    fun compose(latitude:Double,longitude:Double,places:List<ReconObjective>,time:ExpeditionTime,seed:Int):Route? {
        val budget=time.metres/STREETS
        val here=ReconObjective("here","","POI",latitude,longitude,"","")
        val pool=places.filter {metres(here,it) in SHORTEST_LEG..budget*.8}
            .sortedWith(compareByDescending<ReconObjective> {worth(it)}.thenBy {metres(here,it)}).take(80)
        val random=Random(seed)
        val longest=budget/time.stops*1.9
        var best:Route?=null
        var bestScore=Double.NEGATIVE_INFINITY
        repeat(ATTEMPTS) {
            val stops=ArrayList<ReconObjective>()
            var at=here
            var walked=0.0
            while(stops.size<time.stops) {
                val options=pool.filter {o->
                    val leg=metres(at,o)
                    leg in SHORTEST_LEG..longest && walked+leg<=budget && stops.none {metres(it,o)<SHORTEST_LEG}
                }
                if(options.isEmpty())break
                val weights=options.map {o->
                    val kind=KitObjectiveCategory.of(o)
                    worth(o)*(if(stops.any {KitObjectiveCategory.of(it)==kind}).5 else 1.0)*300/(300+metres(at,o))
                }
                var pick=random.nextDouble()*weights.sum()
                val next=options[weights.indexOfFirst {pick-=it;pick<=0}.takeIf {it>=0} ?: options.lastIndex]
                walked+=metres(at,next)
                stops+=next;at=next
            }
            if(stops.size<2)return@repeat
            var turns=0
            (listOf(here)+stops).windowed(3).forEach {(a,b,c)->if(metres(a,c)<metres(a,b)*.6)turns++}
            val score=stops.size*1.2+stops.sumOf(::worth)*.3+worth(stops.last())*.7+
                stops.map {KitObjectiveCategory.of(it)}.toSet().size*.4-turns*.9
            if(score>bestScore) {bestScore=score;best=Route(stops,walked*STREETS)}
        }
        return best
    }

    fun title(district:String?,hour:Int):String {
        val moment=when(hour) {
            in 5..10->"in the morning"
            in 11..15->"in full light"
            in 16..18->"at dusk"
            else->"after dark"
        }
        return if(district==null)"The city $moment" else "$district $moment"
    }

    fun distance(metres:Double)=if(metres<950)"${(metres/50).toInt().coerceAtLeast(1)*50} m"
        else "%.1f".format(Locale.US,metres/1000).removeSuffix(".0")+" km"

    private fun duration(ms:Long):String? {
        val minutes=ms/60_000
        return when {
            minutes !in 1..720 -> null
            minutes<60 -> "$minutes min"
            else -> "${minutes/60} h"+(if(minutes%60>0)" ${minutes%60} min" else "")
        }
    }
    /** The journal keeps an expedition as plain text, so it also survives every backup. */
    fun record(names:List<String>,distance:String,lasted:Long)=
        listOfNotNull("${names.size} "+(if(names.size==1)"place" else "places"),distance,duration(lasted)).joinToString(" · ")+
            "\n"+names.joinToString(ARROW)
    fun facts(body:String)=body.substringBefore('\n')
    fun names(body:String)=body.substringAfter('\n',"").split(ARROW).filter {it.isNotBlank()}
}
