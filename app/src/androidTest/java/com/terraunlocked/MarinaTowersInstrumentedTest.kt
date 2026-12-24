package com.terraunlocked

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapLibreMap
import org.osmdroid.util.GeoPoint
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Needs a network connection for the map tiles. Leaves screenshots in files/marina. */
@RunWith(AndroidJUnit4::class)
class MarinaTowersInstrumentedTest {
    @Test fun towersReplaceTileBuildingsAndFollowTheHeightSetting() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "marina").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_map_orientation_v1", 0).edit().putString("rotation_mode", "FREE").commit()
        app.getSharedPreferences("terra_display_options_v1", 0).edit().putString("map_light", "DAY").commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun field(owner: Any, name: String) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
        val map = field(activity, "map") as FreeRotationMapView
        val basemap = field(activity, "vectorBasemap") as VectorBasemap
        var full = false
        inst.runOnMainSync { basemap.view.addOnDidFinishRenderingFrameListener { fully, _, _ -> full = fully } }
        fun settle() {
            // Tiles are laid out again in the background after a filter change.
            Thread.sleep(1_200)
            full = false
            inst.runOnMainSync { (field(basemap, "renderer") as? MapLibreMap)?.triggerRepaint() }
            val end = SystemClock.elapsedRealtime() + 20_000
            while ((!full || field(basemap, "style") == null) && SystemClock.elapsedRealtime() < end) Thread.sleep(100)
            assertTrue("map not ready", full && field(basemap, "style") != null)
        }
        fun camera(lat: Double, lon: Double, zoom: Double, bearing: Float) = inst.runOnMainSync {
            map.controller.setZoom(zoom); map.controller.setCenter(GeoPoint(lat, lon))
            map.setMapOrientation(-bearing, false); basemap.setPitch(60.0); map.invalidate()
        }
        fun setup(detailed: Boolean, height: Double?) = inst.runOnMainSync {
            basemap.setDetailedTowers(detailed); basemap.setHeightScale(height)
        }
        fun drawn(layer: String): Set<String> {
            var ids = emptySet<String>()
            inst.runOnMainSync {
                ids = (field(basemap, "renderer") as MapLibreMap)
                    .queryRenderedFeatures(RectF(0f, 0f, map.width.toFloat(), map.height.toFloat()), layer)
                    .mapNotNull { if (layer == "building-3d") it.id() else it.getNumberProperty("tower")?.toInt()?.toString() }.toSet()
            }
            return ids
        }
        fun snapshot(name: String) {
            val done = CountDownLatch(1)
            var image: Bitmap? = null
            inst.runOnMainSync { (field(basemap, "renderer") as MapLibreMap).snapshot { image = it; done.countDown() } }
            assertTrue(name, done.await(15, TimeUnit.SECONDS))
            File(out, "$name.png").outputStream().use { image!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val replaced = MarinaTowers.replacedTileIds.map { it.toString() }.toSet()
        try {
            camera(25.0880, 55.1468, 18.3, 150f)
            setup(false, null); settle()
            assertTrue("tile towers visible at first", drawn("building-3d").any { it in replaced })
            snapshot("sea-before")
            setup(true, null); settle()
            assertTrue("tile towers replaced", drawn("building-3d").none { it in replaced })
            assertTrue("other buildings stay", drawn("building-3d").isNotEmpty())
            assertTrue(drawn("terra-towers-near").size >= 5)
            snapshot("sea-after")
            setup(true, 1.0); settle(); snapshot("sea-real-height")

            camera(25.0872, 55.1452, 18.8, 170f); settle(); snapshot("west")
            camera(25.0889, 55.1478, 18.8, 20f); settle(); snapshot("east")

            // A tap on a stacked layer must select the tower, with its name and full height.
            setup(true, .5); camera(25.08685, 55.14517, 18.8, 0f); settle()
            inst.runOnMainSync {
                val name = basemap.pickedBuilding(PointF(map.width / 2f, map.height / 2f))?.second
                assertEquals("Cayan Tower", name)
            }

            setup(true, 1.0); camera(25.0870, 55.1460, 17.3, 150f); settle()
            assertTrue(drawn("terra-towers-near").isEmpty())
            assertEquals(MarinaTowers.all.size, drawn("terra-towers-far").size)
            snapshot("far-real-height")

            setup(false, null); settle()
            assertTrue(drawn("terra-towers-far").isEmpty())
            assertTrue("switch restores the tile towers", drawn("building-3d").any { it in replaced })
        } finally {
            setup(false, null)
            inst.runOnMainSync { activity.finish() }
        }
    }
}
