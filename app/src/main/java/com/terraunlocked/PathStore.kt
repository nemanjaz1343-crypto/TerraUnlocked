package com.terraunlocked

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ManualSegment(val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double)

class PathStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("terra_manual_paths_v1", Context.MODE_PRIVATE)
    companion object {
        internal fun decode(raw: String): Pair<List<ManualSegment>, Boolean> = JsonSalvage.decode(raw) { o ->
            ManualSegment(o.getDouble("aLat"), o.getDouble("aLon"), o.getDouble("bLat"), o.getDouble("bLon"))
        }
    }
    private fun raw() = prefs.getString("segments", "[]") ?: "[]"
    fun load(): MutableList<ManualSegment> = decode(raw()).first.toMutableList()
    fun save(segments: List<ManualSegment>) {
        val old = raw()
        if (decode(old).second && !DamagedData.keep(context, "paths", old)) return
        val a = JSONArray()
        segments.forEach { s ->
            a.put(JSONObject().put("aLat",s.aLat).put("aLon",s.aLon)
                .put("bLat",s.bLat).put("bLon",s.bLon))
        }
        prefs.edit().putString("segments", a.toString()).apply()
    }
}
