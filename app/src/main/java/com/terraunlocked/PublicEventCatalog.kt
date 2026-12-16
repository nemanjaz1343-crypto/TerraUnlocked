package com.terraunlocked
import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.time.OffsetDateTime

/** Link-only curated event facts; feed can be refreshed independently of APK.
 * No scraping of login-protected sites and no embedded provider credentials. */
internal class PublicEventCatalog(private val context:Context) {
    private val prefs=context.getSharedPreferences("terra_public_events_v1",Context.MODE_PRIVATE)
    private val bundled=context.assets.open("dubai-events.json").bufferedReader().use{it.readText()}
    private val cached=prefs.getString("catalog",null)
    private val bundledRevision=revision(bundled)
    private val initial:String=cached?.takeIf{raw->
        revision(raw)>=bundledRevision && runCatching{parse(raw)}.isSuccess
    } ?: bundled
    @Volatile private var currentRevision=revision(initial)
    @Volatile private var items:List<TerraEvent> = parse(initial)
    @Volatile private var globalItems=runCatching{parse(prefs.getString("global_catalog","").orEmpty())}.getOrDefault(emptyList())
    fun current(now:Long=System.currentTimeMillis())=(items+globalItems).filter{EventPolicy.upcoming(it,now)}
    fun needsRefresh(now:Long)=revision(prefs.getString("catalog","").orEmpty())<bundledRevision ||
        now-prefs.getLong("checked",0L)>15L*60000L
    fun requestRefresh(){prefs.edit().remove("checked").apply()}
    fun refresh():List<TerraEvent> {
        val conn=URL("https://raw.githubusercontent.com/nemanjaz1343-crypto/TerraUnlocked/main/app/src/main/assets/dubai-events.json").openConnection() as HttpURLConnection
        val raw=try{
            conn.useCaches=false
            conn.connectTimeout=6000;conn.readTimeout=10000
            if(conn.responseCode!=200)throw java.io.IOException("Event feed HTTP "+conn.responseCode)
            conn.inputStream.bufferedReader().use{it.readText()}
        }finally{conn.disconnect()}
        val data=parse(raw)
        val rev=revision(raw)
        if(rev>=currentRevision) {
            items=data
            currentRevision=rev
            prefs.edit().putString("catalog",raw).putLong("checked",System.currentTimeMillis()).apply()
        } else {
            val saved=prefs.getString("catalog",null)
            if(saved==null || revision(saved)<currentRevision)
                prefs.edit().putString("catalog",initial).apply()
            prefs.edit().putLong("checked",System.currentTimeMillis()).apply()
        }
        runCatching {
            val global=URL("https://raw.githubusercontent.com/nemanjaz1343-crypto/TerraUnlocked/main/feeds/global-events.json").openConnection() as HttpURLConnection
            val body=try { global.useCaches=false;global.connectTimeout=6000;global.readTimeout=10000; if(global.responseCode!=200)throw java.io.IOException("Global feed unavailable");global.inputStream.bufferedReader().use{it.readText()} } finally {global.disconnect()}
            globalItems=parse(body)
            prefs.edit().putString("global_catalog",body).apply()
        }
        return current()
    }
    companion object {
        fun revision(raw:String):Long=runCatching{JSONObject(raw).optLong("revision",0L)}.getOrDefault(-1L)
        fun parse(raw:String):List<TerraEvent> {
            val json=JSONObject(raw)
            require(json.optInt("schema")==1)
            val arr=json.getJSONArray("events")
            return (0 until arr.length().coerceAtMost(2000)).mapNotNull{i->
                val j=arr.optJSONObject(i)?:return@mapNotNull null
                runCatching{
                    val parsedStart=OffsetDateTime.parse(j.getString("start"))
                    val start=parsedStart.toInstant().toEpochMilli()
                    val zone=j.optString("zoneId").ifBlank{
                        if(parsedStart.offset.totalSeconds!=0)parsedStart.offset.id else java.time.ZoneId.systemDefault().id
                    }
                    val end=OffsetDateTime.parse(j.getString("expires")).toInstant().toEpochMilli()
                    val lat=j.getDouble("lat");val lon=j.getDouble("lon")
                    val category=j.getString("category")
                    val url=j.getString("url")
                    require(end>start && lat in -90.0..90.0 && lon in -180.0..180.0 &&
                        category in EventPolicy.categories && url.startsWith("https://"))
                    TerraEvent(j.getString("id"),j.getString("title"),category,lat,lon,start,end,
                        j.getString("dateLabel"),j.getString("venue"),j.getString("price"),url,j.getString("source"),
                        j.optString("genre","Not announced"),zone,j.optBoolean("estimatedEnd",false))
                }.getOrNull()
            }.distinctBy{it.id}
        }
    }
}
