package com.terraunlocked

import java.io.InputStream

/** One discovery per newline-terminated line: lat,lon,manual,time,accuracy,speed,confidence. */
internal object DiscoveryCodec {
    const val MAX_LINE=256

    class Result(val validBytes:Long,val damaged:Boolean)

    fun valid(p:DiscoveryPoint)=p.latitude.isFinite() && p.longitude.isFinite()

    fun encode(p:DiscoveryPoint,out:StringBuilder) {
        out.append(p.latitude).append(',').append(p.longitude).append(',')
            .append(if(p.manual)'1' else '0').append(',').append(p.timestamp).append(',')
        if(!p.accuracy.isNaN())out.append(p.accuracy)
        out.append(',')
        if(!p.speed.isNaN())out.append(p.speed)
        out.append(',').append(p.confidence).append('\n')
    }

    private val powers=DoubleArray(23).also{p->p[0]=1.0;for(i in 1..22)p[i]=p[i-1]*10.0}

    /**
     * Plain decimals up to 2^53 convert exactly with one correctly rounded
     * division; anything else takes the slower library parser. NaN = invalid.
     */
    private fun number(s:CharSequence,from:Int,to:Int):Double {
        var i=from
        val negative=i<to && s[i]=='-'
        if(negative)i++
        var digits=0L
        var decimals=-1
        var count=0
        while(i<to) {
            val c=s[i++]
            if(c=='.' && decimals<0)decimals=0
            else if(c in '0'..'9' && count<18) {
                digits=digits*10+(c-'0');count++
                if(decimals>=0)decimals++
            } else {count=0;break}
        }
        if(count==0 || digits>1L shl 53)
            return s.subSequence(from,to).toString().toDoubleOrNull() ?: Double.NaN
        val value=digits.toDouble()/powers[decimals.coerceAtLeast(0)]
        return if(negative)-value else value
    }

    /** Quality fields repeat a lot, so the previous text is usually the same. */
    private class FloatField {
        private var text=""
        private var value=Float.NaN
        /** Null when invalid. */
        fun parse(s:CharSequence,from:Int,to:Int):Float? {
            if(from==to)return Float.NaN
            if(text.length==to-from && s.startsWith(text,from))return value
            val next=s.subSequence(from,to).toString()
            value=next.toFloatOrNull() ?: return null.also{text=""}
            text=next
            return value
        }
    }

    fun decode(line:CharSequence):DiscoveryPoint? = decode(line,IntArray(8),FloatField(),FloatField())

    private fun decode(line:CharSequence,at:IntArray,accuracies:FloatField,speeds:FloatField):DiscoveryPoint? {
        // at[n] is the start of field n; at[n+1]-1 is its end.
        var fields=1
        at[0]=0
        for(i in 0 until line.length)if(line[i]==',') {
            if(fields==7)return null
            at[fields++]=i+1
        }
        if(fields!=7)return null
        at[7]=line.length+1
        val lat=number(line,at[0],at[1]-1)
        val lon=number(line,at[1],at[2]-1)
        if(!lat.isFinite() || !lon.isFinite())return null
        if(at[3]-at[2]!=2)return null
        val manual=when(line[at[2]]) {'1'->true;'0'->false;else->return null}
        val time=line.subSequence(at[3],at[4]-1).toString().toLongOrNull() ?: return null
        val accuracy=accuracies.parse(line,at[4],at[5]-1) ?: return null
        val speed=speeds.parse(line,at[5],at[6]-1) ?: return null
        val confidence=line.subSequence(at[6],at[7]-1).toString().toIntOrNull() ?: return null
        return DiscoveryPoint(lat,lon,manual,time,accuracy,speed,confidence.coerceIn(0,100))
    }

    /** An unterminated tail is never decoded; [Result.validBytes] ends before it. */
    fun read(input:InputStream,into:MutableList<DiscoveryPoint>):Result {
        val buffer=ByteArray(65536)
        val line=StringBuilder(MAX_LINE)
        val at=IntArray(8)
        val accuracies=FloatField()
        val speeds=FloatField()
        var overlong=false
        var damaged=false
        var position=0L
        var validBytes=0L
        while(true) {
            val n=input.read(buffer);if(n<0)break
            for(i in 0 until n) {
                position++
                val c=(buffer[i].toInt() and 0xff).toChar()
                if(c=='\n') {
                    val point=if(overlong)null else decode(line,at,accuracies,speeds)
                    if(point==null)damaged=true else into.add(point)
                    line.setLength(0);overlong=false;validBytes=position
                } else if(line.length<MAX_LINE)line.append(c) else overlong=true
            }
        }
        return Result(validBytes,damaged)
    }
}
