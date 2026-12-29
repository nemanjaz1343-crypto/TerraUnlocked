package com.terraunlocked

/** A kind of place people search for, with its words in several languages and its OpenStreetMap tags. */
internal enum class SearchCategory(val label:String,val tags:List<String>,words:String) {
    RESTAURANT("Restaurant",listOf("amenity:restaurant"),"restaurant,restaurants,food,places to eat,dinner,lunch,restoran,restorani,hrana,مطعم,مطاعم,ristorante,restaurante"),
    CAFE("Cafe",listOf("amenity:cafe"),"cafe,cafes,coffee,coffee shop,kafic,kafici,kafe,kafa,kafana,مقهى,قهوه,kaffee"),
    FAST_FOOD("Fast food",listOf("amenity:fast_food"),"fast food,burger,burgers,shawarma,brza hrana,وجبات سريعه"),
    BAR("Bar",listOf("amenity:bar","amenity:pub","amenity:nightclub"),"bar,bars,pub,pubs,nightclub,night club,nightlife,klub,barovi,nocni klub"),
    BAKERY("Bakery",listOf("shop:bakery"),"bakery,bakeries,pekara,pekare,مخبز,backerei,boulangerie"),
    SUPERMARKET("Supermarket",listOf("shop:supermarket","shop:convenience"),"supermarket,supermarkets,grocery,groceries,prodavnica,samoposluga,بقاله,سوبرماركت"),
    MALL("Mall",listOf("shop:mall","shop:department_store"),"mall,malls,shopping,shopping mall,trzni centar,مول"),
    PHARMACY("Pharmacy",listOf("amenity:pharmacy"),"pharmacy,pharmacies,drugstore,chemist,apoteka,apoteke,ljekarna,صيدليه,صيدليات,apotheke,pharmacie,farmacia"),
    HOSPITAL("Hospital",listOf("amenity:hospital","amenity:clinic"),"hospital,hospitals,clinic,emergency room,bolnica,bolnice,klinika,مستشفي,عياده,krankenhaus"),
    DOCTOR("Doctor",listOf("amenity:doctors","amenity:dentist"),"doctor,doctors,dentist,lekar,doktor,zubar,طبيب"),
    ATM("ATM",listOf("amenity:atm"),"atm,atms,cash machine,bankomat,bankomati,صراف"),
    BANK("Bank",listOf("amenity:bank"),"bank,banks,banka,banke,بنك"),
    FUEL("Fuel",listOf("amenity:fuel"),"fuel,petrol,gas station,petrol station,benzinska,benzinska pumpa,pumpa,محطه بنزين,tankstelle"),
    CHARGING("EV charging",listOf("amenity:charging_station"),"ev charging,charging station,ev charger,punjac za auto"),
    PARKING("Parking",listOf("amenity:parking"),"parking,car park,parkiraliste,موقف"),
    HOTEL("Hotel",listOf("tourism:hotel","tourism:hostel","tourism:guest_house"),"hotel,hotels,hostel,accommodation,hoteli,smestaj,فندق,فنادق"),
    METRO("Station",listOf("railway:station"),"metro,metro station,subway,train station,railway station,metro stanica,zeleznicka stanica,مترو"),
    BUS("Bus stop",listOf("highway:bus_stop","amenity:bus_station"),"bus,bus stop,bus station,autobuska stanica,autobus,stajaliste"),
    AIRPORT("Airport",listOf("aeroway:aerodrome"),"airport,airports,aerodrom,مطار,flughafen,aeroport"),
    MUSEUM("Museum",listOf("tourism:museum","tourism:gallery"),"museum,museums,gallery,galleries,muzej,muzeji,galerija,متحف"),
    LANDMARK("Landmark",listOf("tourism:attraction","historic:monument","historic:castle","historic:memorial"),"landmark,landmarks,attraction,attractions,sights,things to do,sightseeing,monument,znamenitost,znamenitosti,spomenik"),
    VIEWPOINT("Viewpoint",listOf("tourism:viewpoint"),"viewpoint,viewpoints,view point,vidikovac,vidikovci"),
    PARK("Park",listOf("leisure:park","leisure:garden","leisure:nature_reserve"),"park,parks,garden,gardens,parkovi,basta,حديقه"),
    BEACH("Beach",listOf("natural:beach","leisure:beach_resort"),"beach,beaches,plaze,شاطي"),
    PLAYGROUND("Playground",listOf("leisure:playground"),"playground,playgrounds,igraliste,decje igraliste"),
    GYM("Gym",listOf("leisure:fitness_centre","leisure:sports_centre"),"gym,gyms,fitness,teretana,teretane,sports centre,sports center"),
    CINEMA("Cinema",listOf("amenity:cinema","amenity:theatre"),"cinema,movie theater,movies,theatre,theater,bioskop,pozoriste,سينما"),
    WORSHIP("Place of worship",listOf("amenity:place_of_worship"),"mosque,mosques,church,churches,temple,synagogue,dzamija,crkva,crkve,manastir,مسجد,كنيسه"),
    SCHOOL("School",listOf("amenity:school","amenity:university","amenity:college"),"school,schools,university,college,skola,skole,fakultet,univerzitet,مدرسه,جامعه"),
    LIBRARY("Library",listOf("amenity:library"),"library,libraries,biblioteka,مكتبه"),
    POLICE("Police",listOf("amenity:police"),"police,police station,policija,شرطه,polizei"),
    POST("Post office",listOf("amenity:post_office"),"post office,posta,بريد"),
    TOILET("Toilets",listOf("amenity:toilets"),"toilet,toilets,restroom,wc,toalet,javni toalet");

    /** Written the way [SearchText.normalize] writes a query. */
    val words=words.split(',').map(SearchText::normalize).toSet()

