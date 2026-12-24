package com.terraunlocked

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

class TerraArchive(private val context:Context) {
    companion object {
        private val restoreLock=Any()
        /** Foreground GPS must never start while a profile restore is in flight. */
        @Volatile internal var importInProgress=false
        private const val TRANSACTION="terra_restore_transaction_v1"
        private const val SPACE_CHECK_STEP=4L*1024L*1024L
        private val safeId=Regex("[A-Za-z0-9_-]{1,120}")
        internal fun restorePending(context:Context)=context
            .getSharedPreferences(TRANSACTION,Context.MODE_PRIVATE)
            .getBoolean("in_progress",false)
    }
    private val keys=listOf(
        Triple("notes.json","terra_notes_v1","notes"),
        Triple("discoveries.json","terra_discoveries_v1","points"),
        Triple("paths.json","terra_manual_paths_v1","segments"),
        Triple("places.json","terra_objectives_v1","custom_places")
    )
    private val required=keys.take(3).map{it.first}

    internal data class BackupPreview(
        val discoveries:Int,val notes:Int,val paths:Int,
        val places:Int,val media:Int,val entries:Int=0,
        val missing:List<String> = emptyList()
    ) {
        fun describe():String=
            "$discoveries discovered points, $paths manual paths, "+
            "$notes journal notes, $places saved locations and "+
            "$media media files."
        fun sameContents(other:BackupPreview)=copy(missing=emptyList())==other.copy(missing=emptyList())
    }

    // Export and restore share one process-wide lock. An export started
    // immediately before a restore must never mix bytes from two profiles.
    internal fun exportTo(output:OutputStream):BackupPreview =
        synchronized(restoreLock) {write(output,includeMedia=true)}

    /** Damaged stored arrays are exported record by record; the original is kept. */
    private fun storedArray(pref:String,key:String,store:String):Pair<String,Int> {
        val raw=context.getSharedPreferences(pref,Context.MODE_PRIVATE).getString(key,"[]") ?: "[]"
        val result=JsonSalvage.read(raw)
        if(!result.damaged)return raw.ifBlank{"[]"} to result.objects.size
        DamagedData.keep(context,store,raw)
        val array=JSONArray()
        result.objects.forEach{array.put(it)}
        return array.toString() to array.length()
    }

    private fun writePoints(output:OutputStream,points:List<DiscoveryPoint>) {
        // Flushed, never closed: the ZIP stream stays open for the next entry.
        val writer=JsonWriter(java.io.BufferedWriter(java.io.OutputStreamWriter(output,Charsets.UTF_8)))
        writer.beginArray()
        for(point in points) {
            writer.beginObject()
            writer.name("lat").value(point.latitude)
            writer.name("lon").value(point.longitude)
            writer.name("manual").value(point.manual)
            writer.name("time").value(point.timestamp)
            if(point.accuracy.isFinite() && point.accuracy>=0f)
                writer.name("accuracy").value(point.accuracy.toDouble())
            if(point.speed.isFinite() && point.speed>=0f)
                writer.name("speed").value(point.speed.toDouble())
            if(point.confidence>0)writer.name("confidence").value(point.confidence.toLong())
            writer.endObject()
        }
        writer.endArray()
        writer.flush()
    }

