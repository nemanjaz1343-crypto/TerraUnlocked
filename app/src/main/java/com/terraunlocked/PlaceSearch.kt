package com.terraunlocked

import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import kotlin.math.ln

/** One found place. [objective] is set only for places that take part in exploration. */
internal data class SearchResult(
    val title:String,
    /** Readable kind, such as "Pharmacy" or "Street". */
    val kind:String,
    val address:String,
    val latitude:Double,
    val longitude:Double,
    /** West, north, east, south of streets, districts, cities and countries. */
    val bounds:List<Double>?=null,
    val objective:ReconObjective?=null,
    /** Identity at the source, used only to recognize the same place twice. */
    val sourceId:String?=null,
    /** 0-1: how strongly the source itself suggests this result. */
    val prominence:Float=0f,
    val local:Boolean=false,
    val distance:Double?=null,
    /** Another name of the surroundings, used for matching only. */
    val alias:String=""
)

/** The words of a query, and whether it is typed in a script the answers may not use. */
internal class SearchWords(text:String) {
    val words=SearchText.tokens(text)
    val foreign=text.any {it.isLetter() && Character.UnicodeScript.of(it.code)!=Character.UnicodeScript.LATIN}
}

internal data class SearchPoint(val latitude:Double,val longitude:Double)

/**
 * A source of places. Implementations declare what must be credited on screen; results are shown
 * and forgotten, so a source whose terms forbid storage can be added without changes elsewhere.
 */
internal interface SearchProvider {
    val attribution:String?
    val online:Boolean
    /** Places matching [text], those close to [near] first when it is given. */
    fun find(text:String,near:SearchPoint?,limit:Int):List<SearchResult>
    /** Places of one kind around a point, closest first. */
    fun around(category:SearchCategory,center:SearchPoint,limit:Int):List<SearchResult>
}

/** Places already on the phone: catalogue, saved places, pins, stations. Works offline. */
internal class LocalSearchProvider(private val places:()->List<SearchResult>):SearchProvider {
    override val attribution:String?=null
    override val online=false
    private val everything by lazy(places)

    override fun find(text:String,near:SearchPoint?,limit:Int):List<SearchResult> {
        val short=SearchText.normalize(text) in setOf("jlt park","jlt")
        val query=SearchText.tokens(if(short)"Jumeirah Lakes Towers Park" else text)
        return everything.map {it to SearchText.score(query,it.title,it.address)}
            .filter {it.second>=SearchRanking.GOOD}.sortedByDescending {it.second}.take(limit)
            // The ranking compares the typed words again, so it has to know the short name too.
            .map {if(short)it.first.copy(alias=text) else it.first}
    }

    override fun around(category:SearchCategory,center:SearchPoint,limit:Int):List<SearchResult> =
        everything.filter {it.kind==category.label}
            .map {it to SearchRanking.metres(center,it)}.filter {it.second<=SearchRanking.NEARBY_METRES}
            .sortedBy {it.second}.take(limit).map {it.first}

    val vocabulary:Set<String> by lazy {
        everything.flatMapTo(HashSet()) {SearchText.tokens(it.title).filter {word->word.length>=4}}
    }
}

/**
 * OpenStreetMap search by Photon, without a key or a bill. The public server asks for fair use:
 * requests are spaced, answers are reused for a while in memory, and only a city-level position is sent.
 */
