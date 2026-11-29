package com.terraunlocked
import org.junit.Assert.*
import org.junit.Test
class DiscoveryPreferencesTest {
    private fun place(category:String)=ReconObjective("osm_node_1","Place",category,0.0,0.0,"","")
    @Test fun personalizationCanAlwaysBeDisabled() {
        val p=DiscoveryPreferences.Profile(true,setOf("ARCH"))
        assertTrue(p.matches(place("ARCH")))
        assertFalse(p.matches(place("FOOD_PREMIUM")))
        assertTrue(p.copy(enabled=false).matches(place("FOOD_PREMIUM")))
        assertTrue(p.matches(place("SAVED")))
    }
    @Test fun foodTiersRequireSourceEvidence() {
        assertEquals("FOOD_FAST",FoodPricePolicy.category(mapOf("amenity" to "fast_food")))
        assertEquals("FOOD_UNKNOWN",FoodPricePolicy.category(mapOf("amenity" to "restaurant")))
        assertEquals("FOOD_CLASSIC",FoodPricePolicy.category(mapOf("amenity" to "restaurant","price:range" to "medium")))
        assertEquals("FOOD_PREMIUM",FoodPricePolicy.category(mapOf("amenity" to "restaurant","price:range" to "high")))
        assertNull(FoodPricePolicy.category(mapOf("amenity" to "school")))
    }
    @Test fun diningServiceOverridesPriceAndMissingEvidenceStaysUnknown() {
        assertEquals("FOOD_FAST",FoodPricePolicy.category(mapOf("amenity" to "fast_food","price" to "high")))
        assertEquals("FOOD_FAST",FoodPricePolicy.category(mapOf("amenity" to "restaurant","brand" to "McDonald's")))
        assertEquals("FOOD_CLASSIC",FoodPricePolicy.category(mapOf("amenity" to "restaurant","table_service" to "yes")))
        assertEquals("FOOD_PREMIUM",FoodPricePolicy.category(mapOf("amenity" to "restaurant","michelin:stars" to "2")))
        assertEquals("FOOD_UNKNOWN",FoodPricePolicy.category(mapOf("amenity" to "cafe","price" to "high")))
    }
}
