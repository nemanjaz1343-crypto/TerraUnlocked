package com.terraunlocked

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Data safety of v0.5.52. Run in a disposable emulator application only. The
 * profile present before each test is put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class DataSafetyInstrumentedTest {
    private val instrument get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrument.targetContext
    private val stores=listOf("terra_notes_v1","terra_manual_paths_v1","terra_objectives_v1",
        "terra_global_objectives_v1","terra_journey_v1","terra_discoveries_v1","terra_anchors_v1",
        "terra_display_options_v1","terra_restore_transaction_v1","terra_first_run_v1",
        "terra_updates","terra_privacy_v1","terra_map_view_v1")
    private var saved:Map<String,Map<String,Any?>> = emptyMap()
    private var history:List<DiscoveryPoint> = emptyList()
    private var files:Set<String> = emptySet()

    private fun prefs(name:String):SharedPreferences=context.getSharedPreferences(name,Context.MODE_PRIVATE)
    private fun file(name:String)=File(context.filesDir,name)
    private val recovery get()=file("terra_restore_recovery.zip")

    private fun setPending(value:Boolean)=assertTrue(prefs("terra_restore_transaction_v1")
        .edit().putBoolean("in_progress",value).commit())

    @Before fun remember() {
        TrackingService.running=false
        TerraArchive(context).recoverInterruptedRestore()
        history=ArrayList(DiscoveryStore(context).load())
        saved=stores.associateWith{HashMap(prefs(it).all)}
        files=context.filesDir.list().orEmpty().toSet()
    }

    @Suppress("UNCHECKED_CAST")
    @After fun putBack() {
        setPending(false)
        instrument.runOnMainSync{RestoreRecovery.clearFailure()}
        DiscoveryStore(context).replaceAll(history)
        DiscoveryStore(context).flushPending()
        for((name,values) in saved) {
            val edit=prefs(name).edit().clear()
            for((key,value) in values)when(value) {
                is String->edit.putString(key,value)
                is Boolean->edit.putBoolean(key,value)
                is Int->edit.putInt(key,value)
                is Long->edit.putLong(key,value)
                is Float->edit.putFloat(key,value)
                is Set<*>->edit.putStringSet(key,value as Set<String>)
            }
            assertTrue(edit.commit())
        }
        // Only what these tests or the restore code create; map libraries keep their files.
        context.filesDir.listFiles().orEmpty()
            .filter{it.name !in files && listOf("dstest","terra_restore","terra_damaged",
                "terra_import").any{prefix->it.name.startsWith(prefix)}}
            .forEach{it.deleteRecursively()}
    }

    private fun note(time:Long,attachments:List<String> = emptyList())=
        FieldNote(25.07,55.14,"Data safety $time","POI","fixture",time,attachments=attachments)

    private fun setNotes(notes:List<FieldNote>) {
        assertTrue(prefs("terra_notes_v1").edit().remove("notes").commit())
        FieldNotes(context).save(notes)
    }

    private fun backup():ByteArray=ByteArrayOutputStream()
        .also{TerraArchive(context).exportTo(it)}.toByteArray()

    private fun restore(bytes:ByteArray)=TerraArchive(context).importFrom(ByteArrayInputStream(bytes))

    private fun zip(entries:List<Pair<String,String>>):ByteArray {
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use{zip->
            for((name,value) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val minimal=listOf("notes.json" to "[]","discoveries.json" to "[]","paths.json" to "[]")

    private fun roundTripMedia(names:List<String>,size:Int) {
        val block=ByteArray(65536)
        for((index,name) in names.withIndex())file(name).outputStream().use{out->
            out.write("fixture $index".toByteArray())
            var left=size
            while(left>0) {
                val count=minOf(left,block.size)
                out.write(block,0,count);left-=count
            }
        }
        val length=file(names.first()).length()
        setNotes(listOf(note(1,names)))
        val archive=File(context.cacheDir,"data-safety.zip")
        try {
            val written=archive.outputStream().use{TerraArchive(context).exportTo(it)}
            val read=archive.inputStream().use{TerraArchive(context).preview(it)}
            assertTrue(read.sameContents(written))
            assertEquals(names.size,read.media)
            assertTrue(written.missing.isEmpty())
            names.forEach{assertTrue(file(it).delete())}
            setNotes(emptyList())
            archive.inputStream().use{TerraArchive(context).importFrom(it)}
            for((index,name) in names.withIndex()) {
                val prefix="fixture $index".toByteArray()
                assertEquals(prefix.size+size.toLong(),file(name).length())
                val head=ByteArray(prefix.size)
                file(name).inputStream().use{assertEquals(head.size,it.read(head))}
                assertArrayEquals(prefix,head)
            }
            assertTrue(length>0)
            assertEquals(names,FieldNotes(context).load().single().attachments)
        } finally {archive.delete()}
    }

    @Test fun thousandSmallPhotosRoundTrip()=
        roundTripMedia((1000 until 2000).map{"dstest_small_$it.jpg"},64)

    @Test fun moreThan256MegabytesOfMediaRoundTrip()=
        roundTripMedia((10 until 24).map{"dstest_large_$it.jpg"},20*1024*1024)

    private fun launch():Activity {
        assertTrue(prefs("terra_privacy_v1").edit().putBoolean("offline",true).commit())
        assertTrue(prefs("terra_first_run_v1").edit().putBoolean("seen",true).commit())
        assertTrue(prefs("terra_updates").edit().putLong("last_check",System.currentTimeMillis()).commit())
        return instrument.startActivitySync(Intent(context,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun resumed():Activity? {
        var activity:Activity?=null
        instrument.runOnMainSync {
            activity=ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED).firstOrNull{it is MainActivity}
        }
        return activity
    }

    private fun hasMap(view:View):Boolean = view is FreeRotationMapView ||
        view is ViewGroup && (0 until view.childCount).any{hasMap(view.getChildAt(it))}

    private fun await(what:String,condition:()->Boolean) {
        val end=System.currentTimeMillis()+60_000L
        while(!condition()) {
            assertTrue(what,System.currentTimeMillis()<end)
            Thread.sleep(100)
        }
    }

    private fun close() {
        instrument.runOnMainSync {
            for(stage in listOf(Stage.RESUMED,Stage.PAUSED,Stage.STOPPED))
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage)
                    .forEach{it.finish()}
        }
        instrument.waitForIdleSync()
    }

    @Test fun oldRecoveryZipWithManyEntriesRecoversAndTheAppOpens() {
        val names=(0 until 700).map{"dstest_old_$it.jpg"}
        val notes=JSONArray().put(JSONObject().put("lat",25.07).put("lon",55.14)
            .put("title","Old").put("kind","POI").put("body","old").put("time",7)
            .put("attachments",JSONArray(names))).toString()
        recovery.writeBytes(zip(listOf("notes.json" to notes,
            "discoveries.json" to """[{"lat":25.1,"lon":55.2,"manual":false,"time":42}]""",
            "paths.json" to "[]","places.json" to "[]",
            "objective_state.json" to """{"completed":[],"hidden":[],"active":""}""")+
            names.map{"media/$it" to it}))
        setPending(true)
        try {
            launch()
            await("recovery did not finish") {!TerraArchive.restorePending(context)}
            await("map did not open") {
                val activity=resumed()
                var opened=false
                if(activity!=null)instrument.runOnMainSync {
                    opened=!activity.isFinishing && hasMap(activity.window.decorView)
                }
                opened
            }
            assertEquals(42L,DiscoveryStore(context).load().single().timestamp)
            assertEquals(names.last(),file(names.last()).readText())
            assertFalse(recovery.exists())
        } finally {close()}
    }

    @Test fun unrecoverableRestoreLeavesTheAppOpen() {
        recovery.writeText("not a zip")
        setPending(true)
        try {
            val activity=launch()
            await("recovery did not fail") {
                var failed=false
                instrument.runOnMainSync{failed=RestoreRecovery.failure!=null}
                failed
            }
            instrument.waitForIdleSync()
            assertFalse(activity.isFinishing)
            assertTrue(TerraArchive.restorePending(context))
            assertTrue(recovery.isFile)
        } finally {setPending(false);close()}
    }

    @Test fun conflictingMediaIsRolledBack() {
        val name="dstest_conflict.jpg"
        file(name).writeText("original")
        assertTrue(file("dstest_folder").mkdirs())
        val broken=zip(minimal+listOf("media/$name" to "incoming","media/dstest_folder" to "x"))
        assertNotNull(runCatching{restore(broken)}.exceptionOrNull())
        assertEquals("original",file(name).readText())
        assertFalse(TerraArchive.restorePending(context))
        assertFalse(file("terra_restore_media").exists())
    }

    private fun objective(id:String)=ReconObjective(id,"Visited fixture","POI",25.07,55.14,"fixture",
        "https://www.openstreetmap.org/node/"+id.substringAfterLast('_'))

    @Test fun visitedPlaceSurvivesOtherPlacesAndBackup() {
        val visited=objective("osm_node_700000001")
        val global=GlobalObjectiveStore(context)
        ObjectiveStore(context).complete(visited.id)
        global.remember(visited)
        repeat(500){global.remember(objective("osm_node_${800000000+it}"))}
        assertTrue(GlobalObjectiveStore(context).savedObjectives().any{it.id==visited.id})
        val archive=backup()
        assertTrue(prefs("terra_global_objectives_v1").edit().remove("pinned").commit())
        assertTrue(prefs("terra_objectives_v1").edit().remove("done_"+visited.id).commit())
        restore(archive)
        assertTrue(GlobalObjectiveStore(context).savedObjectives().any{it.id==visited.id})
        assertTrue(ObjectiveStore(context).completed(visited.id))
    }

    @Test fun diningAndHotelBeachCompletionSurviveBackup() {
        val ids=listOf("dining_dstest","hotel_beach_dstest")
        val objectives=ObjectiveStore(context)
        ids.forEach{objectives.complete(it)}
        val archive=backup()
        val edit=prefs("terra_objectives_v1").edit()
        ids.forEach{edit.remove("done_"+it)}
        assertTrue(edit.commit())
        restore(archive)
        ids.forEach{assertTrue(it,ObjectiveStore(context).completed(it))}
    }

    @Test fun oldObjectiveStateKeepsFlagsItNeverListed() {
        assertTrue(prefs("terra_objectives_v1").edit()
            .putBoolean("done_dining_dstest",true).putBoolean("done_fahidi",true).commit())
        restore(zip(minimal+("objective_state.json" to
            """{"completed":["almas"],"hidden":[],"active":""}""")))
        val objectives=ObjectiveStore(context)
        assertTrue(objectives.completed("dining_dstest"))
        assertTrue(objectives.completed("almas"))
        assertFalse(objectives.completed("fahidi"))
    }

    private fun damagedCopy(prefix:String,raw:String)=assertTrue(
        DamagedData.directory(context).listFiles().orEmpty()
            .any{it.name.startsWith(prefix+"-") && it.readText()==raw})

    @Test fun damagedNoteKeepsTheOthersAndTheOriginal() {
        setNotes(listOf(note(1)))
        val good=prefs("terra_notes_v1").getString("notes","")!!
        val raw=good.dropLast(1)+""",{"lat":1,"title":"broken"}]"""
        assertTrue(prefs("terra_notes_v1").edit().putString("notes",raw).commit())
        val notes=FieldNotes(context)
        assertEquals(listOf(note(1)),notes.load())
        notes.save(notes.load()+note(2))
        assertEquals(2,notes.load().size)
        damagedCopy("notes",raw)
    }

    private fun seedLegacy(points:String,pending:String?) {
        DiscoveryStore.forgetForTest()
        file(DiscoveryStore.FILE_NAME).delete()
        val edit=prefs("terra_discoveries_v1").edit().clear().putString("points",points)
        if(pending!=null)edit.putString("pending_manual_strokes",pending)
        assertTrue(edit.commit())
    }

    @Test fun damagedLegacyHistoryIsSalvaged() {
        val raw="""[{"lat":25.1,"lon":55.1,"manual":false,"time":1},{"lat":"x"},{"lat":25.2,"lon":55.2,"manual":true,"time":2},{"lat":25.3,"lo"""
        seedLegacy(raw,null)
        assertEquals(listOf(1L,2L),DiscoveryStore(context).load().map{it.timestamp})
        damagedCopy("discoveries",raw)
    }

    @Test fun legacyMigrationKeepsExactPointsAndPendingStrokes() {
        seedLegacy("""[{"lat":25.07486672,"lon":55.1460069,"manual":false,"time":1799000000000,"accuracy":8,"speed":1.2000000476837158,"confidence":95}]""",
            """[{"lat":25.5,"lon":55.5,"manual":true,"time":1799000000001}]""")
        val expected=listOf(
            DiscoveryPoint(25.07486672,55.1460069,false,1_799_000_000_000L,8f,1.2f,95),
            DiscoveryPoint(25.5,55.5,true,1_799_000_000_001L))
        assertEquals(expected,DiscoveryStore(context).load())
        DiscoveryStore.forgetForTest()
        assertEquals(expected,DiscoveryStore(context).load())
        assertTrue(prefs("terra_discoveries_v1").contains("points"))
    }

    @Test fun addingToALongHistoryDoesNotBlockTheCaller() {
        val store=DiscoveryStore(context)
        store.replaceAll(List(100_000){DiscoveryPoint(25.0+it*.000001,55.0,false,it.toLong(),8f,1f,90)})
        store.flushPending()
        val times=LongArray(201){
            val start=System.nanoTime()
            store.add(DiscoveryPoint(26.0,55.0,false,200_000L+it,8f,1f,90))
            System.nanoTime()-start
        }
        times.sort()
        assertTrue("median ${times[100]} ns",times[100]<5_000_000L)
        store.flushPending()
        DiscoveryStore.forgetForTest()
        assertEquals(100_201,DiscoveryStore(context).load().size)
    }

    @Test fun resetRemovesLegacyAndDamagedCopies() {
        seedLegacy("""[{"lat":25.1,"lon":55.1,"manual":false,"time":1},{"lat":""",null)
        val store=DiscoveryStore(context)
        assertEquals(1,store.load().size)
        store.replaceAll(emptyList())
        store.flushPending()
        store.purgeDamagedCopies()
        assertFalse(prefs("terra_discoveries_v1").contains("points"))
        assertTrue(DamagedData.directory(context).listFiles().orEmpty()
            .none{it.name.startsWith("discoveries")})
        DiscoveryStore.forgetForTest()
        assertTrue(DiscoveryStore(context).load().isEmpty())
    }

    @Test fun rollbackAfterAKillRestoresPinsAndMediaExactly() {
        assertTrue(prefs("terra_global_objectives_v1").edit().remove("pinned").commit())
        val global=GlobalObjectiveStore(context)
        repeat(160){global.remember(objective("osm_node_${910000000+it}"))}
        assertTrue(prefs("terra_global_objectives_v1").edit()
            .putString("pinned",global.exportPinned()).commit())
        val before=global.savedObjectives()
        recovery.outputStream().use{TerraArchive(context).exportTo(it)}
        // The import had moved one original aside and changed the pins, then died.
        file("dstest_kill.jpg").writeText("incoming")
        assertTrue(file("terra_restore_media").mkdirs())
        File(file("terra_restore_media"),"dstest_kill.jpg").writeText("original")
        GlobalObjectiveStore(context).importPinned(JSONArray((0 until 30).map{
            JSONObject().put("id","osm_node_${920000000+it}").put("name","Imported").put("lat",25.07)
                .put("lon",55.14).put("category","POI").put("tier",3)
        }).toString())
        assertNotEquals(before,GlobalObjectiveStore(context).savedObjectives())
        setPending(true)
        TerraArchive(context).recoverInterruptedRestore()
        assertEquals(before,GlobalObjectiveStore(context).savedObjectives())
        assertEquals("original",file("dstest_kill.jpg").readText())
        assertFalse(TerraArchive.restorePending(context))
    }

    @Test fun unreadableHistoryKeepsTheAppOpen() {
        DiscoveryStore(context).flushPending()
        DiscoveryStore.forgetForTest()
        val history=file(DiscoveryStore.FILE_NAME)
        val aside=file("dstest_history.csv")
        assertTrue(history.renameTo(aside))
        assertTrue(history.mkdirs())
        try {
            val activity=launch()
            instrument.waitForIdleSync()
            assertFalse(activity.isFinishing)
            assertTrue(history.isDirectory)
        } finally {
            close()
            assertTrue(history.delete())
            assertTrue(aside.renameTo(history))
        }
    }

    @Test fun longLegacyHistoryMigratesCompletely() {
        val raw=StringBuilder("[")
        repeat(100_000){
            if(it>0)raw.append(',')
            raw.append("""{"lat":${(250_000_000+it)/1e7},"lon":55.1460069,"manual":false,"time":$it,"accuracy":8,"speed":1.2000000476837158,"confidence":95}""")
        }
        seedLegacy(raw.append(']').toString(),null)
        var start=System.nanoTime()
        val points=DiscoveryStore(context).load()
        val migrated=(System.nanoTime()-start)/1_000_000
        assertEquals(100_000,points.size)
        DiscoveryStore.forgetForTest()
        start=System.nanoTime()
        val loaded=DiscoveryStore(context).load()
        val reload=(System.nanoTime()-start)/1_000_000
        assertEquals(points,loaded)
        android.util.Log.i("TERRA_TEST","100000 points: migration $migrated ms, load $reload ms")
    }

    @Test fun staleSaveKeepsAVisit() {
        setNotes(listOf(note(1)))
        val notes=FieldNotes(context)
        val stale=notes.load()
        FieldNotes(context).recordVisit(1_800_000_000_000L){true}
        notes.save(stale)
        assertEquals(listOf(1_800_000_000_000L),notes.load().single().visits)
    }
}
