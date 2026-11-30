package com.terraunlocked

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapView
import org.osmdroid.util.GeoPoint
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DesignKitReviewInstrumentedTest {
    @Test fun originalArtDecodesWithTransparentEdges() {
        val assets=InstrumentationRegistry.getInstrumentation().targetContext.assets
        for(category in KitObjectiveCategory.names) {
            val asset=assets.open("design-kit/$category-native.png").use {BitmapFactory.decodeStream(it)}
            assertNotNull(category,asset)
            checkNotNull(asset)
            assertEquals(78,asset.width)
            assertEquals(78,asset.height)
            assertTrue(asset.hasAlpha())
            assertEquals(0,android.graphics.Color.alpha(asset.getPixel(0,0)))
            asset.recycle()
        }
    }

    @Test fun cameraAndSelectionSurviveThemeSwitchAndCaptureRealScreens() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val app=inst.targetContext
        val output=InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?.let(::File) ?: File(app.getExternalFilesDir(null) ?: app.filesDir,"design-review")
        output.mkdirs()
        app.getSharedPreferences("terra_first_run_v1",0).edit().putBoolean("seen",true).commit()
        app.getSharedPreferences("terra_updates",0).edit().putLong("last_check",System.currentTimeMillis()).commit()
        app.getSharedPreferences("terra_map_orientation_v1",0).edit().putString("rotation_mode","FREE").commit()
        val settings=app.getSharedPreferences("terra_display_options_v1",0)
        val originalLight=settings.getString("map_light",null)
        settings.edit().putString("map_light","DAY").commit()
        val activity=inst.startActivitySync(Intent(app,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type=MainActivity::class.java
        fun field(name:String)=type.getDeclaredField(name).apply {isAccessible=true}
        fun invoke(name:String,arg:Any) {
            type.getDeclaredMethod(name,arg.javaClass).apply {isAccessible=true}.invoke(activity,arg)
        }
        val map=field("map").get(activity) as FreeRotationMapView
        val basemap=field("vectorBasemap").get(activity) as? VectorBasemap
        val originalTheme=ExpeditionThemes.current.id
        val readiness=StringBuilder()
        var completeFrame=false
        val renderListener=MapView.OnDidFinishRenderingFrameListener {fully,_,_ -> completeFrame=fully}
        inst.runOnMainSync {basemap?.view?.addOnDidFinishRenderingFrameListener(renderListener)}
        try {
            val almas=ReconObjectives.all.single {it.id=="almas"}
            val park=ReconObjectives.all.single {it.id=="jltpark"}
            for(theme in listOf("VICE_CITY","EXPEDITION"))for(night in listOf(false,true)) {
                val center=if(theme=="VICE_CITY")GeoPoint(almas.latitude,almas.longitude) else GeoPoint(24.7808,56.1132)
                val key=theme.lowercase()+"-"+(if(night)"night" else "day")
                inst.runOnMainSync {
                    completeFrame=false
                    settings.edit().putString("map_light",if(night)"NIGHT" else "DAY").apply()
                    map.controller.setZoom(if(theme=="VICE_CITY")17.8 else 15.9)
                    map.controller.setCenter(center)
                    map.setMapOrientation(28f,false)
                    map.invalidate()
                    val before=map.mapCenter
                    val zoom=map.zoomLevelDouble
                    invoke("applyKitTheme",theme)
                    type.getDeclaredMethod("applyAdaptiveMapStyle",Boolean::class.javaPrimitiveType)
                        .apply {isAccessible=true}.invoke(activity,true)
                    basemap?.setPitch(46.0)
                    assertEquals(28f,map.mapOrientation,.01f)
                    assertEquals(zoom,map.zoomLevelDouble,.0001)
                    assertEquals(before.latitude,map.mapCenter.latitude,.0001)
                    assertEquals(before.longitude,map.mapCenter.longitude,.0001)
                }
                var ready=false
                repeat(40) {
                    if(!ready) {
                        SystemClock.sleep(300)
                        inst.runOnMainSync {ready=basemap?.isAvailable()==true && completeFrame}
                    }
                }
                if(theme=="VICE_CITY")inst.runOnMainSync {
                    invoke("showObjective",almas)
                    assertEquals(almas,field("hologramSelection").get(activity))
                    assertEquals(28f,map.mapOrientation,.01f)
                    assertTrue((field("hologramCard").get(activity) as View).layoutParams.width<=map.width*.76f+1)
                }
                SystemClock.sleep(if(theme=="EXPEDITION")4_000 else 900)
                capture(inst,activity,output,key)
                var building=false
                inst.runOnMainSync {building=basemap?.hologramFor(almas)?.building!=null}
                readiness.appendLine("$key vector=$ready building=$building")
                if(theme=="VICE_CITY" && night) {
                    inst.runOnMainSync {
                        map.controller.setCenter(GeoPoint(park.latitude,park.longitude))
                        invoke("showObjective",park)
                    }
                    SystemClock.sleep(1300)
                    capture(inst,activity,output,"park-selection")
                    val now=System.currentTimeMillis()
                    val sample=TerraEvent("visual-review","Concert preview","EVENT_CONCERT",
                        park.latitude,park.longitude,now+3_600_000,now+7_200_000,
                        "Tonight","JLT","", "","Visual review fixture")
                    inst.runOnMainSync {
                        type.getDeclaredMethod("showEventSelection",GeoPoint::class.java,List::class.java)
                            .apply {isAccessible=true}
                            .invoke(activity,GeoPoint(park.latitude,park.longitude),listOf(sample))
                        assertEquals("event_visual-review",
                            (field("hologramSelection").get(activity) as ReconObjective).id)
                    }
                    SystemClock.sleep(500)
                    capture(inst,activity,output,"event-selection")
                }
            }
            File(output,"map-readiness.txt").writeText(readiness.toString())
        } finally {
            inst.runOnMainSync {
                basemap?.view?.removeOnDidFinishRenderingFrameListener(renderListener)
                if(originalLight==null)settings.edit().remove("map_light").apply()
                else settings.edit().putString("map_light",originalLight).apply()
                ExpeditionThemes.select(app,originalTheme)
                activity.finish()
            }
        }
    }

    @Test fun nightLightingScenesAndSwitches() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val app=inst.targetContext
        val output=InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?.let(::File) ?: File(app.getExternalFilesDir(null) ?: app.filesDir,"design-review")
        output.mkdirs()
        app.getSharedPreferences("terra_first_run_v1",0).edit().putBoolean("seen",true).commit()
        app.getSharedPreferences("terra_updates",0).edit().putLong("last_check",System.currentTimeMillis()).commit()
        val prefs=app.getSharedPreferences("terra_display_options_v1",0)
        val originalTheme=ExpeditionThemes.current.id
        val originalPrefs=prefs.all
        val activity=inst.startActivitySync(Intent(app,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type=MainActivity::class.java
        fun field(name:String)=type.getDeclaredField(name).apply {isAccessible=true}
        val map=field("map").get(activity) as FreeRotationMapView
        val basemap=field("vectorBasemap").get(activity) as VectorBasemap
        val fog=field("fogOverlay").get(activity) as DiscoveryFogOverlay
        val moveTheme=type.getDeclaredMethod("applyKitTheme",String::class.java).apply {isAccessible=true}
        val adaptive=type.getDeclaredMethod("applyAdaptiveMapStyle",Boolean::class.javaPrimitiveType)
            .apply {isAccessible=true}
        fun style():org.maplibre.android.maps.Style {
            val field=VectorBasemap::class.java.getDeclaredField("style").apply {isAccessible=true}
            return field.get(basemap) as org.maplibre.android.maps.Style
        }
        fun layerVisible(id:String)=style().getLayer(id)?.visibility?.value=="visible"
        fun waitFor(check:()->Boolean):Boolean {
            var ready=false
            for(attempt in 1..85) {
                SystemClock.sleep(300)
                inst.runOnMainSync {ready=check()}
                if(ready)break
            }
            return ready
        }
        try {
            for(theme in listOf("VICE_CITY","EXPEDITION")) {
                inst.runOnMainSync {
                    val center=if(theme=="VICE_CITY")GeoPoint(25.0794,55.1320) else GeoPoint(25.1097,56.3613)
                    moveTheme.invoke(activity,theme)
                    map.controller.setCenter(center)
                    map.controller.setZoom(16.45)
                    map.setMapOrientation(18f,false)
                    field("fogEnabled").setBoolean(activity,false)
                    fog.fogVisible=false
                    fog.currentPosition=if(theme=="VICE_CITY")GeoPoint(25.0790,55.1346)
                        else GeoPoint(25.1108,56.3588)
                    basemap.setPitch(22.0)
                    map.invalidate()
                }
                assertTrue("Vector map readiness for $theme",waitFor {basemap.isAvailable()})
                for(night in listOf(false,true)) {
                    inst.runOnMainSync {
                        prefs.edit().putString("map_light",if(night)"NIGHT" else "DAY").apply()
                        adaptive.invoke(activity,true)
                    }
                    for((name,lighting) in listOf(
                        "off" to NightLighting(master=false),
                        "streets" to NightLighting(water=false,windows=false),
                        "water" to NightLighting(streets=false,windows=false),
                        "on" to NightLighting(windows=false)
                    )) {
                        if(!night && name!="off" && name!="on")continue
                        inst.runOnMainSync {
                            prefs.edit().putBoolean(NightLighting.MASTER,lighting.master)
                                .putBoolean(NightLighting.WATER,lighting.water)
                                .putBoolean(NightLighting.STREETS,lighting.streets)
                                .putBoolean(NightLighting.WINDOWS,lighting.windows).apply()
                            adaptive.invoke(activity,true)
                            assertEquals(night && lighting.master && lighting.streets,
                                layerVisible("terra-warm-street-lights"))
                        }
                        if(night && lighting.water && lighting.master) {
                            assertTrue("Loaded coastal geometry should place decorative water sprites for $theme",
                                waitFor {layerVisible("terra-decorative-water-lights")})
                        } else {
                            inst.runOnMainSync {assertFalse(layerVisible("terra-decorative-water-lights"))}
                        }
                        SystemClock.sleep(650)
                        capture(inst,activity,output,"lighting-${theme.lowercase()}-${if(night)"night" else "day"}-$name")
                    }
                }
            }
            inst.runOnMainSync {
                basemap.setFootpathsVisible(false)
                assertFalse(layerVisible("terra-dotted-paths"))
                basemap.setFootpathsVisible(true)
                assertTrue(layerVisible("terra-dotted-paths"))
                basemap.setNightLighting(NightLighting(master=false))
                assertFalse(layerVisible("terra-decorative-water-lights"))
                basemap.setPitch(46.0)
                map.controller.setZoom(map.maxZoomLevel ?: 22.0)
                map.setMapOrientation(42f,false)
                map.invalidate()
            }
            SystemClock.sleep(650)
            inst.runOnMainSync {
                fog.fogVisible=true
                map.controller.setZoom(16.0)
                map.invalidate()
            }
            capture(inst,activity,output,"lighting-fast-zoom-out")
        } finally {
            inst.runOnMainSync {
                prefs.edit().apply {
                    val previously=originalPrefs["map_light"] as? String
                    if(previously==null)remove("map_light") else putString("map_light",previously)
                    for(key in listOf(NightLighting.MASTER,NightLighting.WATER,NightLighting.STREETS,NightLighting.WINDOWS)) {
                        val saved=originalPrefs[key] as? Boolean
                        if(saved==null)remove(key) else putBoolean(key,saved)
                    }
                }.apply()
                ExpeditionThemes.select(app,originalTheme)
                activity.finish()
            }
        }
    }

    private fun capture(inst:android.app.Instrumentation,activity:MainActivity,output:File,name:String) {
        val finished=CountDownLatch(1)
        lateinit var bitmap:Bitmap
        var result=PixelCopy.ERROR_UNKNOWN
        inst.runOnMainSync {
            val window=activity.window
            val decor=window.decorView
            bitmap=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
            PixelCopy.request(window,bitmap,{status->
                result=status
                finished.countDown()
            },Handler(Looper.getMainLooper()))
        }
        try {
            assertTrue("Timed out capturing $name",finished.await(5,TimeUnit.SECONDS))
            assertEquals("Window capture failed for $name",PixelCopy.SUCCESS,result)
            File(output,"design-$name.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally {
            if(finished.count==0L)bitmap.recycle()
        }
    }
}