internal class PhotonSearchProvider(
    language:String,
    private val fetch:(String)->String=::download,
    private val pause:(Long)->Unit=Thread::sleep,
    private val clock:()->Long=System::currentTimeMillis
):SearchProvider {
    override val attribution="Search by Photon · © OpenStreetMap contributors"
    override val online=true
    private val lang=language.takeIf {it in setOf("en","de","fr")} ?: "en"
    private var lastRequest=0L
    private val answers=object:LinkedHashMap<String,Pair<Long,List<SearchResult>>>(32,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<Long,List<SearchResult>>>?)=size>48
    }

    override fun find(text:String,near:SearchPoint?,limit:Int):List<SearchResult> =
        request("api/?q="+URLEncoder.encode(text,"UTF-8")+"&limit=$limit&lang=$lang"+
            // Half of the weight stays with well-known places, so Tokyo is the city and not an islet nearby.
            (near?.let {"&lat=${coarse(it.latitude)}&lon=${coarse(it.longitude)}&location_bias_scale=0.5"} ?: ""))

    override fun around(category:SearchCategory,center:SearchPoint,limit:Int):List<SearchResult> {
        val tags=category.tags.joinToString("") {"&osm_tag="+URLEncoder.encode(it,"UTF-8")}
        fun within(kilometres:Int)=request("reverse?lat=${coarse(center.latitude)}&lon=${coarse(center.longitude)}"+
            "&radius=$kilometres&limit=$limit&lang=$lang$tags")
        val close=within(4)
        return if(close.size>=3)close else within(40)
    }

    private fun coarse(value:Double)=TerraNetwork.approximateCoordinate(value)

    @Synchronized private fun request(path:String):List<SearchResult> {
        answers[path]?.takeIf {clock()-it.first<KEEP_MS}?.let {return it.second}
        val wait=lastRequest+GAP_MS-clock()
        if(wait in 1..GAP_MS)pause(wait)
        if(Thread.currentThread().isInterrupted)throw IOException("Search cancelled")
        lastRequest=clock()
        return parse(fetch("https://photon.komoot.io/$path")).also {answers[path]=clock() to it}
    }

    companion object {
        private const val GAP_MS=700L
        private const val KEEP_MS=10*60_000L

        private fun download(address:String):String {
            val conn=TerraNetwork.open(URL(address)).apply {
                connectTimeout=8000;readTimeout=8000
                setRequestProperty("User-Agent","TerraUnlocked (Android; OSM Photon search)")
            }
            return try {
                if(conn.responseCode!=200)throw IOException("Search answered ${conn.responseCode}")
                conn.inputStream.bufferedReader().use {it.readText()}
            } finally {conn.disconnect()}
        }

        fun parse(json:String):List<SearchResult> {
            val features=JSONObject(json).optJSONArray("features") ?: return emptyList()
            return (0 until features.length()).mapNotNull {i->
                val entry=features.optJSONObject(i) ?: return@mapNotNull null
                val at=entry.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
                val lon=at.optDouble(0,Double.NaN)
                val lat=at.optDouble(1,Double.NaN)
                if(!GpsDisplayPolicy.validCoordinate(lat,lon))return@mapNotNull null
                val p=entry.optJSONObject("properties") ?: return@mapNotNull null
                fun text(key:String)=p.optString(key).trim()
                val street=listOf(text("street"),text("housenumber")).filter {it.isNotEmpty()}.joinToString(" ")
                val name=text("name")
                val title=name.ifEmpty {street}.ifEmpty {text("city")}
                // Some mapped names consist only of invisible or punctuation characters.
                if(title.none(Char::isLetterOrDigit))return@mapNotNull null
                val address=listOf(street,text("locality").ifEmpty {text("district")},text("city"),
                    text("state").takeIf {text("city").isEmpty()}.orEmpty(),text("country"))
                    .filter {it.isNotEmpty() && it!=title}.distinct().joinToString(", ")
                val key=text("osm_key")
                val value=text("osm_value")
                val type=mapOf("N" to "node","W" to "way","R" to "relation")[text("osm_type")]
                val id=p.optLong("osm_id")
                val bounds=p.optJSONArray("extent")?.takeIf {it.length()==4}?.let {e->
                    (0..3).map {e.optDouble(it,Double.NaN)}}?.takeIf {b->b.all(Double::isFinite)}
                // Businesses and services are found like everything else, but only places that already
                // belong to exploration become objectives.
                val objective=if(type!=null && id>0 && name.isNotEmpty() && ExplorationFocus.searchable(key,value,name) &&
                    key !in AREAS)ReconObjective(GlobalObjectivePolicy.stableId(type,id),name,category(key,value),lat,lon,
                        if(value.isEmpty())address else "OpenStreetMap • $value","https://www.openstreetmap.org/$type/$id") else null
                SearchResult(title,if(name.isEmpty())"Address" else kind(key,value,text("type")),address,lat,lon,
                    bounds.takeIf {key in AREAS || (it!=null && it[2]-it[0]>.004)},objective,
                    if(type!=null && id>0)"osm_${type}_$id" else null,1/(1+.35f*i))
            }
        }

        /** Streets, districts, cities and countries are found, never explored as one point. */
        private val AREAS=setOf("place","highway","boundary","railway","aeroway")

        private fun category(key:String,value:String)=when {
            value in setOf("museum","gallery","theatre","arts_centre","artwork","cinema")->"ART"
            value in setOf("aquarium","zoo","viewpoint","park","garden","nature_reserve","beach","peak","waterfall","water","reservoir","camp_site")->"NATURE"
            key=="historic"->"HERITAGE"
            key=="building" || value=="tower"->"ARCH"
            else->"POI"
        }

        private fun kind(key:String,value:String,type:String):String {
            SearchCategory.entries.firstOrNull {"$key:$value" in it.tags}?.let {return it.label}
            return when {
                key=="highway"->"Street"
                key=="place" || key=="boundary"->when(type) {
                    "district","locality"->"District"
                    "other"->value.replace('_',' ').replaceFirstChar(Char::uppercase)
                    else->type.replaceFirstChar(Char::uppercase)
                }
                key=="building" || value=="yes"->"Building"
                key=="shop"->value.replace('_',' ').replaceFirstChar(Char::uppercase)+" shop"
                key=="office"->"Office"
                else->value.replace('_',' ').replaceFirstChar(Char::uppercase)
            }
        }
    }
}

