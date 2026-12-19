package com.terraunlocked

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL

internal data class CloudPackInfo(val id:String,val country:String,val name:String,val description:String,val objectiveCount:Int)
internal data class CloudManifest(val version:Long,val enabled:Boolean,val packs:List<CloudPackInfo>)
internal data class CloudDestination(val objective:ReconObjective,val sourceLicense:String,val attribution:String,val minimumZoom:Double)
internal data class CloudExperience(val id:String,val name:String,val description:String,val destinationIds:List<String>)
internal data class CloudPack(val info:CloudPackInfo,val destinations:List<CloudDestination>,val experiences:List<CloudExperience>) {
    val byId=destinations.associateBy{it.objective.id}
    val objectives=destinations.map{it.objective}
}
internal data class CloudSnapshot(val manifest:CloudManifest?,val pack:CloudPack?,val checkedAt:Long)

internal object CloudCatalogCodec {
    const val MAX_MANIFEST_BYTES=256*1024
    const val MAX_PACK_BYTES=1024*1024
    val idPattern=Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val categories=mapOf("nature" to "NATURE","heritage" to "HERITAGE",
        "architecture" to "ARCH","coast-water" to "NATURE","adventure" to "SPORT",
        "local-culture" to "ART","viewpoints" to "NATURE","hidden-gems" to "ART")

    private fun text(j:JSONObject,key:String,max:Int,required:Boolean=true):String {
        val value=if(required)j.getString(key) else j.optString(key,"")
        require(value.length<=max && (!required || value.isNotBlank())) {"Invalid "+key}
        return value
    }
    private fun uuid(j:JSONObject,key:String):String=text(j,key,36).also{require(idPattern.matches(it))}
    private fun array(j:JSONObject,key:String,max:Int):List<JSONObject> {
        val arr=j.getJSONArray(key);require(arr.length()<=max){"Catalog limit: "+key}
        return (0 until arr.length()).map{arr.getJSONObject(it)}
    }
    fun manifest(row:JSONObject):CloudManifest {
        require(row.getInt("schema_version")==1){"Unsupported catalog schema"}
        val version=row.getLong("catalog_version")
        val enabled=row.getBoolean("enabled")
        require(version>=0 && (!enabled || version>0))
        val packs=array(row,"packs",250).map { j ->
            val country=text(j,"country_code",2)
            require(country.matches(Regex("^[A-Z]{2}$")))
            val count=j.getInt("objective_count"); require(count in 0..1500)
            CloudPackInfo(uuid(j,"id"),country,text(j,"name",120),text(j,"description",600,false),count)
        }
        require(packs.map{it.id}.distinct().size==packs.size)
        require(enabled || packs.isEmpty())
        return CloudManifest(version,enabled,packs)
    }
    fun pack(row:JSONObject,info:CloudPackInfo):CloudPack {
        require(uuid(row,"id")==info.id)
        require(text(row,"country_code",2)==info.country)
        val destinations=array(row,"destinations",1500).map {j->
            val id=uuid(j,"id")
            val name=text(j,"name",160)
            val category=categories[text(j,"category_slug",40)]?:error("Unknown category")
            val lat=j.getDouble("latitude");val lon=j.getDouble("longitude")
            require(GpsDisplayPolicy.validCoordinate(lat,lon))
            val source=text(j,"source_url",2048)
            val url=URL(source)
            require(url.protocol=="https" && url.host.isNotBlank() && url.userInfo==null)
            val license=text(j,"source_license",160)
            val attribution=text(j,"attribution",500,false)
            val zoom=j.getDouble("minimum_zoom");require(zoom.isFinite() && zoom in 0.0..24.0)
            val brief=text(j,"description",1000,false)
            CloudDestination(ReconObjective("cloud_"+id,name,category,lat,lon,
                brief,source),license,attribution,zoom)
        }
        require(destinations.size==info.objectiveCount)
        val ids=destinations.map{it.objective.id.removePrefix("cloud_")}.toSet()
        require(ids.size==destinations.size)
        val experiences=array(row,"experiences",200).map{j->
            val members=j.getJSONArray("destination_ids")
            require(members.length()<=1500)
            val keys=(0 until members.length()).map{members.getString(it)}
            require(keys.distinct().size==keys.size && keys.all{it in ids})
            CloudExperience(uuid(j,"id"),text(j,"name",160),text(j,"description",1000,false),keys)
        }
        require(experiences.map{it.id}.distinct().size==experiences.size)
        return CloudPack(info,destinations,experiences)
    }
    fun single(raw:String):JSONObject=JSONArray(raw).let {
        require(it.length()==1){"Expected a single catalog record"};it.getJSONObject(0)
    }
}

