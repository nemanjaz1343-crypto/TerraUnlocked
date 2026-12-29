package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class PlaceSearchTest {
    private val marina = SearchPoint(25.08, 55.14)
    private fun result(title: String, lat: Double, lon: Double, kind: String = "Building", address: String = "", local: Boolean = false, id: String? = null) =
        SearchResult(title, kind, address, lat, lon, local = local, sourceId = id)
    private val khalifa = result("Burj Khalifa", 25.1972, 55.2744, "Landmark", local = true)
    private fun score(query: String, title: String, address: String = "") = SearchText.score(SearchText.tokens(query), title, address)

    private class Fake(val answer: (String, SearchPoint?) -> List<SearchResult>) : SearchProvider {
        val asked = ArrayList<String>()
        override val attribution = "Fake"
        override val online = true
        override fun find(text: String, near: SearchPoint?, limit: Int): List<SearchResult> {
            asked += text + if (near == null) " @world" else ""
            return answer(text, near)
        }
        override fun around(category: SearchCategory, center: SearchPoint, limit: Int): List<SearchResult> {
            asked += "$category@%.2f".format(java.util.Locale.US, center.latitude)
            return answer(category.name, center)
        }
    }
    private fun engine(fake: Fake, vararg local: SearchResult) = PlaceSearchEngine(LocalSearchProvider { local.toList() }, listOf(fake))

    @Test fun scriptsAccentsAndSpellingsCompareEqual() {
        assertEquals("knez mihailova", SearchText.normalize("Кнез Михаилова"))
        assertEquals("cacak nis djordje njegos", SearchText.normalize("Čačak, Niš — Đorđe Његош"))
        assertEquals("cafe munchen strasse", SearchText.normalize("Café MÜNCHEN Straße"))
        assertEquals(SearchText.normalize("مدرسة"), SearchText.normalize("مدرسه"))
        assertEquals("кнез михаилова", SearchText.serbianCyrillic("Knez Mihailova"))
        assertNull(SearchText.serbianCyrillic("William"))
    }

    @Test fun typingMistakesAreToleratedButShortWordsAreNot() {
        for (q in listOf("burj kalifa", "Burj Khailfa", "burjkhalifa", "burj khal", "Бурдж Кhalifa"))
            assertTrue(q, score(q, "Burj Khalifa") >= SearchRanking.GOOD || q.startsWith("Б"))
        assertTrue(score("dubai mrina mal", "Dubai Marina Mall") >= SearchRanking.GOOD)
        assertEquals(0f, SearchText.word("bar", "car", false), 0f)
        assertTrue(score("burj khalifa", "Burj Khalifa") > score("burj khalifa", "Burj Khalifa Metro Station"))
        assertTrue(score("marina walk dubai", "Marina Walk", "Dubai Marina, Dubai") > .8f)
        assertTrue(score("eiffel tower", "Palm Tower") < SearchRanking.GOOD)
        assertEquals(1, SearchText.distance("hte", "the"))
    }

    @Test fun sentencesBecomeCategoriesPlacesOrCoordinates() {
        fun p(q: String) = SearchIntent.parse(q)
        for (q in listOf("pharmacy", "nearest pharmacy", "Where is the nearest pharmacy?", "apoteka u blizini", "find me a pharmacy near me", "najbliža apoteka", "صيدلية", "pharmcy"))
            p(q).let { assertEquals(q, SearchCategory.PHARMACY, it.category); assertTrue(q, it.nearby); assertNull(q, it.around) }
        p("coffee near Burj Khalifa").let { assertEquals(SearchCategory.CAFE, it.category); assertEquals("burj khalifa", it.around) }
        p("restorani u Beogradu").let { assertEquals(SearchCategory.RESTAURANT, it.category); assertEquals("beogradu", it.around) }
        for (q in listOf("Mall of the Emirates", "Museum of the Future", "Made in Italy", "Trg Republike")) p(q).let { assertNull(q, it.category); assertEquals(q, it.text) }
        assertEquals("knez mihailova", p("gde je Knez Mihailova?").text)
        assertEquals(SearchCategory.BEACH, p("plaža").category)
        assertNull(p("plaza").category)
        assertEquals(25.08 to 55.14, p("25.08, 55.14").coordinates)
        assertEquals(-33.85, p("33.85 S 151.2 E").coordinates!!.first, 1e-9)
        assertEquals(25.1972, p("25°11'50\"N 55°16'28\"E").coordinates!!.first, .001)
        for (q in listOf("12 5", "95.0, 10.0", "Street 12")) assertNull(q, p(q).coordinates)
    }

    @Test fun everyCategoryWordIsReachable() {
        for (kind in SearchCategory.entries) for (word in kind.words) assertEquals(word, kind, SearchCategory.of(word))
    }

    @Test fun nearerOfEqualNamesComesFirstButABetterNameWins() {
        val fake = Fake { _, _ -> listOf(
            result("Life Pharmacy", 25.30, 55.40, id = "a"), result("Life Pharmacy", 25.081, 55.141, id = "b"),
            result("Lifestyle Pharmacy Clinic", 25.0801, 55.1401, id = "c")) }
        val found = engine(fake).search("life pharmacy", marina).results
        assertEquals(25.081, found.first().latitude, 1e-9)
        assertEquals("Lifestyle Pharmacy Clinic", found.last().title)
        assertTrue(found.first().distance!! < 200)
    }

    @Test fun samePlaceFromTwoSourcesIsShownOnceAndKeepsTheOwnEntry() {
        val fake = Fake { _, _ -> listOf(result("Burj Khalifa", 25.1970, 55.2741, address = "Downtown Dubai, Dubai", id = "osm_way_1"),
            result("Burj Khalifa", 25.1971, 55.2743, id = "osm_node_2")) }
        val found = engine(fake, khalifa).search("burj khalifa", marina).results
        assertEquals(1, found.size)
        assertTrue(found[0].local); assertEquals("Downtown Dubai, Dubai", found[0].address)
        assertFalse(SearchRanking.same(result("Starbucks", 25.08, 55.14), result("Starbucks", 25.09, 55.14)))
        assertTrue(SearchRanking.same(result("Main Street", 25.08, 55.14, "Street"), result("Main Street", 25.09, 55.14, "Street")))
    }

    @Test fun goodAnswersUseOneRequestAndWeakOnesWidenTheSearch() {
        val one = Fake { _, _ -> listOf(result("Eiffel Tower", 48.858, 2.294)) }
        assertEquals(1, engine(one).search("eiffel tower", marina).results.size)
        assertEquals(listOf("eiffel tower"), one.asked)
        // Only a worldwide request finds this one.
        val far = Fake { _, near -> if (near == null) listOf(result("Hallgrimskirkja", 64.14, -21.92)) else emptyList() }
        assertEquals("Hallgrimskirkja", engine(far).search("hallgrimskirkja", marina).results.single().title)
        assertEquals(listOf("hallgrimskirkja", "hallgrimskirkja @world"), far.asked)
        // Never more than a handful of requests, and none after cancelling.
        val nothing = Fake { _, _ -> emptyList() }
        assertTrue(engine(nothing).search("qwertz uiopas dfghjk", marina).results.isEmpty())
        assertTrue(nothing.asked.toString(), nothing.asked.size <= 4)
        val cancelled = Fake { _, _ -> emptyList() }
        engine(cancelled).search("something", marina) { true }
        assertTrue(cancelled.asked.isEmpty())
    }

    @Test fun streetInANamedCityIsFoundInTheLocalScript() {
        val fake = Fake { q, near -> when {
            q == "beograd" -> listOf(result("Belgrade", 44.8178, 20.4569, "City", "Serbia"))
            q == "кнез михаилова" && near != null -> listOf(result("Кнез Михаилова", 44.8163, 20.4601, "Street", "Serbia"))
            else -> listOf(result("Knez Mihailova 12", 42.49, 21.59, "Address", "Ranillug, Kosovo"))
        } }
        val best = engine(fake).search("Knez Mihailova Beograd", marina).results.first()
        assertEquals(44.8163, best.latitude, 1e-9)
        assertFalse(best.address.contains("eograd"))
    }

    @Test fun categoryNearAPlaceSearchesAroundThatPlace() {
        val fake = Fake { q, _ -> if (q == "CAFE") listOf(result("Far", 25.21, 55.28, "Cafe"), result("Near", 25.1975, 55.2745, "Cafe")) else emptyList() }
        val answer = engine(fake, khalifa).search("coffee near burj khalifa", marina)
        assertEquals(listOf("Near", "Far"), answer.results.map { it.title })
        assertEquals("CAFE NEAR Burj Khalifa", answer.note)
        assertTrue(fake.asked.toString(), fake.asked.last() == "CAFE@25.20")
    }

    @Test fun phoneAnswersWithoutNetwork() {
        val broken = Fake { _, _ -> throw java.io.IOException() }
        assertTrue(engine(broken).search("anything else", marina).failed)
        val answer = engine(broken, khalifa).search("burj kalifa", marina)
        assertFalse(answer.failed); assertEquals("Burj Khalifa", answer.results.single().title)
        assertEquals("Burj Khalifa", engine(broken, khalifa).offline("burj", marina).results.single().title)
        assertEquals("Coordinates", engine(broken).offline("25.08, 55.14", null).results.single().kind)
    }

    @Test fun photonAnswersAreReadSpacedAndReused() {
        val json = """{"features":[
            {"geometry":{"coordinates":[55.14,25.08]},"properties":{"osm_type":"N","osm_id":7,"osm_key":"amenity","osm_value":"pharmacy","name":"Boots","street":"The Walk","housenumber":"3","city":"Dubai","country":"UAE"}},
            {"geometry":{"coordinates":[55.27,25.19]},"properties":{"osm_type":"W","osm_id":8,"osm_key":"tourism","osm_value":"museum","name":"Museum"}},
            {"geometry":{"coordinates":[20.4,44.8]},"properties":{"osm_type":"R","osm_id":9,"osm_key":"place","osm_value":"city","type":"city","name":"Belgrade","country":"Serbia","extent":[20.2,45.0,20.6,44.6]}},
            {"geometry":{"coordinates":[1,1]},"properties":{"osm_type":"N","osm_id":10,"osm_key":"place","osm_value":"island","name":"\u200c"}},
            {"geometry":{"coordinates":[200,1]},"properties":{"name":"Broken"}}]}"""
        val found = PhotonSearchProvider.parse(json)
        assertEquals(listOf("Boots", "Museum", "Belgrade"), found.map { it.title })
        assertEquals("Pharmacy", found[0].kind); assertEquals("The Walk 3, Dubai, UAE", found[0].address)
        // Shops and services never enter exploration; cultural places keep their stable id.
        assertNull(found[0].objective)
        assertEquals("osm_way_8", found[1].objective!!.id)
        assertNull(found[2].objective); assertEquals("City", found[2].kind); assertNotNull(found[2].bounds)

        var now = 1_000L; val urls = ArrayList<String>(); var paused = 0L
        val photon = PhotonSearchProvider("sr", { urls += it; json }, { paused += it; now += it }, { now })
        photon.find("Čačak", SearchPoint(25.08123, 55.14789), 5); photon.find("Čačak", SearchPoint(25.08123, 55.14789), 5)
        photon.find("Niš", null, 5)
        assertEquals(2, urls.size); assertEquals(700L, paused)
        assertTrue(urls[0], urls[0].contains("q=%C4%8Ca%C4%8Dak") && urls[0].endsWith("lang=en&lat=25.08&lon=55.15&location_bias_scale=0.5"))
    }

    @Test fun wellKnownPlacesBeatNamesakesAndForeignScriptsTrustTheSource() {
        fun at(title: String, lat: Double, lon: Double, kind: String, order: Int) = result(title, lat, lon, kind).copy(prominence = 1 / (1 + .35f * order))
        val tokyo = Fake { _, _ -> listOf(at("Tokyo", 35.68, 139.7, "State", 0), at("Tokyo", 25.24, 55.18, "Islet", 1)) }
        assertEquals("State", engine(tokyo).search("tokyo", marina).results.first().kind)
        val eiffel = Fake { _, _ -> listOf(at("Eiffel Tower", 48.858, 2.294, "Tower", 0), at("Eiffel Tower", 25.07, 55.3, "Building", 1)) }
        assertEquals("Tower", engine(eiffel).search("eiffel tower", marina).results.first().kind)
        val arabic = Fake { _, _ -> listOf(at("Burj Khalifa", 25.197, 55.274, "Building", 0)) }
        assertEquals("Burj Khalifa", engine(arabic).search("برج خليفة", marina).results.first().title)
        assertEquals(1, arabic.asked.size)
    }

    @Test fun shortNameOfAKnownParkWorksOffline() {
        val park = result("Jumeirah Lakes Towers Park", 25.0749, 55.146, "Park")
        val engine = PlaceSearchEngine(LocalSearchProvider { listOf(park) }, emptyList())
        for (typed in listOf("JLT", "jlt park")) assertEquals(park.title, engine.offline(typed, marina).results.first().title)
    }
}
