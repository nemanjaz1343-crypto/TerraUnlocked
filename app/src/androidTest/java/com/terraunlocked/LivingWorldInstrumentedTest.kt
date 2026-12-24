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
 * Side by side review of the Living World looks: same place, same camera. Needs a network connection.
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
            .putBoolean("tilted_map", true).putFloat("last_pitch", 50f).putInt("fog_strength", 0).putString("map_light", "NIGHT").commit()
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
        fun look(variant: LivingWorldVariant?, night: Boolean) = inst.runOnMainSync {
            basemap.previewHour = if (night) 22 else 12
            app.getSharedPreferences("terra_display_options_v1", 0).edit().putString("map_light", if (night) "NIGHT" else "DAY")
                .putString(LivingWorldVariant.PREFERENCE, variant?.name.orEmpty()).commit()
            activity.javaClass.getDeclaredMethod("applyAdaptiveMapStyle", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activity, true)
        }
        val looks = listOf(null) + LivingWorldVariant.entries
        fun label(v: LivingWorldVariant?) = v?.name?.lowercase() ?: "current"
        try {
            // What a fresh install shows: the new look in Vice City, the own look in Expedition.
            fun shown() = (field(basemap, "living").get(basemap) as LivingWorldVariant?)
            fun theme(id: String) = inst.runOnMainSync {
                activity.javaClass.getDeclaredMethod("applyKitTheme", String::class.java, Boolean::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(activity, id, false)
            }
            app.getSharedPreferences("terra_display_options_v1", 0).edit().remove(LivingWorldVariant.PREFERENCE).commit()
            theme("EXPEDITION"); camera(25.0775, 55.1350, 17.2, 130f, 48.0); settle()
            assertNull(shown())
            inst.runOnMainSync { assertNull((field(basemap, "style").get(basemap) as org.maplibre.android.maps.Style).getLayer("terra-zones")) }
            theme("VICE_CITY"); settle()
            assertEquals(LivingWorldVariant.TROPICAL, shown())
            inst.runOnMainSync { assertNotNull((field(basemap, "style").get(basemap) as org.maplibre.android.maps.Style).getLayer("terra-zones")) }
            if (job == "shots") {
                val views = listOf(
                    "coast" to { camera(25.0775, 55.1350, 17.2, 130f, 48.0) },
                    "wide" to { camera(25.0790, 55.1420, 16.0, 150f, 45.0) },
                    "close" to { camera(25.0772, 55.1345, 18.6, 40f, 55.0) })
                for ((name, place) in views) {
                    place(); settle()
                    for (night in listOf(true, false)) for (v in looks) {
                        look(v, night); settle()
                        val image = inst.uiAutomation.takeScreenshot()
                        File(out, "$name-${if (night) "night" else "day"}-${label(v)}.jpg").outputStream()
                            .use { image.compress(Bitmap.CompressFormat.JPEG, 92, it) }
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
                camera(25.0800, 55.1370, 17.6, 0f, 50.0); settle(); pan(180)
                for (round in 1..2) for (v in if (round == 1) looks else looks.reversed()) {
                    look(v, true); settle(); pan(20)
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
                            label(v), round, sorted.size, sorted.size / seconds, sorted[sorted.size / 2], sorted[sorted.size * 95 / 100],
                            sorted[sorted.size * 99 / 100], used / seconds, idle, memory.totalPss / 1024, (memory.getMemoryStat("summary.graphics")?.toIntOrNull() ?: 0) / 1024))
                    })
                }
            }
        } finally {
            app.getSharedPreferences("terra_display_options_v1", 0).edit().remove(LivingWorldVariant.PREFERENCE).commit()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
