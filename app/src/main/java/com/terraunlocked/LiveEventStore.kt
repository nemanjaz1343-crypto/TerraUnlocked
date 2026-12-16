package com.terraunlocked
import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.net.HttpURLConnection
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal data class TerraEvent(val id:String,val title:String,val category:String,
    val lat:Double,val lon:Double,val start:Long,val end:Long,val dateLabel:String,
    val venue:String,val price:String,val url:String,val source:String="Ticketmaster",
    val genre:String="Not announced",val zoneId:String="",val estimatedEnd:Boolean=false) {
    val zone:ZoneId=runCatching{ZoneId.of(zoneId)}.getOrElse{ZoneId.systemDefault()}
    val tomorrowFrom:Long=Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        .minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val dayStart:Long=Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        .atStartOfDay(zone).toInstant().toEpochMilli()
}

internal object EventPolicy {
    val categories=setOf("EVENT_DJ","EVENT_CONCERT","EVENT_OTHER")
    fun label(category:String)=when(category){
        "EVENT_DJ"->"DJ / NIGHTLIFE"
        "EVENT_CONCERT"->"CONCERT"
        else->"EVENT"
    }
    fun classify(title:String,segment:String,genre:String):String {
        val text=(title+" "+genre).lowercase()
        return when {
            Regex("\\bdj\\b|nightclub|nightlife|electronic|dance\\s*/\\s*electronic|techno|house music").containsMatchIn(text)->"EVENT_DJ"
            segment.equals("Music",true)->"EVENT_CONCERT"
            else->"EVENT_OTHER"
        }
    }
    const val WINDOW_MS=7L*86400000L
    fun windowEnd(now:Long,zone:ZoneId=ZoneId.systemDefault()):Long=now+WINDOW_MS
    fun upcoming(e:TerraEvent,now:Long)=e.end>now &&
        e.start<=windowEnd(now)
    enum class Signal { LIVE, TOMORROW, STATIC, EXPIRED }
    fun signal(e:TerraEvent,now:Long):Signal=when {
        now>=e.end -> Signal.EXPIRED
        now>=e.start && !e.dateLabel.contains("Time not announced",true) -> Signal.LIVE
        now>=e.tomorrowFrom && now<e.dayStart -> Signal.TOMORROW
        else -> Signal.STATIC
    }
    fun imminent(e:TerraEvent,now:Long)=signal(e,now) in setOf(Signal.LIVE,Signal.TOMORROW)
    fun ordered(items:List<TerraEvent>,now:Long)=items.filter{upcoming(it,now)}
        .sortedWith(compareBy<TerraEvent>{signal(it,now).ordinal}.thenBy{it.start})
    fun timing(e:TerraEvent,now:Long)=when(signal(e,now)) {
        Signal.LIVE -> if(e.estimatedEnd)"STARTED · END UNCONFIRMED" else "LIVE NOW"
        Signal.TOMORROW -> "TOMORROW"
        Signal.EXPIRED -> "ENDED"
        else -> "UPCOMING"
    }
    fun geoHash(lat:Double,lon:Double):String {
        val alphabet="0123456789bcdefghjkmnpqrstuvwxyz"
        var a=-90.0;var b=90.0;var c=-180.0;var d=180.0
        var value=0
        val out=StringBuilder()
        for(i in 0 until 25) {
            value=value shl 1
            if(i%2==0){val mid=(c+d)/2;if(lon>=mid){value=value or 1;c=mid}else d=mid}
            else{val mid=(a+b)/2;if(lat>=mid){value=value or 1;a=mid}else b=mid}
            if(i%5==4){out.append(alphabet[value]);value=0}
        }
        return out.toString()
    }
}

