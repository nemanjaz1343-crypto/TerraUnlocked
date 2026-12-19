package com.terraunlocked

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CloudCatalogTest {
    private val packId="01234567-89ab-cdef-0123-456789abcdef"
    private val goalId="12345678-89ab-cdef-0123-456789abcdef"
    private val experienceId="22345678-89ab-cdef-0123-456789abcdef"
    private fun manifest(enabled:Boolean=true)=JSONObject()
        .put("schema_version",1).put("catalog_version",if(enabled) 2 else 0).put("enabled",enabled)
        .put("packs",if(enabled) JSONArray().put(JSONObject().put("id",packId)
            .put("name","Synthetic pack").put("country_code","AE").put("objective_count",1)) else JSONArray())
    private fun baseGoal()=JSONObject().put("id",goalId).put("name","Synthetic objective")
        .put("category_slug","architecture").put("latitude",10.0).put("longitude",10.0)
        .put("source_url","https://example.invalid/source").put("source_license","synthetic test")
        .put("minimum_zoom",12.0).put("attribution","Test")
    private fun pack(goal:JSONObject=baseGoal(),link:String=goalId)=JSONObject()
        .put("id",packId).put("country_code","AE").put("destinations",JSONArray().put(goal))
        .put("experiences",JSONArray().put(JSONObject().put("id",experienceId)
            .put("name","Synthetic experience").put("destination_ids",JSONArray().put(link))))

    @Test fun disabledManifestIsValidAndEmpty() {
        val m=CloudCatalogCodec.manifest(manifest(false))
        assertFalse(m.enabled);assertEquals(0L,m.version);assertTrue(m.packs.isEmpty())
    }
    @Test fun parsesPackAndStableObjectiveIds() {
        val m=CloudCatalogCodec.manifest(manifest())
        val p=CloudCatalogCodec.pack(pack(),m.packs.single())
        assertEquals("cloud_"+goalId,p.objectives.single().id)
        assertEquals("ARCH",p.objectives.single().category)
        assertEquals(listOf(goalId),p.experiences.single().destinationIds)
    }
    @Test fun rejectDisabledManifestWithContent() {
        assertThrows(IllegalArgumentException::class.java){
            CloudCatalogCodec.manifest(manifest().put("enabled",false))
        }
    }
    @Test fun rejectsUnsupportedSchema() {
        assertThrows(IllegalArgumentException::class.java){CloudCatalogCodec.manifest(manifest().put("schema_version",2))}
    }
    @Test fun rejectsInvalidCoordinates() {
        assertThrows(IllegalArgumentException::class.java){
            CloudCatalogCodec.pack(pack(baseGoal().put("latitude",91)),CloudCatalogCodec.manifest(manifest()).packs.single())
        }
    }
    @Test fun rejectsUnlicensedAndNonHttpsData() {
        val info=CloudCatalogCodec.manifest(manifest()).packs.single()
        assertThrows(IllegalArgumentException::class.java){CloudCatalogCodec.pack(pack(baseGoal().put("source_license","")),info)}
        assertThrows(IllegalArgumentException::class.java){CloudCatalogCodec.pack(pack(baseGoal().put("source_url","http://example.invalid")),info)}
    }
    @Test fun rejectsUnresolvedExperienceDestination() {
        assertThrows(IllegalArgumentException::class.java){
            CloudCatalogCodec.pack(pack(link=experienceId),CloudCatalogCodec.manifest(manifest()).packs.single())
        }
    }
    @Test fun onlyPublishableKeysAccepted() {
        assertTrue(CloudCatalogClient.validKey("sb_publishable_example1234567890"))
        assertFalse(CloudCatalogClient.validKey("sb_secret_example1234567890"))
        assertFalse(CloudCatalogClient.validKey("eyJhbGciOiJIUzI1NiJ9.fake.token"))
        assertFalse(CloudCatalogClient.validKey("password"))
    }
    @Test fun offlineBlocksCloudRequest() {
        TerraNetwork.offline=true
        try {
            assertThrows(java.io.IOException::class.java){CloudCatalogClient("sb_publishable_example1234567890").manifest()}
        } finally {TerraNetwork.offline=false}
    }
}