    private fun write(output:OutputStream,includeMedia:Boolean):BackupPreview {
        // Queued history must be durable before it is read for backup.
        val history=DiscoveryStore(context)
        history.flushPending()
        var entries=0
        var media=0
        val missing=ArrayList<String>()
        val counts=HashMap<String,Int>()
        ZipOutputStream(output).use {zip->
            fun entry(name:String,body:()->Unit) {
                zip.putNextEntry(ZipEntry(name))
                body()
                zip.closeEntry()
                entries++
            }
            fun text(name:String,value:String)=entry(name) {zip.write(value.toByteArray(Charsets.UTF_8))}
            fun copy(name:String,file:File)=entry(name) {file.inputStream().use{it.copyTo(zip,65536)}}
            for((filename,pref,key) in keys) {
                if(filename=="discoveries.json") {
                    val points=history.load()
                    counts[filename]=points.size
                    entry(filename) {writePoints(zip,points)}
                } else {
                    val (value,count)=storedArray(pref,key,filename.removeSuffix(".json"))
                    counts[filename]=count
                    text(filename,value)
                }
            }
            // Objective completion/visibility must also survive a backup so
            // a restored Journey retains its actual verified progress.
            val objectives=ObjectiveStore(context)
            val objectivePrefs=context.getSharedPreferences(
                "terra_objectives_v1",Context.MODE_PRIVATE)
            val global=GlobalObjectiveStore(context)
            val allGoals=ReconObjectives.all+objectives.customPlaces()+
                GlobalWorldLandmarks.all+global.savedObjectives()
            val done=JSONArray()
            val hidden=JSONArray()
            // Every completion, whichever catalog (or evicted pin) it came from.
            objectivePrefs.all.entries
                .filter{it.key.startsWith("done_") && it.value==true}
                .map{it.key.removePrefix("done_")}
                .filter{safeId.matches(it)}.sorted().forEach{done.put(it)}
            allGoals.forEach { goal ->
                if(objectives.isHidden(goal.id))hidden.put(goal.id)
            }
            text("objective_state.json",JSONObject()
                .put("completed",done)
                .put("completed_all",true)
                .put("hidden",hidden)
                .put("active",objectivePrefs.getString("active","") ?: "")
                .toString())
            // Stable OSM objective metadata is optional. Legacy backups need
            // no migration; never put dynamic map caches into a user ZIP.
            text("global_objectives.json",global.exportPinned())
            // Optional Journey remains independent of one active objective.
            val journey=JourneyStore(context)
            text("journey.json",JSONObject()
                .put("ids",JSONArray(journey.ids()))
                .put("enabled",journey.enabled).toString())
            // GPS evidence is kept separate from discoveries and drawn paths.
            // Export only on explicit user request; older archives remain valid.
            for(name in BackupLimits.GPS_FILES) {
                val file=File(context.filesDir,name)
                if(file.isFile)copy(name,file)
            }
            // Persist user anchors and non-list preferences as a separate backwards-compatible entry.
            val anchorPrefs=context.getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
            val anchors=JSONObject()
            for((key,value) in anchorPrefs.all) if(value is String)anchors.put(key,value)
            text("anchors.json",anchors.toString())
            val display=context.getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
            val lighting=JSONObject()
            for(key in listOf(NightLighting.MASTER,NightLighting.WINDOWS,NightLighting.WATER,NightLighting.STREETS)) {
                lighting.put(key,display.getBoolean(key,true))
            }
            text("night_lighting.json",lighting.toString())
            if(includeMedia) {
                val names=FieldNotes(context).load().flatMap {
                    it.attachments + (if(it.kind=="PHOTO"||it.kind=="VOICE") listOf(it.body) else emptyList())
                }.distinct()
                for(name in names) {
                    if(!BackupLimits.safeMediaName(name))continue
                    val file=File(context.filesDir,name)
                    if(!file.isFile) {missing.add(name);continue}
                    copy("media/"+name,file)
                    media++
                }
            }
        }
        return BackupPreview(counts["discoveries.json"]?:0,
            counts["notes.json"]?:0,counts["paths.json"]?:0,
            counts["places.json"]?:0,media,entries,missing)
    }

    /** Counts the bytes of one entry; closing it leaves the ZIP stream open. */
    private class EntryStream(private val source:InputStream,private val limit:Long):InputStream() {
        private var size=0L
        private fun count(n:Int) {
            size+=n
            require(size<=limit) {"Oversized backup entry"}
        }
        override fun read():Int = source.read().also{if(it>=0)count(1)}
        override fun read(buffer:ByteArray,offset:Int,length:Int):Int =
            source.read(buffer,offset,length).also{if(it>0)count(it)}
    }

    /** Walks every entry to its end, so each CRC is verified. Returns the entry count. */
    private fun walk(input:InputStream,trusted:Boolean,
                     visit:(String,InputStream)->Unit):Int {
        val seen=HashSet<String>()
        ZipInputStream(input.buffered(65536)).use {zip->
            val drain=ByteArray(65536)
            while(true) {
                val entry=zip.nextEntry ?: break
                val name=entry.name
                require(seen.add(name) && (trusted || seen.size<=BackupLimits.MAX_ENTRIES)) {
                    "Too many or duplicate backup entries"
                }
                if(name.startsWith("media/")) {
                    val filename=name.removePrefix("media/")
                    require(if(trusted)filename.isNotBlank() && !filename.contains("/") &&
                        !filename.contains("\\") && !filename.startsWith(".")
                        else BackupLimits.safeMediaName(filename)) {"Unsafe media entry"}
                }
                val body=EntryStream(zip,
                    if(trusted)Long.MAX_VALUE else BackupLimits.maxBytes(name))
                visit(name,body)
                while(body.read(drain)>=0) {}
                zip.closeEntry()
            }
        }
        return seen.size
    }