/** Ordering and merging rules, free of network and Android. */
internal object SearchRanking {
    /** Below this a result does not really answer the query. */
    const val GOOD=.62f
    const val TRUSTED=.78f
    const val NEARBY_METRES=40_000.0

    fun metres(from:SearchPoint,to:SearchResult)=
        GlobalObjectivePolicy.distanceMetres(from.latitude,from.longitude,to.latitude,to.longitude)

    fun match(query:SearchWords,result:SearchResult):Float {
        val text=SearchText.score(query.words,result.title,"${result.address} ${result.alias}")
        // The source compares all mapped languages but answers in one: trust its first answers.
        return if(query.foreign && text<GOOD && result.prominence>.35f && result.title.all {it.code<0x250})TRUSTED else text
    }

    /**
     * The text decides first, then how well known the source considers the place, then the distance.
     */
    fun score(query:SearchWords,result:SearchResult,origin:SearchPoint?):Float {
        val text=match(query,result)
        val near=origin?.let {(1-ln(1+metres(it,result)/500)/ln(1+20_000_000/500.0)).toFloat().coerceIn(0f,1f)} ?: 0f
        val wide=if(result.kind in setOf("City","State","Country"))1f else 0f
        return text+.12f*near+.30f*result.prominence+.10f*wide+(if(result.local).08f else 0f)
    }

    /** Branches of one name and kind are listed from the closest one, in the positions they earned together. */
    fun nearestBranchFirst(ordered:List<SearchResult>,origin:SearchPoint?):List<SearchResult> {
        if(origin==null)return ordered
        val branches=ordered.filter {it.bounds==null}.groupBy {SearchText.normalize(it.title) to it.kind}
            .mapValues {(_,group)->group.sortedBy {metres(origin,it)}.iterator()}
        return ordered.map {if(it.bounds!=null)it else branches.getValue(SearchText.normalize(it.title) to it.kind).next()}
    }