/** Explicit opt-in provider configuration; no embedded credentials. */
internal class LiveEventStore(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("terra_event_source_v1",Context.MODE_PRIVATE)
    private data class Region(val time:Long,val items:List<TerraEvent>)
    private val regions=LinkedHashMap<String,Region>()
    private fun diskRegion(region:String):Region?=runCatching {
        val raw=prefs.getString("region_"+region,null) ?: return null
        val j=JSONObject(raw)
        Region(j.getLong("time"),PublicEventCatalog.parse(j.getString("catalog")))
    }.getOrNull()
    @Synchronized fun configured()=prefs.getString("key","").orEmpty().isNotBlank()
    @Synchronized fun configure(key:String){
        prefs.edit().putString("key",key).apply()
        regions.clear()
    }
    @Synchronized fun needsFetch(key:String,now:Long)=
        now-((regions[key]?:diskRegion(key))?.time?:0L)>15L*60000L
    @Synchronized fun cached(key:String)=(regions[key]?:diskRegion(key))?.items.orEmpty().filter{EventPolicy.upcoming(it,System.currentTimeMillis())}
    fun fetch(region:String):List<TerraEvent> {
        val key=prefs.getString("key","").orEmpty()
        require(key.isNotBlank())
        val now=System.currentTimeMillis()
        val iso=DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneId.of("UTC"))
        val params=mapOf("apikey" to key,"geoPoint" to region,"radius" to "40","unit" to "km",
            "size" to "100","sort" to "date,asc","includeTBA" to "no","includeTBD" to "no",
            "startDateTime" to iso.format(Instant.ofEpochMilli(now-86400000L)),
            "endDateTime" to iso.format(Instant.ofEpochMilli(now+EventPolicy.WINDOW_MS)))
        val query=params.entries.joinToString("&"){it.key+"="+URLEncoder.encode(it.value,"UTF-8")}
        val conn=URL("https://app.ticketmaster.com/discovery/v2/events.json?"+query).openConnection() as HttpURLConnection
        val json=try{
            conn.connectTimeout=8000;conn.readTimeout=15000
            if(conn.responseCode!=200)throw java.io.IOException("Event provider HTTP "+conn.responseCode)
            JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
        }finally{conn.disconnect()}
        val items=json.optJSONObject("_embedded")?.optJSONArray("events")
        val found=mutableListOf<TerraEvent>()
        for(i in 0 until (items?.length()?:0).coerceAtMost(100)) {
            val event=items?.optJSONObject(i)?:continue
            val dates=event.optJSONObject("dates")?:continue
            if(dates.optJSONObject("status")?.optString("code") in setOf("cancelled","postponed","rescheduled"))continue
            val st=dates.optJSONObject("start")?:continue
            if(st.optBoolean("dateTBD") || st.optBoolean("dateTBA"))continue
            val venue=event.optJSONObject("_embedded")?.optJSONArray("venues")?.optJSONObject(0)?:continue
            val pos=venue.optJSONObject("location")?:continue
            val lat=pos.optDouble("latitude",Double.NaN)
            val lon=pos.optDouble("longitude",Double.NaN)
            if(!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0)continue
            val zone=runCatching{ZoneId.of(dates.optString("timezone").ifBlank{venue.optString("timezone")})}.getOrNull()
            val localDate=runCatching{LocalDate.parse(st.optString("localDate"))}.getOrNull()
            val exact=runCatching{Instant.parse(st.optString("dateTime")).toEpochMilli()}.getOrNull()
            val start=exact?:if(zone!=null && localDate!=null)localDate.atStartOfDay(zone).toInstant().toEpochMilli() else continue
            val announcedEnd=runCatching{Instant.parse(dates.optJSONObject("end")?.optString("dateTime").orEmpty()).toEpochMilli()}.getOrNull()
                val end=announcedEnd ?: if(exact!=null)start+6L*3600000L else start+86400000L
            val title=event.optString("name").take(150)
            if(title.isBlank())continue
            val classification=event.optJSONArray("classifications")?.optJSONObject(0)
            val segment=classification?.optJSONObject("segment")?.optString("name").orEmpty()
            val genre=classification?.optJSONObject("genre")?.optString("name").orEmpty()
            val price=event.optJSONArray("priceRanges")?.optJSONObject(0)
            val amount=price?.optDouble("min",Double.NaN)?:Double.NaN
            val priceLabel=if(amount.isFinite())"From "+amount+" "+price?.optString("currency").orEmpty() else "Check ticket price"
            val date=st.optString("localDate")+
                (if(st.optString("localTime").isNotBlank())" "+st.optString("localTime").take(5) else " / Time not announced")
            val e=TerraEvent(event.optString("id"),title,EventPolicy.classify(title,segment,genre),
                lat,lon,start,end,date,venue.optString("name"),priceLabel,event.optString("url"),
                genre=genre.takeUnless{it.isBlank() || it.equals("Undefined",true)}?:"Not announced",zoneId=zone?.id.orEmpty(),estimatedEnd=announcedEnd==null)
            if(EventPolicy.upcoming(e,now))found.add(e)
        }
        val result=found.distinctBy{it.id}
        synchronized(this){
            if(prefs.getString("key","")==key){
                regions[region]=Region(now,result)
                val arr=org.json.JSONArray()
                result.forEach { e -> arr.put(JSONObject().apply {
                    put("id",e.id);put("title",e.title);put("category",e.category)
                    put("lat",e.lat);put("lon",e.lon);put("start",Instant.ofEpochMilli(e.start).toString())
                    put("expires",Instant.ofEpochMilli(e.end).toString());put("dateLabel",e.dateLabel)
                    put("venue",e.venue);put("price",e.price);put("url",e.url);put("source",e.source);put("genre",e.genre)
            put("zoneId",e.zoneId);put("estimatedEnd",e.estimatedEnd)
                }) }
                val catalog=JSONObject().put("schema",1).put("events",arr)
                val saved=JSONObject().put("time",now).put("catalog",catalog.toString())
                val edit=prefs.edit().putString("region_"+region,saved.toString())
                val keys=prefs.all.keys.filter{it.startsWith("region_") && it!="region_"+region}
                keys.sortedByDescending{diskRegion(it.removePrefix("region_"))?.time?:0L}.drop(31).forEach{edit.remove(it)}
                edit.apply()
                while(regions.size>8)regions.remove(regions.keys.first())
                return result
            }
        }
        return emptyList()
    }
}