    private fun jsonReader(input:InputStream)=
        JsonReader(InputStreamReader(input,Charsets.UTF_8)).apply{isLenient=true}

    private fun countArray(input:InputStream):Int {
        val reader=jsonReader(input)
        var count=0
        reader.beginArray()
        while(reader.hasNext()) {reader.skipValue();count++}
        reader.endArray()
        return count
    }

    private fun readPoints(input:InputStream):List<DiscoveryPoint> {
        val reader=jsonReader(input)
        val points=ArrayList<DiscoveryPoint>()
        reader.beginArray()
        while(reader.hasNext()) {
            if(reader.peek()!=JsonToken.BEGIN_OBJECT) {reader.skipValue();continue}
            var lat:Double?=null
            var lon:Double?=null
            var manual:Boolean?=null
            var time:Long?=null
            var accuracy=Float.NaN
            var speed=Float.NaN
            var confidence=0
            reader.beginObject()
            while(reader.hasNext()) {
                val name=reader.nextName()
                if(reader.peek()==JsonToken.NULL) {reader.nextNull();continue}
                when(name) {
                    "lat"->lat=reader.nextDouble()
                    "lon"->lon=reader.nextDouble()
                    "manual"->manual=reader.nextBoolean()
                    "time"->time=reader.nextLong()
                    "accuracy"->accuracy=reader.nextDouble().toFloat()
                    "speed"->speed=reader.nextDouble().toFloat()
                    "confidence"->confidence=reader.nextDouble().toInt().coerceIn(0,100)
                    else->reader.skipValue()
                }
            }
            reader.endObject()
            if(lat!=null && lon!=null && manual!=null && time!=null)
                points.add(DiscoveryPoint(lat,lon,manual,time,accuracy,speed,confidence))
        }
        reader.endArray()
        return points
    }

    /** Non-mutating preview; used before asking permission to replace data. */
    internal fun preview(input:InputStream):BackupPreview {
        val counts=HashMap<String,Int>()
        var media=0
        val entries=walk(input,trusted=false) {name,body->
            if(keys.any{it.first==name})counts[name]=countArray(body)
            if(name.startsWith("media/"))media++
        }
        require(counts.keys.containsAll(required)) {"Not a complete TERRA backup"}
        return BackupPreview(counts["discoveries.json"]?:0,
            counts["notes.json"]?:0,counts["paths.json"]?:0,
            counts["places.json"]?:0,media,entries)
    }

    private val recoveryFile:File get()=File(context.filesDir,"terra_restore_recovery.zip")
    private val recoveryTemp:File get()=File(context.filesDir,"terra_restore_recovery.tmp")
    private val savedMedia:File get()=File(context.filesDir,"terra_restore_media")
    private val stageRoot:File get()=File(context.filesDir,"terra_import_stage")
    private val recoveryPrefs get()=context.getSharedPreferences(TRANSACTION,Context.MODE_PRIVATE)

    private fun newStage()=File(stageRoot,System.nanoTime().toString()).apply{
        check(mkdirs()) {"Cannot stage backup files"}
    }

    /** Leftovers of an interrupted import. Saved originals stay while a rollback is due. */
    internal fun cleanStaging() {
        synchronized(restoreLock) {
            stageRoot.deleteRecursively()
            recoveryTemp.delete()
            File(context.filesDir,"terra_restore_copy.tmp").delete()
            if(!restorePending(context))savedMedia.deleteRecursively()
        }
    }

    internal fun hasRecoveryFile()=recoveryFile.isFile
    internal fun copyRecoveryFile(output:OutputStream) {
        recoveryFile.inputStream().use{it.copyTo(output,65536)}
    }