    /** The same place from two sources, or one place mapped as a point and as an outline. */
    fun same(a:SearchResult,b:SearchResult):Boolean {
        val id=a.objective?.id ?: a.sourceId
        if(id!=null && id==(b.objective?.id ?: b.sourceId))return true
        val first=SearchText.normalize(a.title)
        val second=SearchText.normalize(b.title)
        val apart=metres(SearchPoint(a.latitude,a.longitude),b)
        if(first==second) {
            val reach=when {
                a.kind=="Street" && b.kind=="Street"->3_000.0
                a.bounds!=null && b.bounds!=null->30_000.0
                a.kind==b.kind || a.local!=b.local->160.0
                else->60.0
            }
            return apart<reach
        }
        return apart<60 && a.local!=b.local && first.length>4 && second.length>4 && (first in second || second in first)
    }

    /** Keeps the first of equal places. A place of the user or the catalogue wins and borrows a missing address. */
    fun merge(ordered:List<SearchResult>):List<SearchResult> {
        val kept=ArrayList<SearchResult>()
        for(result in ordered) {
            val at=kept.indexOfFirst {same(it,result)}
            if(at<0){kept+=result;continue}
            val own=if(result.local && !kept[at].local)result else kept[at]
            val other=if(own===result)kept[at] else result
            kept[at]=own.copy(address=own.address.ifBlank {other.address},bounds=own.bounds ?: other.bounds)
        }
        return kept
    }
}

/** What the search panel shows. */
internal data class SearchAnswer(val results:List<SearchResult>,val note:String?=null,val failed:Boolean=false)

/**
 * Combines the sources. A sentence is understood first, then answered with at most a few requests:
 * the query as typed, and only when that fails a corrected spelling, the local script or a worldwide search.
 */
internal class PlaceSearchEngine(private val local:LocalSearchProvider,private val online:List<SearchProvider>) {
    val attribution=online.mapNotNull {it.attribution}.distinct().joinToString(" · ")

    /** Answer from the phone alone; safe to show while the online sources are still working. */
    fun offline(raw:String,origin:SearchPoint?,limit:Int=8):SearchAnswer {
        val intent=SearchIntent.parse(raw)
        intent.coordinates?.let {return SearchAnswer(listOf(position(it)))}
        if(intent.text.length<2)return SearchAnswer(emptyList())
        val named=local.find(intent.text,origin,limit)
        val kinds=if(intent.category!=null && intent.around==null && origin!=null)
            local.around(intent.category,origin,limit) else emptyList()
        return SearchAnswer(rank(intent.text,named,origin).plus(kinds).let(SearchRanking::merge).take(limit).map {measured(it,origin)})
    }

    /** Blocking; call from a worker thread. [cancelled] is asked before every further request. */
    fun search(raw:String,origin:SearchPoint?,limit:Int=10,cancelled:()->Boolean={false}):SearchAnswer {
        val intent=SearchIntent.parse(raw)
        intent.coordinates?.let {return SearchAnswer(listOf(position(it)))}
        if(intent.text.isBlank())return SearchAnswer(emptyList())
        return if(intent.category!=null)byCategory(intent,intent.category,origin,limit,cancelled)
        else byName(intent.text,origin,limit,cancelled)
    }

    private fun byCategory(intent:SearchIntent,category:SearchCategory,origin:SearchPoint?,limit:Int,
        cancelled:()->Boolean):SearchAnswer {
        var center=origin
        var where:String?=null
        if(intent.around!=null) {
            val place=byName(intent.around,origin,1,cancelled).results.firstOrNull()
            // "Coffee House in ..." may still be a name: fall back to a plain search.
                ?: return byName(intent.text,origin,limit,cancelled)
            center=SearchPoint(place.latitude,place.longitude)
            where=place.title
        }
        if(center==null)return byName(intent.text,null,limit,cancelled)
        if(cancelled())return SearchAnswer(emptyList())
        val answers=ask {it.around(category,center,limit*2)}
        val found=(local.around(category,center,limit)+answers.first)
            .sortedBy {SearchRanking.metres(center,it)}
        // A bare word can be a name too: "Atlantis Hotel" stays reachable through its exact match.
        val named=if(intent.around==null)local.find(intent.text,origin,3).filter {
            SearchText.normalize(it.title)==SearchText.normalize(intent.text)} else emptyList()
        return SearchAnswer(SearchRanking.merge(named+found).take(limit).map {measured(it,origin)},
            category.label.uppercase()+(where?.let {" NEAR $it"} ?: " NEARBY"),answers.second)
    }

