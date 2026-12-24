package com.terraunlocked

import java.io.File
import java.util.Locale

/** Filenames bind new photos to a stable objective id and survive the existing
 * journal/ZIP backup format without a schema migration. Legacy proof photos
 * remain discoverable by their checkpoint name and geographic context. */
internal object ObjectivePhotoPolicy {
    private val safeId=Regex("[A-Za-z0-9_-]{1,120}")
    fun filename(id:String,time:Long):String {
        require(safeId.matches(id))
        return "mission_${id}_${time}.jpg"
    }
    private fun safePhoto(name:String):Boolean =
        name.startsWith("mission_") && name.endsWith(".jpg",true) && File(name).name==name
    private fun legacy(name:String)=name.matches(Regex("mission_[0-9]+\\.jpg",RegexOption.IGNORE_CASE))
    private fun tagged(name:String,id:String)=safePhoto(name) &&
        name.matches(Regex("mission_"+Regex.escape(id)+"_[0-9]+\\.jpg",RegexOption.IGNORE_CASE))
    private fun key(name:String)=name.trim().lowercase(Locale.ROOT)
    private fun matchingLegacy(o:ReconObjective,notes:List<FieldNote>,uniqueName:Boolean):List<FieldNote> {
        val same=notes.filter{it.kind=="CHECKPOINT" && key(it.title)==key(o.name) &&
            it.attachments.any(::legacy)}
        val near=same.filter{GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,o.latitude,o.longitude)<=100.0}
        return if(near.isNotEmpty())near else if(uniqueName && same.size==1)same else emptyList()
    }
    /** Rebuilds a completed OSM place from its own check-in photo note. */
    fun restoredObjective(id:String,notes:List<FieldNote>):ReconObjective? {
        val parts=id.removePrefix("osm_").split("_")
        if(!id.startsWith("osm_") || parts.size!=2 || parts[0] !in listOf("node","way","relation") ||
            parts[1].toLongOrNull()==null)return null
        val note=notes.firstOrNull{it.kind=="CHECKPOINT" && it.attachments.any{file->tagged(file,id)}}
            ?: return null
        if(note.title.isBlank())return null
        return ReconObjective(id,note.title,"POI",note.latitude,note.longitude,note.body,
            "https://www.openstreetmap.org/${parts[0]}/${parts[1]}")
    }
    fun candidates(o:ReconObjective,notes:List<FieldNote>,uniqueName:Boolean):List<String> {
        val checkpoints=notes.filter{it.kind=="CHECKPOINT"}.sortedByDescending{it.time}
        val own=checkpoints.flatMap{it.attachments.asReversed()}.filter{tagged(it,o.id)}
        val old=matchingLegacy(o,checkpoints,uniqueName).flatMap{it.attachments.asReversed()}.filter(::legacy)
        return (own+old).distinct().sortedByDescending{it.substringBeforeLast('.').substringAfterLast('_').toLongOrNull()?:0L}
    }
    fun noteIndex(o:ReconObjective,notes:List<FieldNote>,uniqueName:Boolean):Int {
        val own=notes.indexOfLast{it.kind=="CHECKPOINT" && it.attachments.any{file->tagged(file,o.id)}}
        if(own>=0)return own
        val legacy=matchingLegacy(o,notes,uniqueName).maxByOrNull{it.time} ?: return -1
        return notes.indexOf(legacy)
    }
}