    /** The user keeps the current data. Nothing is deleted, only set aside. */
    internal fun abandonRecovery() {
        synchronized(restoreLock) {
            val stamp=System.currentTimeMillis()
            if(recoveryFile.exists())check(recoveryFile.renameTo(
                File(context.filesDir,"terra_restore_recovery_kept_$stamp.zip"))) {
                "Cannot keep the recovery file"
            }
            if(savedMedia.exists())check(savedMedia.renameTo(
                File(context.filesDir,"terra_restore_media_kept_$stamp"))) {
                "Cannot keep the saved media"
            }
            setPending(false)
        }
    }

    private fun setPending(value:Boolean) {
        check(recoveryPrefs.edit().putBoolean("in_progress",value).commit()) {
            "Restore state could not be saved"
        }
    }

    /** The marker is cleared before anything that rollback needs is deleted. */
    private fun finishRestore() {
        setPending(false)
        recoveryFile.delete()
        savedMedia.deleteRecursively()
    }

    /**
     * A snapshot of all data except media is created *before* mutating any
     * files. The durable marker allows a rollback on a later app launch if
     * Android kills this process in the middle of the restore. Repeatable.
     */
    fun recoverInterruptedRestore() {
        synchronized(restoreLock) {
            if(!restorePending(context))return
            check(recoveryFile.isFile) {"Restore recovery file is missing"}
            // Originals moved aside by the import go back first; this needs no space.
            savedMedia.listFiles()?.forEach{move(it,File(context.filesDir,it.name))}
            stageRoot.deleteRecursively()
            val stage=newStage()
            try {
                apply(recoveryFile.inputStream().use{stage(it,stage,trusted=true)},
                    preserveMedia=false)
            } finally {stage.deleteRecursively()}
            finishRestore()
        }
    }

    fun importFrom(input:InputStream) {
        synchronized(restoreLock) {
            check(!TrackingService.running) {
                "Stop GPS tracking before importing a different profile"
            }
            importInProgress=true
            try {
                recoverInterruptedRestore()
                cleanStaging()
                // Finish queued history before a restore replaces it.
                DiscoveryStore(context).flushPending()
                val stage=newStage()
                try {
                    // The archive is validated completely before local data changes.
                    val staged=stage(input,stage,trusted=false)
                    FileOutputStream(recoveryTemp).use {file->
                        write(object:FilterOutputStream(file) {
                            override fun write(bytes:ByteArray,offset:Int,length:Int) {
                                file.write(bytes,offset,length)
                            }
                            override fun close() {}
                        },includeMedia=false)
                        file.fd.sync()
                    }
                    check(recoveryTemp.length()>0L) {"Could not stage rollback"}
                    if(recoveryFile.exists())recoveryFile.delete()
                    check(recoveryTemp.renameTo(recoveryFile)) {"Cannot install rollback"}
                    setPending(true)
                    try {
                        apply(staged,preserveMedia=true)
                        finishRestore()
                    } catch(error:Throwable) {
                        // Attempt immediate rollback, but retain the recovery marker
                        // if this fails, so onCreate can retry before reading data.
                        stage.deleteRecursively()
                        runCatching{recoverInterruptedRestore()}
                        throw error
                    }
                } finally {stage.deleteRecursively()}
            } finally {
                recoveryTemp.delete()
                importInProgress=false
            }
        }
    }

    private class Staged {
        val text=HashMap<String,String>()
        var points:List<DiscoveryPoint>?=null
        val media=LinkedHashMap<String,File>()
        val gps=LinkedHashMap<String,File>()
    }

    private fun stageFile(body:InputStream,target:File,checkSpace:Boolean) {
        FileOutputStream(target).use {out->
            val buffer=ByteArray(65536)
            var budget=0L
            while(true) {
                val count=body.read(buffer)
                if(count<0)break
                if(checkSpace) {
                    if(budget<count) {
                        if(!BackupLimits.hasSpace(target.parentFile!!.usableSpace,SPACE_CHECK_STEP))
                            throw java.io.IOException("Not enough free space")
                        budget=SPACE_CHECK_STEP
                    }
                    budget-=count
                }
                out.write(buffer,0,count)
            }
            out.fd.sync()
        }
    }

