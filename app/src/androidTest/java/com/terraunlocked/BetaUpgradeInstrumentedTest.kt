package com.terraunlocked

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BetaUpgradeInstrumentedTest {
    private val instrument get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrument.targetContext
    private val arguments get()=InstrumentationRegistry.getArguments()
    private val fix=DiscoveryPoint(25.07486672,55.1460069,false,1_799_000_000_000L,8f,1f,95)
    private val mapped=ReconObjective("osm_node_9876543210","Beta Journey place","POI",
        25.0749,55.1460,"Beta data fixture","https://www.openstreetmap.org/node/9876543210")
    private val note=FieldNote(fix.latitude,fix.longitude,"Beta journal","POI","Upgrade fixture",
        fix.timestamp,attachments=listOf("beta-upgrade-media.txt"),
        visits=listOf(1_799_000_100_000L,1_799_100_000_000L))
    // More than one page of history, with manual strokes between verified fixes.
    private val points=listOf(fix)+(1..5000).map {
        DiscoveryPoint(25.07+it*.00001,55.14,it%10==0,fix.timestamp+it,8f,1.2f,90)
    }
    private val path=ManualSegment(25.07,55.14,25.0712345,55.1412345)

    private fun requireUpgradeRun() {
        org.junit.Assume.assumeTrue(arguments.getString("signedUpgrade")=="true")
    }

    @Test fun seedPreviousRelease() {
        requireUpgradeRun()
        assertEquals(arguments.getString("previousVersion"),context.packageManager.getPackageInfo(context.packageName,0).versionName)
        assertTrue(DiscoveryStore(context).load().isEmpty())
        DiscoveryStore(context).addAll(points)
        PathStore(context).save(listOf(path))
        val paths=context.getSharedPreferences("terra_manual_paths_v1",Context.MODE_PRIVATE)
        assertTrue(paths.edit().putString("segments",paths.getString("segments","[]")).commit())
        FieldNotes(context).save(listOf(note))
        File(context.filesDir,note.attachments.single()).writeText("TERRA beta fixture")
        val objective=ObjectiveStore(context)
        val saved=objective.addPlace("Beta saved place",fix.latitude,fix.longitude,"JLT")
        objective.active=saved.id
        // Instrumentation exits immediately. Explicitly flush each fixture store
        // before a process restart so the upgrade checks data already on disk.
        assertTrue(context.getSharedPreferences("terra_objectives_v1",Context.MODE_PRIVATE)
            .edit().putString("active",saved.id).putBoolean("done_"+mapped.id,true)
            .putBoolean("done_almas",true).commit())
        GlobalObjectiveStore(context).remember(mapped)
        val pins=context.getSharedPreferences("terra_global_objectives_v1",Context.MODE_PRIVATE)
        val pinned=checkNotNull(pins.getString("pinned",null))
        assertTrue(pins.edit().putString("pinned",pinned).commit())
        val plan=listOf(mapped.id,saved.id,"almas")
        JourneyStore(context).save(plan,plan.toSet(),durable=true)
        prepareViewport()
        val discoveries=context.getSharedPreferences("terra_discoveries_v1",Context.MODE_PRIVATE)
        assertTrue(discoveries.edit().putString("points",discoveries.getString("points","[]")).commit())
        val notes=context.getSharedPreferences("terra_notes_v1",Context.MODE_PRIVATE)
        assertTrue(notes.edit().putString("notes",notes.getString("notes","[]")).commit())
        assertEquals(plan,JourneyStore(context).ids())
    }

    @Test fun prepareBaselineMap() {
        requireUpgradeRun()
        assertEquals(arguments.getString("previousVersion"),context.packageManager.getPackageInfo(context.packageName,0).versionName)
        prepareViewport()
    }

    private fun prepareViewport() {
        context.getSharedPreferences("terra_first_run_v1",Context.MODE_PRIVATE).edit()
            .putBoolean("seen",true).commit()
        context.getSharedPreferences("terra_updates",Context.MODE_PRIVATE).edit()
            .putLong("last_check",System.currentTimeMillis()).commit()
        context.getSharedPreferences("terra_map_view_v1",Context.MODE_PRIVATE).edit()
            .putString("lat",fix.latitude.toString()).putString("lon",fix.longitude.toString())
            .putFloat("zoom",17.2f).commit()
        context.getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).edit()
            .putInt("fog_strength",71).putInt("building_transparency",38).commit()
        ExpeditionThemes.select(context,"VICE_CITY")
        val theme=context.getSharedPreferences("terra_ui_theme",Context.MODE_PRIVATE)
        assertTrue(theme.edit().putString("selected","VICE_CITY").commit())
    }

    @Test fun verifyOnDiskBeforeUpgrade() {
        requireUpgradeRun()
        assertEquals(arguments.getString("previousVersion"),context.packageManager.getPackageInfo(context.packageName,0).versionName)
        assertProfile()
        val raw=context.getSharedPreferences("terra_global_objectives_v1",Context.MODE_PRIVATE)
            .getString("pinned","").orEmpty()
        assertTrue(raw.contains(mapped.id))
    }

    @Test fun verifyUpdatedRelease() {
        requireUpgradeRun()
        assertEquals(arguments.getString("expectedVersion"),
            context.packageManager.getPackageInfo(context.packageName,0).versionName)
        assertProfile()
        assertEquals(mapped,GlobalObjectiveStore(context).savedObjectives().single())
    }

    @Test fun verifyBundledHotelBeachCatalog() {
        requireUpgradeRun()
        // The source must exist without a single network response or cached polygon.
        val collection=org.json.JSONObject(HotelBeachCatalog.featureCollection()).getJSONArray("features")
        assertEquals(8,collection.length())
        for(i in 0 until collection.length()) {
            val feature=collection.getJSONObject(i)
            assertEquals("Point",feature.getJSONObject("geometry").getString("type"))
            val props=feature.getJSONObject("properties")
            assertEquals("HOTEL_POINT",props.getString("location_kind"))
            assertTrue(props.getString("source").startsWith("https://"))
            assertTrue(props.getString("label").contains("HOTEL BEACH") || props.getString("label").contains("DAY PASS"))
        }
    }

    @Test fun verifyPublicDestinationProtection() {
        requireUpgradeRun()
        val prefs=context.getSharedPreferences("terra_objectives_v1",Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putBoolean("hidden_almas",true)
            .putBoolean("hidden_osm_node_9876543210",true).commit())
        val store=ObjectiveStore(context)
        assertFalse(store.isHidden("almas"))
        assertFalse(store.isHidden("osm_node_9876543210"))
        store.restorePublicDestinations()
        store.hide("almas")
        assertFalse(prefs.contains("hidden_almas"))
        assertFalse(prefs.contains("hidden_osm_node_9876543210"))
        assertFalse(store.deleteCustom("almas"))
        assertTrue(ReconObjectives.all.any {it.id=="aindubai"})
    }

    @Test fun verifyCardCameraRestoration() {
        requireUpgradeRun()
        val inst=instrument
        context.getSharedPreferences("terra_map_orientation_v1",0).edit()
            .putString("rotation_mode","FREE").commit()
        val activity=inst.startActivitySync(android.content.Intent(context,MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type=MainActivity::class.java
        fun field(name:String)=type.getDeclaredField(name).apply {isAccessible=true}
        fun invoke(name:String,arg:ReconObjective) {
            type.getDeclaredMethod(name,ReconObjective::class.java)
                .apply {isAccessible=true}.invoke(activity,arg)
        }
        val map=field("map").get(activity) as FreeRotationMapView
        val original=org.osmdroid.util.GeoPoint(25.0715,55.1415)
        val place=ReconObjectives.all.single {it.id=="almas"}
        try {
            inst.runOnMainSync {
                field("followUser").setBoolean(activity,false)
                map.controller.stopAnimation(false)
                map.controller.setZoom(16.5)
                map.controller.setCenter(original)
                map.setMapOrientation(23f,false)
                invoke("showObjective",place)
                invoke("expandObjective",place)
                assertNotNull(field("cameraBeforeCard").get(activity))
            }
            android.os.SystemClock.sleep(900)
            inst.runOnMainSync {
                val card=field("hologramCard").get(activity) as android.view.ViewGroup
                assertTrue(card.clipToOutline)
                assertNull(card.foreground)
                assertTrue(card.height<=map.height)
                val footer=card.getChildAt(card.childCount-1) as android.view.ViewGroup
                assertTrue("Direct icon row must fit inside card padding",
                    footer.bottom<=card.height-card.paddingBottom+1)
                assertTrue(footer.childCount>=3)
                for(i in 0 until footer.childCount)
                    assertFalse(footer.getChildAt(i).contentDescription.toString().contains("Hide place"))
                val planner=field("journeyPlanBar").get(activity) as android.view.View
                val plannerParams=planner.layoutParams as android.widget.FrameLayout.LayoutParams
                val toggleParams=(field("mapControlsToggle").get(activity) as android.view.View)
                    .layoutParams as android.widget.FrameLayout.LayoutParams
                assertTrue(plannerParams.bottomMargin>=toggleParams.bottomMargin+toggleParams.height)
                val destinationRow=card.getChildAt(card.childCount-2) as android.view.ViewGroup
                assertTrue(destinationRow.bottom<=footer.top)
                assertTrue(destinationRow.childCount>=5)
                assertTrue((0 until destinationRow.childCount).any{destinationRow.getChildAt(it).contentDescription=="Remove objective"})
                val mediaDescriptions=(0 until footer.childCount).map{footer.getChildAt(it).contentDescription?.toString()}
                assertTrue(mediaDescriptions.containsAll(listOf("Photo","Video","Audio")))
                for(row in listOf(destinationRow,footer)) {
                    assertTrue(row.bottom<=card.height-card.paddingBottom+1)
                    for(i in 0 until row.childCount) {
                        val control=row.getChildAt(i)
                        assertTrue("Action must fit inside its row",control.bottom<=row.height)
                        assertFalse(control.contentDescription.toString().contains("Hide place"))
                    }
                }
                for(i in 0 until footer.childCount)
                    assertTrue(footer.getChildAt(i).contentDescription?.isNotBlank()==true)
                val toggle=field("mapControlsToggle").get(activity) as android.view.View
                val params=toggle.layoutParams as android.widget.FrameLayout.LayoutParams
                assertEquals(android.view.Gravity.BOTTOM,
                    params.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK)
                val texts=mutableListOf<String>()
                fun collect(view:android.view.View) {
                    if(view is android.widget.TextView)texts.add(view.text.toString())
                    if(view is android.view.ViewGroup)for(i in 0 until view.childCount)collect(view.getChildAt(i))
                }
                collect(card)
                assertTrue(texts.any {it.matches(Regex("-?\\d+\\.\\d+, -?\\d+\\.\\d+"))})
                assertFalse(texts.any {it.contains("More details",true) || it.contains("Close",true)})
                assertTrue(map.zoomLevelDouble>16.5)
                invoke("showObjective",place)
                assertNotNull("Collapsing the card keeps the way back",field("cameraBeforeCard").get(activity))
                assertTrue(map.zoomLevelDouble>16.5)
                type.getDeclaredMethod("dismissMapSelection").apply {isAccessible=true}.invoke(activity)
                assertNull(field("cameraBeforeCard").get(activity))
            }
            android.os.SystemClock.sleep(900)
            inst.runOnMainSync {
                assertEquals(16.5,map.zoomLevelDouble,.05)
                assertEquals(original.latitude,map.mapCenter.latitude,.0002)
                assertEquals(original.longitude,map.mapCenter.longitude,.0002)
                assertEquals(23f,map.mapOrientation,.1f)
                invoke("expandObjective",place)
            }
            android.os.SystemClock.sleep(800)
            inst.runOnMainSync { activity.onBackPressed() }
            android.os.SystemClock.sleep(900)
            inst.runOnMainSync {
                assertNull(field("hologramCard").get(activity))
                assertNull(field("cameraBeforeCard").get(activity))
                assertEquals(16.5,map.zoomLevelDouble,.05)
                assertEquals(original.latitude,map.mapCenter.latitude,.0002)
                assertEquals(original.longitude,map.mapCenter.longitude,.0002)
                val hotel=HotelBeachCatalog.objectives.first {it.beachAccess=="PRIVATE"}
                val selected=type.getDeclaredMethod("selectTappedObjective",ReconObjective::class.java)
                    .apply {isAccessible=true}.invoke(activity,hotel)
                assertEquals(true,selected)
                assertTrue("First tap opens compact card",field("compactHologram").getBoolean(activity))
                assertNotNull("First tap moves the camera in",field("cameraBeforeCard").get(activity))
                assertEquals(true,type.getDeclaredMethod("selectTappedObjective",ReconObjective::class.java)
                    .apply {isAccessible=true}.invoke(activity,hotel))
                assertFalse("Second tap opens full details",field("compactHologram").getBoolean(activity))
                val beachCard=field("hologramCard").get(activity) as android.view.ViewGroup
                val labels=mutableListOf<String>()
                fun walk(view:android.view.View) {
                    if(view is android.widget.TextView)labels.add(view.text.toString())
                    if(view is android.view.ViewGroup)for(i in 0 until view.childCount)walk(view.getChildAt(i))
                }
                walk(beachCard)
                assertTrue(labels.contains("PRIVATE / HOTEL BEACH"))
                assertTrue(labels.contains("ACTIVITIES & FACILITIES"))
            }
        } finally {
            inst.runOnMainSync {activity.finish()}
        }
    }

    @Test fun verifyCompletedPhotoCards() {
        requireUpgradeRun()
        val o=ReconObjectives.all.single{it.id=="almas"}
        val filename="mission_1234567890.jpg"
        val photoFile=File(context.filesDir,filename)
        val image=android.graphics.Bitmap.createBitmap(40,30,android.graphics.Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.BLUE)
        photoFile.outputStream().use{assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,it))}
        image.recycle()
        val journal=FieldNotes(context)
        val originalNotes=journal.load()
        val state=context.getSharedPreferences("terra_objectives_v1",Context.MODE_PRIVATE)
        val wasDone=state.getBoolean("done_"+o.id,false)
        journal.save(originalNotes+FieldNote(o.latitude,o.longitude,o.name,"CHECKPOINT","Photo fixture",1L,"⚑",listOf(filename)))
        ObjectiveStore(context).complete(o.id)
        val activity=instrument.startActivitySync(android.content.Intent(context,MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type=MainActivity::class.java
        fun field(name:String)=type.getDeclaredField(name).apply{isAccessible=true}
        fun invoke(name:String)=type.getDeclaredMethod(name,ReconObjective::class.java).apply{isAccessible=true}.invoke(activity,o)
        fun views(v:android.view.View):List<android.view.View> =
            listOf(v)+if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))} else emptyList()
        try {
            instrument.runOnMainSync{invoke("showObjective")}
            android.os.SystemClock.sleep(600)
            instrument.runOnMainSync{
                val card=field("hologramCard").get(activity) as android.view.View
                val thumb=views(card).filterIsInstance<android.widget.ImageView>()
                    .firstOrNull{it.contentDescription=="Completed place photo"}
                assertNotNull(thumb);assertNotNull(thumb!!.drawable)
                invoke("expandObjective")
            }
            android.os.SystemClock.sleep(600)
            instrument.runOnMainSync{
                val card=field("hologramCard").get(activity) as android.view.View
                val all=views(card)
                assertTrue(all.filterIsInstance<android.widget.TextView>().any{it.text=="UPDATE PHOTO"})
                val thumb=all.filterIsInstance<android.widget.ImageView>()
                    .firstOrNull{it.contentDescription=="Check-in photo for "+o.name}
                assertNotNull(thumb);assertNotNull(thumb!!.drawable)
                assertTrue(ObjectiveStore(context).completed(o.id))
            }
        } finally {
            instrument.runOnMainSync{activity.finish()}
            journal.save(originalNotes)
            state.edit().putBoolean("done_"+o.id,wasDone).commit()
            photoFile.delete()
        }
    }

    @Test fun verifyMetroAndPersonalObjective() {
        requireUpgradeRun()
        assertEquals(53,TransitStations(context).load().size)
        val store=ObjectiveStore(context)
        val before=store.customPlaces().map{it.id}.toSet()
        val wasActive=store.active
        val wasEnabled=store.enabled
        val activity=instrument.startActivitySync(android.content.Intent(context,MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            val type=MainActivity::class.java
            val approved=ReconObjectives.all.single{it.id=="jltpark"}
            instrument.runOnMainSync {
                type.getDeclaredMethod("showCreateMapObjective",org.osmdroid.util.GeoPoint::class.java,
                    ReconObjective::class.java,String::class.java).apply{isAccessible=true}
                    .invoke(activity,org.osmdroid.util.GeoPoint(approved.latitude,approved.longitude),null,"QA building")
            }
            instrument.waitForIdleSync()
            val device=instrument.uiAutomation
            // The new dialog has a prefilled editable name and explicit SAVE.
            var save:android.view.accessibility.AccessibilityNodeInfo?=null
            val deadline=android.os.SystemClock.elapsedRealtime()+5000L
            while(save==null && android.os.SystemClock.elapsedRealtime()<deadline) {
                save=device.rootInActiveWindow?.findAccessibilityNodeInfosByText("SAVE")?.firstOrNull{it.text?.toString()=="SAVE"}
                if(save==null)android.os.SystemClock.sleep(100)
            }
            assertNotNull("Save destination button",save)
            assertTrue(save!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
            instrument.waitForIdleSync()
            val savedDeadline=android.os.SystemClock.elapsedRealtime()+5000L
            while(store.customPlaces().none{it.id !in before} && android.os.SystemClock.elapsedRealtime()<savedDeadline)
                android.os.SystemClock.sleep(100)
            val added=store.customPlaces().single{it.id !in before}
            assertEquals("QA building",added.name)
            assertEquals(approved.latitude,added.latitude,0.000001)
            assertEquals(approved.longitude,added.longitude,0.000001)
            assertEquals(added.id,store.active)
        } finally {
            instrument.runOnMainSync{activity.finish()}
            store.customPlaces().filter{it.id !in before}.forEach{store.deleteCustom(it.id)}
            store.active=wasActive;store.enabled=wasEnabled
        }
    }

    @Test fun verifyObjectiveActionsAndMedia() {
        requireUpgradeRun()
        val place=ReconObjectives.all.single{it.id=="almas"}
        val journal=FieldNotes(context)
        val originalNotes=journal.load()
        val before=ObjectiveStore(context).completed(place.id)
        val filename="snap_qa_media.jpg"
        val linked="place_media_"+place.id+"_"+filename
        val photo=File(context.filesDir,filename)
        val image=android.graphics.Bitmap.createBitmap(32,24,android.graphics.Bitmap.Config.ARGB_8888)
        photo.outputStream().use{assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,it))}
        image.recycle()
        val activity=instrument.startActivitySync(android.content.Intent(context,MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val type=MainActivity::class.java
        fun field(name:String)=type.getDeclaredField(name).apply{isAccessible=true}
        fun views(v:android.view.View):List<android.view.View> =
            listOf(v)+if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))} else emptyList()
        try {
            instrument.runOnMainSync {
                val palette=field("expeditionPalette").get(activity) as android.view.View
                val params=palette.layoutParams as android.widget.FrameLayout.LayoutParams
                assertTrue(params.height>params.width)
                field("objectiveMediaTarget").set(activity,place.id)
                field("snapDraft").set(activity,SnapDraft(filename,"PHOTO","QA"))
                assertEquals(true,type.getDeclaredMethod("saveObjectiveMediaDraft").apply{isAccessible=true}.invoke(activity))
                assertEquals(before,ObjectiveStore(context).completed(place.id))
                assertTrue(File(context.filesDir,linked).isFile)
                assertTrue(journal.load().any{linked in it.attachments})
                val card=field("hologramCard").get(activity) as android.view.View
                val labels=views(card).mapNotNull{it.contentDescription?.toString()}
                assertTrue(labels.any{it=="SET DESTINATION" || it=="CLEAR DESTINATION"})
                assertTrue(labels.any{it=="ADD TO ADVENTURE" || it=="REMOVE FROM ADVENTURE"})
                assertTrue(labels.containsAll(listOf("Attach media","Photo","Video","Audio","Remove objective")))
            }
        } finally {
            instrument.runOnMainSync{activity.finish()}
            journal.save(originalNotes)
            photo.delete();File(context.filesDir,linked).delete()
        }
    }

    @Test fun verifyOfflineCoordinateDestinations() {
        requireUpgradeRun()
        val store=ObjectiveStore(context)
        val before=store.customPlaces()
        assertTrue(runCatching {store.addPlace("Invalid",91.0,0.0,"QA")}.isFailure)
        val pin=store.addPlace("Airport road",0.0,0.0,"Private note")
        try {
            assertTrue(PublicExplorationPolicy.allowed(pin))
            assertTrue(store.moveCustom(pin.id,1.001234,2.003456))
            assertFalse(store.moveCustom(pin.id,Double.NaN,0.0))
            val moved=ObjectiveStore(context).customPlaces().single{it.id==pin.id}
            assertEquals(pin.name,moved.name)
            assertEquals(1.001234,moved.latitude,0.0000001)
            assertEquals(2.003456,moved.longitude,0.0000001)
        } finally {
            assertTrue(store.deleteCustom(pin.id))
        }
        assertEquals(before,store.customPlaces())
    }

    private fun assertProfile() {
        assertEquals(points,DiscoveryStore(context).load())
        assertEquals(listOf(path),PathStore(context).load())
        assertTrue(ObjectiveStore(context).completed(mapped.id))
        assertTrue(ObjectiveStore(context).completed("almas"))
        assertEquals(listOf(note),FieldNotes(context).load())
        assertEquals("TERRA beta fixture",File(context.filesDir,note.attachments.single()).readText())
        val store=ObjectiveStore(context)
        val saved=store.customPlaces().single()
        assertEquals("Beta saved place",saved.name)
        assertEquals(saved.id,store.active)
        assertEquals(listOf(mapped.id,saved.id,"almas"),JourneyStore(context).ids())
        assertTrue(JourneyStore(context).enabled)
        val display=context.getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
        assertEquals(71,display.getInt("fog_strength",0))
        assertEquals(38,display.getInt("building_transparency",0))
        ExpeditionThemes.load(context)
        assertEquals("VICE_CITY",ExpeditionThemes.current.id)
    }
    @Test fun verifyFogRenderProjection() {
        requireUpgradeRun()
        val activity=instrument.startActivitySync(android.content.Intent(context,MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val map=MainActivity::class.java.getDeclaredField("map").apply{isAccessible=true}
            .get(activity) as FreeRotationMapView
        try {
            instrument.waitForIdleSync()
            instrument.runOnMainSync {
                map.controller.stopAnimation(false)
                map.controller.setZoom(17.2)
                map.controller.setCenter(org.osmdroid.util.GeoPoint(fix.latitude,fix.longitude))
                map.setMapOrientation(37f,false)
                val p=map.projection
                val center=map.mapCenter
                val anchor=p.toPixels(center,android.graphics.Point())
                val grid=FogGroundProjection(center.latitude,center.longitude,
                    anchor.x.toFloat(),anchor.y.toFloat(),p.worldMapSize)
                for(delta in listOf(-.001,-.0002,0.0,.0002,.001)) {
                    val lat=center.latitude+delta
                    val lon=center.longitude-delta
                    val actual=p.toPixels(org.osmdroid.util.GeoPoint(lat,lon),android.graphics.Point())
                    val worker=grid.project(lat,lon)
                    assertEquals("Worker projection x",actual.x.toFloat(),worker.x,3f)
                    assertEquals("Worker projection y",actual.y.toFloat(),worker.y,3f)
                }
                // Actual rendering helper: rotate and tilt the canvas while
                // a clamped opaque mask must still cover every screen corner.
                val bitmap=android.graphics.Bitmap.createBitmap(map.width,map.height,
                    android.graphics.Bitmap.Config.ARGB_8888)
                val sample=android.graphics.Bitmap.createBitmap(8,8,android.graphics.Bitmap.Config.ARGB_8888)
                try {
                    val color=android.graphics.Color.rgb(40,53,66)
                    sample.eraseColor(color)
                    val matrix=android.graphics.Matrix().apply{
                        setValues(HologramCamera(map.width,map.height,48.0,0.0,0.0,0.0,512.0).groundMatrix())
                    }
                    val frame=FreeRotationMapView::class.java.getDeclaredField("framePitch").apply{isAccessible=true}
                        .get(map) as android.graphics.Matrix
                    frame.set(matrix)
                    val canvas=android.graphics.Canvas(bitmap)
                    canvas.concat(matrix)
                    canvas.concat(p.scaleRotateCanvasMatrix)
                    val shader=android.graphics.BitmapShader(sample,android.graphics.Shader.TileMode.CLAMP,
                        android.graphics.Shader.TileMode.CLAMP)
                    map.drawGroundPaint(canvas,android.graphics.Paint(),shader,android.graphics.Matrix())
                    for(x in listOf(1,map.width-2))for(y in listOf(1,map.height-2))
                        assertEquals("Fog must cover rotated viewport corner",color,bitmap.getPixel(x,y))
                } finally {
                    bitmap.recycle();sample.recycle()
                }
            }
        } finally {instrument.runOnMainSync{activity.finish()}}
    }
}