    private fun byName(text:String,origin:SearchPoint?,limit:Int,cancelled:()->Boolean):SearchAnswer {
        val pool=ArrayList(local.find(text,origin,limit))
        var failed=false
        var best=text
        fun good(query:String)=pool.any {SearchRanking.match(SearchWords(query),it)>=GOOD_ANSWER}
        fun attempt(query:String,near:SearchPoint?):Boolean {
            if(cancelled())return true
            val answer=ask {it.find(query,near,15)}
            failed=answer.second
            pool+=answer.first
            if(good(query)){best=query;return true}
            return failed
        }
        if(!attempt(text,origin)) {
            val words=SearchText.tokens(text)
            val corrected=SearchText.correct(words,local.vocabulary)
            // A street followed by its city: look for the street around that city.
            val city=if(words.size>=2)words.last() else null
            val done=(corrected!=null && attempt(corrected,origin)) || (origin!=null && attempt(text,null))
            if(!done && city!=null && city.length>=4 && city.none(Char::isDigit))inCity(text,city,pool,cancelled)
        }
        val ranked=rank(best,pool,origin).ifEmpty {if(best!=text)rank(text,pool,origin) else emptyList()}
        return SearchAnswer(ranked.take(limit).map {measured(it,origin)},
            if(best!=text && ranked.isNotEmpty())"RESULTS FOR ${best.uppercase()}" else null,failed && ranked.isEmpty())
    }

    private fun inCity(text:String,city:String,pool:MutableList<SearchResult>,cancelled:()->Boolean) {
        if(cancelled())return
        val center=ask {it.find(city,null,5)}.first.take(2)
            .firstOrNull {it.kind in setOf("City","Town","Village","State")} ?: return
        if(cancelled())return
        val near=SearchPoint(center.latitude,center.longitude)
        val street=text.trim().substringBeforeLast(' ')
        val country=center.address.substringAfterLast(", ")
        val script=if(country in CYRILLIC_COUNTRIES)SearchText.serbianCyrillic(street) else null
        val found=ask {it.find(script ?: street,near,15)}.first
        // The city was named, so it counts for matching even where the source uses another language.
        pool+=found.filter {SearchRanking.metres(near,it)<=30_000}.map {it.copy(alias=city+" "+center.title)}
    }

    private fun rank(query:String,found:List<SearchResult>,origin:SearchPoint?):List<SearchResult> {
        val words=SearchWords(query)
        val good=found.filter {SearchRanking.match(words,it)>=SearchRanking.GOOD}
        // The source may know another language or an old name that is not part of its answer.
        val rest=if(good.isEmpty())found.filter {it.prominence>.5f} else emptyList()
        return SearchRanking.nearestBranchFirst(
            SearchRanking.merge((good+rest).sortedByDescending {SearchRanking.score(words,it,origin)}),origin)
    }

    private fun ask(question:(SearchProvider)->List<SearchResult>):Pair<List<SearchResult>,Boolean> {
        val answers=online.map {runCatching {question(it)}}
        return answers.flatMap {it.getOrDefault(emptyList())} to (answers.isNotEmpty() && answers.all {it.isFailure})
    }

    private fun measured(result:SearchResult,origin:SearchPoint?)=
        if(origin==null)result else result.copy(distance=SearchRanking.metres(origin,result))

    private fun position(at:Pair<Double,Double>)=SearchResult(
        "%.5f, %.5f".format(java.util.Locale.US,at.first,at.second),"Coordinates","",at.first,at.second)

    private companion object {
        const val GOOD_ANSWER=.76f
        val CYRILLIC_COUNTRIES=setOf("Serbia","Bosnia and Herzegovina","Montenegro","Serbien","Serbie")
    }
}
