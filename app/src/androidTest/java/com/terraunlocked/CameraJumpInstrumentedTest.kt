package com.terraunlocked

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint

@RunWith(AndroidJUnit4::class)
class CameraJumpInstrumentedTest {
    @Test fun openingAPlaceMovesInAndClosingReturnsToTheSavedView() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_map_orientation_v1", 0).edit().putString("rotation_mode", "FREE").commit()
        app.getSharedPreferences("terra_display_options_v1", 0).edit()
            .putBoolean("tilted_map", true).putFloat("last_pitch", 40f).commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type = MainActivity::class.java
        fun field(name: String) = type.getDeclaredField(name).apply { isAccessible = true }
        fun select(o: ReconObjective) = inst.runOnMainSync {
            type.getDeclaredMethod("selectTappedObjective", ReconObjective::class.java).apply { isAccessible = true }.invoke(activity, o)
        }
        fun close() = inst.runOnMainSync {
            type.getDeclaredMethod("dismissMapSelection").apply { isAccessible = true }.invoke(activity)
        }
        val map = field("map").get(activity) as FreeRotationMapView
        val home = GeoPoint(25.0760, 55.1380)
        fun start(zoom: Double) = inst.runOnMainSync {
            type.getDeclaredMethod("releaseCamera").apply { isAccessible = true }.invoke(activity)
            field("followUser").setBoolean(activity, false)
            map.controller.stopAnimation(false)
            map.controller.setZoom(zoom); map.controller.setCenter(home); map.setMapOrientation(23f, false)
        }
        fun at(p: GeoPoint, zoom: Double) = inst.runOnMainSync {
            assertEquals(zoom, map.zoomLevelDouble, .02)
            assertEquals(p.latitude, map.mapCenter.latitude, .0003)
            assertEquals(p.longitude, map.mapCenter.longitude, .0003)
            assertEquals(23f, map.mapOrientation, .1f)
            assertEquals(40.0, field("freePitch").getDouble(activity), .1)
        }
        val almas = ReconObjectives.all.single { it.id == "almas" }
        val pier = ReconObjectives.all.single { it.id == "pier7" }
        val cayan = ReconObjectives.all.single { it.id == "cayantower" }
        // Tall towers stop further away than low places, so the exact zoom depends on the loaded map.
        fun near(o: ReconObjective) = inst.runOnMainSync {
            assertTrue("zoom ${map.zoomLevelDouble}", map.zoomLevelDouble in 15.5..18.0)
            assertEquals(o.latitude, map.mapCenter.latitude, .0003)
            assertEquals(o.longitude, map.mapCenter.longitude, .0003)
        }
        fun shot(name: String) {
            val dir = java.io.File(app.getExternalFilesDir(null), "camera").apply { mkdirs() }
            java.io.File(dir, "$name.jpg").outputStream().use {
                inst.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        }
        fun point(o: ReconObjective) = GeoPoint(o.latitude, o.longitude)
        try {
            SystemClock.sleep(1_500)
            start(14.5); SystemClock.sleep(1_500); shot("before"); select(almas); SystemClock.sleep(1_100)
            near(almas)
            SystemClock.sleep(1_500); shot("almas")
            inst.runOnMainSync { assertNotNull(field("hologramCard").get(activity)) }
            close(); SystemClock.sleep(1_100)
            at(home, 14.5)

            // Quick taps on several places still return to where the first one started.
            start(15.0); select(almas); SystemClock.sleep(150); select(pier); SystemClock.sleep(150)
            close(); SystemClock.sleep(120); select(cayan); SystemClock.sleep(1_100)
            near(cayan); SystemClock.sleep(1_500); shot("cayan")
            close(); SystemClock.sleep(1_100)
            at(home, 15.0)

            // Already close: no movement in or out.
            start(18.6)
            inst.runOnMainSync { map.controller.setCenter(point(almas)) }
            select(almas); SystemClock.sleep(600)
            at(point(almas), 18.6)
            inst.runOnMainSync { assertNull(field("cameraBeforeCard").get(activity)) }
            close()

            // After a manual pan the camera belongs to the user.
            start(15.0); select(pier); SystemClock.sleep(200)
            val down = SystemClock.uptimeMillis()
            inst.runOnMainSync {
                for (i in 0..10) MotionEvent.obtain(down, down + i * 16L, if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE,
                    map.width * .5f, map.height * .5f + i * 30f, 0).let { map.dispatchTouchEvent(it); it.recycle() }
                MotionEvent.obtain(down, down + 900, MotionEvent.ACTION_UP, map.width * .5f, map.height * .5f + 300f, 0)
                    .let { map.dispatchTouchEvent(it); it.recycle() }
            }
            SystemClock.sleep(700)
            var left: Pair<Double, Double>? = null
            inst.runOnMainSync { left = map.mapCenter.latitude to map.zoomLevelDouble }
            close(); SystemClock.sleep(1_000)
            inst.runOnMainSync {
                assertEquals(left!!.first, map.mapCenter.latitude, 1e-6)
                assertEquals(left!!.second, map.zoomLevelDouble, 1e-6)
            }
        } finally {
            inst.runOnMainSync { activity.finish() }
        }
    }
}
