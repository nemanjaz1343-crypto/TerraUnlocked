package com.terraunlocked

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.geojson.Point

@RunWith(AndroidJUnit4::class)
class BuildingHologramInstrumentedTest {
    @Test fun labelAndRoofFollowMapChangesAndFastSelectionSwitches() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val first = scene(100L, "Almas Tower", 55.1418)
        val second = scene(200L, "Neighboring tower", 55.1433)
        var camera = HologramCamera(900, 1400, 48.0, 0.0, 25.0683, 55.1418, 48e6)
        lateinit var hud: BuildingHologramView
        instrumentation.runOnMainSync {
            hud = BuildingHologramView(instrumentation.targetContext) { camera }
            hud.layout(0, 0, 900, 1400)
            hud.update(first)
        }
        SystemClock.sleep(HologramPhase.DURATION + 30)
        instrumentation.runOnMainSync {
            val bitmap = Bitmap.createBitmap(900, 1400, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            hud.draw(canvas)
            val firstRoof = roof(camera, first)
            assertEquals(first.objective, hud.hit(firstRoof.x, firstRoof.y))
            assertTrue(hud.hit(firstRoof.x, firstRoof.y - 170f) == first.objective ||
                (24 until firstRoof.y.toInt() - 40 step 6).any { hud.hit(firstRoof.x, it.toFloat()) == first.objective })

            camera = HologramCamera(900, 1400, 48.0, 33.0, 25.06855, 55.1421, 60e6)
            hud.draw(canvas)
            val moved = roof(camera, first)
            assertEquals(first.objective, hud.hit(moved.x, moved.y))

            hud.update(second)
            hud.draw(canvas)
            val next = roof(camera, second)
            assertEquals(second.objective, hud.hit(next.x, next.y))
            assertNull(hud.hit(moved.x, moved.y))

            camera = HologramCamera(900, 1400, 0.0, 95.0, 25.0684, 55.1428, 62e6)
            hud.draw(canvas)
            val topDown = roof(camera, second)
            assertEquals(second.objective, hud.hit(topDown.x, topDown.y))
            bitmap.recycle()
        }
    }

    @Test fun edgeMarkersUseScreenCoordinatesForObjectivesAndEvents() {
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val context=inst.targetContext
            val camera=HologramCamera(900,1400,48.0,0.0,25.0683,55.1418,48e6)
            val hud=BuildingHologramView(context) {camera}
            hud.layout(0,0,900,1400)
            val left=ReconObjective("edge-park","Park","NATURE",25.0683,55.1385,"","")
            val now=System.currentTimeMillis()
            val event=TerraEvent("edge-event","Concert","EVENT_CONCERT",25.0683,55.1451,
                now,now+60000,"Tonight","JLT","","")
            hud.updateMarkers(listOf(FloatingObjective(left,0.0,true)))
            hud.updateEvents(listOf(event))
            val bitmap=Bitmap.createBitmap(900,1400,Bitmap.Config.ARGB_8888)
            hud.draw(Canvas(bitmap))
            val rise=34f*context.resources.displayMetrics.density*MapMarkerPolicy.iconScale/100f*.43f
            val park=checkNotNull(camera.project(left.latitude,left.longitude,0.0))
            val music=checkNotNull(camera.project(event.lat,event.lon,0.0))
            assertTrue(park.x<30 && music.x>870)
            assertEquals(left,hud.hitMarker(park.x,park.y-rise))
            assertEquals(event,hud.hitEvent(music.x,music.y-rise)?.second?.single())
            assertNull(hud.hitMarker(450f,700f))
            bitmap.recycle()
        }
    }

    @Test fun pitchedAndRotatedTouchKeepsOriginalViewportPosition() {
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val map=FreeRotationMapView(inst.targetContext,{true},{true},{},{})
            map.layout(0,0,900,1400)
            map.setMapOrientation(47f,false)
            map.setPitchProjection(57.0)
            val now=SystemClock.uptimeMillis()
            val down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,18f,1140f,0)
            val projected=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,276f,960f,0)
            try {
                map.dispatchTouchEvent(down)
                val restored=map.screenTouch(projected)
                assertEquals(18f,restored.x,.01f)
                assertEquals(1140f,restored.y,.01f)
            } finally {
                down.recycle()
                projected.recycle()
                map.onDetach()
            }
        }
    }

    private fun roof(camera: HologramCamera, scene: BuildingHologram) = checkNotNull(camera.project(
        scene.objective.latitude, scene.objective.longitude, checkNotNull(scene.building).height
    ))

    private fun scene(id: Long, name: String, longitude: Double): BuildingHologram {
        val latitude = 25.0683
        val ring = listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1, -1 to -1).map { (x, y) ->
            Point.fromLngLat(longitude + x * 0.0002, latitude + y * 0.00015)
        }
        return BuildingHologram(ReconObjective(id.toString(), name, "ARCH", latitude, longitude, "", ""),
            DestinationBuilding(id, 135.0, listOf(ring)))
    }
}
