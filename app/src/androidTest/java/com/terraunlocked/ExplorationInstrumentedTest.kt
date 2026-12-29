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
            // The card shows a light in the fog; after the first visit the fog clears and the guardian appears.
            val show = activity.javaClass.getDeclaredMethod("showPlaceCard", ReconObjective::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            val store = field<ObjectiveStore>("objectiveStore")
            fun cards(v: View): List<PlaceCardView> = if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { cards(v.getChildAt(it)) } else listOfNotNull(v as? PlaceCardView)
            fun large() = cards(field<android.app.Dialog>("placeCard").window!!.decorView).single()
            assertNotNull(PlaceGuardian.of(place))
            assertEquals(0f, cards(field<View>("hologramCard")).single().clear)
            inst.runOnMainSync { show.invoke(activity, place, false) }
            SystemClock.sleep(1_500); shot("card-fog"); assertEquals(0f, large().clear)
            try {
                inst.runOnMainSync { store.complete(place.id); show.invoke(activity, place, true) }
                SystemClock.sleep(3_500); shot("card-tower"); assertEquals(1f, large().clear)
                for ((name, category, brief) in listOf(Triple("beach", "NATURE", "OpenStreetMap • beach"), Triple("park", "NATURE", "OpenStreetMap • park"), Triple("food", "FOOD_CLASSIC", ""))) {
                    val other = place.copy(name = if (name == "park") "Al Barsha Pond Park and Community Garden" else "Example " + name, category = category, brief = brief)
                    inst.runOnMainSync { show.invoke(activity, other, false) }
                    SystemClock.sleep(1_200); shot("card-$name")
                }
                inst.runOnMainSync { field<android.app.Dialog>("placeCard").dismiss() }
                open("expandObjective"); SystemClock.sleep(2_500); shot("soul-visited")
            } finally {
                app.getSharedPreferences("terra_objectives_v1", 0).edit().remove("done_" + place.id).commit()
            }
            open("expandObjective"); SystemClock.sleep(1_500)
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
    /** Looking far over the city, the fog ends in an even haze and is not drawn out into rays. */
    @Test fun fogStaysEvenTowardsTheHorizon() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "living").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        val display = app.getSharedPreferences("terra_display_options_v1", 0)
        display.edit().putBoolean("tilted_map", true).putFloat("last_pitch", 60f).putString(MapEnvironmentChoice.PREFERENCE, "VICE_CITY").commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            val map = activity.javaClass.getDeclaredField("map").apply { isAccessible = true }.get(activity) as FreeRotationMapView
            var worst = 0
            for ((name, zoom) in listOf("near" to 15.0, "far" to 13.2)) {
                inst.runOnMainSync {
                    activity.javaClass.getDeclaredField("followUser").apply { isAccessible = true }.set(activity, false)
                    map.setMapOrientation(330f, false); map.controller.setZoom(zoom); map.controller.setCenter(GeoPoint(25.0745, 55.1450)); map.invalidate()
                }
                SystemClock.sleep(6_000)
                val picture = inst.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
                File(out, "horizon-$name.jpg").outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                for (row in listOf(.20f, .22f, .24f)) {
                    val tones = (picture.width / 8 until picture.width * 3 / 4 step 6).map { android.graphics.Color.green(picture.getPixel(it, (picture.height * row).toInt())) }.sorted()
                    // A street name or a road may cross the row, so the outer 5 % on each side do not count.
                    worst = maxOf(worst, tones[tones.size * 95 / 100] - tones[tones.size * 5 / 100])
                }
            }
            android.util.Log.i("TERRA_HORIZON", "tone range $worst")
            assertTrue("tone range $worst", worst <= 14)
        } finally {
            display.edit().remove(MapEnvironmentChoice.PREFERENCE).remove("last_pitch").commit()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
