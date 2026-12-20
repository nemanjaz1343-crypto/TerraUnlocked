package com.terraunlocked

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.time.*
import java.time.format.DateTimeFormatter
import java.text.Normalizer

/** Public UAE Agenda API, licensed CC BY-NC 4.0 for the non-commercial test.
 * Only event facts and source links are used. No GPS or social credentials sent.
 * Unknown venues remain in the event list, never pinned to invented coordinates. */
internal class AgendaEventFeed(context:Context) {
    private val prefs=context.getSharedPreferences("terra_agenda_v1",Context.MODE_PRIVATE)
    @Volatile private var entries=runCatching {parse(JSONArray(prefs.getString("events","[]")),venueIndex())}.getOrDefault(emptyList())
    fun current(now:Long=System.currentTimeMillis())=entries.filter{EventPolicy.upcoming(it,now)}
    fun needsRefresh(now:Long)=now-prefs.getLong("checked",0L)>=600000L
    fun refresh():List<TerraEvent> {
        val today=LocalDate.now(ZONE)
        val arr=JSONArray()
        var cursor=""
        val seen=mutableSetOf<String>()
        // Bounded requests and pagination; do not hammer the public API.
        for(page in 0 until 4) {
            val url="https://uaeagenda.com/v1/events?from=$today&to=${today.plusDays(7)}&limit=100"+
                if(cursor.isBlank()) "" else "&cursor="+URLEncoder.encode(cursor,"UTF-8")
            val conn=TerraNetwork.open(URL(url))
            val result=try {
                conn.connectTimeout=6000;conn.readTimeout=10000
                conn.setRequestProperty("Accept","application/json")
                conn.setRequestProperty("User-Agent","TERRA/0.5.48 (non-commercial event discovery)")
                if(conn.responseCode!=200)throw java.io.IOException("UAE Agenda HTTP "+conn.responseCode)
                JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
            } finally {conn.disconnect()}
            val list=result.getJSONArray("events")
            for(i in 0 until list.length().coerceAtMost(100))list.optJSONObject(i)?.let{arr.put(it)}
            val meta=result.optJSONObject("meta")
            cursor=meta?.optString("next_cursor","").orEmpty().takeUnless{it=="null"}.orEmpty()
                .ifBlank{meta?.optString("nextCursor","").orEmpty().takeUnless{it=="null"}.orEmpty()}
            if(cursor.isBlank() || !seen.add(cursor))break
        }
        val next=parse(arr,venueIndex())
        entries=next
        prefs.edit().putString("events",arr.toString()).putLong("checked",System.currentTimeMillis()).apply()
        return current()
    }
    companion object {
        val ZONE=ZoneId.of("Asia/Dubai")
        internal data class Venue(val name:String,val lat:Double,val lon:Double)
        internal fun norm(s:String)=Normalizer.normalize(s.lowercase(java.util.Locale.ROOT),Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"),"").replace(Regex("[^a-z0-9]+")," ").trim()
        // Venue coordinates from the existing TERRA mapped event catalog and destination data.
        internal fun venueIndex():List<Venue> = listOf(
            Venue("Dubai Opera",25.195611,55.271889),
            Venue("Coca Cola Arena",25.204315,55.2628019),
            Venue("Bohemia",25.1043296,55.1487691),
            Venue("Playa Pacha",25.0817201,55.1357989),
            Venue("Ushuaia Dubai Harbour Experience",25.0913125,55.1279375),
            Venue("Hive Soho Garden",25.1579375,55.2999375),
            Venue("Cavo",25.1879119,55.2820472),
            Venue("Be Beach",25.0909375,55.1276875),
            Venue("TODA",25.1339407,55.1852096),
            Venue("Theatre of Digital Art",25.1339407,55.1852096),
            Venue("Alserkal Avenue",25.1415,55.2265),
            Venue("Cinema Akil",25.1414,55.2264)
        )
        internal fun matchVenue(name:String,venues:List<Venue>):Venue? {
            val key=norm(name)
            return venues.filter {v->val n=norm(v.name);key==n || key.startsWith(n+" ")}
                .maxByOrNull{norm(it.name).length}
        }
        private fun time(s:String):Long? = runCatching {
            if(s.length==10)LocalDate.parse(s).atStartOfDay(ZONE).toInstant().toEpochMilli()
            else OffsetDateTime.parse(s).toInstant().toEpochMilli()
        }.getOrNull()
        internal fun parse(arr:JSONArray,venues:List<Venue>):List<TerraEvent> {
            val result=ArrayList<TerraEvent>()
            for(i in 0 until arr.length().coerceAtMost(400)) {
                val j=arr.optJSONObject(i)?:continue
                val status=j.optString("status").lowercase()
                if(status in setOf("cancelled","canceled","postponed","rescheduled","draft"))continue
                val title=j.optString("title").trim().take(180)
                val slug=j.optString("slug")
                if(title.isBlank() || !slug.matches(Regex("[a-zA-Z0-9_-]{1,220}")))continue
                val startRaw=j.optString("start_at")
                val start=time(startRaw)?:continue
                val allDay=j.optBoolean("all_day") || startRaw.length==10
                val endRaw=j.optString("end_at")
                val officialEnd=time(endRaw)?.let{if(endRaw.length==10)it+86400000L else it}
                val end=officialEnd?.takeIf{it>start} ?: start+if(allDay)86400000L else 6L*3600000L
                val venueObj=j.optJSONObject("venue")
                val venue=venueObj?.optString("name").orEmpty().takeUnless{it=="null"}.orEmpty().ifBlank{"Venue not announced"}
                val emirate=j.optString("emirate")
                val pos=if(emirate=="dubai")matchVenue(venue,venues) else null
                val category=when(j.optString("category")) {
                    "nightlife"->"EVENT_DJ"
                    "music"->EventPolicy.classify(title,"Music",j.optJSONArray("tags")?.toString().orEmpty())
                    else->"EVENT_OTHER"
                }
                val date=Instant.ofEpochMilli(start).atZone(ZONE).format(DateTimeFormatter.ofPattern("dd MMM, HH:mm",java.util.Locale.US))
                val label=if(allDay)date.substringBefore(",")+" / Time not announced" else date
                val price=j.optJSONObject("price")
                val priceLabel=if(price?.optBoolean("free")==true)"Free entry" else "Check event price"
                result.add(TerraEvent("uaeagenda_"+slug,title,category,pos?.lat?:Double.NaN,pos?.lon?:Double.NaN,start,end,label,
                    venue,priceLabel,"https://uaeagenda.com/events/"+slug,"UAE Agenda · CC BY-NC 4.0",
                    j.optString("category").replace('_',' '),ZONE.id,officialEnd==null))
            }
            return result.distinctBy{it.id}
        }
    }
}
