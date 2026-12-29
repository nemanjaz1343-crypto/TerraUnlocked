package com.terraunlocked

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import java.io.File

/** The day map from afar, halfway and from close by. Pictures go to the "living" folder. */
@RunWith(AndroidJUnit4::class)
class DayMapInstrumentedTest {
    @Test fun looksDifferentFromAfarAndFromCloseBy() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "living").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        val display = app.getSharedPreferences("terra_display_options_v1", 0)
        display.edit().putBoolean("tilted_map", true).putFloat("last_pitch", 52f).putString(MapEnvironmentChoice.PREFERENCE, "DAY").commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            fun <T> field(name: String): T = @Suppress("UNCHECKED_CAST") (activity.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity) as T)
            val map = field<FreeRotationMapView>("map")
            inst.runOnMainSync {
                activity.javaClass.getDeclaredField("followUser").apply { isAccessible = true }.set(activity, false)
                field<DiscoveryFogOverlay>("fogOverlay").fogVisible = false
                map.controller.setCenter(GeoPoint(25.0772, 55.1380))
            }
            val density = app.resources.displayMetrics.density
            for ((name, share, step) in listOf(Triple("far", 1f, -.5), Triple("middle", .5f, .15), Triple("near", 0f, .9))) {
                inst.runOnMainSync {
                    val now = VectorCameraPolicy.zoom(map.projection.worldMapSize, density)
                    map.controller.setZoom(map.zoomLevelDouble + DayDistance.FAR + step - now)
                    map.controller.setCenter(GeoPoint(25.0772, 55.1380)); map.invalidate()
                }
                SystemClock.sleep(if (name == "far") 7_000 else 4_500)
                assertEquals(name, share, MapMarkerPolicy.dayDistance, .02f)
                File(out, "daymap-$name.jpg").outputStream().use { inst.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.JPEG, 92, it) }
            }
        } finally {
            display.edit().remove(MapEnvironmentChoice.PREFERENCE).remove("last_pitch").commit()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
