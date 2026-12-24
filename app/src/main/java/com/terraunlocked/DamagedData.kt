package com.terraunlocked

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** Extracts every readable top-level object from a damaged or truncated JSON array. */
internal object JsonSalvage {
    class Result(val objects:List<JSONObject>,val damaged:Boolean)
    private const val MAX_RECORD=4_000_000

    fun read(raw:String):Result {
        if(raw.isBlank())return Result(emptyList(),false)
        try {
            val array=JSONArray(raw)
            val objects=ArrayList<JSONObject>(array.length())
            for(i in 0 until array.length())array.optJSONObject(i)?.let{objects.add(it)}
            return Result(objects,objects.size!=array.length())
        } catch(error:Exception) {
            val objects=ArrayList<JSONObject>()
            var start=raw.indexOf('{')
            while(start>=0) {
                val end=closing(raw,start)
                val item=if(end<0)null else try {JSONObject(raw.substring(start,end+1))}
                    catch(bad:Exception) {null}
                if(item!=null && item.length()>0)objects.add(item)
                // A broken record costs only itself: resynchronise on the next brace.
                start=raw.indexOf('{',if(item!=null)end+1 else start+1)
            }
            return Result(objects,true)
        }
    }

    /** Index of the brace closing the object at [start], or -1. */
    private fun closing(raw:String,start:Int):Int {
        var depth=0
        var quoted=false
        var escaped=false
        val limit=minOf(raw.length,start+MAX_RECORD)
        for(i in start until limit) {
            val c=raw[i]
            if(quoted) {
                if(escaped)escaped=false
                else if(c=='\\')escaped=true
                else if(c=='"')quoted=false
            } else when(c) {
                '"'->quoted=true
                '{'->depth++
                '}'->if(--depth==0)return i
            }
        }
        return -1
    }

    /** Decodes record by record; the flag reports that something had to be skipped. */
    fun <T:Any> decode(raw:String,map:(JSONObject)->T):Pair<List<T>,Boolean> {
        val result=read(raw)
        var damaged=result.damaged
        val items=result.objects.mapNotNull {
            try {map(it)} catch(error:Exception) {damaged=true;null}
        }
        return items to damaged
    }
}

/** Keeps the original bytes of damaged data before anything overwrites them. */
internal object DamagedData {
    fun directory(context:Context)=File(context.filesDir,"terra_damaged")

    fun keep(context:Context,store:String,raw:String):Boolean =
        copy(context,store) {raw.toByteArray(Charsets.UTF_8).inputStream()}

    fun keepFile(context:Context,store:String,source:File):Boolean =
        copy(context,store) {source.inputStream()}

    /** Once per content. False means the caller must not overwrite the original. */
    @Synchronized private fun copy(context:Context,store:String,open:()->InputStream):Boolean = try {
        val digest=MessageDigest.getInstance("SHA-256")
        var size=0L
        open().use {input->
            val buffer=ByteArray(65536)
            while(true) {
                val n=input.read(buffer);if(n<0)break
                digest.update(buffer,0,n);size+=n
            }
        }
        val hash=digest.digest().take(8).joinToString("") {"%02x".format(it)}
        val folder=directory(context)
        val target=File(folder,"$store-$hash.txt")
        if(target.isFile && target.length()==size)true else {
            folder.mkdirs()
            val temp=File(folder,"$store-$hash.tmp")
            FileOutputStream(temp).use {out->
                open().use {it.copyTo(out)}
                out.fd.sync()
            }
            temp.renameTo(target)
        }
    } catch(error:Exception) {false}
}