    companion object {
        fun of(text:String):SearchCategory? {
            entries.firstOrNull {text in it.words}?.let {return it}
            if(text.length<6 || ' ' in text)return null
            // One mistyped letter is accepted only for longer words, and only when a single kind fits.
            val close=entries.filter {kind->kind.words.any {it.length>=6 && ' ' !in it && SearchText.distance(text,it,1)<=1}}
            return close.singleOrNull()
        }
    }
}

/** What a typed sentence asks for. */
internal data class SearchIntent(
    val raw:String,
    /** The query without filler words; the original spelling is kept for online providers. */
    val text:String,
    val category:SearchCategory?=null,
    /** The category is wanted around the user or the viewed map. */
    val nearby:Boolean=false,
    /** The user asked for their own surroundings, not for the viewed map. */
    val atUser:Boolean=false,
    /** The category is wanted around this named place. */
    val around:String?=null,
    val coordinates:Pair<Double,Double>?=null
) {
    companion object {
        private val lead=Regex("""^(please |hey )?(where is|where are|wheres|where can i find|where can i get|show me|show|find me|find|search for|look for|take me to|navigate to|go to|directions to|i need|i want|gde je|gde se nalazi|gde su|gde ima|pronadji mi|pronadji|nadji mi|nadji|pokazi mi|pokazi|trazim|vodi me do|vodi me na|اين) +""")
        private val article=Regex("""^(the nearest|nearest|closest|the closest|a|an|the|some|any|best|good|najblizi|najbliza|najblize|najbolji|najbolja|neki|neka|اقرب) +""")
        private val nearest=Regex("""(^| )(nearest|closest|najblizi|najbliza|najblize|اقرب)( |$)""")
        private val here=Regex("""( |^)(near me|nearby|close by|close to me|around me|around here|near here|in the area|u blizini|blizu mene|oko mene|ovde|u okolini|بالقرب مني|قريب)$""")
        private val relation=Regex("""^(.+?) (near to|near|nearby|close to|next to|around|in|at|by|blizu|kod|pored|oko|u|na|في|قرب) (.+)$""")

        fun parse(raw:String):SearchIntent {
            val typed=raw.trim().replace(Regex("\\s+")," ").trimEnd('?','!','.')
            coordinates(typed)?.let {return SearchIntent(raw,typed,coordinates=it)}
            // Without its accent the Serbian word for a beach reads as an English plaza.
            var text=SearchText.normalize(typed.replace(Regex("(?i)\\bplaža\\b"),"beach"))
            val close=nearest.containsMatchIn(text) || here.containsMatchIn(text)
            val mine=Regex("(^| )(me|mene|meni|مني)$").containsMatchIn(text)
            text=text.replace(here,"").trim()
            text=text.replace(lead,"")
            repeat(2) {text=text.replace(article,"")}
            text=text.trim()
            if(text.isEmpty())return SearchIntent(raw,typed,nearby=close,atUser=mine)
            SearchCategory.of(text)?.let {return SearchIntent(raw,text,it,nearby=true,atUser=mine)}
            // "coffee near Burj Khalifa" splits only when the first part is a kind of place,
            // so names such as "Mall of the Emirates" stay whole.
            relation.matchEntire(text)?.let {match->
                val kind=SearchCategory.of(match.groupValues[1])
                if(kind!=null)return SearchIntent(raw,text,kind,around=match.groupValues[3])
            }
            // Keep the user's own spelling when no filler was removed.
            val whole=text==SearchText.normalize(typed)
            return SearchIntent(raw,if(whole)typed else text,nearby=close,atUser=mine)
        }

        private val decimal=Regex("""^\(?\s*([+-]?\d{1,2}(?:\.\d+)?)\s*°?\s*([NS])?\s*[,; ]\s*([+-]?\d{1,3}(?:\.\d+)?)\s*°?\s*([EW])?\s*\)?$""",RegexOption.IGNORE_CASE)
        private val degrees=Regex("""^(\d{1,2})\s*°\s*(\d{1,2})\s*['′]\s*(?:(\d{1,2}(?:\.\d+)?)\s*(?:"|″|''))?\s*([NS])\s*[,; ]?\s*(\d{1,3})\s*°\s*(\d{1,2})\s*['′]\s*(?:(\d{1,2}(?:\.\d+)?)\s*(?:"|″|''))?\s*([EW])$""",RegexOption.IGNORE_CASE)

        /** Decimal degrees with or without N/S/E/W, or degrees, minutes and seconds. */
        fun coordinates(raw:String):Pair<Double,Double>? {
            val text=raw.trim()
            decimal.matchEntire(text)?.groupValues?.let {g->
                // Two short whole numbers, such as a house and a floor, are not a position.
                if('.' !in g[1] && '.' !in g[3] && ',' !in text && g[2].isEmpty())return null
                val lat=g[1].toDouble()*(if(g[2].equals("S",true))-1 else 1)
                val lon=g[3].toDouble()*(if(g[4].equals("W",true))-1 else 1)
                return (lat to lon).takeIf {GpsDisplayPolicy.validCoordinate(lat,lon)}
            }
            degrees.matchEntire(text)?.groupValues?.let {g->
                fun value(d:String,m:String,s:String)=d.toDouble()+m.toDouble()/60+(s.toDoubleOrNull() ?: 0.0)/3600
                val lat=value(g[1],g[2],g[3])*(if(g[4].equals("S",true))-1 else 1)
                val lon=value(g[5],g[6],g[7])*(if(g[8].equals("W",true))-1 else 1)
                return (lat to lon).takeIf {GpsDisplayPolicy.validCoordinate(lat,lon)}
            }
            return null
        }
    }
}