    /**
     * Reads and validates an archive. The trusted rollback snapshot (also one
     * from v0.5.51, with media) has no limits; its media goes straight back.
     */
    private fun stage(input:InputStream,dir:File,trusted:Boolean):Staged {
        val staged=Staged()
        var index=0
        walk(input,trusted) {name,body->
            index++
            if(name=="discoveries.json") {
                val file=File(dir,name)
                stageFile(body,file,!trusted)
                staged.points=try {file.inputStream().use{readPoints(it)}}
                    catch(error:Exception) {
                        if(!trusted)throw error
                        val raw=file.readText()
                        check(DamagedData.keep(context,"discoveries",raw)) {
                            "Damaged discovery history could not be preserved"
                        }
                        JsonSalvage.decode(raw) {p->DiscoveryPoint(p.getDouble("lat"),
                            p.getDouble("lon"),p.getBoolean("manual"),p.getLong("time"),
                            p.optDouble("accuracy",Double.NaN).toFloat(),
                            p.optDouble("speed",Double.NaN).toFloat(),
                            p.optInt("confidence",0).coerceIn(0,100))}.first
                    }
                file.delete()
            } else if(keys.any{it.first==name} || name=="global_objectives.json") {
                val value=body.readBytes().toString(Charsets.UTF_8)
                // A rollback puts the previous content back exactly, damage included.
                if(!trusted)JSONArray(value)
                staged.text[name]=value
            } else if(name in listOf("anchors.json","night_lighting.json",
                    "journey.json","objective_state.json")) {
                val value=body.readBytes().toString(Charsets.UTF_8)
                JSONObject(value)
                staged.text[name]=value
            } else if(name in BackupLimits.GPS_FILES) {
                val file=File(dir,name)
                stageFile(body,file,!trusted)
                staged.gps[name]=file
            } else if(name.startsWith("media/")) {
                val filename=name.removePrefix("media/")
                val file=File(dir,"media_"+index)
                stageFile(body,file,!trusted)
                if(trusted)install(filename,file,preserve=false)
                else staged.media[filename]=file
            }
            // Unknown ZIP members are not extracted; walk() still drains and caps them.
        }
        require(staged.points!=null && staged.text.keys.containsAll(required-"discoveries.json")) {
            "Incomplete TerraUnlocked archive"
        }
        return staged
    }

    private fun sameContent(a:File,b:File):Boolean {
        if(a.length()!=b.length())return false
        a.inputStream().buffered(65536).use {x->
            b.inputStream().buffered(65536).use {y->
                while(true) {
                    val byte=x.read()
                    if(byte!=y.read())return false
                    if(byte<0)return true
                }
            }
        }
    }

    private fun move(from:File,to:File) {
        if(from.renameTo(to))return
        val temp=File(context.filesDir,"terra_restore_copy.tmp")
        from.inputStream().use {source->
            FileOutputStream(temp).use {out->source.copyTo(out,65536);out.fd.sync()}
        }
        check(temp.renameTo(to)) {"Cannot restore ${to.name}"}
        from.delete()
    }

    /** An existing file that differs is moved aside, never deleted or overwritten. */
    private fun install(name:String,staged:File,preserve:Boolean) {
        val target=File(context.filesDir,name)
        check(!target.isDirectory) {"Unsafe media entry"}
        if(target.isFile) {
            if(sameContent(target,staged)) {staged.delete();return}
            if(preserve) {
                savedMedia.mkdirs()
                val original=File(savedMedia,name)
                if(!original.exists())check(target.renameTo(original)) {
                    "Cannot protect existing media"
                }
            }
        }
        move(staged,target)
    }

    private fun isDamaged(filename:String,raw:String):Boolean = when(filename) {
        "notes.json"->FieldNotes.decode(raw).second
        "paths.json"->PathStore.decode(raw).second
        else->JsonSalvage.read(raw).damaged
    }

