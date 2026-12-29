package com.terraunlocked

import android.content.Context
import org.json.JSONArray

/**
 * One optional, ordered multi-objective plan. Completion belongs to
 * ObjectiveStore: this module never marks a mission as done or bypasses
 * the existing fresh-GPS + camera-proof check.
 */
internal object JourneyPlanner {
    const val MAX_STOPS=40

    fun normalize(ids:List<String>,validIds:Set<String>):List<String> {
        val result=LinkedHashSet<String>()
        for(id in ids) {
            if(id in validIds)result.add(id)
            if(result.size>=MAX_STOPS)break
        }
        return result.toList()
    }

    fun progress(ids:List<String>,completed:Set<String>):Pair<Int,Int> =
        ids.count{it in completed} to ids.size

    fun next(ids:List<String>,completed:Set<String>):String? =
        ids.firstOrNull{it !in completed}
}

internal class JourneyStore(context:Context) {
    private val prefs=context.getSharedPreferences("terra_journey_v1",Context.MODE_PRIVATE)
    var enabled:Boolean
        get()=prefs.getBoolean("enabled",false) && ids().isNotEmpty()
        set(value){prefs.edit().putBoolean("enabled",value).apply()}

    private var cachedIdsJson:String?=null
    private var cachedIds:List<String> = emptyList()

    @Synchronized fun ids():List<String> {
        val raw=prefs.getString("objective_ids","[]") ?: "[]"
        if(raw==cachedIdsJson)return cachedIds
        cachedIds=runCatching {
            val arr=JSONArray(raw)
            val seen=LinkedHashSet<String>()
            for(i in 0 until arr.length()) {
                val id=arr.optString(i,"")
                if(id.isNotBlank())seen.add(id)
                if(seen.size>=JourneyPlanner.MAX_STOPS)break
            }
            seen.toList()
        }.getOrDefault(emptyList())
        cachedIdsJson=raw
        return cachedIds
    }

    fun save(ids:List<String>,validIds:Set<String>,start:Boolean=true,
        durable:Boolean=false,keepGuide:Boolean=false) {
        val normalized=JourneyPlanner.normalize(ids,validIds)
        val json=JSONArray()
        normalized.forEach{json.put(it)}
        val edit=prefs.edit().putString("objective_ids",json.toString())
            .putBoolean("enabled",start && normalized.isNotEmpty())
        if(!keepGuide || normalized.isEmpty())edit.remove("guide_title").remove("guide_started")
        if(durable)check(edit.commit()) {"Journey could not be saved"}
        else edit.apply()
    }

    fun clear() {
        prefs.edit().remove("objective_ids").remove("guide_title").remove("guide_started").putBoolean("enabled",false).apply()
    }

    /** An expedition composed by the app: its places come out of the fog one after another. */
    val guided:Boolean get()=started>0L && ids().isNotEmpty()
    val started:Long get()=prefs.getLong("guide_started",0L)
    val title:String get()=prefs.getString("guide_title",null) ?: "Expedition"
    fun begin(ids:List<String>,title:String,now:Long) {
        save(ids,ids.toSet())
        prefs.edit().putString("guide_title",title).putLong("guide_started",now).apply()
    }
    fun drop(id:String) {
        val rest=ids()-id
        save(rest,rest.toSet(),enabled,keepGuide=true)
    }
    /** The stops after the next one. Nobody knows them yet. */
    fun veiled(completed:(String)->Boolean):List<String> =
        if(guided)ids().filterNot(completed).drop(1) else emptyList()

    fun addOrRemove(id:String,validIds:Set<String>):Boolean {
        val existing=ids().toMutableList()
        val added=if(id in existing) {existing.remove(id);false}
            else {existing.add(id);true}
        save(existing,validIds,existing.isNotEmpty() && enabled,keepGuide=true)
        return added
    }

    fun progress(completed:(String)->Boolean):Pair<Int,Int> {
        val list=ids()
        return list.count(completed) to list.size
    }

    fun next(completed:(String)->Boolean):String? =
        ids().firstOrNull{!completed(it)}
}
