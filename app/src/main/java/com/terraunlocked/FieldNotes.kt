package com.terraunlocked

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class FieldNote(val latitude:Double,val longitude:Double,val title:String,val kind:String,val body:String,val time:Long,val icon:String="◆",val attachments:List<String> = emptyList(),val visits:List<Long> = emptyList())

internal object VisitPolicy {
    const val MIN_GAP_MS=21_600_000L

    /**
     * A stale list must not erase visits recorded meanwhile. Only notes still
     * in [items] are touched, so deleted notes never come back.
     */
    fun merge(items:List<FieldNote>,disk:List<FieldNote>):List<FieldNote> {
        val stored=disk.groupBy{it.time}
        val wanted=items.groupingBy{it.time}.eachCount()
        return items.map {note->
            val other=stored[note.time]?.singleOrNull()
            if(other==null || wanted[note.time]!=1 || note.visits.containsAll(other.visits))note
            else note.copy(visits=(note.visits+other.visits).distinct().sorted())
        }
    }
}

class FieldNotes(private val context: Context) {
    private val prefs=context.getSharedPreferences("terra_notes_v1",Context.MODE_PRIVATE)
    companion object {
        private val lock=Any()
        internal fun decode(raw:String):Pair<List<FieldNote>,Boolean> = JsonSalvage.decode(raw) {j->
            FieldNote(j.getDouble("lat"),j.getDouble("lon"),j.getString("title"),
                j.getString("kind"),j.getString("body"),j.getLong("time"),j.optString("icon","◆"),
                j.optJSONArray("attachments")?.let { a -> (0 until a.length()).map { k -> a.getString(k) } } ?: emptyList(),
                j.optJSONArray("visits")?.let { a -> (0 until a.length()).map { k -> a.getLong(k) } } ?: emptyList())
        }
    }
    private fun raw()=prefs.getString("notes","[]") ?: "[]"
    fun load():MutableList<FieldNote> = synchronized(lock) {decode(raw()).first.toMutableList()}
    /** False when damaged content could not be preserved first. */
    private fun preserved(raw:String,damaged:Boolean)=
        !damaged || DamagedData.keep(context,"notes",raw)
    private fun write(items:List<FieldNote>) {
        val json=JSONArray()
        items.forEach { n -> json.put(JSONObject().put("lat",n.latitude).put("lon",n.longitude)
            .put("title",n.title).put("kind",n.kind).put("body",n.body).put("time",n.time).put("icon",n.icon).put("attachments",JSONArray(n.attachments)).put("visits",JSONArray(n.visits))) }
        prefs.edit().putString("notes",json.toString()).apply()
    }
    fun save(items:List<FieldNote>) {
        synchronized(lock) {
            val raw=raw()
            val (disk,damaged)=decode(raw)
            if(preserved(raw,damaged))write(VisitPolicy.merge(items,disk))
        }
    }
    /** Atomic read-modify-write used by the tracking service. */
    internal fun recordVisit(now:Long,near:(FieldNote)->Boolean) {
        synchronized(lock) {
            val raw=raw()
            val (disk,damaged)=decode(raw)
            var changed=false
            val updated=disk.map {note->
                if(near(note) && now-(note.visits.lastOrNull() ?: 0L)>VisitPolicy.MIN_GAP_MS) {
                    changed=true;note.copy(visits=note.visits+now)
                } else note
            }
            if(changed && preserved(raw,damaged))write(updated)
        }
    }
}