    /** [preserveMedia] is false only for a rollback to our own snapshot. */
    private fun apply(staged:Staged,preserveMedia:Boolean) {
        for((name,source) in staged.media)install(name,source,preserveMedia)
        for((name,source) in staged.gps)move(source,File(context.filesDir,name))
        staged.text["anchors.json"]?.let {value->
            val j=JSONObject(value)
            val edit=context.getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE).edit()
            j.keys().forEach {k->edit.putString(k,j.optString(k))}
            check(edit.commit()) {"Could not persist restored anchors"}
        }
        for((filename,pref,key) in keys) {
            val value=staged.text[filename] ?: continue
            val prefs=context.getSharedPreferences(pref,Context.MODE_PRIVATE)
            val old=prefs.getString(key,null)
            if(old!=null && old!=value && isDamaged(filename,old))
                check(DamagedData.keep(context,filename.removeSuffix(".json"),old)) {
                    "Damaged data could not be preserved"
                }
            check(prefs.edit().putString(key,value).commit()) {
                "Could not persist restored $filename"
            }
        }
        staged.points?.let {
            val history=DiscoveryStore(context)
            history.replaceAll(it)
            history.flushPending()
        }
        val state=staged.text["objective_state.json"]?.let{JSONObject(it)}
        val plan=staged.text["journey.json"]?.let{JSONObject(it)}
        fun strings(owner:JSONObject?,key:String):List<String> {
            val array=owner?.optJSONArray(key) ?: return emptyList()
            return (0 until array.length()).mapNotNull {i->
                array.optString(i,"").takeIf{it.isNotBlank()}
            }
        }
        val archivedPins=staged.text["global_objectives.json"]?.let{JsonSalvage.read(it).objects}
        // Restore retained global IDs before progress and Journey IDs.
        archivedPins?.let {pins->
            val array=JSONArray()
            pins.forEach{array.put(it)}
            val protect=(strings(state,"completed")+strings(plan,"ids")+
                listOfNotNull(state?.optString("active",""))).toSet()
            GlobalObjectiveStore(context).importPinned(array.toString(),protect,replace=!preserveMedia)
        }
        // Since "completed_all" the list holds every completion, not only catalog ids.
        val everyCompletion=state?.optBoolean("completed_all",false)==true
        fun knownIds()=(ReconObjectives.all+ObjectiveStore(context).customPlaces()+
            GlobalWorldLandmarks.all+GlobalObjectiveStore(context).savedObjectives())
            .map{it.id}.toSet()
        // Apply optional completion/visibility snapshot after places.json.
        // Only validated ids become preference keys, never arbitrary ZIP text.
        state?.let {
            val valid=knownIds()
            val completed=strings(it,"completed").toSet()
            val hidden=strings(it,"hidden").filter{id->id in valid}.toSet()
            val prefs=context.getSharedPreferences("terra_objectives_v1",Context.MODE_PRIVATE)
            val editor=prefs.edit()
            if(everyCompletion) {
                prefs.all.keys.filter{key->key.startsWith("done_") &&
                    safeId.matches(key.removePrefix("done_"))}.forEach{key->editor.remove(key)}
                completed.filter{id->safeId.matches(id)}.forEach{id->editor.putBoolean("done_"+id,true)}
            } else {
                // Older archives silently omitted other catalogs; keep those flags.
                val listed=(ReconObjectives.all+ObjectiveStore(context).customPlaces()+
                    GlobalWorldLandmarks.all).map{goal->goal.id}.toSet()+
                    archivedPins.orEmpty().map{pin->pin.optString("id")}.filter{id->id in valid}
                listed.forEach{id->editor.putBoolean("done_"+id,id in completed)}
            }
            valid.forEach{id->editor.putBoolean("hidden_"+id,id in hidden)}
            val active=it.optString("active","")
                .takeIf{id->id in valid || everyCompletion && safeId.matches(id)}
            if(active==null)editor.remove("active")
            else editor.putString("active",active)
            check(editor.commit()) {"Could not persist restored objectives"}
        }
        // Load Journey only after places.json, so restored user-created goals
        // can be matched to their stable IDs. Older backups remain valid.
        plan?.let {
            val ids=strings(it,"ids")
            val valid=knownIds()+
                if(everyCompletion)ids.filter{id->safeId.matches(id)} else emptyList()
            JourneyStore(context).save(ids,valid,
                it.optBoolean("enabled",false),durable=true)
        }
        staged.text["night_lighting.json"]?.let {value->
            val values=JSONObject(value)
            val editor=context.getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).edit()
            for(key in listOf(NightLighting.MASTER,NightLighting.WINDOWS,NightLighting.WATER,NightLighting.STREETS)) {
                val stored=values.opt(key)
                if(stored is Boolean)editor.putBoolean(key,stored)
            }
            check(editor.commit()) {"Could not persist restored night lighting"}
        }
    }
}
