package com.terraunlocked

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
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

/** Marks are left, opened and moved; a journal photo leads to its place; a visited place gets a nicer photo. */
@RunWith(AndroidJUnit4::class)
class FieldMarkInstrumentedTest {
    @Test fun marksPhotosAndTheJournalStayOnTheMap() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "living").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        val display = app.getSharedPreferences("terra_display_options_v1", 0)
        display.edit().putBoolean("tilted_map", true).putFloat("last_pitch", 40f).putString(MapEnvironmentChoice.PREFERENCE, "VICE_CITY").commit()
        val touched = listOf("terra_objectives_v1", "terra_notes_v1").map { app.getSharedPreferences(it, Context.MODE_PRIVATE) }
        val before = touched.map { HashMap(it.all) }
        val made = ArrayList<File>()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun <T> field(name: String): T = @Suppress("UNCHECKED_CAST") (activity.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity) as T)
        fun call(name: String, vararg args: Any?) = inst.runOnMainSync {
            activity.javaClass.declaredMethods.first { it.name == name && it.parameterTypes.size == args.size }.apply { isAccessible = true }.invoke(activity, *args)
        }
        fun shot(name: String) = File(out, "$name.jpg").outputStream().use { inst.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.JPEG, 90, it) }
        fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
        fun card(): View? = field("expeditionCard")
        fun texts() = card()?.let { c -> views(c).filterIsInstance<TextView>().map { it.text.toString() } } ?: emptyList()
        fun press(text: String) = inst.runOnMainSync { views(card()!!).filterIsInstance<TextView>().first { it.text.toString() == text }.performClick() }
        fun photo(name: String, sample: String): String {
            val file = File(app.filesDir, name); made.add(file)
            val picture = app.assets.open("place-cards/$sample.webp").use { BitmapFactory.decodeStream(it) }
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            return name
        }
        try {
            val map = field<FreeRotationMapView>("map")
            val fog = field<DiscoveryFogOverlay>("fogOverlay")
            val store = field<ObjectiveStore>("objectiveStore")
            val journal = FieldNotes(app)
            val spots = listOf(25.0801 to 55.1407, 25.0786 to 55.1391, 25.0779 to 55.1412, 25.0794 to 55.1421, 25.0770 to 55.1398)
            val old = listOf("★", "↻", "♨", "◐", "✎")
            val start = System.currentTimeMillis() - 90_000_000L
            journal.save(spots.mapIndexed { i, (lat, lon) -> FieldNote(lat, lon, FieldMark.of(old[i], "POI").title, "POI", "", start + i, old[i]) })
            // A place that was already visited, with its first photo.
            val visited = ReconObjectives.all.first { it.category != "SAVED" && it.id.matches(Regex("[A-Za-z0-9_-]+")) }
            val first = photo("mission_${visited.id}_${start}.jpg", "park")
            journal.save(journal.load() + FieldNote(visited.latitude, visited.longitude, visited.name, "CHECKPOINT", "", start + 20, "⚑", listOf(first)))
            store.complete(visited.id)
            inst.runOnMainSync {
                activity.javaClass.getDeclaredField("followUser").apply { isAccessible = true }.set(activity, false)
                field<MutableList<FieldNote>>("notes").apply { clear(); addAll(journal.load()) }
                map.setMapOrientation(0f, false); map.controller.setZoom(16.2); map.controller.setCenter(GeoPoint(25.0787, 55.1405))
                fog.currentPosition = GeoPoint(25.0790, 55.1400); map.invalidate()
            }
            SystemClock.sleep(6_000); shot("mark-map")
            assertTrue(field<List<*>>("markHits").size >= 5)

            // Leaving a mark.
            val place = GeoPoint(25.0789, 55.1405)
            call("showMarkSheet", place, null, "POI"); SystemClock.sleep(2_500)
            assertTrue("Leave the mark" in texts())
            inst.runOnMainSync { views(card()!!).first { it.contentDescription == "Lookout" }.performClick() }
            SystemClock.sleep(500); shot("mark-add")
            assertTrue(FieldMark.LOOKOUT.line in texts())
            press("Leave the mark"); assertNull(card())
            val left = journal.load().last()
            assertEquals("☀", left.icon); assertEquals("Lookout", left.title); assertEquals(place.latitude, left.latitude, 1e-9)

            // Its photo comes first once it has one.
            val withPhoto = left.copy(attachments = listOf(photo("marker_${left.time}_1.jpg", "beach")), body = "Go after five. The light comes in low.")
            journal.save(journal.load().map { if (it.time == left.time) withPhoto else it })
            inst.runOnMainSync { field<MutableList<FieldNote>>("notes").apply { clear(); addAll(journal.load()) } }
            call("showExisting", withPhoto, true); SystemClock.sleep(3_000); shot("mark-open")
            assertTrue("Change photo" in texts())

            // Moving: only one card at the bottom, nothing else.
            press("Move"); SystemClock.sleep(2_500)
            assertEquals("MOVE", field<String>("mode"))
            assertTrue(texts().toString(), "Still where it was" in texts())
            assertTrue(field<List<View>>("mapChrome").none { it.isShown })
            assertFalse(field<View>("mapControlsToggle").isShown)
            val target = GeoPoint(25.0797, 55.1415)
            inst.runOnMainSync { map.controller.setCenter(target); map.invalidate() }
            SystemClock.sleep(1_500); shot("mark-move")
            assertTrue(texts().any { it.endsWith("m from where it was") })
            press("Cancel"); SystemClock.sleep(1_500)
            assertEquals(place.latitude, journal.load().first { it.time == left.time }.latitude, 1e-9)
            press("Move"); SystemClock.sleep(2_500)
            inst.runOnMainSync { map.controller.setCenter(target); map.invalidate() }
            SystemClock.sleep(500); press("Leave it here"); SystemClock.sleep(1_500)
            val moved = journal.load().first { it.time == left.time }
            assertEquals(target.latitude, moved.latitude, 1e-5); assertEquals(target.longitude, moved.longitude, 1e-5)
            assertEquals(withPhoto.attachments, moved.attachments)
            assertEquals("VIEW", field<String>("mode"))
            assertTrue(field<List<View>>("mapChrome").any { it.isShown })
            call("closeExpeditionCard")

            // A photo in the journal leads to the place where it was taken.
            call("showExpeditionJournal"); SystemClock.sleep(1_500); shot("mark-journal")
            val visit = journal.load().first { it.kind == "CHECKPOINT" }
            var row = inst.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText(visit.title).first()
            while (!row.isClickable) row = row.parent
            row.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); SystemClock.sleep(4_000)
            assertTrue(visit.title in texts()); shot("mark-visit")
            var seen = PointF()
            inst.runOnMainSync { seen = map.toMapScreen(map.projection.toPixels(GeoPoint(visit.latitude, visit.longitude), android.graphics.Point())) }
            assertTrue("place at $seen", seen.x > map.width * .3f && seen.x < map.width * .7f && seen.y > 0 && seen.y < map.height * .55f)

            // A nicer photo of a visited place from the gallery: still visited, the old one is kept.
            val picked = photo("picked_test.jpg", "tower")
            activity.javaClass.getDeclaredField("objectivePhotoTargetId").apply { isAccessible = true }.set(activity, visited.id)
            call("onActivityResult", 97, android.app.Activity.RESULT_OK, Intent().setData(android.net.Uri.fromFile(File(app.filesDir, picked))))
            SystemClock.sleep(3_000); shot("mark-changed")
            val after = journal.load().first { it.kind == "CHECKPOINT" }
            assertNull("two cards at once", card())
            made.addAll(after.attachments.map { File(app.filesDir, it) })
            assertEquals(2, after.attachments.size); assertEquals(first, after.attachments.first()); assertEquals(visit.time, after.time)
            assertEquals(after.attachments.last(), ObjectivePhotoPolicy.candidates(visited, journal.load(), true).first())
            assertTrue(store.completed(visited.id)); assertTrue(File(app.filesDir, picked).exists())

            // From the gallery alone nothing becomes visited.
            val other = ReconObjectives.all.first { !store.completed(it.id) }
            activity.javaClass.getDeclaredField("objectivePhotoTargetId").apply { isAccessible = true }.set(activity, other.id)
            call("onActivityResult", 97, android.app.Activity.RESULT_OK, Intent().setData(android.net.Uri.fromFile(File(app.filesDir, picked))))
            assertFalse(store.completed(other.id))

            // The same marks by day.
            display.edit().putString(MapEnvironmentChoice.PREFERENCE, "DAY").commit()
            call("applyAdaptiveMapStyle", true)
            call("dismissMapSelection"); call("closeExpeditionCard")
            inst.runOnMainSync { map.controller.setZoom(16.2); map.controller.setCenter(GeoPoint(25.0787, 55.1405)); map.invalidate() }
            SystemClock.sleep(6_000); shot("mark-day")
        } finally {
            display.edit().remove(MapEnvironmentChoice.PREFERENCE).commit()
            inst.runOnMainSync { activity.finish() }
            SystemClock.sleep(500)
            made.forEach { it.delete() }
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
