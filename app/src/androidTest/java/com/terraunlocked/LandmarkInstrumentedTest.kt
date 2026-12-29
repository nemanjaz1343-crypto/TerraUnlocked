package com.terraunlocked

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint

/** Real places of Dubai Marina: few markers, every tower still selectable. Needs a network connection. */
@RunWith(AndroidJUnit4::class)
class LandmarkInstrumentedTest {
    @Test fun ordinaryTowersAppearOnlyWhenChosen() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_display_options_v1", 0).edit().putBoolean("tilted_map", true).putFloat("last_pitch", 45f).commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type = MainActivity::class.java
        fun field(name: String) = type.getDeclaredField(name).apply { isAccessible = true }
        fun call(name: String, vararg a: Any): Any? = type.declaredMethods.first { it.name == name && it.parameterCount == a.size }.apply { isAccessible = true }.invoke(activity, *a)
        val map = field("map").get(activity) as FreeRotationMapView
        @Suppress("UNCHECKED_CAST") fun drawn() = field("drawnObjectiveTargets").get(activity) as List<ReconObjective>
        @Suppress("UNCHECKED_CAST") fun ordinary() = call("ordinaryTowers") as Set<String>
        try {
            SystemClock.sleep(1_000)
            inst.runOnMainSync {
                call("releaseCamera"); field("followUser").setBoolean(activity, false)
                // This test is about towers; the fog would hide them all.
                (field("fogOverlay").get(activity) as DiscoveryFogOverlay).fogVisible = false
                map.controller.setZoom(16.3); map.controller.setCenter(GeoPoint(25.0785, 55.1390)); map.invalidate()
                call("refreshGlobalObjectiveRegion")
            }
            var count = 0
            val end = SystemClock.elapsedRealtime() + 45_000
            while (count < 15 && SystemClock.elapsedRealtime() < end) { SystemClock.sleep(500); inst.runOnMainSync { count = ordinary().size } }
            assertTrue("towers loaded: $count", count >= 15)
            SystemClock.sleep(2_000)
            inst.runOnMainSync {
                @Suppress("UNCHECKED_CAST") val tappable = call("tappableObjectives") as List<ReconObjective>
                // A tower beside the user does carry a marker, and the test may start among them.
                assertTrue(drawn().none { call("unmarkedTower", it) == true })
                val tower = tappable.first { call("unmarkedTower", it) == true }
                android.util.Log.i("TERRA_LANDMARK", "ordinary=$count drawn=${drawn().size} landmarks=${(field("towerChoice").get(activity) as LandmarkPolicy.Choice).landmarks.mapNotNull { id -> tappable.find { it.id == id }?.name }}")
                assertEquals(true, call("selectTappedObjective", tower))
                assertEquals(false, call("unmarkedTower", tower))
                call("dismissMapSelection")
                assertEquals(true, call("unmarkedTower", tower))
                // Beside the tower its marker appears; a few streets away it does not.
                val fog = field("fogOverlay").get(activity) as DiscoveryFogOverlay
                val here = fog.currentPosition
                fog.currentPosition = GeoPoint(tower.latitude + .0010, tower.longitude)
                assertEquals(false, call("unmarkedTower", tower))
                fog.currentPosition = GeoPoint(tower.latitude + .0018, tower.longitude)
                assertEquals(true, call("unmarkedTower", tower))
                fog.currentPosition = here
                // A visited tower keeps its marker.
                val store = field("objectiveStore").get(activity) as ObjectiveStore
                store.complete(tower.id); assertEquals(false, call("unmarkedTower", tower))
                app.getSharedPreferences("terra_objectives_v1", 0).edit().remove("done_" + tower.id).commit()
                assertEquals(true, call("unmarkedTower", tower))
            }
            // Chosen landmarks are passed on to the map, which lights their buildings.
            val basemap = field("vectorBasemap").get(activity) as VectorBasemap
            inst.runOnMainSync {
                @Suppress("UNCHECKED_CAST") val lit = VectorBasemap::class.java.getDeclaredField("landmarkBuildings").apply { isAccessible = true }.get(basemap) as Set<Long>
                android.util.Log.i("TERRA_LANDMARK", "lit=${lit.size}")
                // 23 Marina by its way, and more than the hand-picked list.
                assertTrue(1863510972L in lit && lit.size > 7)
            }
        } finally { inst.runOnMainSync { activity.finish() } }
    }
}
