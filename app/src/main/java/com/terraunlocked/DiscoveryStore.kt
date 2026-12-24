package com.terraunlocked

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import org.json.JSONObject

data class DiscoveryPoint(
    val latitude:Double,val longitude:Double,val manual:Boolean,val timestamp:Long,
    // Optional fix quality metadata; older files are still readable.
    val accuracy:Float=Float.NaN,val speed:Float=Float.NaN,
    val confidence:Int=0
)

internal object DiscoveryMergePolicy {
    /** Undo may replace MANUAL discoveries, never newer verified GPS records. */
    fun replaceManual(persisted:List<DiscoveryPoint>,manual:List<DiscoveryPoint>):List<DiscoveryPoint> =
        (persisted.filterNot{it.manual}+manual.filter{it.manual})
            .sortedBy{it.timestamp}
}

/**
 * Append-only history file with one process-wide in-memory copy. Callers only
 * update memory; a single writer thread makes the queued changes durable.
 */
class DiscoveryStore(context:Context) {
    private val app=context.applicationContext ?: context

    private class History(val app:Context,val points:ArrayList<DiscoveryPoint>) {
        val appends=ArrayList<DiscoveryPoint>()
        var rewrite=false
        var dropLegacy=false
        /** The file holds unreadable content that has not been copied aside yet. */
        var damaged=false
        var snapshot:List<DiscoveryPoint>?=null
    }

    companion object {
        internal const val FILE_NAME="terra_discoveries_v2.csv"
        private const val LEGACY_PREFS="terra_discoveries_v1"
        private const val PENDING_MANUAL="pending_manual_strokes"
        private val lock=Any()
        private var history:History?=null
        private var queued=false
        private var retryQueued=false
        private var failures=0
        private val writer=java.util.concurrent.Executors.newSingleThreadScheduledExecutor {
            work->Thread(work,"terra-history-writer").apply{isDaemon=true}
        }

        private fun file(app:Context)=File(app.filesDir,FILE_NAME)

        private fun open(app:Context):History {
            history?.let{return it}
            val loaded=if(file(app).exists())readFile(app) else migrate(app)
            history=loaded
            if(loaded.rewrite)kick()
            return loaded
        }

        /** Throws when the file cannot be read: it must never be mistaken for empty. */
        private fun readFile(app:Context):History {
            val file=file(app)
            val points=ArrayList<DiscoveryPoint>()
            val result=file.inputStream().use{DiscoveryCodec.read(it,points)}
            val loaded=History(app,points)
            val tail=file.length()-result.validBytes
            if(result.damaged || tail>DiscoveryCodec.MAX_LINE) {
                loaded.damaged=!DamagedData.keepFile(app,"discoveries",file)
                loaded.rewrite=true
            } else if(tail>0) {
                // A kill mid-append left half a line; the next append must start clean.
                try {RandomAccessFile(file,"rw").use{it.setLength(result.validBytes)}}
                catch(error:java.io.IOException) {loaded.rewrite=true}
            }
            return loaded
        }

        private fun legacyPoint(p:org.json.JSONObject)=DiscoveryPoint(p.getDouble("lat"),
            p.getDouble("lon"),p.getBoolean("manual"),p.getLong("time"),
            p.optDouble("accuracy",Double.NaN).toFloat(),
            p.optDouble("speed",Double.NaN).toFloat(),
            p.optInt("confidence",0).coerceIn(0,100))

        /** One-time copy of the v0.5.51 preferences. The originals stay as a fallback. */
        private fun migrate(app:Context):History {
            val prefs=app.getSharedPreferences(LEGACY_PREFS,Context.MODE_PRIVATE)
            val points=ArrayList<DiscoveryPoint>()
            for((key,name) in listOf("points" to "discoveries",PENDING_MANUAL to "discoveries_strokes")) {
                val raw=prefs.getString(key,null) ?: continue
                val (items,damaged)=JsonSalvage.decode(raw,::legacyPoint)
                if(damaged)check(DamagedData.keep(app,name,raw)) {
                    "Damaged discovery history could not be preserved"
                }
                points.addAll(items.filter(DiscoveryCodec::valid))
            }
            val loaded=History(app,points)
            try {writeFile(app,points,verify=true)}
            catch(error:java.io.IOException) {
                Log.e("TERRA","Discovery migration will be retried",error)
                loaded.rewrite=true
            }
            return loaded
        }

        private fun write(out:FileOutputStream,points:List<DiscoveryPoint>) {
            val text=StringBuilder()
            for(point in points) {
                DiscoveryCodec.encode(point,text)
                if(text.length>65536) {out.write(text.toString().toByteArray());text.setLength(0)}
            }
            out.write(text.toString().toByteArray())
            out.fd.sync()
        }

        private fun writeFile(app:Context,points:List<DiscoveryPoint>,verify:Boolean=false) {
            val temp=File(app.filesDir,"$FILE_NAME.tmp")
            FileOutputStream(temp).use{write(it,points)}
            if(verify) {
                val copy=ArrayList<DiscoveryPoint>(points.size)
                temp.inputStream().use{DiscoveryCodec.read(it,copy)}
                if(copy!=points)throw java.io.IOException("Discovery history verification failed")
            }
            if(!temp.renameTo(file(app)))throw java.io.IOException("Cannot install discovery history")
        }

        /** Writer thread only. Disk work happens outside the lock. */
        private fun drain() {
            while(true) {
                var full:List<DiscoveryPoint>?=null
                var added:List<DiscoveryPoint>?=null
                var dropLegacy=false
                val current=synchronized(lock) {
                    val h=history ?: return
                    if(h.rewrite) {
                        full=ArrayList(h.points);h.appends.clear();h.rewrite=false
                        dropLegacy=h.dropLegacy
                    } else if(h.appends.isNotEmpty()) {
                        added=ArrayList(h.appends);h.appends.clear()
                    } else return
                    h
                }
                try {
                    val snapshot=full
                    if(snapshot!=null) {
                        if(current.damaged) {
                            check(DamagedData.keepFile(current.app,"discoveries",file(current.app))) {
                                "Damaged discovery history could not be preserved"
                            }
                            current.damaged=false
                        }
                        writeFile(current.app,snapshot)
                        // Erase and restore promise that the old copy is gone too.
                        if(dropLegacy) {
                            check(current.app.getSharedPreferences(LEGACY_PREFS,Context.MODE_PRIVATE)
                                .edit().remove("points").remove(PENDING_MANUAL).commit())
                            synchronized(lock) {current.dropLegacy=false}
                        }
                    } else FileOutputStream(file(current.app),true).use{write(it,added!!)}
                } catch(error:Throwable) {
                    // A partial append is repaired by rewriting everything from memory.
                    synchronized(lock) {current.rewrite=true}
                    throw error
                }
            }
        }

        private fun drainQuietly() {
            try {
                drain()
                synchronized(lock) {failures=0}
            } catch(error:Throwable) {
                Log.e("TERRA","Discovery history write failed",error)
                scheduleRetry()
            }
        }

        private fun scheduleRetry()=synchronized(lock) {
            if(!retryQueued) {
                retryQueued=true
                failures=(failures+1).coerceAtMost(6)
                writer.schedule({
                    synchronized(lock) {retryQueued=false}
                    drainQuietly()
                },minOf(60L,1L shl failures),TimeUnit.SECONDS)
            }
        }

        private fun kick()=synchronized(lock) {
            if(!queued) {
                queued=true
                writer.execute {
                    synchronized(lock) {queued=false}
                    drainQuietly()
                }
            }
        }

        /** Tests only: forget the loaded copy, as a process restart would. */
        internal fun forgetForTest() {
            writer.submit {runCatching{drain()}}.get()
            synchronized(lock) {history=null}
        }
    }

