package com.terraunlocked

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapLibreMap
import org.osmdroid.util.GeoPoint
import java.io.File
import java.util.Collections

/**
 * Side by side review of the map environments: same place, same camera. Needs a network connection.
 * Run with -e terraLivingWorld shots or -e terraLivingWorld bench. Screenshots go to files/living.
 */
@RunWith(AndroidJUnit4::class)
class LivingWorldInstrumentedTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    @Test fun compareLooks() {
        val job = InstrumentationRegistry.getArguments().getString("terraLivingWorld").orEmpty()
        assumeTrue(job.isNotEmpty())
        val app = inst.targetContext
        val out = File(app.getExternalFilesDir(null), "living").apply { mkdirs() }
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_map_orientation_v1", 0).edit().putString("rotation_mode", "FREE").commit()
        app.getSharedPreferences("terra_display_options_v1", 0).edit()
            .putBoolean("tilted_map", true).putFloat("last_pitch", 50f).putInt("fog_strength", 0).putString(RenderDetail.PREFERENCE, "FULL").commit()
        ExpeditionThemes.select(app, "VICE_CITY")
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun field(owner: Any, name: String) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }
        val map = field(activity, "map").get(activity) as FreeRotationMapView
        val basemap = field(activity, "vectorBasemap").get(activity) as VectorBasemap
        val frames = Collections.synchronizedList(ArrayList<Double>())
        var full = false
        inst.runOnMainSync {
            basemap.view.addOnDidFinishRenderingFrameListener { fully, encoding, rendering -> full = fully; frames += (encoding + rendering) * 1000 }
        }
        fun settle() {
            SystemClock.sleep(700); full = false
            inst.runOnMainSync { (field(basemap, "renderer").get(basemap) as? MapLibreMap)?.triggerRepaint() }
            val end = SystemClock.elapsedRealtime() + 25_000
            while ((!full || field(basemap, "style").get(basemap) == null) && SystemClock.elapsedRealtime() < end) SystemClock.sleep(80)
            assertTrue("map not ready", full && field(basemap, "style").get(basemap) != null)
            SystemClock.sleep(250)
        }
        fun camera(lat: Double, lon: Double, zoom: Double, bearing: Float, pitch: Double) = inst.runOnMainSync {
            map.controller.setZoom(zoom); map.controller.setCenter(GeoPoint(lat, lon))
            map.setMapOrientation(-bearing, false); basemap.setPitch(pitch); map.invalidate()
        }
        fun choose(choice: String, detail: RenderDetail = RenderDetail.FULL) = inst.runOnMainSync {
            basemap.previewHour = if (choice == "MIDNIGHT" || choice == "THEME_NIGHT") 22 else if (choice == "VICE_CITY_DUSK") 18 else 12
            app.getSharedPreferences("terra_display_options_v1", 0).edit().putString(MapEnvironmentChoice.PREFERENCE, choice)
                .putString(RenderDetail.PREFERENCE, detail.name).commit()
            activity.javaClass.getDeclaredMethod("applyAdaptiveMapStyle", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activity, true)
        }
        val choices = MapEnvironment.entries.map { it.name } + "THEME_NIGHT"
        try {
            // An environment stays the same in both interface themes; the theme colors stay available.
            fun shown() = field(basemap, "environment").get(basemap) as MapEnvironment?
            fun layer(id: String) = (field(basemap, "style").get(basemap) as org.maplibre.android.maps.Style).getLayer(id)
            fun theme(id: String) = inst.runOnMainSync {
                activity.javaClass.getDeclaredMethod("applyKitTheme", String::class.java, Boolean::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(activity, id, false)
            }
            camera(25.0775, 55.1350, 17.2, 130f, 48.0); choose("GOLDEN_HOUR"); settle()
            for (id in listOf("EXPEDITION", "VICE_CITY")) {
                theme(id); assertEquals(MapEnvironment.GOLDEN_HOUR, shown())
                inst.runOnMainSync { assertNotNull(layer("terra-cast-shadow")); assertNotNull(layer("terra-shelf")) }
            }
            choose("THEME_DAY"); settle(); assertNull(shown())
            inst.runOnMainSync { assertNull(layer("terra-zones")) }
            choose("DAYLIGHT", RenderDetail.LIGHT); settle()
            inst.runOnMainSync { assertEquals("none", layer("terra-cast-shadow")!!.visibility.value) }
            // The switch in SETTINGS > DISPLAY: on by default, off removes the windows at once.
            choose("MIDNIGHT"); settle()
            inst.runOnMainSync {
                assertEquals("visible", layer("terra-windows")!!.visibility.value)
                val prefs = app.getSharedPreferences("terra_display_options_v1", 0)
                val apply = activity.javaClass.getDeclaredMethod("applyRenderDetail").apply { isAccessible = true }
                prefs.edit().putBoolean(NightLighting.WINDOWS, false).commit(); apply.invoke(activity)
                assertEquals("none", layer("terra-windows")!!.visibility.value)
                assertEquals("none", layer("terra-window-roofs")!!.visibility.value)
                prefs.edit().remove(NightLighting.WINDOWS).commit(); apply.invoke(activity)
                assertEquals("visible", layer("terra-windows")!!.visibility.value)
            }
            choose("DAYLIGHT"); settle()
            inst.runOnMainSync { assertEquals("none", layer("terra-windows")!!.visibility.value) }
            if (job == "shots") {
                val views = listOf(
                    // The direction of the photo the evening colors were taken from.
                    "photo" to { camera(25.0715, 55.1395, 16.4, 225f, 58.0) },
                    "downtown" to { camera(25.1945, 55.2765, 16.2, 320f, 55.0) },
                    "coast" to { camera(25.0775, 55.1350, 17.2, 130f, 48.0) },
                    "wide" to { camera(25.0790, 55.1420, 16.0, 150f, 45.0) },
                    "close" to { camera(25.0772, 55.1345, 18.6, 40f, 55.0) },
                    // Explored ground along a walk, with the usual fog around it. Kept in memory only.
                    "fog" to {
                        camera(25.0790, 55.1375, 16.2, 130f, 45.0)
                        inst.runOnMainSync {
                            @Suppress("UNCHECKED_CAST") val walk = field(activity, "demo").get(activity) as MutableList<DiscoveryPoint>
                            for (i in 0..60) walk += DiscoveryPoint(25.0745 + i * .00013, 55.1325 + i * .00011, true, i * 1000L)
                            val fog = field(activity, "fogOverlay").get(activity) as DiscoveryFogOverlay
                            fog.opacity = MistPolicy.DEFAULT; fog.radiusMeters = 110.0; fog.fogVisible = true; map.invalidate()
                        }
                        SystemClock.sleep(900)
                    })
                for ((name, place) in views) {
                    place()
                    for (choice in choices) {
                        choose(choice); settle()
                        val image = inst.uiAutomation.takeScreenshot()
                        File(out, "$name-${choice.lowercase()}.jpg").outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    }
                }
            } else {
                fun pan(steps: Int) = repeat(steps) { i ->
                    val a = i * 2 * Math.PI / 180
                    inst.runOnMainSync {
                        map.controller.setCenter(GeoPoint(25.0800 + .0035 * Math.sin(a), 55.1370 + .0035 * Math.cos(a)))
                        map.setMapOrientation((i % 360) * .5f, false); map.invalidate()
                    }
                    SystemClock.sleep(14)
                }
                inst.runOnMainSync { basemap.setLitWindows(InstrumentationRegistry.getArguments().getString("terraWindows") != "no") }
                camera(25.0800, 55.1370, 17.6, 0f, 50.0); settle(); pan(180)
                for (round in 1..2) for (v in (listOf("THEME_NIGHT" to RenderDetail.FULL) + RenderDetail.entries.map { "MIDNIGHT" to it }).let { if (round == 1) it else it.reversed() }) {
                    choose(v.first, v.second); settle(); pan(20)
                    frames.clear()
                    val cpu = Process.getElapsedCpuTime(); val wall = SystemClock.elapsedRealtime()
                    pan(180)
                    val seconds = (SystemClock.elapsedRealtime() - wall) / 1000.0
                    val used = Process.getElapsedCpuTime() - cpu
                    val sorted = synchronized(frames) { frames.sorted() }
                    SystemClock.sleep(1_500); frames.clear(); SystemClock.sleep(1_500)
                    val idle = frames.size
                    val memory = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
                    inst.sendStatus(2, Bundle().apply {
                        putString("living", "%s round=%d frames=%d fps=%.0f p50=%.2f p95=%.2f p99=%.2f cpu_ms_per_s=%.0f idle_frames=%d pss_mb=%d graphics_mb=%s".format(java.util.Locale.US,
                            "${v.first} ${v.second}", round, sorted.size, sorted.size / seconds, sorted[sorted.size / 2], sorted[sorted.size * 95 / 100],
                            sorted[sorted.size * 99 / 100], used / seconds, idle, memory.totalPss / 1024, (memory.getMemoryStat("summary.graphics")?.toIntOrNull() ?: 0) / 1024))
                    })
                }
            }
        } finally {
            app.getSharedPreferences("terra_display_options_v1", 0).edit().remove(MapEnvironmentChoice.PREFERENCE).remove(RenderDetail.PREFERENCE).commit()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
