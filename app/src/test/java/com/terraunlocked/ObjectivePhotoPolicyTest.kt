package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class ObjectivePhotoPolicyTest {
    private val place=ReconObjective("test_tower","Test Tower","ARCH",25.08,55.13,"","")
    private fun note(title:String,lat:Double,attachments:List<String>)=
        FieldNote(lat,55.13,title,"CHECKPOINT","",100L,"⚑",attachments)

    @Test fun legacyPhotoSurvivesCoordinateRefinementWhenNameIsUnique() {
        val notes=listOf(note("Test Tower",25.084,listOf("mission_123.jpg")))
        assertEquals(listOf("mission_123.jpg"),ObjectivePhotoPolicy.candidates(place,notes,true))
        assertTrue(ObjectivePhotoPolicy.candidates(place,notes,false).isEmpty())
    }
    @Test fun stableIdSurvivesRenameAndChoosesLatestPhoto() {
        val latest=ObjectivePhotoPolicy.filename(place.id,200)
        val notes=listOf(note("Old name",25.084,listOf(ObjectivePhotoPolicy.filename(place.id,100),latest)),
            note(place.name,25.08,listOf(ObjectivePhotoPolicy.filename("another",300))))
        assertEquals(listOf(latest,ObjectivePhotoPolicy.filename(place.id,100)),
            ObjectivePhotoPolicy.candidates(place,notes,true))
        assertEquals(0,ObjectivePhotoPolicy.noteIndex(place,notes,true))
    }
    @Test fun doNotAssociateAnotherDestinationsTaggedPhoto() {
        val notes=listOf(note(place.name,25.08,listOf("mission_another_200.jpg","../mission_999.jpg")))
        assertTrue(ObjectivePhotoPolicy.candidates(place,notes,true).isEmpty())
        assertEquals(-1,ObjectivePhotoPolicy.noteIndex(place,notes,true))
    }
}