/** Only a publishable key is accepted. The host is fixed, redirects are
 * rejected, and neither an account token nor GPS data is sent to this API. */
internal class CloudCatalogClient(private val publishableKey:String, private val accessToken:String?=null) {
    companion object {
        const val PROJECT_KEY="sb_publishable_SJNuq9vRz8bJHqtN4dS1PA_4HpO_OJl"
        const val HOST="https://ujipuxmzlnjhwmxmmdso.supabase.co"
        fun validKey(key:String)=key.matches(Regex("^sb_publishable_[A-Za-z0-9_-]{10,180}$"))
    }
    init {require(validKey(publishableKey)){"A Supabase publishable key is required"}}
    private fun get(path:String,max:Int):String=request("/rest/v1/"+path,max)
    private fun request(path:String,max:Int,body:JSONObject?=null):String {
        val conn=TerraNetwork.open(URL(HOST+path))
        try {
            conn.requestMethod=if(body==null)"GET" else "POST";conn.instanceFollowRedirects=false
            conn.connectTimeout=6000;conn.readTimeout=12000
            conn.setRequestProperty("apikey",publishableKey)
            conn.setRequestProperty("Accept","application/json")
            if(accessToken!=null)conn.setRequestProperty("Authorization","Bearer "+accessToken)
            conn.setRequestProperty("User-Agent","TERRA Cloud Preview")
            if(body!=null) {
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json")
                conn.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
            }
            if(conn.responseCode!=200)throw IOException("Cloud HTTP "+conn.responseCode)
            if(conn.contentLengthLong>max)throw IOException("Cloud response too large")
            val output=ByteArrayOutputStream()
            conn.inputStream.use{input->
                val buffer=ByteArray(8192)
                while(true) {
                    val count=input.read(buffer)
                    if(count<0)break
                    if(output.size()+count>max)throw IOException("Cloud response too large")
                    output.write(buffer,0,count)
                }
            }
            return output.toString("UTF-8")
        } finally {conn.disconnect()}
    }
    fun signIn(email:String,password:String):String {
        val response=JSONObject(request("/auth/v1/token?grant_type=password",64*1024,
            JSONObject().put("email",email).put("password",password)))
        return response.getString("access_token").also { token ->
            require(token.length in 20..16384)
            val admin=CloudCatalogClient(publishableKey,token)
            require(admin.get("rpc/terra_studio_access",1024).trim()=="true"){"Studio access denied"}
        }
    }
    fun privateUpdate():JSONObject? {
        require(accessToken!=null)
        val rows=JSONArray(get("terra_private_updates?id=eq.android&select=version_code,version_name,library_file_id",4096))
        return if(rows.length()==0)null else rows.getJSONObject(0)
    }
    fun manifest():JSONObject=CloudCatalogCodec.single(get(
        if(accessToken!=null)"terra_studio_preview_manifest?select=schema_version,catalog_version,enabled,packs"
        else "terra_cloud_manifest?id=eq.catalog&select=schema_version,catalog_version,enabled,packs",
        CloudCatalogCodec.MAX_MANIFEST_BYTES))
    fun pack(version:Long,id:String):JSONObject {
        require(version>0 && CloudCatalogCodec.idPattern.matches(id))
        return CloudCatalogCodec.single(get(
            (if(accessToken!=null)"terra_studio_preview_payload" else "terra_cloud_pack_payload")+"?catalog_version=eq."+version+"&pack_id=eq."+id+"&select=payload",
            CloudCatalogCodec.MAX_PACK_BYTES+4096)).getJSONObject("payload")
    }
}

/** One installed pack, plus the global index. A failed download never replaces
 * the last good snapshot. A confirmed disabled/removed pack is withdrawn.
 * Writes happen on the catalog worker; draw/UI reads immutable cached data. */
