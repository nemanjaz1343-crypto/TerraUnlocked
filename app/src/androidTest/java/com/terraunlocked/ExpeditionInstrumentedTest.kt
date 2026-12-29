package com.terraunlocked

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import java.io.File

/** An expedition is offered, begun, walked light by light and written into the journal. */
@RunWith(AndroidJUnit4::class)
class ExpeditionInstrumentedTest {
    @Test fun lightsComeOutOfTheFogOneByOneAndTheWalkStaysInTheJournal() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "living").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        val display = app.getSharedPreferences("terra_display_options_v1", 0)
        display.edit().putBoolean("tilted_map", true).putFloat("last_pitch", 40f).putString(MapEnvironmentChoice.PREFERENCE, "VICE_CITY").commit()
        // Everything the test touches is put back afterwards.
        val touched = listOf("terra_journey_v1", "terra_objectives_v1", "terra_notes_v1").map { app.getSharedPreferences(it, Context.MODE_PRIVATE) }
        val before = touched.map { HashMap(it.all) }
        touched[0].edit().clear().commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun <T> field(name: String): T = @Suppress("UNCHECKED_CAST") (activity.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity) as T)
        fun call(name: String) = inst.runOnMainSync { activity.javaClass.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity) }
        fun shot(name: String) = File(out, "$name.jpg").outputStream().use { inst.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.JPEG, 90, it) }
        fun texts(v: View): List<TextView> = if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else listOfNotNull(v as? TextView)
        fun press(card: String, text: String) = inst.runOnMainSync { texts(field<View>(card)).first { it.text.toString() == text }.performClick() }
        try {
            val map = field<FreeRotationMapView>("map")
            val fog = field<DiscoveryFogOverlay>("fogOverlay")
            val journey = field<JourneyStore>("journeyStore")
            val store = field<ObjectiveStore>("objectiveStore")
            val hidden = activity.javaClass.getDeclaredMethod("hiddenByFog", ReconObjective::class.java).apply { isAccessible = true }
            fun inFog(o: ReconObjective): Boolean { var r = false; inst.runOnMainSync { r = hidden.invoke(activity, o) as Boolean }; return r }
            inst.runOnMainSync {
                field<MutableList<DiscoveryPoint>>("records").clear()
                activity.javaClass.getDeclaredField("followUser").apply { isAccessible = true }.set(activity, false)
                map.controller.setZoom(15.0); map.controller.setCenter(GeoPoint(25.0790, 55.1400))
                fog.currentPosition = GeoPoint(25.0790, 55.1400); map.invalidate()
            }
            SystemClock.sleep(5_000)
            call("showOperations"); SystemClock.sleep(4_000); shot("exp-offer")
            press("expeditionCard", "1 h"); SystemClock.sleep(2_500)
            assertTrue(texts(field<View>("expeditionCard")).any { it.text.contains("on foot") })
            press("expeditionCard", "Another"); SystemClock.sleep(500)
            press("expeditionCard", "Set out"); SystemClock.sleep(3_500); shot("exp-way")
            assertTrue(journey.guided)
            val known = ReconObjectives.all.associateBy { it.id } + GlobalObjectiveStore(app).savedObjectives().associateBy { it.id }
            val stops = journey.ids().map { known.getValue(it) }
            assertEquals(stops.first().id, store.active)
            assertFalse(inFog(stops[0]))
            assertTrue(inFog(stops.last()))
            press("expeditionCard", "Show the light"); SystemClock.sleep(3_000); shot("exp-light")
            // Visits as the camera check-in stores them.
            val notes = FieldNotes(app)
            stops.forEachIndexed { i, o ->
                val name = "mission_${o.id}_${System.currentTimeMillis() + i}.jpg"
                File(app.filesDir, name).outputStream().use { file ->
                    Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(intArrayOf(0xff2b5f84.toInt(), 0xffc97a52.toInt(), 0xff5c8a5a.toInt())[i % 3]) }.compress(Bitmap.CompressFormat.JPEG, 80, file)
                }
                notes.save(notes.load() + FieldNote(o.latitude, o.longitude, o.name, "CHECKPOINT", o.brief, System.currentTimeMillis() + i, "⚑", listOf(name)))
                store.complete(o.id)
                if (i == 0 && stops.size > 1) assertFalse(inFog(stops[1]))
                if (i == 0) { call("showOperations"); SystemClock.sleep(3_000); shot("exp-second") }
            }
            call("showOperations"); SystemClock.sleep(4_000); shot("exp-recap")
            assertFalse(journey.guided)
            assertNotNull(field<View?>("walkCard"))
            val entry = notes.load().single { it.kind == "EXPEDITION" }
            assertEquals(stops.map { it.name }, ExpeditionPlanner.names(entry.body))
            press("walkCard", "Close"); assertNull(field<View?>("walkCard"))
            call("showExpeditionJournal"); SystemClock.sleep(1_500); shot("exp-journal")
        } finally {
            display.edit().remove(MapEnvironmentChoice.PREFERENCE).commit()
            inst.runOnMainSync { activity.finish() }
            SystemClock.sleep(500)
            touched.forEachIndexed { i, prefs ->
                val edit = prefs.edit().clear()
                before[i].forEach { (key, value) ->
                    when (value) {
                        is String -> edit.putString(key, value); is Boolean -> edit.putBoolean(key, value); is Int -> edit.putInt(key, value)
                        is Long -> edit.putLong(key, value); is Float -> edit.putFloat(key, value)
                        is Set<*> -> @Suppress("UNCHECKED_CAST") edit.putStringSet(key, value as Set<String>)
                    }
                }
                edit.commit()
            }
        }
    }
}
