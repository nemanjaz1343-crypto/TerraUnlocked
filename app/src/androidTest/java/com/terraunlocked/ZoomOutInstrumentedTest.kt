package com.terraunlocked

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapView
import org.maplibre.android.offline.OfflineManager
import org.osmdroid.util.GeoPoint
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sin

/** From a street to the whole city: the walked ground stays visible and the map fills in soon. Records stay in memory only. */
@RunWith(AndroidJUnit4::class)
class ZoomOutInstrumentedTest {
    @Test fun walkedGroundStaysVisibleWhileZoomingOut() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        app.getSharedPreferences("terra_first_run_v1", 0).edit().putBoolean("seen", true).commit()
        app.getSharedPreferences("terra_updates", 0).edit().putLong("last_check", System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_display_options_v1", 0).edit().putBoolean("tilted_map", true).putFloat("last_pitch", 45f)
            .putString(MapEnvironmentChoice.PREFERENCE, "VICE_CITY").commit()
        val activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun <T> of(owner: Any, name: String): T = @Suppress("UNCHECKED_CAST") (owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as T)
        try {
            val map = of<FreeRotationMapView>(activity, "map")
            val fog = of<DiscoveryFogOverlay>(activity, "fogOverlay")
            val basemap = of<VectorBasemap>(activity, "vectorBasemap")
            val records = of<MutableList<DiscoveryPoint>>(activity, "records")
            val center = GeoPoint(25.0800, 55.1375)
            val now = System.currentTimeMillis()
            inst.runOnMainSync {
                activity.javaClass.getDeclaredField("followUser").apply { isAccessible = true }.set(activity, false)
                records.clear()
                // Months of walking: twenty thousand fixes around the marina.
                for (i in 0 until 20_000) records += DiscoveryPoint(25.0800 + .02 * sin(i * .0021), 55.1375 + .02 * sin(i * .0034), false, now - (20_000 - i) * 10_000L, 7f, 1.4f, 90)
                fog.invalidateData()
            }
            val ready = SystemClock.elapsedRealtime() + 30_000
            while (!basemap.isAvailable() && SystemClock.elapsedRealtime() < ready) SystemClock.sleep(200)
            var fullAt = 0L
            val full = MapView.OnDidFinishRenderingFrameListener { fully, _, _ -> if (fully) fullAt = SystemClock.uptimeMillis() }
            inst.runOnMainSync { basemap.view.addOnDidFinishRenderingFrameListener(full) }
            fun mask() = of<Double>(fog, "cachedZoom")
            var worstLate = 0L; var worstHidden = 0L
            for (run in 0..3) {
                val cleared = CountDownLatch(1)
                if (run < 2) inst.runOnMainSync {
                    OfflineManager.getInstance(app).clearAmbientCache(object : OfflineManager.FileSourceCallback {
                        override fun onSuccess() = cleared.countDown()
                        override fun onError(message: String) = cleared.countDown()
                    })
                } else cleared.countDown()
                cleared.await(5, TimeUnit.SECONDS)
                inst.runOnMainSync { map.controller.setZoom(16.8); map.controller.setCenter(center); map.invalidate() }
                SystemClock.sleep(4_000)
                val done = CountDownLatch(1)
                val gaps = ArrayList<Long>()
                var start = 0L; var last = 0L; var hidden = 0L; var settledAt = 0L; var masks = 0; var seen = mask()
                inst.runOnMainSync {
                    Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
                        override fun doFrame(nanos: Long) {
                            val t = nanos / 1_000_000
                            if (start == 0L) { start = t; last = t }
                            gaps += t - last
                            val part = ((t - start) / 900.0).coerceAtMost(1.0)
                            val at = mask()
                            if (at != seen) { masks++; seen = at }
                            val behind = map.zoomLevelDouble - at
                            // The old mask covers less than the screen: walked ground disappears under even fog.
                            if (fog.groundCoverage(map) < .5f) hidden += t - last
                            last = t
                            if (part < 1.0) { map.controller.setZoom(16.8 - 4.6 * part); map.invalidate() }
                            else if (settledAt == 0L && abs(behind) <= .2) settledAt = t
                            if (t - start < 6_000) Choreographer.getInstance().postFrameCallback(this) else done.countDown()
                        }
                    })
                }
                // What the eye sees in the middle and right after the gesture.
                for (wait in listOf(450L, 350L, 300L)) {
                    SystemClock.sleep(wait)
                    if (run == 3) java.io.File(app.getExternalFilesDir(null), "living").apply { mkdirs() }.resolve("zoom-$wait.jpg").outputStream().use { inst.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                }
                assertTrue(done.await(20, TimeUnit.SECONDS))
                val end = start + 900
                val late = if (settledAt == 0L) 9_999 else settledAt - end
                val sorted = gaps.drop(1).sorted()
                inst.sendStatus(2, Bundle().apply { putString("zoomOut", "run $run ${if (run < 2) "cold" else "warm"}: fog settled +$late ms, hidden $hidden ms, masks $masks, map full +${fullAt - end} ms, frame p50 ${sorted[sorted.size / 2]} p95 ${sorted[sorted.size * 95 / 100]} max ${sorted.last()}") })
                worstLate = maxOf(worstLate, late); worstHidden = maxOf(worstHidden, hidden)
            }
            inst.runOnMainSync { basemap.view.removeOnDidFinishRenderingFrameListener(full) }
            if (InstrumentationRegistry.getArguments().getString("terraMeasure") != "true") {
                assertTrue("fog settled $worstLate ms after the gesture", worstLate < 1_500)
                assertTrue("walked ground hidden for $worstHidden ms", worstHidden < 200)
            }
        } finally {
            inst.runOnMainSync { activity.finish() }
        }
    }
}