internal class TerraCloudStore(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences(if(BuildConfig.PRIVATE_TEST)"terra_private_preview_v1" else "terra_cloud_dev_v1",Context.MODE_PRIVATE)
    @Volatile private var sessionToken:String?=null
    private var manifestJson=prefs.getString("manifest",null)
    private var packJson=prefs.getString("pack",null)
    private var packId=prefs.getString("pack_id",null)
    @Volatile private var current=load()
    @Volatile private var attemptedAt=0L

    private fun load():CloudSnapshot=runCatching{
        val m=CloudCatalogCodec.manifest(JSONObject(manifestJson?:error("No manifest")))
        val info=m.packs.firstOrNull{it.id==packId}
        val p=if(m.enabled && info!=null && packJson!=null)
            CloudCatalogCodec.pack(JSONObject(packJson!!),info) else null
        CloudSnapshot(m,p,prefs.getLong("checked_at",0))
    }.getOrElse{CloudSnapshot(null,null,0)}

    fun snapshot():CloudSnapshot=current
    fun configured()=if(BuildConfig.PRIVATE_TEST)sessionToken!=null else CloudCatalogClient.validKey(prefs.getString("publishable_key","").orEmpty())
    fun signIn(email:String,password:String) {
        require(BuildConfig.PRIVATE_TEST)
        sessionToken=CloudCatalogClient(CloudCatalogClient.PROJECT_KEY).signIn(email,password)
        attemptedAt=0L
    }
    fun privateUpdate()=client().privateUpdate()
    @Synchronized fun signOut() {
        sessionToken=null
        prefs.edit().clear().commit()
        manifestJson=null;packJson=null;packId=null
        current=CloudSnapshot(null,null,0);attemptedAt=0L
    }
    fun due(now:Long=System.currentTimeMillis()):Boolean=
        configured() && (now-current.checkedAt>=30*60*1000L || now<current.checkedAt) &&
            (now-attemptedAt>=5*60*1000L || now<attemptedAt)
    fun setKey(key:String) {
        require(CloudCatalogClient.validKey(key))
        prefs.edit().putString("publishable_key",key).apply()
        attemptedAt=0L
    }
    private fun client()=if(BuildConfig.PRIVATE_TEST)
        CloudCatalogClient(CloudCatalogClient.PROJECT_KEY,sessionToken?:error("Sign in to TERRA Studio"))
        else CloudCatalogClient(prefs.getString("publishable_key","").orEmpty())

    @Synchronized fun refresh(force:Boolean=false):CloudSnapshot {
        if(!force && !due())return current
        attemptedAt=System.currentTimeMillis()
        val client=client()
        val nextRaw=client.manifest()
        val next=CloudCatalogCodec.manifest(nextRaw)
        val previous=current
        require(previous.manifest==null || next.version>=previous.manifest.version){"Older catalog rejected"}
        val installed=previous.pack?.info?.id
        val nextInfo=next.packs.firstOrNull{it.id==installed}
        val nextPackRaw=if(next.enabled && nextInfo!=null) {
            if(previous.manifest?.version==next.version && previous.pack?.info==nextInfo && packJson!=null)
                JSONObject(packJson!!) else client.pack(next.version,nextInfo.id)
        }else null
        return save(nextRaw,next,nextPackRaw,nextInfo)
    }

    @Synchronized fun install(id:String):CloudSnapshot {
        val raw=client().manifest()
        val manifest=CloudCatalogCodec.manifest(raw)
        require(manifest.version >= (current.manifest?.version ?: 0L)){"Older catalog rejected"}
        val info=manifest.packs.firstOrNull{it.id==id}
        // A confirmed server-side withdrawal replaces the old cached manifest,
        // regardless of which pack the user just requested.
        if(!manifest.enabled || info==null)return save(raw,manifest,null,null)
        val payload=client().pack(manifest.version,id)
        return save(raw,manifest,payload,info)
    }
    private fun save(raw:JSONObject,manifest:CloudManifest,payload:JSONObject?,info:CloudPackInfo?):CloudSnapshot {
        val pack=if(payload!=null && info!=null)CloudCatalogCodec.pack(payload,info) else null
        val now=System.currentTimeMillis()
        val edit=prefs.edit().putString("manifest",raw.toString()).putLong("checked_at",now)
        if(pack!=null)edit.putString("pack",payload.toString()).putString("pack_id",pack.info.id)
        else edit.remove("pack").remove("pack_id")
        if(!edit.commit())throw IOException("Cloud cache could not be saved")
        manifestJson=raw.toString();packJson=payload?.toString();packId=pack?.info?.id
        return CloudSnapshot(manifest,pack,now).also{current=it}
    }
}
