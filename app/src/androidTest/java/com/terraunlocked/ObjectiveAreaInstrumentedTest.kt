package com.terraunlocked

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.geojson.Feature

@RunWith(AndroidJUnit4::class)
class ObjectiveAreaInstrumentedTest {
    @Test fun realJltParkHasASelectableFootprintAndFloatingMarkerInBothModes() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val app=inst.targetContext
        val source=app.assets.open("jlt-park.geojson").bufferedReader().use {Feature.fromJson(it.readText())}
        val park=ReconObjectives.all.first {it.id=="jltpark"}
        val area=checkNotNull(DestinationAreaPolicy.find(listOf(source),park.longitude,park.latitude))
        assertEquals(66,area.polygons.single().first().size)
        assertNull(DestinationAreaPolicy.find(listOf(source),55.1411068,25.0690127))
        inst.runOnMainSync {
            val previous=MapMarkerPolicy.night
            try {
                for(night in listOf(false,true))for(tilt in listOf(0.0,37.0,53.0)) {
                    MapMarkerPolicy.night=night
                    val camera=HologramCamera(900,1400,tilt,37.0,park.latitude,park.longitude,24e6)
                    val anchor=checkNotNull(camera.project(park.latitude,park.longitude,0.0))
                    val hud=BuildingHologramView(app){camera}
                    hud.layout(0,0,900,1400)
                    val bitmap=Bitmap.createBitmap(900,1400,Bitmap.Config.ARGB_8888)
                    val canvas=Canvas(bitmap)
                    hud.updateMarkers(listOf(FloatingObjective(park,0.0,false)))
                    hud.draw(canvas)
                    assertEquals(park,hud.hitMarker(anchor.x,anchor.y))
                    hud.update(BuildingHologram(park,null,area))
                    SystemClock.sleep(155)
                    bitmap.eraseColor(Color.TRANSPARENT)
                    hud.draw(canvas)
                    assertNull(hud.hitMarker(anchor.x,anchor.y))
                    assertEquals(park,hud.hit(anchor.x,anchor.y))
                    assertTrue(Color.alpha(bitmap.getPixel(anchor.x.toInt()+10,anchor.y.toInt()+7))>10)
                    bitmap.recycle()
                }
            } finally {
                MapMarkerPolicy.night=previous
            }
        }
    }
}
