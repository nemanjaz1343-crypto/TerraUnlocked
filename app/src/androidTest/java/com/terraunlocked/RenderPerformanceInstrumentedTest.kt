package com.terraunlocked

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.MapLibre
import org.osmdroid.util.GeoPoint
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class RenderPerformanceInstrumentedTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val type=MainActivity::class.java
    private fun field(name:String)=type.getDeclaredField(name).apply {isAccessible=true}
    private fun hudFlag(name:String)=runCatching {
        BuildingHologramView::class.java.getDeclaredField(name).apply {isAccessible=true}
    }.getOrNull()

    private data class Frame(val total:Long,val deadline:Long,val gpu:Long)
    private data class Sample(val frames:List<Frame>,val dropped:Int)

    @Test fun controlledPanAndLayerAblations() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("terraRenderBench")=="true")
        val context=inst.targetContext
        val version=context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()
        val mistBench=InstrumentationRegistry.getArguments().getString("terraMistBench")=="true"
        val nightBench=InstrumentationRegistry.getArguments().getString("terraNightBench")=="true"
        val center=if(nightBench)GeoPoint(25.0794,55.1320) else GeoPoint(25.0690,55.1419)
        prefs(context,"terra_first_run_v1").edit().putBoolean("seen",true).commit()
        prefs(context,"terra_updates").edit().putLong("last_check",System.currentTimeMillis()).commit()
        prefs(context,"terra_map_view_v1").edit().putString("lat",center.latitude.toString())
            .putString("lon",center.longitude.toString()).putFloat("zoom",17.15f).commit()
        prefs(context,"terra_display_options_v1").edit().putString("map_environment","THEME_NIGHT")
            .putBoolean("tilted_map",true).putFloat("last_pitch",46f)
            .putInt("building_transparency",0).putInt("fog_strength",55).commit()
        ExpeditionThemes.select(context,"VICE_CITY")
        val fixture=List(900) { i ->
            DiscoveryPoint(center.latitude+((i/30)-15)*.00012,
                center.longitude+((i%30)-15)*.00012,true,1_785_000_000_000L+i)
        }
        // This workflow installs both packages onto its disposable emulator.
        DiscoveryStore(context).replaceAll(fixture)
        val activity=inst.startActivitySync(Intent(context,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val map=field("map").get(activity) as FreeRotationMapView
        val basemap=field("vectorBasemap").get(activity) as VectorBasemap
        val hud=field("buildingHologram").get(activity) as BuildingHologramView
        val fog=field("fogOverlay").get(activity) as DiscoveryFogOverlay
        val cameraBridge=map.overlays.first()
        val tileLayer=map.overlayManager.tilesOverlay
        val pin=ReconObjectives.all.single {it.id=="almas"}
        val selects=type.getDeclaredMethod("showObjective",ReconObjective::class.java).apply {isAccessible=true}
        val legacyFog=runCatching {
            DiscoveryFogOverlay::class.java.getDeclaredField("benchmarkLegacyFogClip").apply {isAccessible=true}
        }.getOrNull()
        val floating=hudFlag("benchmarkDrawFloating")
        val selection=hudFlag("benchmarkDrawSelection")
        val probes=mutableListOf("full_1","fog_off","vector_surface_off","camera_bridge_off","hud_off","tile_network_off")
        if(legacyFog!=null)probes.add(2,"legacy_fog_clip")
        if(floating!=null && selection!=null)probes.addAll(listOf("floating_draw_off","hologram_draw_off"))
        probes.add("full_2")
        var ready=false
        try {
            repeat(75) {
                if(!ready) {
                    SystemClock.sleep(400)
                    inst.runOnMainSync {ready=basemap.isAvailable()}
                }
            }
            assertTrue("MapLibre style must load on both builds before comparative measurement",ready)
            if(mistBench) {
                inst.runOnMainSync {
                    fog.fogVisible=true
                    fog.atmosphericMist=false
                    basemap.setPitch(46.0)
                }
                drive(activity,map,center,null,"warmup",version,true)
                for((name,enabled) in listOf("classic_1" to false,"atmospheric_1" to true,
                    "atmospheric_2" to true,"classic_2" to false)) {
                    inst.runOnMainSync {
                        fog.atmosphericMist=enabled
                        map.invalidate()
                    }
                    SystemClock.sleep(700)
                    drive(activity,map,center,activity.window,name,version,true)
                    SystemClock.sleep(500)
                    val output=java.io.File(context.getExternalFilesDir(null),"mist-review").apply {mkdirs()}
                    val bitmap=inst.uiAutomation.takeScreenshot()
                    if(bitmap!=null) {
                        java.io.File(output,"$name.png").outputStream().use {
                            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                        }
                        bitmap.recycle()
                    }
                }
                return
            }
            if(nightBench) {
                inst.runOnMainSync {
                    field("fogEnabled").setBoolean(activity,false)
                    fog.fogVisible=false
                    basemap.setPitch(22.0)
                }
                val lightingClass=runCatching {Class.forName("com.terraunlocked.NightLighting",
                    false,basemap.javaClass.classLoader)}.getOrNull()
                val booleans=Boolean::class.javaPrimitiveType!!
                val setLighting=lightingClass?.let {
                    runCatching {basemap.javaClass.getDeclaredMethod("setNightLighting",it)}.getOrNull()
                }
                val constructor=lightingClass?.getDeclaredConstructor(booleans,booleans,booleans,booleans)
                val cases=if(setLighting==null)listOf(Triple("previous",true,true))
                    else listOf(Triple("grading",false,false),Triple("streets",false,true),
                        Triple("water",true,false),Triple("ambient",true,true),Triple("off_again",false,false))
                drive(activity,map,center,null,"warmup",version,true)
                for((name,water,streets) in cases) {
                    inst.runOnMainSync {
                        if(setLighting!=null) {
                            prefs(context,"terra_display_options_v1").edit()
                                .putBoolean("night_ambient_enabled",water || streets)
                                .putBoolean("night_building_windows",false)
                                .putBoolean("night_water_lights",water)
                                .putBoolean("night_street_accents",streets).apply()
                            setLighting.invoke(basemap,constructor?.newInstance(water || streets,false,water,streets))
                        }
                    }
                    SystemClock.sleep(900)
                    repeat(3) {run->
                        drive(activity,map,center,activity.window,"${name}_${run+1}",version,true)
                        SystemClock.sleep(500)
                    }
                }
                return
            }
            inst.runOnMainSync {selects.invoke(activity,pin)}
            // Warm the exact trajectory before either version records samples.
            drive(activity,map,center,null,"warmup",version)
            for(probe in probes) {
                inst.runOnMainSync {
                    fog.fogVisible=probe!="fog_off"
                    legacyFog?.setBoolean(fog,probe=="legacy_fog_clip")
                    hud.visibility=if(probe=="hud_off")View.INVISIBLE else View.VISIBLE
                    floating?.setBoolean(hud,probe!="floating_draw_off")
                    selection?.setBoolean(hud,probe!="hologram_draw_off")
                    if(probe=="vector_surface_off") {
                        basemap.view.onPause()
                        basemap.view.visibility=View.INVISIBLE
                    }
                    if(probe=="camera_bridge_off")map.overlays.remove(cameraBridge)
                    if(probe=="tile_network_off")MapLibre.setConnected(false)
                    // Raster is normally already disabled while the vector style is visible.
                    assertTrue("A vector ablation must not turn the raster background on",!tileLayer.isEnabled)
                    hud.invalidate()
                    map.invalidate()
                }
                SystemClock.sleep(350)
                try {
                    drive(activity,map,center,activity.window,probe,version)
                } finally {
                    inst.runOnMainSync {
                        if(probe=="vector_surface_off") {
                            basemap.view.visibility=View.VISIBLE
                            basemap.view.onResume()
                        }
                        if(probe=="camera_bridge_off")map.overlays.add(0,cameraBridge)
                        if(probe=="tile_network_off")MapLibre.setConnected(null)
                    }
                }
            }
        } finally {
            inst.runOnMainSync {activity.finish()}
        }
    }

    private fun drive(activity:MainActivity,map:FreeRotationMapView,center:GeoPoint,
        window:Window?,probe:String,version:String,zoomAndIdle:Boolean=false) {
        val samples=ArrayList<Frame>()
        var dropped=0
        val worker=HandlerThread("terra-metrics").apply {start()}
        val listener=Window.OnFrameMetricsAvailableListener { _,metrics,missed ->
            if(metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME)==0L) {
                val total=metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                val deadline=if(Build.VERSION.SDK_INT>=31)metrics.getMetric(FrameMetrics.DEADLINE) else -1
                val gpu=if(Build.VERSION.SDK_INT>=31)metrics.getMetric(FrameMetrics.GPU_DURATION) else -1
                if(total>0)synchronized(samples) {
                    samples.add(Frame(total,deadline,gpu))
                    dropped+=missed
                }
            }
        }
        val finished=CountDownLatch(1)
        val duration=4_700_000_000L
        var started=0L
        var steps=0
        var cpuStart=0L
        var uiStart=0L
        var cpuMs=0L
        var uiMs=0.0
        var wallMs=0.0
        var receivedStart=0L
        var transmittedStart=0L
        var received=0L
        var transmitted=0L
        val uid=Process.myUid()
        val driver=object:Choreographer.FrameCallback {
            override fun doFrame(nanos:Long) {
                if(started==0L) {
                    started=nanos
                    cpuStart=Process.getElapsedCpuTime()
                    uiStart=Debug.threadCpuTimeNanos()
                    receivedStart=android.net.TrafficStats.getUidRxBytes(uid)
                    transmittedStart=android.net.TrafficStats.getUidTxBytes(uid)
                }
                val elapsed=(nanos-started).coerceAtLeast(0)
                val phase=2*Math.PI*(elapsed.coerceAtMost(duration)/duration.toDouble())
                if(!zoomAndIdle || elapsed<3_400_000_000L) {
                    map.controller.setCenter(GeoPoint(center.latitude+.00135*sin(phase),center.longitude-.00125*sin(phase*2)))
                    map.setMapOrientation((26+17*cos(phase)).toFloat(),false)
                    if(zoomAndIdle) {
                        val wideZoom=InstrumentationRegistry.getArguments().getString("terraMistBench")=="true"
                        map.controller.setZoom(if(wideZoom)17.0+1.6*cos(phase*2) else 16.5+.32*cos(phase))
                    }
                    map.invalidate()
                }
                steps++
                if(elapsed<duration)Choreographer.getInstance().postFrameCallback(this)
                else {
                    wallMs=elapsed/1e6
                    cpuMs=Process.getElapsedCpuTime()-cpuStart
                    uiMs=(Debug.threadCpuTimeNanos()-uiStart)/1e6
                    val rx=android.net.TrafficStats.getUidRxBytes(uid)
                    val tx=android.net.TrafficStats.getUidTxBytes(uid)
                    received=if(rx>=0 && receivedStart>=0)rx-receivedStart else -1
                    transmitted=if(tx>=0 && transmittedStart>=0)tx-transmittedStart else -1
                    finished.countDown()
                }
            }
        }
        try {
            inst.runOnMainSync {
                map.controller.setCenter(center)
                window?.addOnFrameMetricsAvailableListener(listener,Handler(worker.looper))
                Choreographer.getInstance().postFrameCallback(driver)
            }
            assertTrue("The scripted camera did not finish for $probe",finished.await(25,TimeUnit.SECONDS))
        } finally {
            inst.runOnMainSync {
                Choreographer.getInstance().removeFrameCallback(driver)
                window?.removeOnFrameMetricsAvailableListener(listener)
            }
            worker.quitSafely()
            worker.join(5000)
        }
        if(window==null)return
        val sample=synchronized(samples) {Sample(samples.toList(),dropped)}
        assertTrue("Too few application frames for $probe: ${sample.frames.size}",sample.frames.size>=12)
        val deadlines=sample.frames.filter {it.deadline>0}
        val overall=sample.frames.map {it.total/1e6}
        val gpu=sample.frames.mapNotNull {it.gpu.takeIf {ns->ns>0}?.div(1e6)}
        val result=JSONObject().put("version",version).put("case",probe)
            .put("device",Build.MODEL).put("api",Build.VERSION.SDK_INT)
            .put("wall_ms",wallMs).put("steps",steps).put("frames",sample.frames.size)
            .put("dropped_metrics",sample.dropped)
            .put("p50_ms",percentile(overall,.50)).put("p95_ms",percentile(overall,.95))
            .put("p99_ms",percentile(overall,.99))
            .put("deadline_frames",deadlines.size).put("jank",deadlines.count {it.total>it.deadline})
            .put("cpu_ms",cpuMs).put("main_cpu_ms",uiMs).put("pss_kib",Debug.getPss())
            .put("gpu_frames",gpu.size).put("gpu_p50_ms",if(gpu.isEmpty())JSONObject.NULL else percentile(gpu,.50))
            .put("gpu_p95_ms",if(gpu.isEmpty())JSONObject.NULL else percentile(gpu,.95))
            .put("rx_bytes",received).put("tx_bytes",transmitted)
        inst.sendStatus(2,Bundle().apply {putString("terra_benchmark",result.toString())})
    }

    private fun percentile(values:List<Double>,rank:Double):Double =
        values.sorted()[(ceil(rank*values.size).toInt()-1).coerceIn(values.indices)]

    private fun prefs(context:Context,name:String)=context.getSharedPreferences(name,Context.MODE_PRIVATE)
}