    fun load():List<DiscoveryPoint> = synchronized(lock) {
        val h=open(app)
        h.snapshot ?: java.util.Collections.unmodifiableList(ArrayList(h.points))
            .also{h.snapshot=it}
    }

    private fun replace(h:History,points:List<DiscoveryPoint>) {
        val next=points.filter(DiscoveryCodec::valid)
        h.points.clear();h.points.addAll(next)
        h.appends.clear();h.rewrite=true;h.snapshot=null
    }

    /**
     * Read-modify-write inside the SAME cross-instance lock used by the
     * foreground GPS service. UI snapshots can be stale; replace only the
     * manual data in that case and never clobber saved verified fixes.
     */
    fun updateAtomic(change:(List<DiscoveryPoint>)->List<DiscoveryPoint>):List<DiscoveryPoint> {
        val updated=synchronized(lock) {
            val h=open(app)
            change(ArrayList(h.points)).also{replace(h,it)}
        }
        // Already current in memory; a failed write is retried by the writer.
        runCatching{flushPending()}
        return updated
    }

    fun replaceManual(manual:List<DiscoveryPoint>):List<DiscoveryPoint> =
        updateAtomic { DiscoveryMergePolicy.replaceManual(it,manual) }

    /** Reset and restore. Supersedes every older queued append. */
    fun replaceAll(points:List<DiscoveryPoint>) {
        synchronized(lock) {
            val h=open(app)
            replace(h,points)
            h.dropLegacy=true
            kick()
        }
    }

    fun addAllDeferred(points:List<DiscoveryPoint>) = addAll(points)

    /** Blocks until everything queued is durable; throws when it cannot be written. */
    fun flushPending() {
        synchronized(lock) {open(app)}
        try {writer.submit(java.util.concurrent.Callable {drain()}).get()}
        catch(error:java.util.concurrent.ExecutionException) {
            scheduleRetry()
            throw IllegalStateException("Discovery history write failed",error.cause)
        }
    }

    fun add(point:DiscoveryPoint) = addAll(listOf(point))

    fun addAll(points:List<DiscoveryPoint>) {
        if(points.isEmpty())return
        synchronized(lock) {
            val h=open(app)
            for(point in points)if(DiscoveryCodec.valid(point)) {
                h.points.add(point);h.appends.add(point)
            }
            h.snapshot=null
            kick()
        }
    }

    /** Exploration reset: aside copies of erased history go as well. */
    internal fun purgeDamagedCopies() {
        DamagedData.directory(app).listFiles()
            ?.filter{it.name.startsWith("discoveries") || it.name.startsWith("paths")}?.forEach{it.delete()}
    }
}
