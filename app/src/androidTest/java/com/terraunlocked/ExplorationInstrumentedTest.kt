package com.terraunlocked

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import java.io.File

/** Places wait in the fog, a walk uncovers them and ends with a summary. Records stay in memory only. */
@RunWith(AndroidJUnit4::class)
class ExplorationInstrumentedTest {
    @Test fun walkUncoversPlacesAndEndsWithASummary() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "living").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        val display = app.getSharedPreferences("terra_display_options_v1", 0)
        // Thin fog of an earlier version.
        display.edit().remove("fog_hides_places").putInt("fog_strength", 35).putBoolean("tilted_map", true).putFloat("last_pitch", 45f)
            .putString(MapEnvironmentChoice.PREFERENCE, "VICE_CITY").commit()
        val state = app.getSharedPreferences("terra_tracking_state", 0)
        state.edit().remove("walk_start").commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun <T> field(name: String): T = @Suppress("UNCHECKED_CAST") (activity.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity) as T)
        fun call(name: String) = activity.javaClass.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)
        fun shot(name: String) = File(out, "$name.jpg").outputStream().use { inst.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.JPEG, 90, it) }
        try {
            val map = field<FreeRotationMapView>("map")
            val fog = field<DiscoveryFogOverlay>("fogOverlay")
            val records = field<MutableList<DiscoveryPoint>>("records")
            val saved = records.toList()
            assertEquals(MistPolicy.DEFAULT, fog.opacity)
            fun look(choice: String) {
                inst.runOnMainSync {
                    display.edit().putString(MapEnvironmentChoice.PREFERENCE, choice).commit()
                    activity.javaClass.getDeclaredMethod("applyAdaptiveMapStyle", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(activity, true)
                    map.invalidate()
                }
                SystemClock.sleep(5_000)
            }
            inst.runOnMainSync {
                records.clear()
                activity.javaClass.getDeclaredField("followUser").apply { isAccessible = true }.set(activity, false)
                map.controller.setZoom(15.6); map.controller.setCenter(GeoPoint(25.0800, 55.1375)); map.invalidate()
            }
            look("VICE_CITY"); shot("soul-no-position"); inst.runOnMainSync { fog.currentPosition = GeoPoint(25.0745, 55.1325); map.invalidate() }; SystemClock.sleep(1_500); shot("soul-fog-night"); look("DAY"); shot("soul-fog-day"); look("VICE_CITY")
            fun shown() = field<List<ReconObjective>>("drawnObjectiveTargets").map { it.id }.toSet()
            val before = shown()
            val start = System.currentTimeMillis() - 900_000
            inst.runOnMainSync {
                for (i in 0..60) records += DiscoveryPoint(25.0745 + i * .00013, 55.1325 + i * .00011, false, start + i * 12_000L, 7f, 1.4f, 90)
                fog.currentPosition = GeoPoint(25.0823, 55.1391); fog.clearPreview(); map.invalidate()
            }
            SystemClock.sleep(3_000)
            val after = shown()
            assertTrue("$before -> $after", after.size > before.size)
            shot("soul-after")
            // A place opens with its name, one sentence and one button; the rest waits behind More.
            val place = field<List<ReconObjective>>("drawnObjectiveTargets").let { all -> all.firstOrNull { it.id == "marinamall" } ?: all.first() }
            fun open(name: String) = inst.runOnMainSync { activity.javaClass.getDeclaredMethod(name, ReconObjective::class.java).apply { isAccessible = true }.invoke(activity, place) }
            fun texts(v: View): List<android.widget.TextView> = if (!v.isShown) emptyList() else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else listOfNotNull(v as? android.widget.TextView)
            open("showObjective"); SystemClock.sleep(3_500); shot("soul-card")
            open("expandObjective"); SystemClock.sleep(3_500); shot("soul-place")
            val card = { texts(field<View>("hologramCard")) }
            assertEquals(5, card().count { it.text.isNotBlank() })
            assertTrue(card().any { it.text == ObjectiveTeasers.forObjective(place) })
            inst.runOnMainSync { card().first { it.text == "More" }.performClick() }
            SystemClock.sleep(1_500); shot("soul-more")
            assertTrue(card().any { it.text == "Less" } && card().size > 7)
            inst.runOnMainSync { activity.javaClass.declaredMethods.first { it.name == "closeHologramCard" && it.parameterCount == 2 }.apply { isAccessible = true }.invoke(activity, true, true) }
            state.edit().putLong("walk_start", start - 1000).commit()
            inst.runOnMainSync { call("finishWalk") }
            val end = SystemClock.elapsedRealtime() + 15_000
            while (field<View?>("walkCard") == null && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100)
            assertNotNull(field<View?>("walkCard"))
            assertFalse(state.contains("walk_start"))
            SystemClock.sleep(4_000); shot("soul-end")
            look("DAY"); shot("soul-end-day")
            @Suppress("DEPRECATION") inst.runOnMainSync { activity.onBackPressed() }
            assertNull(field<View?>("walkCard"))
            // Without fog nothing is hidden.
            inst.runOnMainSync { fog.fogVisible = false; map.invalidate() }
            SystemClock.sleep(1_500)
            assertTrue(shown().size > after.size)
            inst.runOnMainSync { records.clear(); records.addAll(saved) }
        } finally {
            display.edit().remove(MapEnvironmentChoice.PREFERENCE).remove("fog_strength").commit()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
