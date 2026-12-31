package com.terraunlocked

import android.content.Intent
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

/** The guide of the first walk: it follows the state, steps aside for other cards and never comes back once closed. */
@RunWith(AndroidJUnit4::class)
class FirstWalkInstrumentedTest {
    @Test fun guideFollowsTheFirstWalkAndStepsAside() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val first = app.getSharedPreferences("terra_first_run_v1", 0)
        first.edit().putBoolean("seen", true).putBoolean("guide", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_tracking_state", 0).edit().remove("walk_start").commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun member(name: String) = activity.javaClass.getDeclaredField(name).apply { isAccessible = true }
        fun <T> field(name: String): T = @Suppress("UNCHECKED_CAST") (member(name).get(activity) as T)
        fun call(name: String) = activity.javaClass.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)
        fun texts(v: View): List<String> = if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else listOfNotNull((v as? TextView)?.text?.toString())
        fun guide() = field<View?>("guideCard")
        val fog = field<DiscoveryFogOverlay>("fogOverlay")
        val records = field<MutableList<DiscoveryPoint>>("records")
        try {
            SystemClock.sleep(2_500)
            inst.runOnMainSync {
                records.clear()
                fog.currentPosition = GeoPoint(25.0790, 55.1400)
                call("refresh")
                assertTrue(texts(guide()!!).containsAll(listOf("You are here", "START WALKING")))
            }
            val place = ReconObjectives.all.first { it.id == "almas" }
            inst.runOnMainSync { activity.javaClass.getDeclaredMethod("showObjective", ReconObjective::class.java).apply { isAccessible = true }.invoke(activity, place) }
            SystemClock.sleep(2_500)
            assertEquals(View.GONE, guide()!!.visibility)
            inst.runOnMainSync { call("dismissMapSelection") }
            SystemClock.sleep(1_500)
            assertEquals(View.VISIBLE, guide()!!.visibility)
            val now = System.currentTimeMillis()
            app.getSharedPreferences("terra_tracking_state", 0).edit().putLong("walk_start", now - 120_000).commit()
            inst.runOnMainSync {
                member("tracking").set(activity, true)
                call("refresh")
                assertTrue(texts(guide()!!).contains("Now walk"))
                for (i in 0..12) records += DiscoveryPoint(25.0790 + i * .00006, 55.1400, false, now - 110_000 + i * 6_000L, 6f, 1.3f, 95)
                call("refresh")
                assertTrue(texts(guide()!!).contains("Your first ground"))
                fun views(v: View): List<View> = if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else listOf(v)
                views(guide()!!).first { (it as? TextView)?.text == "GOT IT" }.performClick()
                call("refresh")
                assertNull(guide())
                member("tracking").set(activity, false)
            }
            assertFalse(first.contains("guide"))
        } finally {
            app.getSharedPreferences("terra_tracking_state", 0).edit().remove("walk_start").commit()
            first.edit().remove("guide").commit()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
