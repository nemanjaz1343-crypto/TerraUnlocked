package com.terraunlocked

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import java.io.File

/** The real search panel against the public Photon server. Needs a network connection. Pictures go to files/search. */
@RunWith(AndroidJUnit4::class)
class PlaceSearchInstrumentedTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    @Test fun findsOpensAndReturns() {
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "search").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_map_orientation_v1", 0).edit().putString("rotation_mode", "FREE").commit()
        app.getSharedPreferences("terra_display_options_v1", 0).edit().putBoolean("tilted_map", true)
            .putFloat("last_pitch", 45f).putString(MapEnvironmentChoice.PREFERENCE, "AUTO").commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type = MainActivity::class.java
        fun field(name: String) = type.getDeclaredField(name).apply { isAccessible = true }
        fun call(name: String) = inst.runOnMainSync { type.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity) }
        val map = field("map").get(activity) as FreeRotationMapView
        val home = GeoPoint(25.0800, 55.1400)
        fun views(): List<View> {
            val global = Class.forName("android.view.WindowManagerGlobal")
            val instance = global.getMethod("getInstance").invoke(null)
            @Suppress("UNCHECKED_CAST")
            val roots = global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<View>
            fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
            return roots.lastOrNull { r -> all(r).any { it is EditText && it.hint?.startsWith("Place, address") == true } }?.let(::all).orEmpty()
        }
        fun texts(): List<String> { var t = emptyList<String>(); inst.runOnMainSync { t = views().filterIsInstance<TextView>().map { it.text.toString() } }; return t }
        fun shot(name: String) = File(out, "$name.jpg").outputStream().use {
            inst.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.JPEG, 88, it) }
        fun reset() = inst.runOnMainSync {
            type.getDeclaredMethod("releaseCamera").apply { isAccessible = true }.invoke(activity)
            field("followUser").setBoolean(activity, false)
            map.controller.setZoom(16.0); map.controller.setCenter(home)
        }
        fun type(text: String, expect: (List<String>) -> Boolean): List<String> {
            inst.runOnMainSync { views().filterIsInstance<EditText>().first().setText(text) }
            val end = SystemClock.elapsedRealtime() + 14_000
            while (SystemClock.elapsedRealtime() < end) { SystemClock.sleep(200); texts().let { if (expect(it)) return it } }
            fail("$text -> ${texts()}"); return emptyList()
        }
        fun tap(title: String) { inst.runOnMainSync { (views().first { it is TextView && it !is EditText && it.text.toString() == title }.parent as View).performClick() } }
        try {
            SystemClock.sleep(1_200); reset(); call("showMapLookup"); SystemClock.sleep(400); shot("1-start")
            val visits = app.getSharedPreferences("terra_objectives_v1", 0).all.toString()
            type("burj kalifa") { t -> "Burj Khalifa" in t }; shot("2-typo")
            type("nearest pharmacy") { t -> t.any { it.startsWith("PHARMACY NEARBY") } }; shot("3-category")
            type("coffee near burj khalifa") { t -> t.any { it.startsWith("CAFE NEAR") } }; shot("4-near-place")
            type("Knez Mihailova Beograd") { t -> t.any { "Belgrade" in it || "Beograd" in it } && t.any { it.startsWith("Street") || it.startsWith("Address") } }; shot("5-local-script")
            type("برج خليفة") { t -> t.any { "Burj Khalifa" == it } }; shot("6-arabic")

            // A far area fits the screen and closing it returns to where the search began.
            type("Tokyo") { t -> "Tokyo" in t && t.any { it.startsWith("City") || it.startsWith("State") } }
            tap("Tokyo"); SystemClock.sleep(3_200); shot("7-tokyo")
            inst.runOnMainSync {
                assertTrue("${map.mapCenter}", GlobalObjectivePolicy.distanceMetres(35.68, 139.7, map.mapCenter.latitude, map.mapCenter.longitude) < 900_000)
                assertTrue("${map.zoomLevelDouble}", map.zoomLevelDouble < 13.5)
            }
            call("dismissMapSelection"); SystemClock.sleep(2_900)
            inst.runOnMainSync {
                assertEquals(home.latitude, map.mapCenter.latitude, .0004); assertEquals(home.longitude, map.mapCenter.longitude, .0004)
                assertEquals(16.0, map.zoomLevelDouble, .02)
            }
            // A business opens on its own card and leaves exploration data alone.
            call("showMapLookup"); SystemClock.sleep(200)
            val found = type("pharmacy") { t -> t.any { it.startsWith("PHARMACY NEARBY") } }
            val name = found[found.indexOfFirst { it.startsWith("Pharmacy  ·") } - 1]
            tap(name); SystemClock.sleep(1_800); shot("8-business")
            inst.runOnMainSync {
                assertNotNull(field("hologramCard").get(activity)); assertTrue(map.zoomLevelDouble > 15.4)
                assertNull((type.getDeclaredField("objectiveStore").apply { isAccessible = true }.get(activity) as ObjectiveStore).active?.takeIf { it == "found_place" })
            }
            assertEquals(visits, app.getSharedPreferences("terra_objectives_v1", 0).all.toString())
            call("openFoundPlace"); SystemClock.sleep(500); shot("9-details")
        } finally {
            app.getSharedPreferences("terra_display_options_v1", 0).edit().remove(MapEnvironmentChoice.PREFERENCE).commit()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
