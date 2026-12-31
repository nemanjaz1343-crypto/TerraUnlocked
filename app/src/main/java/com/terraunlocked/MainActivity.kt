package com.terraunlocked

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import android.view.MotionEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.Intent
import android.net.Uri
import java.io.File
import android.widget.TextView
import android.widget.EditText
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.media.MediaRecorder
import android.media.MediaPlayer
import android.graphics.drawable.GradientDrawable
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

class MainActivity : Activity(), SensorEventListener {
    private companion object {const val REQUEST_RECOVERY_FILE=95
        const val REQUEST_PLACE_PHOTO=97}
    private val markerArt by lazy { ObjectiveMarkerArt(this) }
    private val olive:Int get()=ExpeditionThemes.current.screen
    private val sand:Int get()=ExpeditionThemes.current.light
    private val sage:Int get()=ExpeditionThemes.current.secondary
    private lateinit var map: FreeRotationMapView
    private var vectorBasemap: VectorBasemap? = null
    private var mapSourceIndex = 0
    private var basemapLabels = BasemapLabels.ALL
    private var buildingTransparency = 0
    private var interfaceTransparency = 0
    private val mapChrome = mutableListOf<View>()
    private var mapControlsHidden = false
    private var mapControlsToggle:Button? = null
    private var markJournalDrawer:View?=null

    /** The journal tab gives way to everything that needs the full width. */
    private fun placeJournalTab() {
        val wanted=if(mapControlsHidden || mode=="MOVE" || expeditionCard!=null || walkCard!=null ||
            expeditionPalette?.visibility==View.VISIBLE || (hologramCard!=null && !compactHologram))View.GONE else View.VISIBLE
        markJournalDrawer?.let {if(it.visibility!=wanted)it.visibility=wanted}
    }
    private fun updateMapChrome() {
        val opacity=1f
        mapChrome.forEach {
            it.alpha=opacity
            it.visibility=if(mapControlsHidden || mode=="MOVE")View.GONE else View.VISIBLE
        }
        placeJournalTab()
        mapControlsToggle?.apply {
            text=if(mapControlsHidden)"⌃" else "⌄"
            contentDescription=if(mapControlsHidden)"Show map controls" else "Hide map controls"
            background=KitChrome.capsule(ExpeditionThemes.current,false,dp(9).toFloat())
        }
    }
    private lateinit var compassView: TextView
    private lateinit var weatherView: TextView
    private var weatherLastFetch=0L
    private val weatherPrefs by lazy {getSharedPreferences("terra_weather_v1",Context.MODE_PRIVATE)}
    private var mapSearchGeneration=0
    private var expeditionHeader:ExpeditionHeaderView?=null
    private var solarPopup:PopupWindow?=null
    private val solarTick=object:Runnable {
        override fun run() {
            if(::map.isInitialized && ::fogOverlay.isInitialized) {
                updateSolarDial()
                handler.postDelayed(this,60000L)
            }
        }
    }
    private var expeditionBottom:ExpeditionBottomView?=null
    private var expeditionPalette:ExpeditionMarkPanelView?=null
    private lateinit var sensors: SensorManager
    private var compassEnabled = false
    private val rotation = FloatArray(9)
    private val orientation = FloatArray(3)
    private var offline = false
    private lateinit var fieldNotes:FieldNotes
    private val notes=mutableListOf<FieldNote>()
    private val pending=mutableListOf<GeoPoint>()
    private lateinit var confirmButton:Button
    private var lastGpsSample:android.location.Location?=null
    private lateinit var store: DiscoveryStore
    private lateinit var pathStore: PathStore
    private val segments = mutableListOf<ManualSegment>()
    private var pathStart: GeoPoint? = null
    private var layersPopup: PopupWindow? = null
    private lateinit var status: TextView
    private var overlayFiltersPopup:PopupWindow?=null
    private val layerFilters=mutableMapOf<String,Boolean>()
    private var tacticalGrid:TacticalGridView?=null
    private val objectiveLayerCategories=setOf("NATURE","HERITAGE","ARCH","ART","SPORT","SAVED")
    private var discoveryProfile=DiscoveryPreferences.Profile()
    private fun setProfileEnabled(enabled:Boolean) {
        discoveryProfile=discoveryProfile.copy(enabled=enabled)
        DiscoveryPreferences.save(this,discoveryProfile)
        refresh()
        refreshOpenObjectives?.invoke()
        scheduleGlobalObjectiveRefresh(0L)
    }
    private fun profileVisible(o:ReconObjective):Boolean =
        o.id.startsWith("saved_") || discoveryProfile.matches(o) || o.id==objectiveStore.active ||
            o.id==pendingObjective?.id || o.id in journeyStore.ids() ||
            (mode=="JOURNEY_PLAN" && o.id in journeyDraft)

    // Last rendered markers; touch targets must match the exact visible set.
    private var drawnObjectiveTargets:List<ReconObjective> = emptyList()
    private var buildingHologram:BuildingHologramView? = null
    private var tiltedMap = false
    private var freePitch = 48.0
    private var northAnimation:android.animation.ValueAnimator?=null
    private lateinit var hologramHost:FrameLayout
    private var hologramCard:View?=null
    private var hologramSelection:ReconObjective?=null
    private var dismissedHologramId:String?=null
    private var compactHologram=false
    private var selectedEventGroup:Pair<GeoPoint,List<TerraEvent>>?=null
    private val designKitArt by lazy {KitObjectiveArtwork(this)}
    private var angleButton:Button?=null
    private var northButton:android.widget.ImageButton?=null
    private var compassMapAngle=Float.NaN
    private var compassDeviceAngle=Float.NaN
    private data class CardCamera(val center:GeoPoint,val zoom:Double,val angle:Float,
        val tilted:Boolean,val pitch:Double,val following:Boolean)
    private var cameraBeforeCard:CardCamera?=null
    /** The pose a running return flight leads to; a new selection keeps it as the place to return to. */
    private var cameraReturn:CardCamera?=null
    private var cameraFlight:android.animation.ValueAnimator?=null

    /** Moves center, zoom, rotation and tilt together. A null angle or pitch stays as it is. */
    private fun flyCamera(center:GeoPoint,zoom:Double,angle:Float?=null,pitch:Double?=null,done:()->Unit={}) {
        cameraFlight?.cancel()
        northAnimation?.cancel()
        map.controller.stopAnimation(false)
        val from=map.mapCenter
        val fromLat=from.latitude
        val fromLon=from.longitude
        val fromY=CameraJumpPolicy.mercator(fromLat)
        val toY=CameraJumpPolicy.mercator(center.latitude)
        val fromZoom=map.zoomLevelDouble
        val change=zoom-fromZoom
        val fromAngle=map.mapOrientation
        val turn=angle?.let {MapHeadingPolicy.shortestTurn(fromAngle,it)} ?: 0f
        val fromPitch=if(tiltedMap)freePitch else 0.0
        val dip=CameraJumpPolicy.dip(GlobalObjectivePolicy.distanceMetres(fromLat,fromLon,center.latitude,center.longitude),
            center.latitude,fromZoom,zoom,(map.width/tilesScale()).toInt())
        val hop=if(dip>0)CameraJumpPolicy.hop(fromZoom,zoom,dip) else null
        var cancelled=false
        cameraFlight=android.animation.ValueAnimator.ofFloat(0f,1f).apply {
            duration=if(hop!=null)CameraJumpPolicy.hopDuration(dip) else CameraJumpPolicy.duration(change)
            interpolator=android.view.animation.PathInterpolator(.35f,0f,.2f,1f)
            addUpdateListener {
                val t=(it.animatedValue as Float).toDouble()
                val share=if(hop==null)CameraJumpPolicy.travel(t,change) else {
                    val at=(t*(hop.size-1)).coerceIn(0.0,hop.size-1.0)
                    val i=at.toInt().coerceAtMost(hop.size-2)
                    hop[i]+(hop[i+1]-hop[i])*(at-i)
                }
                if(change!=0.0 || hop!=null)map.controller.setZoom(CameraJumpPolicy.zoom(t,fromZoom,zoom,dip))
                if(turn!=0f)applyMapAngle(fromAngle+turn*t.toFloat())
                if(pitch!=null && pitch!=fromPitch) {
                    val tilt=fromPitch+(pitch-fromPitch)*t
                    tiltedMap=tilt>0.0
                    if(tiltedMap)freePitch=tilt
                    applyPitch(tilt)
                }
                map.controller.setCenter(if(t>=1.0)center else GeoPoint(
                    CameraJumpPolicy.latitude(fromY+(toY-fromY)*share),
                    CameraJumpPolicy.longitude(fromLon,center.longitude,share)))
            }
            addListener(object:android.animation.AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation:android.animation.Animator) {cancelled=true}
                override fun onAnimationEnd(animation:android.animation.Animator) {
                    if(cancelled)return
                    cameraFlight=null
                    done()
                }
            })
            start()
        }
    }

    /** Screen pixels of one 256-unit map tile at zoom 0, relative to 256. */
    private fun tilesScale()=map.projection.worldMapSize/(256.0*Math.pow(2.0,map.zoomLevelDouble))

    /** The user or another command took over the camera: do not pull it back later. */
    private fun releaseCamera() {
        cameraFlight?.cancel()
        cameraFlight=null
        cameraBeforeCard=null
        cameraReturn=null
    }

    private fun restoreCardCamera(restore:Boolean=true) {
        val previous=cameraBeforeCard ?: return
        cameraBeforeCard=null
        if(!restore || !::map.isInitialized)return
        cameraReturn=previous
        flyCamera(previous.center,previous.zoom,
            previous.angle.takeUnless {mapRotationMode==MapRotationMode.COMPASS},
            if(previous.tilted)previous.pitch else 0.0) {
            cameraReturn=null
            if(environmentChoice()==MapEnvironmentChoice.AUTO)applyAdaptiveMapStyle()
            tiltedMap=previous.tilted
            freePitch=previous.pitch
            applyPitch(if(tiltedMap)freePitch else 0.0)
            followUser=previous.following
            if(::followButton.isInitialized)followButton.text=if(followUser)"LOCATE ●" else "LOCATE ○"
        }
    }

    private fun updateMiniCompass() {
        if(!::map.isInitialized)return
        val angle=map.mapOrientation
        val device=filteredHeading ?: Float.NaN
        if(compassMapAngle!=angle || (device.isFinite() &&
                (!compassDeviceAngle.isFinite() ||
                kotlin.math.abs(MapHeadingPolicy.shortestTurn(compassDeviceAngle,device))>=1f))) {
            compassMapAngle=angle
            compassDeviceAngle=device
            northButton?.invalidate()
        }
    }
    private fun showMapCredits() {
        val names=arrayOf("© OpenStreetMap contributors · ODbL", "© OpenMapTiles · CC BY 4.0", "OpenFreeMap (map tiles)", "Mapzen / AWS terrain tiles", "Transit coordinates · ODbL (Metroly / OSM)", "Weather data / Open-Meteo", "Events · UAE Agenda (CC BY-NC 4.0)")
        val urls=arrayOf("https://www.openstreetmap.org/copyright",
            "https://openmaptiles.org/docs/terminology/attribution/",
            "https://openfreemap.org/", "https://www.mapzen.com/blog/elevation/",
            "https://metroly.zzxxccvv.com/en/about/data", "https://open-meteo.com/", "https://uaeagenda.com/developers")
        terraDialog().setTitle("Map sources")
            .setItems(names) {_,index->
                startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(urls[index])))
            }.setNegativeButton("Close",null).show()
    }

    private val flatHologramProjection=HologramProjectionCache()

    private fun hologramCamera():HologramCamera? {
        vectorBasemap?.hologramCamera()?.let{return it}
        if(!::map.isInitialized || map.width==0 || map.height==0)return null
        val center=map.mapCenter
        return flatHologramProjection.get(map.width,map.height,0.0,VectorCameraPolicy.bearing(map.mapOrientation),
            center.latitude,center.longitude,map.projection.worldMapSize)
    }

    private fun closeHologramCard(keepSelection:Boolean=true,restoreCamera:Boolean=true) {
        objectiveActionsMenu?.dismiss()
        hologramCard?.let{card->
            val holder=card.parent as? View
            hologramHost.removeView(if(holder is ScrollView && holder.parent===hologramHost)holder else card)
        }
        hologramCard=null
        if(!keepSelection) {
            dismissedHologramId=objectiveStore.active ?: hologramSelection?.id
            hologramSelection=null
        }
        compactHologram=false
        selectedEventGroup=null
        buildingHologram?.attachCard(null)
        if(restoreCamera)restoreCardCamera()
        refresh()
    }

    private fun dismissMapSelection():Boolean {
        val hasSelection=hologramSelection!=null || hologramCard!=null ||
            objectiveStore.active?.let {it!=dismissedHologramId}==true
        val popup=objectiveBubble?.takeIf {it.isShowing}
        val hasPreview=previewLocation!=null || pendingObjective!=null
        popup?.dismiss()
        if(hasPreview)clearMapPreview()
        if(hasSelection) {
            // Deselect immediately, but preserve the existing navigation route.
            closeHologramCard(false)
            vectorBasemap?.selectDestination(null)
            buildingHologram?.clearSelection()
            map.invalidate()
        }
        // A tap that paused the way back, without choosing anything new, lets it finish.
        cameraReturn?.takeIf {cameraFlight?.isRunning!=true}?.let {cameraBeforeCard=it;restoreCardCamera()}
        return hasSelection || popup!=null || hasPreview
    }

    private fun applyPitch(pitch:Double) {
        vectorBasemap?.setPitch(pitch)
        atmosphereView?.alpha=if(vectorBasemap?.isAvailable()==true)mapAtmosphereAlpha(pitch) else 0f
        if(angleButton?.text!=(if(tiltedMap)"3D" else "2D"))styleCameraButtons()
    }

    private fun styleCameraButtons() {
        val theme=ExpeditionThemes.current
        northButton?.apply {
            background=KitChrome.capsule(theme,false,dp(9).toFloat())
            invalidate()
        }
        angleButton?.apply {
            text=if(tiltedMap)"3D" else "2D"
            setTextColor(if(tiltedMap)theme.accent else theme.light)
            background=KitChrome.capsule(theme,tiltedMap,dp(9).toFloat())
        }
    }

    private fun mapAtmosphereAlpha(pitch:Double):Float =
        (pitch/FreeCameraGesture.MAX_PITCH).toFloat()*(environment?.atmosphere?.strength ?: if(MapMarkerPolicy.night)1f else .36f)

    private fun toggleMapPitch() {
        if(vectorBasemap?.isAvailable()!=true)return
        tiltedMap=!tiltedMap
        applyPitch(if(tiltedMap)freePitch else 0.0)
        saveMapPitch()
    }

    private fun saveMapPitch() {
        getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).edit()
            .putBoolean("tilted_map",tiltedMap).putFloat("last_pitch",freePitch.toFloat()).apply()
    }

    private var atmosphereView:View?=null

    private fun returnMapNorth() {
        if(MapTouchPolicy.drawsWithRawTouch(mode))return
        if(mapRotationMode==MapRotationMode.COMPASS) {
            mapRotationMode=MapRotationMode.NORTH
            getSharedPreferences("terra_map_orientation_v1",Context.MODE_PRIVATE).edit()
                .putString("rotation_mode",mapRotationMode.name).putBoolean("heading_up",false).apply()
            updateHeadingLockUi()
        }
        northAnimation?.cancel()
        val start=map.mapOrientation
        val turn=MapHeadingPolicy.shortestTurn(start,0f)
        northAnimation=android.animation.ValueAnimator.ofFloat(0f,1f).apply {
            duration=230
            interpolator=android.view.animation.DecelerateInterpolator()
            addUpdateListener {applyMapAngle(start+turn*(it.animatedValue as Float))}
            start()
        }
    }

    private data class ObjectiveHit(val place:ReconObjective,val screen:android.graphics.PointF)
    private var rasterObjectiveHits:List<ObjectiveHit> = emptyList()

    private fun rasterObjectiveAt(screen:android.graphics.PointF):ReconObjective? =
        rasterObjectiveHits.minByOrNull {kotlin.math.hypot(screen.x-it.screen.x,screen.y-it.screen.y)}
            ?.takeIf {kotlin.math.hypot(screen.x-it.screen.x,screen.y-it.screen.y)<=dp(25)}?.place

    private val uprightMarkerInk=Paint(Paint.ANTI_ALIAS_FLAG)

    private fun uprightMarkerPosition(latitude:Double,longitude:Double):android.graphics.PointF {
        val ground=map.projection.toPixels(GeoPoint(latitude,longitude),Point())
        return map.toMapScreen(ground)
    }

    private fun drawUprightMarker(canvas:Canvas,latitude:Double,longitude:Double,kind:String) {
        val ground=uprightMarkerPosition(latitude,longitude)
        val lift=dp(19)*MapMarkerPolicy.iconScale/100f
        if(ground.x !in -lift..(map.width+lift) || ground.y !in 0f..(map.height+lift))return
        val color=ExpeditionThemes.current.accent
        uprightMarkerInk.color=MapMarkerPolicy.passive(color,.70f)
        uprightMarkerInk.strokeWidth=dp(1).toFloat()
        canvas.drawLine(ground.x,ground.y,ground.x,ground.y-lift,uprightMarkerInk)
        canvas.drawCircle(ground.x,ground.y,dp(2).toFloat(),uprightMarkerInk)
        markerArt.draw(canvas,ground.x,ground.y-lift,kind,false,false,false)
    }

    private fun hitUprightMarker(screen:android.graphics.PointF,latitude:Double,longitude:Double):Boolean {
        val ground=uprightMarkerPosition(latitude,longitude)
        val lift=dp(19)*MapMarkerPolicy.iconScale/100f
        return kotlin.math.hypot((screen.x-ground.x).toDouble(),
            (screen.y-ground.y+lift).toDouble())<dp(20)
    }

    private fun selectTappedObjective(hit:ReconObjective):Boolean {
        if(!PublicExplorationPolicy.allowed(hit))return false
        if(!objectiveVisible(hit) && hologramSelection?.id!=hit.id)return false
        if(measure)recordRulerPoint(GeoPoint(hit.latitude,hit.longitude))
        else if(foundPlace!=null && hologramSelection?.id==FOUND_PLACE_ID && hit.id==FOUND_PLACE_ID)openFoundPlace()
        else if(hologramSelection?.id==hit.id && hologramCard!=null) {
            if(compactHologram)expandObjective(hit) else closeHologramCard(false)
        } else showObjective(hit)
        return true
    }

    // Dynamic worldwide places augment -- never replace -- Dubai and SAVED IDs.
    // Draw only reads this snapshot; networking/cache writes run on a worker.
    private val globalObjectiveStore by lazy{GlobalObjectiveStore(applicationContext)}
    private val objectiveLinkResolver by lazy{ObjectiveLinkResolver(applicationContext)}
    private val cloudCatalog by lazy{TerraCloudStore(applicationContext)}
    private val cloudWorker=java.util.concurrent.Executors.newSingleThreadExecutor{
        task->Thread(task,"terra-cloud-catalog").apply{isDaemon=true}
    }
    private var cloudBusy=false
    private var cloudFailed=false
    private fun currentCloudPack()=if(BuildConfig.CLOUD_DEVELOPMENT)cloudCatalog.snapshot().pack else null
    private val activityWorker=java.util.concurrent.ThreadPoolExecutor(1,1,0L,
        java.util.concurrent.TimeUnit.MILLISECONDS,java.util.concurrent.ArrayBlockingQueue<Runnable>(1),
        java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy())
    private val activityCache=object:LinkedHashMap<String,Pair<Long,PlaceActivities.Scan>>(32,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<Long,PlaceActivities.Scan>>?)=size>64
    }
    private var regionalObjectives:List<ReconObjective> = emptyList()
    private val globalObjectiveWorker=java.util.concurrent.Executors.newSingleThreadExecutor{
        job->Thread(job,"terra-global-objectives").apply{isDaemon=true}
    }
    private var globalObjectiveLoading=false
    private var globalRequestAt=0L
    private var globalRetryAfter=0L
    private var mapResumed=false
    private var reportWorldRefresh=false
    private val eventStore by lazy{LiveEventStore(applicationContext)}
    private val publicEvents by lazy{PublicEventCatalog(applicationContext)}
    private val agendaEvents by lazy{AgendaEventFeed(applicationContext)}
    private var agendaRetryAt=0L
    private var liveEventPlaces:List<TerraEvent> = emptyList()
    private var publicEventRetryAt=0L
    private val eventWorker=java.util.concurrent.Executors.newSingleThreadExecutor{
        job->Thread(job,"terra-events").apply{isDaemon=true}
    }
    private var eventsLoading=false
    private var eventRetryAfter=0L
    private var eventPlaces:List<TerraEvent> = emptyList()
    private var forceEventRefresh=true
    private val eventClock=object:Runnable {
        override fun run(){
            if(!mapResumed || isDestroyed || isFinishing)return
            val now=System.currentTimeMillis()
            eventPlaces=eventPlaces.filter{EventPolicy.upcoming(it,now)}
            buildingHologram?.invalidate()
            map.invalidate()
            if(!offline && !eventsLoading && (publicEvents.needsRefresh(now) || agendaEvents.needsRefresh(now) ||
                eventStore.configured() && eventStore.needsFetch(EventPolicy.geoHash(map.mapCenter.latitude,map.mapCenter.longitude),now)))
                scheduleEventRefresh(0L)
            handler.postDelayed(this,60000L-now%60000L+30L)
        }
    }
    private var eventRefreshQueued=false
    private val eventRefreshTask=Runnable{eventRefreshQueued=false;refreshEvents()}
    private fun scheduleEventRefresh(delay:Long=800L) {
        if(!::map.isInitialized || isFinishing || isDestroyed)return
        handler.removeCallbacks(eventRefreshTask)
        eventRefreshQueued=true
        handler.postDelayed(eventRefreshTask,delay)
    }
    private fun updateEventPlaces() {
        eventPlaces=(publicEvents.current()+liveEventPlaces+agendaEvents.current())
            .filter{GpsDisplayPolicy.validCoordinate(it.lat,it.lon)}
            .distinctBy{it.title.lowercase().filter{c->c.isLetterOrDigit()}+"_"+it.start/3600000L+"_"+EventPolicy.geoHash(it.lat,it.lon)}
        buildingHologram?.invalidate()
        vectorBasemap?.setLivingEvents(eventPlaces)
        refresh()
    }
    private fun refreshEvents() {
        updateEventPlaces()
        if(!mapResumed || EventPolicy.categories.none{layerVisible(it)})return
        val center=map.mapCenter
        val now=System.currentTimeMillis()
        val region=EventPolicy.geoHash(center.latitude,center.longitude)
        liveEventPlaces=if(eventStore.configured())eventStore.cached(region) else emptyList()
        updateEventPlaces()
        if(offline || eventsLoading)return
        val force=forceEventRefresh
        forceEventRefresh=false
        val fetchPublic=force || now>=publicEventRetryAt && publicEvents.needsRefresh(now)
        val fetchAgenda=force || now>=agendaRetryAt && agendaEvents.needsRefresh(now)
        val fetchLive=eventStore.configured() && (force || now>=eventRetryAfter && eventStore.needsFetch(region,now))
        if(!fetchPublic && !fetchLive && !fetchAgenda) {
            liveEventPlaces=if(eventStore.configured())eventStore.cached(region) else emptyList()
            updateEventPlaces()
            return
        }
        eventsLoading=true
        eventWorker.execute {
            val agendaResult=if(fetchAgenda)runCatching{agendaEvents.refresh()} else null
            if(agendaResult?.isSuccess==true)handler.post{if(!isFinishing && !isDestroyed)updateEventPlaces()}
            val publicResult=if(fetchPublic)runCatching{publicEvents.refresh()} else null
            val liveResult=if(fetchLive)runCatching{eventStore.fetch(region)} else null
            handler.post{
                eventsLoading=false
                if(isFinishing || isDestroyed)return@post
                if(agendaResult?.isFailure==true)agendaRetryAt=System.currentTimeMillis()+120000L
                else if(agendaResult?.isSuccess==true)agendaRetryAt=0L
                if(publicResult?.isFailure==true)publicEventRetryAt=System.currentTimeMillis()+120000L
                if(liveResult?.isSuccess==true) {
                    val current=map.mapCenter
                    liveEventPlaces=eventStore.cached(EventPolicy.geoHash(current.latitude,current.longitude))
                    eventRetryAfter=0L
                } else if(liveResult?.isFailure==true)eventRetryAfter=System.currentTimeMillis()+120000L
                updateEventPlaces()
                val current=map.mapCenter
                if(mapResumed && (forceEventRefresh || EventPolicy.geoHash(current.latitude,current.longitude)!=region))scheduleEventRefresh()
            }
        }
    }
    private fun showEventSource() {
        val input=EditText(this).apply{
            hint="Ticketmaster Discovery API key"
            inputType=android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        terraDialog()
            .setTitle("EVENTS / LIVE SOURCE")
            .setMessage("UAE Agenda automatically loads verified events for non-commercial testing (CC BY-NC 4.0); event links credit the source. Ticketmaster adds worldwide results with an optional key. Social posts require approved provider access. No GPS history is shared.")
            .setView(input)
            .setPositiveButton("CONNECT"){_,_->
                val key=input.text.toString().trim()
                if(key.isNotEmpty()){
                    eventStore.configure(key)
                    eventPlaces=emptyList()
                    eventRetryAfter=0L
                    EventPolicy.categories.forEach{setLayerVisible(it,true)}
                    scheduleEventRefresh(0L)
                    status.text="EVENTS / LOADING"
                }
            }
            .setNeutralButton("DISCONNECT"){_,_->
                eventStore.configure("")
                liveEventPlaces=emptyList()
                updateEventPlaces()
            }
            .setNegativeButton("CANCEL",null).show()
    }
    private fun showEventSelection(point:GeoPoint,items:List<TerraEvent>) {
        val event=EventPolicy.ordered(items,System.currentTimeMillis()).firstOrNull() ?: return
        val marker=ReconObjective("event_"+event.id,event.title,event.category,
            point.latitude,point.longitude,event.genre,event.url)
        if(hologramSelection?.id==marker.id && hologramCard!=null) {
            closeHologramCard()
            focusMapOn(point)
            showEventDetails(items,anchor=point)
            return
        }
        showCompactObjective(marker,EventPolicy.timing(event,System.currentTimeMillis())+"  ·  "+event.dateLabel) {
            closeHologramCard()
            focusMapOn(point)
            showEventDetails(items,anchor=point)
        }
        selectedEventGroup=point to items
        focusMapOn(point)
    }

    private fun showEventDetails(items:List<TerraEvent>,index:Int=0,anchor:GeoPoint?=null) {
        val active=EventPolicy.ordered(items,System.currentTimeMillis())
        if(active.isEmpty())return
        val selected=index.coerceIn(0,active.lastIndex)
        val e=active[selected]
        val point=anchor?:GeoPoint(e.lat,e.lon)
        objectiveBubble?.let {it.setOnDismissListener(null);it.dismiss()}
        objectiveBubble=null
        val width=minOf(dp(280),(map.width*.80f).toInt()).coerceAtLeast(1)
        val stack=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val body=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(14),dp(12),dp(14),dp(12))
            background=tacticalPanel()
        }
        body.addView(label(EventPolicy.label(e.category)+" / "+EventPolicy.timing(e,System.currentTimeMillis()),10,sage))
        body.addView(label(e.title,16,sand).apply{
            setTypeface(Typeface.DEFAULT,Typeface.BOLD)
            maxLines=4
            ellipsize=android.text.TextUtils.TruncateAt.END
            setPadding(0,dp(3),0,dp(5))
        })
        val columns=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
        }
        val actions=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val info=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(0,0,0,dp(8))
        }
        columns.addView(info,LinearLayout.LayoutParams(-1,-2))
        columns.addView(actions,LinearLayout.LayoutParams(-1,-2))
        body.addView(columns)
        val scroll=object:ScrollView(this) {
            override fun onMeasure(w:Int,h:Int) {
                val cap=minOf(dp(400),(map.height*.67f).toInt()).coerceAtLeast(1)
                super.onMeasure(w,View.MeasureSpec.makeMeasureSpec(cap,View.MeasureSpec.AT_MOST))
            }
        }.apply {addView(stack)}
        val popup=PopupWindow(scroll,width,-2,true).apply{
            isOutsideTouchable=true
            if(android.os.Build.VERSION.SDK_INT>=29)setTouchModal(false)
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(7).toFloat()
        }
        fun button(caption:String,primary:Boolean=false,click:()->Unit){
            actions.addView(action(caption).apply{
                applyExpeditionStyle(this,primary)
                gravity=Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener{click()}
            },LinearLayout.LayoutParams(-1,dp(43)).apply{bottomMargin=dp(3)})
        }
        actions.addView(label("ACTION",9,ExpeditionThemes.current.gold))
        button("↗ TICKETS / EVENT",true){
            if(e.url.startsWith("https://"))runCatching{
                startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(e.url)))
            }
        }
        button("⌖ FOCUS MAP"){
            restoreCardCamera(false)
            popup.dismiss();followUser=false
            map.controller.setCenter(GeoPoint(e.lat,e.lon))
        }
        if(active.size>1){
            button("‹ PREV / "+(selected+1)+"/"+active.size){
                showEventDetails(active,(selected+active.size-1)%active.size,point)
            }
            button("NEXT ›"){
                showEventDetails(active,(selected+1)%active.size,point)
            }
        }
        info.addView(label("INFO",9,sage))
        fun detail(name:String,value:String){
            info.addView(label(name,9,sage).apply{setPadding(0,dp(4),0,0)})
            info.addView(label(value,11,sand))
        }
        detail("MUSIC",e.genre)
        detail("WHEN",e.dateLabel)
        detail("VENUE",e.venue)
        detail("TICKETS",e.price)
        detail("SOURCE",e.source)
        stack.addView(body,LinearLayout.LayoutParams(-1,-2))
        objectiveBubble=popup
        popup.setOnDismissListener{
            if(objectiveBubble===popup){objectiveBubble=null;restoreCardCamera()}
        }
        popup.showAtLocation(map,Gravity.CENTER,0,0)
        stack.alpha=0f
        stack.animate().alpha(1f).setDuration(180L).start()
    }
    private fun showUpcomingEvents() {
        val now=System.currentTimeMillis()
        updateEventPlaces()
        val all=(eventPlaces+agendaEvents.current(now).filterNot{GpsDisplayPolicy.validCoordinate(it.lat,it.lon)})
            .distinctBy{it.id}.filter{EventPolicy.upcoming(it,now) && layerVisible(it.category)}
            .sortedBy{it.start}
        if(all.isEmpty()){
            terraDialog().setTitle("EVENTS / NEXT 7 DAYS")
                .setMessage("No upcoming events loaded yet. Check the event filters and refresh the sources. If offline, saved results will appear when available.")
                .setPositiveButton("OK",null).show()
            return
        }
        terraDialog()
            .setTitle(all.size.toString()+" EVENTS / NEXT 7 DAYS")
            .setItems(all.map{it.title+" · "+it.dateLabel+" / "+it.venue}.toTypedArray()){_,which->
                val e=all[which]
                if(!GpsDisplayPolicy.validCoordinate(e.lat,e.lon)) {
                    terraDialog().setTitle(e.title).setMessage(e.dateLabel+"\n"+e.venue+"\n"+e.source+"\nMap location not verified.")
                        .setPositiveButton("EVENT PAGE"){_,_->runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(e.url)))}}
                        .setNegativeButton("BACK",null).show()
                    return@setItems
                }
                followUser=false
                map.controller.setCenter(GeoPoint(e.lat,e.lon))
                if(map.zoomLevelDouble<13.0)map.controller.setZoom(13.0)
                handler.post{showEventSelection(GeoPoint(e.lat,e.lon),listOf(e))}
            }.setNegativeButton("CLOSE",null).show()
    }
    private val globalRefreshTask=Runnable{refreshGlobalObjectiveRegion()}

    /** Only displayed goals should be used in draw; saved Journey metadata
     * must remain resolvable across regions, zoom bands and offline relaunch. */
    private val explorationSeeds by lazy { ReconObjectives.all.filter(ExplorationFocus::suggest) }
    // Previous releases allowed service pins. Preserve explicit routes, visits and selections.
    private val previousPlaces by lazy {
        (ReconObjectives.all + HotelBeachCatalog.objectives + DubaiDiningSeed.all)
            .filterNot(ExplorationFocus::suggest).associateBy{it.id}
    }
    private fun allObjectives():List<ReconObjective> {
        val chosen=journeyStore.ids().toMutableSet()
        objectiveStore.active?.let{chosen.add(it)}
        val retained=chosen.mapNotNull{previousPlaces[it]}
        return (explorationSeeds + retained + objectiveStore.customPlaces() +
            currentCloudPack()?.objectives.orEmpty() + regionalObjectives +
            globalObjectiveStore.savedObjectives().filter{it.id in chosen})
            .filter(PublicExplorationPolicy::allowed).distinctBy{it.id}
    }

    private var ground=RevealedGround()
    private var groundRadius=0.0
    private var groundRecords=0
    private var groundFirst:DiscoveryPoint?=null
    private var groundLast:DiscoveryPoint?=null
    private var groundSegments:Pair<Int,ManualSegment?> =0 to null
    private val placesInFog=HashMap<String,Boolean>()

    /** Brings the uncovered ground up to date. New fixes are added; anything else rebuilds it. */
    private fun updateGround() {
        val drawn=segments.size to segments.lastOrNull()
        val same=records.size==groundRecords && records.lastOrNull()==groundLast && records.firstOrNull()==groundFirst
        val sameRadius=groundRadius==fogOverlay.radiusMeters
        if(same && sameRadius && drawn==groundSegments)return
        val grew=sameRadius && drawn==groundSegments && groundRecords in 1..records.size &&
            records[groundRecords-1]==groundLast && records[0]==groundFirst
        if(!grew) {
            ground=RevealedGround(fogOverlay.radiusMeters)
            segments.forEach {ground.addLine(it.aLat,it.aLon,it.bLat,it.bLon)}
        }
        ground.addTrace(records,if(grew)groundRecords else 0)
        groundRecords=records.size;groundFirst=records.firstOrNull();groundLast=records.lastOrNull()
        groundSegments=drawn;groundRadius=fogOverlay.radiusMeters
        placesInFog.clear()
    }

    /** Events follow the same rule on the map. The list of events still shows them all. */
    private fun eventInSight(e:TerraEvent):Boolean {
        if(!fogOverlay.fogVisible || fogOverlay.opacity==0 || selectedEventGroup?.second?.any {it.id==e.id}==true)return true
        updateGround()
        return placesInFog.getOrPut("event "+e.id) {!ground.near(e.lat,e.lon)}.not()
    }

    /** A place nobody chose stays unknown until the fog around it is gone. */
    private fun hiddenByFog(o:ReconObjective):Boolean {
        if(!fogOverlay.fogVisible || fogOverlay.opacity==0 || mode=="JOURNEY_PLAN")return false
        if(o.category=="SAVED" || o.id==objectiveStore.active || o.id==pendingObjective?.id || o.id==hologramSelection?.id ||
            o.id==movingObjectiveId || objectiveStore.completed(o.id) ||
            o.id in journeyStore.ids() && o.id !in journeyStore.veiled(objectiveStore::completed))return false
        fogOverlay.currentPosition?.let {
            if(GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,o.latitude,o.longitude)<=
                RevealedGround.RADIUS+RevealedGround.REACH)return false
        }
        updateGround()
        return placesInFog.getOrPut(o.id) {!ground.near(o.latitude,o.longitude)}
    }

    private fun visibleJournalNotes():List<FieldNote> {
        val source=(if(historyCutoff==null)notes else notes.filter{it.time<=historyCutoff!!})
            .filter{GpsDisplayPolicy.validCoordinate(it.latitude,it.longitude)}
        if(!::map.isInitialized || !::objectiveStore.isInitialized || !objectiveStore.enabled)
            return source
        if(source.none {it.kind=="CHECKPOINT"})return source
        val missions=allObjectives().filter{objectiveVisible(it) && objectiveStore.completed(it.id)}
        return source.filterNot{note->note.kind=="CHECKPOINT" && missions.any{o->
            o.name.equals(note.title,true) && GlobalObjectivePolicy.distanceMetres(
                o.latitude,o.longitude,note.latitude,note.longitude)<100.0
        }}
    }

    private fun knownObjectives():List<ReconObjective> =
        (allObjectives()+globalObjectiveStore.savedObjectives()+
            previousPlaces.values+GlobalWorldLandmarks.all).filter(PublicExplorationPolicy::allowed).distinctBy{it.id}

    private fun scheduleGlobalObjectiveRefresh(delayMs:Long=440L) {
        handler.removeCallbacks(globalRefreshTask)
        if(mapResumed && ::map.isInitialized)handler.postDelayed(globalRefreshTask,delayMs)
    }

    private fun refreshGlobalObjectiveRegion() {
        if(!mapResumed || !::map.isInitialized || !::objectiveStore.isInitialized)return
        val lat=map.mapCenter.latitude
        val lon=map.mapCenter.longitude
        val zoom=map.zoomLevelDouble
        val previous=regionalObjectives
        val legacy=explorationSeeds+objectiveStore.customPlaces()
        regionalObjectives=GlobalObjectivePolicy.distinct(
            legacy,globalObjectiveStore.nearby(lat,lon,zoom)+
                globalObjectiveStore.savedForZoom(zoom).filter(ExplorationFocus::suggest))
        if(regionalObjectives!=previous) {
            map.invalidate()
            refreshOpenObjectives?.invoke()
        }
        scheduleEventRefresh()
        if(offline)return
        // Visible geographic cells, not just the centre cell. Keep results
        // already on screen while the worker fills missing cells one by one.
        val w=map.width.coerceAtLeast(1)
        val h=map.height.coerceAtLeast(1)
        val corners=listOf(
            map.projection.fromPixels(0,0),
            map.projection.fromPixels(w,0),
            map.projection.fromPixels(0,h),
            map.projection.fromPixels(w,h))
        fun lonNearCamera(value:Double):Double {
            var x=value
            while(x-lon>180.0)x-=360.0
            while(x-lon< -180.0)x+=360.0
            return x
        }
        val candidates=GlobalObjectivePolicy.viewportCells(
            corners.minOf{it.latitude},corners.minOf{lonNearCamera(it.longitude)},
            corners.maxOf{it.latitude},corners.maxOf{lonNearCamera(it.longitude)},
            lat,lon,zoom)
        val now=System.currentTimeMillis()
        val landmarkTarget=candidates.firstOrNull{
            now>=globalRetryAfter && globalObjectiveStore.needsFetch(it.first,it.second,zoom,now)
        }
        if(globalObjectiveLoading)return
        val target=landmarkTarget?:run {
            if(reportWorldRefresh) {
                reportWorldRefresh=false
                if(!tracking)status.text="PLACES TO EXPLORE / CACHED MAP"
            }
            return
        }
        val requestZoom=zoom
        if(now-globalRequestAt<9000L) {
            scheduleGlobalObjectiveRefresh(9000L-(now-globalRequestAt))
            return
        }
        globalRequestAt=now
        val requested=reportWorldRefresh
        reportWorldRefresh=false
        globalObjectiveLoading=true
        val executor=globalObjectiveWorker
        executor.execute {
            val fetched=runCatching {
                val found=globalObjectiveStore.fetchCell(target.first,target.second,requestZoom,false)
                globalObjectiveStore.put(target.first,target.second,requestZoom,found,false)
            }
            handler.post {
                globalObjectiveLoading=false
                globalRetryAfter=if(fetched.isFailure)System.currentTimeMillis()+120000L else 0L
                if(requested && mapResumed && !tracking && !isFinishing && !isDestroyed &&
                    status.text.startsWith("WORLD")) {
                    status.text=if(fetched.isFailure)"OFFLINE / SHOWING SAVED MAP RESULTS"
                        else "PLACES TO EXPLORE / UPDATED"
                }
                if(!isFinishing && !isDestroyed)
                    scheduleGlobalObjectiveRefresh(320L)
            }
        }
    }

    private fun layerVisible(category:String):Boolean=when {
        category=="JOURNAL" -> ::fogOverlay.isInitialized && fogOverlay.showCheckpoints
        else -> layerFilters[category]!=false
    }

    private fun objectiveVisible(o:ReconObjective):Boolean {
        if(!PublicExplorationPolicy.allowed(o) || objectiveStore.isHidden(o.id))return false
        if(o.id.startsWith("cloud_") && ::map.isInitialized &&
            o.id!=objectiveStore.active && o.id !in journeyStore.ids()) {
            val minimum=currentCloudPack()?.byId?.get(o.id)?.minimumZoom ?: 12.5
            if(map.zoomLevelDouble<minOf(minimum,map.maxZoomLevel))return false
        }
        if(KitObjectiveCategory.of(o)=="beach" && !layerVisible("BEACH_ACCESS"))return false
        val category=o.category.uppercase(java.util.Locale.US)
        return layerVisible(if(category in objectiveLayerCategories)category else "OTHER") &&
            profileVisible(o)
    }

    private fun setLayerVisible(category:String,show:Boolean) {
        when(category) {
            "JOURNAL" -> fogOverlay.showCheckpoints=show
            else -> {
                layerFilters[category]=show
                getSharedPreferences("terra_layer_filters",Context.MODE_PRIVATE)
                    .edit().putBoolean(if(category=="METRO") "explore_metro" else category,show).apply()
            }
        }
        refresh()
        if(category=="FOOTPATHS")updateVectorBasemap()
        if(category=="GRID")tacticalGrid?.visibility=if(show)View.VISIBLE else View.GONE
        if(category=="METRO" && show && metroStations.isEmpty() && !offline)refreshMetro()
        if(category.startsWith("EVENT_") && show)scheduleEventRefresh(0L)
    }

    private fun showOverlayFilters() {
        if(overlayFiltersPopup?.isShowing==true){
            overlayFiltersPopup?.dismiss()
            return
        }
        val panel=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(10),dp(12),dp(12))
            background=tacticalPanel()
            clipToOutline=true
        }
        panel.addView(label("Map Layers",15,sand).apply{
            setTypeface(Typeface.SERIF,Typeface.BOLD)
        },LinearLayout.LayoutParams(-1,dp(33)))
        panel.addView(label("Choose what appears on your map",10,sage),
            LinearLayout.LayoutParams(-1,dp(22)))
        val contents=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val profileToggle=action("").apply {
            setOnClickListener{
                setProfileEnabled(!discoveryProfile.enabled)
                text=if(discoveryProfile.enabled)"MY PROFILE / ON" else "ALL PLACES / PROFILE OFF"
                applyExpeditionStyle(this,discoveryProfile.enabled)
            }
            text=if(discoveryProfile.enabled)"MY PROFILE / ON" else "ALL PLACES / PROFILE OFF"
            applyExpeditionStyle(this,discoveryProfile.enabled)
        }
        panel.addView(profileToggle,LinearLayout.LayoutParams(-1,dp(40)))
        panel.addView(contents)
        val sets=listOf(
            "DISCOVERIES" to listOf(
                "NATURE" to "▲  NATURE",
                "HERITAGE" to "⌂  HERITAGE",
                "ARCH" to "⌗  ARCH",
                "ART" to "✧  ART",
                "SPORT" to "SPORT",
                "SAVED" to "◆  SAVED",
                "OTHER" to "◇  OTHER"),
            "EVENTS / UPCOMING" to listOf(
                "EVENT_DJ" to "DJ / NIGHTLIFE",
                "EVENT_CONCERT" to "CONCERTS",
                "EVENT_OTHER" to "OTHER EVENTS"),
            "ORIENTATION" to listOf(
                "METRO" to "Ⓜ  METRO",
                "BEACH_ACCESS" to "BEACHES"),
            "TRAILS" to listOf(
                "FOOTPATHS" to "Dotted paths", "ESTIMATES" to "⌁  PATH ESTIMATES"),
            "PERSONAL" to listOf(
                "ANCHORS" to "⌖  HOME / WORK",
                "JOURNAL" to "▤  MY PINS")
        )
        fun render(){
            contents.removeAllViews()
            sets.forEach{(heading,items)->
                contents.addView(label(heading,11,sage).apply{
                    setPadding(dp(3),dp(5),0,0)
                    setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                },LinearLayout.LayoutParams(-1,dp(27)))
                items.chunked(2).forEach{pair->
                    val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
                    for((key,name) in pair){
                        val visible=layerVisible(key)
                        val button=action((if(visible)"✓ " else "○ ")+name).apply{
                            applyExpeditionStyle(this,visible)
                            textSize=10f
                            isAllCaps=false
                            maxLines=1
                            gravity=Gravity.CENTER
                            setOnClickListener{
                                setLayerVisible(key,!layerVisible(key))
                                render()
                            }
                        }
                        line.addView(button,LinearLayout.LayoutParams(0,dp(39),1f).apply{
                            setMargins(dp(2),dp(2),dp(2),dp(2))
                        })
                    }
                    if(pair.size==1)line.addView(View(this),
                        LinearLayout.LayoutParams(0,dp(39),1f))
                    contents.addView(line)
                }
            }
        }
        render()
        val controls=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        fun quickAction(name:String,visible:Boolean) {
            controls.addView(action(name).apply{
                applyExpeditionStyle(this)
                setOnClickListener{
                    if(visible) {
                        setProfileEnabled(false)
                        profileToggle.text="ALL PLACES / PROFILE OFF"
                        applyExpeditionStyle(profileToggle,false)
                    }
                    sets.forEach{(_,entries)->
                        entries.forEach{(key,_)->setLayerVisible(key,visible)}
                    }
                    render()
                }
            },LinearLayout.LayoutParams(0,dp(37),1f).apply{
                setMargins(dp(2),dp(5),dp(2),0)
            })
        }
        quickAction("SHOW ALL",true)
        quickAction("HIDE ALL",false)
        panel.addView(controls)
        panel.addView(action(if(eventStore.configured())"EVENT SOURCE / CONNECTED" else "EVENT SOURCES").apply{
            applyExpeditionStyle(this)
            setOnClickListener{overlayFiltersPopup?.dismiss();showEventSource()}
        },LinearLayout.LayoutParams(-1,dp(40)))
        updateEventPlaces()
        panel.addView(action((if(eventsLoading)"EVENTS / LOADING (" else "EVENTS / NEXT 7 DAYS (")+(eventPlaces+agendaEvents.current().filterNot{GpsDisplayPolicy.validCoordinate(it.lat,it.lon)}).distinctBy{it.id}.count{
            EventPolicy.upcoming(it,System.currentTimeMillis()) && layerVisible(it.category)
        }+")").apply{
            applyExpeditionStyle(this)
            setOnClickListener{overlayFiltersPopup?.dismiss();showUpcomingEvents()}
        },LinearLayout.LayoutParams(-1,dp(40)))
        panel.addView(action("REFRESH EVENTS").apply{
            applyExpeditionStyle(this)
            setOnClickListener{
                overlayFiltersPopup?.dismiss()
                EventPolicy.categories.forEach{setLayerVisible(it,true)}
                publicEventRetryAt=0L
                agendaRetryAt=0L
                forceEventRefresh=true
                publicEvents.requestRefresh()
                scheduleEventRefresh(0L)
            }
        },LinearLayout.LayoutParams(-1,dp(40)))
        panel.addView(action("↻  RETRY PLACES TO EXPLORE").apply {
            applyExpeditionStyle(this)
            textSize=11f
            setOnClickListener {
                overlayFiltersPopup?.dismiss()
                globalRetryAfter=0L
                globalRequestAt=0L
                reportWorldRefresh=true
                scheduleGlobalObjectiveRefresh(0L)
                status.text="PLACES TO EXPLORE / CHECKING VISIBLE AREA"
            }
        },LinearLayout.LayoutParams(-1,dp(42)).apply {
            setMargins(dp(2),dp(4),dp(2),0)
        })
        panel.addView(label("Visibility only / your data stays saved",9,sage).apply{
            gravity=Gravity.CENTER
        },LinearLayout.LayoutParams(-1,dp(26)))
        val scroll=android.widget.ScrollView(this).apply{
            isFillViewport=false
            addView(panel)
        }
        val popupWidth=dp(310).coerceAtMost(resources.displayMetrics.widthPixels-dp(20))
        // Extra places row and scan actions must not extend beyond the bottom
        // of smaller screens. Measure content, cap the popup and let the
        // ScrollView handle any overflow, with no unnecessary blank panel.
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(popupWidth,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED)
        )
        val popupHeight=panel.measuredHeight.coerceAtMost(
            (resources.displayMetrics.heightPixels-dp(142)).coerceAtLeast(dp(260)))
        overlayFiltersPopup=PopupWindow(
            scroll,popupWidth,popupHeight,true).apply{
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(8).toFloat()
            showAtLocation(map,Gravity.TOP or Gravity.END,dp(10),dp(96))
        }
    }
    private lateinit var trackButton: Button
    private lateinit var modeButton: Button
    private lateinit var fogOverlay: DiscoveryFogOverlay
    private val records = mutableListOf<DiscoveryPoint>()
    private val demo = mutableListOf<DiscoveryPoint>()
    private var mode = "VIEW"
    private var restoreProgressDialog:android.app.AlertDialog?=null
    private data class MarkState(val manual:List<DiscoveryPoint>,val segments:List<ManualSegment>)
    private val markUndo=java.util.ArrayDeque<MarkState>()
    private val markRedo=java.util.ArrayDeque<MarkState>()
    private val lasso=mutableListOf<GeoPoint>()
    private var lassoFinished=false
    private fun snapshotMark():MarkState=MarkState(records.filter{it.manual},segments.toList())
    private fun pushMark() {
        markUndo.addLast(snapshotMark())
        if(markUndo.size>20)markUndo.removeFirst()
        markRedo.clear()
        expeditionPalette?.let{it.canUndo=true;it.canRedo=false}
    }
    private fun applyMark(state:MarkState) {
        // An in-memory UI snapshot does not contain every late GPS fix.
        // Replace only manual records under the service's shared write lock.
        val latest=store.replaceManual(state.manual)
        records.clear();records.addAll(latest)
        segments.clear();segments.addAll(state.segments)
        pathStore.save(segments);fogOverlay.invalidateData();refresh()
    }
    private fun markUndoAction() {
        if(markUndo.isEmpty())return
        markRedo.addLast(snapshotMark());applyMark(markUndo.removeLast())
        expeditionPalette?.let{it.canUndo=markUndo.isNotEmpty();it.canRedo=true}
    }
    private fun markRedoAction() {
        if(markRedo.isEmpty())return
        markUndo.addLast(snapshotMark());applyMark(markRedo.removeLast())
        expeditionPalette?.let{it.canUndo=true;it.canRedo=markRedo.isNotEmpty()}
    }
    private fun lassoContains(lat:Double,lon:Double):Boolean {
        var inside=false;var j=lasso.lastIndex
        for(i in lasso.indices) {
            val a=lasso[i];val b=lasso[j]
            if((a.latitude>lat)!=(b.latitude>lat) &&
               lon<(b.longitude-a.longitude)*(lat-a.latitude)/(b.latitude-a.latitude)+a.longitude)inside=!inside
            j=i
        }
        return inside
    }
    private fun commitLasso() {
        if(lasso.size<3){status.text="LASSO / MINIMUM 3 POINTS";return}
        pushMark()
        val minLat=lasso.minOf{it.latitude};val maxLat=lasso.maxOf{it.latitude}
        val minLon=lasso.minOf{it.longitude};val maxLon=lasso.maxOf{it.longitude}
        var added=0;var lat=minLat
        while(lat<=maxLat && added<1500) {
            var lon=minLon
            while(lon<=maxLon && added<1500) {
                if(lassoContains(lat,lon)){records.add(DiscoveryPoint(lat,lon,true,System.currentTimeMillis()));added++}
                lon+=0.00018
            }
            lat+=0.00018
        }
        val latest=store.replaceManual(records.filter{it.manual})
        records.clear();records.addAll(latest)
        lasso.clear();lassoFinished=false
        fogOverlay.invalidateData();refresh()
        status.text="LASSO / $added POINTS"
    }

    private var tracking = false
    private var receiverRegistered=false
    private var lastGpsUiRefresh=0L
    private var lastVerifiedGpsElapsed=0L
    private var lastTrackTapElapsed=0L
    private val gpsStatusTick=object:Runnable {
        override fun run() {
            if(::fogOverlay.isInitialized && fogOverlay.previewTime>0L && fogOverlay.livePreview()==null) {
                fogOverlay.clearPreview();refresh()
                if(status.text.startsWith("APPROXIMATE"))status.text=if(lastKnownFixTime>0L)lastKnownLabel()+" / NO FRESH FIX" else "GPS / NO FRESH FIX"
            }
            if(tracking && !TrackingService.resting &&
                lastVerifiedGpsElapsed>0L &&
                android.os.SystemClock.elapsedRealtime()-lastVerifiedGpsElapsed>45000L) {
                if(fogOverlay.livePreview()==null)status.text="GPS SIGNAL WEAK / NO FRESH VERIFIED POSITION / CHECK OPEN SKY"
                expeditionBottom?.gpsSearching=fogOverlay.livePreview()==null
            }
            handler.postDelayed(this,15000L)
        }
    }
    private var lastKnownFixTime=0L
    private var lastPreviewCenterElapsed=0L
    private fun showPositionPreview(point:GeoPoint,accuracy:Float,fixTime:Long,recenter:Boolean):Boolean {
        val now=System.currentTimeMillis()
        if(!GpsDisplayPolicy.validCoordinate(point.latitude,point.longitude) ||
            !GpsDisplayPolicy.previewAccepts(accuracy,fixTime,now,lastKnownFixTime) ||
            !GpsDisplayPolicy.preferPreview(accuracy,fixTime,fogOverlay.previewAccuracy,fogOverlay.previewTime,now))return false
        fogOverlay.previewPosition=point;fogOverlay.previewAccuracy=accuracy;fogOverlay.previewTime=fixTime
        if(recenter && followUser && !MapTouchPolicy.drawsWithRawTouch(mode)) {
            val elapsed=android.os.SystemClock.elapsedRealtime()
            val center=map.mapCenter
            val distance=GlobalObjectivePolicy.distanceMetres(center.latitude,center.longitude,point.latitude,point.longitude)
            if(elapsed-lastPreviewCenterElapsed>=8000L && (lastPreviewCenterElapsed==0L || distance>maxOf(40.0,accuracy.toDouble()))) {
                lastPreviewCenterElapsed=elapsed
                map.controller.setCenter(point)
            }
        }
        refresh()
        return true
    }
    private fun restoreLastKnownFix():Boolean {
        if(!::fogOverlay.isInitialized)return false
        val prefs=getSharedPreferences("terra_last_fix",Context.MODE_PRIVATE)
        val time=prefs.getLong("time",0L)
        if(time<=0L || time>System.currentTimeMillis())return false
        val lat=java.lang.Double.longBitsToDouble(prefs.getLong("latBits",0L))
        val lon=java.lang.Double.longBitsToDouble(prefs.getLong("lonBits",0L))
        if(!lat.isFinite() || !lon.isFinite() ||
            lat !in -90.0..90.0 || lon !in -180.0..180.0)return false
        val accuracy=prefs.getFloat("accuracy",Float.NaN)
        if(!GpsDisplayPolicy.validCoordinate(lat,lon) ||
            !GpsDisplayPolicy.validAccuracy(accuracy) || time<lastKnownFixTime)
            return fogOverlay.currentPosition!=null && lastKnownFixTime>0L
        fogOverlay.currentPosition=GeoPoint(lat,lon)
        fogOverlay.positionAccuracy=accuracy
        lastKnownFixTime=time
        return true
    }
    private fun lastKnownLabel():String {
        val age=((System.currentTimeMillis()-lastKnownFixTime)/1000L).coerceAtLeast(0L)
        return when {
            age<60L -> "LAST KNOWN / ${age}s AGO"
            age<3600L -> "LAST KNOWN / ${age/60L}m AGO"
            else -> "LAST KNOWN / ${age/3600L}h AGO"
        }
    }
    // Short-lived estimates are deliberately NEVER persisted to discoveries.
    private val uncertainGps=mutableListOf<Pair<GeoPoint,Long>>()
    private val trackingReceiver=object:BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) {
            if(intent.action==TrackingService.ACTION_RESET_COMPLETE) {
                tracking=false
                expeditionBottom?.trackingActive=false
                expeditionBottom?.gpsSearching=false
                if(::trackButton.isInitialized)trackButton.text="TRACK"
                records.clear()
                segments.clear()
                demo.clear()
                simulating=false
                handler.removeCallbacks(simulationStep)
                inferredPaths=emptyList()
                uncertainGps.clear()
                historyCutoff=null
                lastRecoveryPointCount=0
                lastGpsSample=null
                pending.clear()
                lasso.clear()
                lassoFinished=false
                markUndo.clear()
                markRedo.clear()
                expeditionPalette?.let{it.canUndo=false;it.canRedo=false;it.selected=-1;it.visibility=View.GONE}
                confirmButton.visibility=View.GONE
                mode="VIEW"
                fogEnabled=true
                fogOverlay.fogVisible=true
                getSharedPreferences("terra_tracking_state",Context.MODE_PRIVATE).edit().remove(WALK_START).apply()
                closeWalkCard()
                status.text="EXPLORATION RESET / FOG RESTORED"
                refresh()
                return
            }
            if(intent.action==TrackingService.ACTION_STATE) {
                val active=intent.getBooleanExtra("running",false)
                tracking=active
                expeditionBottom?.trackingActive=active
                expeditionBottom?.gpsSearching=active && fogOverlay.currentPosition==null
                if(!active) {
                    status.text="TRACK STOPPED / TAP TRACK TO RESTART"
                    if(intent.getStringExtra("reason")==null)finishWalk()
                }
                if(intent.getStringExtra("reason")=="RESET_NOT_SAVED")
                    status.text="RESET NOT SAVED / FREE STORAGE AND TRY AGAIN"
                return
            }
            if(intent.action==TrackingService.ACTION_MODE) {
                val resting=intent.getBooleanExtra("eco",false)
                status.text=if(resting)"GPS REST / BATTERY SAVER / AUTO WAKE"
                    else "GPS ACTIVE / REACQUIRING SIGNAL"
                expeditionBottom?.gpsSearching=!resting
                return
            }
            if(intent.action!=TrackingService.ACTION_FIX)return
            val lat=intent.getDoubleExtra("lat",Double.NaN)
            val lon=intent.getDoubleExtra("lon",Double.NaN)
            if(!GpsDisplayPolicy.validCoordinate(lat,lon))return
            val point=GeoPoint(lat,lon)
            val accuracy=intent.getFloatExtra("accuracy",Float.NaN)
            val observationTime=System.currentTimeMillis()
            val fixTime=intent.getLongExtra("fixTime",0L)
            val weak=!GpsDisplayPolicy.accepts(
                intent.getBooleanExtra("weak",false),accuracy,fixTime,
                observationTime,lastKnownFixTime)
            // A rejected estimate never replaces the trusted marker or its accuracy.
            if(!weak) {
                fogOverlay.currentPosition=point
                fogOverlay.positionAccuracy=accuracy
                lastKnownFixTime=fixTime
                fogOverlay.clearPreview()
            } else if(intent.getBooleanExtra("weak",false)) {
                showPositionPreview(point,accuracy,fixTime,followUser)
            }
            if(followUser && !weak && mode=="VIEW" && android.os.SystemClock.elapsedRealtime()>=locateCameraUntil) {
                val viewCenter=map.mapCenter
                val distance=FloatArray(1)
                android.location.Location.distanceBetween(viewCenter.latitude,viewCenter.longitude,
                    lat,lon,distance)
                if(distance[0]>maxOf(11f,fogOverlay.positionAccuracy*.85f))
                    map.controller.setCenter(point)
            }
            if(!weak){val speed=intent.getFloatExtra("speed",Float.NaN);if(speed.isFinite())MapMarkerPolicy.moving=if(MapMarkerPolicy.moving)speed>0.6f else speed>1.4f}
            val confidence=intent.getIntExtra("confidence",0)
            if(weak && confidence in 35..64 && accuracy<=65f) {
                uncertainGps.add(point to observationTime)
                uncertainGps.removeAll{observationTime-it.second>90000L}
                while(uncertainGps.size>24)uncertainGps.removeAt(0)
            } else if(!weak) {
                uncertainGps.clear()
            }
            val revealed=intent.getBooleanExtra("revealed",false)
            if(revealed) {
                // Service has already saved the fix; avoid loading all historical JSON.
                val t=intent.getLongExtra("timestamp",System.currentTimeMillis())
                if(records.none{!it.manual && it.timestamp==t}) {
                    val rawLat=intent.getDoubleExtra("rawLat",lat)
                    val rawLon=intent.getDoubleExtra("rawLon",lon)
                    records.add(DiscoveryPoint(rawLat,rawLon,false,t,
                        accuracy,intent.getFloatExtra("speed",Float.NaN),confidence))
                    if(System.currentTimeMillis()-t<12000L)fogOverlay.pulseReveal(rawLat,rawLon)
                }
                if(!offline && records.size%35==0)handler.post{maybeRecoverPaths()}
            }
            if(!weak) {
                lastVerifiedGpsElapsed=android.os.SystemClock.elapsedRealtime()
                expeditionBottom?.gpsSearching=false
            }
            status.text=(if(weak) {
                if(fogOverlay.livePreview()!=null)"APPROXIMATE / NO REVEAL" else "GPS ESTIMATE"
            } else
                if(intent.getBooleanExtra("eco",false))"GPS ECO" else "GPS VERIFIED")+
                " / "+(intent.getStringExtra("motionProfile") ?: "WALK")+
                " / "+(intent.getStringExtra("source") ?: "FUSED")+
                " / C "+confidence+"/100"+
                " / ±"+(if(accuracy.isFinite())accuracy.toInt().toString() else "?")+"m"
            val now=System.currentTimeMillis()
            if(now-lastGpsUiRefresh>=3500L) {
                lastGpsUiRefresh=now
                updateNavigation()
                refresh()
            }
        }
    }
    private var followUser = true
    private var mapRotationMode=MapRotationMode.NORTH
    private val headingUp get()=mapRotationMode==MapRotationMode.COMPASS
    private var latestTrueHeading:Float?=null
    private var filteredHeading:Float?=null
    private var lastHeadingSampleAt=0L
    private var lastPointerRedrawAt=0L
    private var lastPointerHeading:Float?=null
    private var headingButton:android.widget.ImageButton?=null
    private var trueNorthDeclination=0f
    private var lastDeclinationLookup=0L
    // Coalesce sensor samples and explicitly invalidate without requesting
    // layout. The map and its geographic overlays share one native projection.
    private var lastHeadingRotationAt=0L
    private val correctedRotation=FloatArray(9)
    private lateinit var followButton:Button
    private var paintPopup:PopupWindow?=null
    private lateinit var radarDrawer:LinearLayout
    private var radarExpanded=false
    private var radialMenu:PopupWindow?=null
    private var objectiveActionsMenu:PopupWindow?=null
    private var attachmentPoint:GeoPoint?=null
    private var attachmentNoteTime:Long?=null
    private var objectiveMediaTarget:String?=null
    private var cameraUri:Uri?=null
    private var snapCameraUri:Uri?=null
    private var snapPhotoFix:android.location.Location?=null
    private var snapPhotoFixToken:com.google.android.gms.tasks.CancellationTokenSource?=null
    private var snapCaptureKind:String?=null
    private var snapDraft:SnapDraft?=null
    private var snapPickingMap=false
    private var snapPickBar:LinearLayout?=null
    private var snapVoicePermissionPending=false
    private var snapVoiceRecording=false
    private val journeyDraft=mutableListOf<String>()
    private var journeyPlanBar:LinearLayout?=null
    private var journeyPlanSummary:TextView?=null
    // A mission can only be completed after a fresh GPS check and a new camera photo.
    private var objectivePhotoTargetId:String?=null
    private var objectivePhotoPermissionId:String?=null
    private var previewLocation:GeoPoint?=null
    private var previewLabel=""
    private var pendingObjective:ReconObjective?=null
    private var previewBar:LinearLayout?=null
    private var navigationTarget:Long?=null
    private var movingPinTime:Long?=null
    private var movingObjectiveId:String?=null
    private var movingFrom:GeoPoint?=null
    private var movingCaption:TextView?=null

    /** The mark stands still and the map slides below it, so the finger never covers the spot. */
    private fun startPinMove(from:GeoPoint) {
        dismissMapSelection()
        closeWalkCard()
        closeExpeditionCard()
        movingFrom=from
        mode="MOVE"
        followUser=false
        expeditionPalette?.visibility=View.GONE
        updateMapChrome()
        expeditionSheet(true) {
            addView(expeditionTitle("Slide the map under the needle"))
            movingCaption=label("",14,ExpeditionThemes.current.muted).apply {setPadding(0,dp(4),0,0)}
            addView(movingCaption)
            addView(LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                addView(expeditionButton("Leave it here",true) {savePinMove()},LinearLayout.LayoutParams(0,dp(50),1.7f))
                addView(expeditionButton("Cancel",false) {cancelPinMove(true)},LinearLayout.LayoutParams(0,dp(50),1f))
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
        }
        updateMoveCaption()
        flyCamera(from,maxOf(map.zoomLevelDouble,16.4))
        status.text="MOVE PIN"
        refresh()
    }
    private fun moveTarget()=GeoPoint(map.mapCenter.latitude,map.mapCenter.longitude)
    /** Zero until the map really was slid: its centre is only as exact as a pixel. */
    private fun movedMetres(from:GeoPoint):Double {
        val target=moveTarget()
        val metres=GlobalObjectivePolicy.distanceMetres(from.latitude,from.longitude,target.latitude,target.longitude)
        val pixel=40075016.0*kotlin.math.cos(Math.toRadians(from.latitude))/(256*Math.pow(2.0,map.zoomLevelDouble)*tilesScale())
        return if(metres<maxOf(.5,3*pixel))0.0 else metres
    }
    private fun updateMoveCaption() {
        val from=movingFrom ?: return
        val metres=movedMetres(from)
        val text=if(metres==0.0)"Still where it was" else if(metres<1000)"${metres.toInt()} m from where it was" else "%.1f km from where it was".format(java.util.Locale.US,metres/1000)
        movingCaption?.let {if(it.text.toString()!=text)it.text=text}
    }
    private fun endPinMove() {
        movingPinTime=null
        movingObjectiveId=null
        movingFrom=null
        movingCaption=null
        mode="VIEW"
        closeExpeditionCard()
        updateMapChrome()
        refresh()
    }
    private fun cancelPinMove(reopen:Boolean=false) {
        cameraFlight?.cancel()
        val note=if(reopen)movingPinTime?.let {id->notes.find {it.time==id}} else null
        endPinMove()
        status.text="MOVE PIN / CANCELLED"
        if(note!=null)showExisting(note)
    }
    private fun savePinMove() {
        // A flight that has not landed yet would leave the mark on the way.
        cameraFlight?.end()
        val target=moveTarget()
        val from=movingFrom ?: return
        if(!GpsDisplayPolicy.validCoordinate(target.latitude,target.longitude))return
        val moved=movedMetres(from)>0
        val noteId=movingPinTime
        var note:FieldNote?=null
        if(noteId!=null) {
            val index=notes.indexOfFirst{it.time==noteId}
            if(index>=0) {
                if(moved) {
                    notes[index]=notes[index].copy(latitude=target.latitude,longitude=target.longitude)
                    fieldNotes.save(notes)
                }
                note=notes[index]
            }
        }
        if(moved)movingObjectiveId?.let {id->objectiveStore.moveCustom(id,target.latitude,target.longitude)}
        endPinMove()
        status.text="MOVE PIN / LOCATION SAVED"
        note?.let {showExisting(it)}
    }

    private var historyCutoff:Long?=null
    private var timeMachinePopup:PopupWindow?=null
    private lateinit var objectiveStore:ObjectiveStore
    private lateinit var journeyStore:JourneyStore
    private val terms get()=ExpeditionWording
    private val metroStations=mutableListOf<TransitStation>()
    private var stationPopup:PopupWindow?=null
    private data class StationHit(val station:TransitStation,val x:Float,val y:Float)
    private val stationHits=ArrayList<StationHit>()
    private val stationText=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign=Paint.Align.CENTER
        typeface=Typeface.create("sans-serif-medium",Typeface.BOLD)
    }
    private val metroOrdered by lazy { DubaiMetroCatalog.rows.sortedByDescending{it.first.contains(" / ")} }
    private var stationLoading=false
    private var objectivesPopup:PopupWindow?=null
    // Refresh the visible missions list when a new international OSM cell
    // arrives; do not require dismiss/reopen just to see fresh places.
    private var refreshOpenObjectives:(()->Unit)?=null
    private var objectiveBubble:PopupWindow?=null
    private var voicePoint:GeoPoint?=null
    private var voiceNoteTime:Long?=null
    private var recorder:MediaRecorder?=null
    private var audioFile:File?=null
    private var inferredPaths=emptyList<InferredPath>()
    private var recoveryRunning=false
    private var lastRecoveryScan=0L
    private var lastRecoveryPointCount=0
    private var measure=false
    private val measurePoints=mutableListOf<GeoPoint>()
    private var rulerBar:LinearLayout?=null
    private var rulerCaption:TextView?=null

    /** Ruler is a modal map interaction: a marker tap adds a measurement point. */
    private fun toggleRuler(active:Boolean) {
        measure=active
        measurePoints.clear()
        rulerBar?.visibility=if(active)View.VISIBLE else View.GONE
        if(active) {
            mode="VIEW"
            expeditionPalette?.visibility=View.GONE
            radialMenu?.dismiss()
            status.text="Tap two points to measure distance"
        } else {
            status.text="Distance measurement closed"
        }
        updateRulerCaption()
        refresh()
    }

    private fun recordRulerPoint(point:GeoPoint) {
        if(!measure)return
        if(measurePoints.size>=2)measurePoints.clear()
        measurePoints.add(GeoPoint(point.latitude,point.longitude))
        updateRulerCaption()
        refresh()
    }

    private fun updateRulerCaption() {
        val caption=when(measurePoints.size) {
            0 -> "Tap the starting point"
            1 -> "Tap the end point"
            else -> {
                val metres=gap(measurePoints[0],measurePoints[1])
                if(metres>=1000f) "DISTANCE  /  %.2f km".format(java.util.Locale.US,metres/1000f)
                else "DISTANCE  /  %.0f m".format(java.util.Locale.US,metres)
            }
        }
        rulerCaption?.text=caption
        if(measure)status.text=caption
    }
    private var filteredFixes=0
    private var stableFixCount=0
    private var lastSavedLocation:android.location.Location?=null
    private var simulating = false
    private var fogEnabled = true
    private var radius = RevealedGround.RADIUS.toInt()
    private var last: DiscoveryPoint? = null
    private var lastPaintTime = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var lastCompassPaintElapsed=0L
    private var lastCompassHeading=-1
    private var simulationIndex = 0
    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (!tracking) return
            result.locations.forEach { loc ->
                if (!loc.hasAccuracy() || !loc.latitude.isFinite() || !loc.longitude.isFinite()) return@forEach
                val prev = lastGpsSample
                val elapsed = if (prev != null) (loc.elapsedRealtimeNanos-prev.elapsedRealtimeNanos)/1e9 else 0.0
                val distance = if (prev != null) prev.distanceTo(loc) else 0f
                val reliable = loc.accuracy <= 50f
                val jump = prev != null && elapsed > 0.5 &&
                    distance > maxOf(45f, 2f*maxOf(prev.accuracy,loc.accuracy)) &&
                    distance / elapsed > 15.0
                if (!reliable || jump) {
                    filteredFixes++
                    status.text = if (!reliable) "GPS WEAK / ±${loc.accuracy.toInt()}m / WAITING"
                                  else "GPS JUMP / WAITING FOR STABLE FIX"
                    // Never reveal weak fixes. After repeated rejections, start
                    // a fresh segment instead of connecting unrelated locations.
                    if (filteredFixes >= 5) {
                        lastGpsSample=null
                        lastSavedLocation=null
                        stableFixCount=0
                        filteredFixes=0
                    }
                    return@forEach
                }
                filteredFixes=0
                stableFixCount++
                lastGpsSample=loc
                val position=GeoPoint(loc.latitude,loc.longitude)
                fogOverlay.currentPosition=position
                fogOverlay.positionAccuracy=loc.accuracy
                if(followUser && !MapTouchPolicy.drawsWithRawTouch(mode)) map.controller.animateTo(position)
                refresh()
                val saved=lastSavedLocation
                val secondsSinceSaved=if(saved!=null) (loc.elapsedRealtimeNanos-saved.elapsedRealtimeNanos)/1e9 else 0.0
                val displacement=if(saved!=null) saved.distanceTo(loc) else 0f
                val minimumMovement=if(saved!=null) maxOf(10f, 1.1f*maxOf(saved.accuracy,loc.accuracy)) else 0f
                // First reliable fix always reveals the user's current area.
                // Later samples need real displacement, and breaks never form bridges.
                val shouldReveal=saved==null || (displacement>=minimumMovement && secondsSinceSaved>0.0)
                if(shouldReveal) {
                    val time=System.currentTimeMillis()
                    val isolated=saved==null || secondsSinceSaved>90.0 ||
                        displacement>maxOf(120f,secondsSinceSaved.toFloat()*12f)
                    val point=DiscoveryPoint(loc.latitude,loc.longitude,false,time)
                    records.add(point)
                    store.add(point)
                    last=point
                    lastSavedLocation=loc
                    refresh()
                }
                status.text="GPS ACTIVE / ±${loc.accuracy.toInt()}m / "+if(shouldReveal) "REVEALED" else "STATIONARY"
            }
        }
    }
    private val simulationStep = object : Runnable {
        override fun run() {
            if (!simulating) return
            val centre = map.mapCenter
            if (simulationIndex == 0) demo.clear()
            val t = simulationIndex.toDouble() / 12.0
            // Demo spirals away from starting point, generated entirely within the test layer.
            val base = simulationOrigin ?: GeoPoint(centre.latitude, centre.longitude)
            val lat = base.latitude + 0.000035 * simulationIndex * kotlin.math.sin(t)
            val lon = base.longitude + 0.000035 * simulationIndex * kotlin.math.cos(t)
            demo.add(DiscoveryPoint(lat, lon, false, System.currentTimeMillis() + simulationIndex * 1000L))
            simulationIndex++
            refresh()
            map.controller.animateTo(GeoPoint(lat, lon))
            if (simulationIndex < 90) handler.postDelayed(this, 550L) else stopSimulation()
        }
    }
    private var simulationOrigin: GeoPoint? = null

    // Recovery screen: no store is loaded and no lateinit view exists here.
    private var recoveryMode=false
    private var recoveryState:Bundle?=null
    private var recoveryDialog:android.app.AlertDialog?=null
    private val recoveryListener:()->Unit={onRecoveryFinished()}

    private fun prepareRecoveryScreen(savedInstanceState:Bundle?) {
        recoveryMode=true
        recoveryState=savedInstanceState
        interfaceTransparency=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
            .getInt("interface_transparency",0).coerceIn(0,75)
        window.statusBarColor=ExpeditionThemes.current.dark
        window.navigationBarColor=ExpeditionThemes.current.dark
    }

    /** The history file exists but cannot be read. Never continue as if it were empty. */
    private fun showHistoryUnavailable(savedInstanceState:Bundle?) {
        prepareRecoveryScreen(savedInstanceState)
        showRecoveryDialog(terraDialog().setTitle("DISCOVERY HISTORY UNAVAILABLE")
            .setMessage("TERRA cannot read your discovery history. Nothing was deleted. "+
                "Free some storage and try again. Do not clear application data.")
            .setPositiveButton("RETRY"){_,_->recreate()}
            .setNegativeButton("CLOSE"){_,_->finish()}.create())
    }

    private fun enterRecovery(savedInstanceState:Bundle?) {
        prepareRecoveryScreen(savedInstanceState)
        RestoreRecovery.attach(recoveryListener)
        // Do not repeat a failed rollback just because the screen rotated.
        if(!RestoreRecovery.running && RestoreRecovery.failure!=null &&
            TerraArchive.restorePending(this))showRecoveryFailed()
        else startRecovery()
    }

    private fun showRecoveryDialog(dialog:android.app.AlertDialog) {
        recoveryDialog?.dismiss()
        recoveryDialog=dialog
        dialog.setCancelable(false)
        dialog.show()
    }

    private fun startRecovery() {
        showRecoveryDialog(terraDialog().setTitle("RECOVERING TERRA DATA")
            .setMessage("TERRA is restoring your data after an unfinished backup restore. "+
                "Do not close the app.").create())
        RestoreRecovery.start(applicationContext)
    }

    private fun onRecoveryFinished() {
        if(isFinishing || isDestroyed)return
        recoveryDialog?.dismiss()
        recoveryDialog=null
        if(TerraArchive.restorePending(this))showRecoveryFailed() else recreate()
    }

    private fun showRecoveryFailed() {
        val builder=terraDialog().setTitle("DATA RECOVERY FAILED")
            .setMessage("Your previous data could not be restored. "+
                (RestoreRecovery.failure?.message?.let{"$it. "} ?: "")+
                "Nothing was deleted. Do not clear application data.")
            .setPositiveButton("RETRY"){_,_->startRecovery()}
            .setNegativeButton("CONTINUE WITH CURRENT DATA"){_,_->confirmAbandonRecovery()}
        if(TerraArchive(this).hasRecoveryFile())
            builder.setNeutralButton("SAVE RECOVERY FILE"){_,_->
                runCatching {
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type="application/zip"
                        putExtra(Intent.EXTRA_TITLE,"terra-recovery.zip")
                    },REQUEST_RECOVERY_FILE)
                }.onFailure {showRecoveryFailed()}
            }
        showRecoveryDialog(builder.create())
    }

    private fun confirmAbandonRecovery() {
        showRecoveryDialog(terraDialog().setTitle("CONTINUE WITH CURRENT DATA?")
            .setMessage("Your current data may be only partly restored. The recovery file "+
                "and saved originals are kept on this device.")
            .setPositiveButton("CONTINUE"){_,_->
                runCatching{TerraArchive(this).abandonRecovery()}
                    .onSuccess{RestoreRecovery.clearFailure();recreate()}
                    .onFailure{showRecoveryFailed()}
            }
            .setNegativeButton("BACK"){_,_->showRecoveryFailed()}.create())
    }

    private fun saveRecoveryFile(uri:Uri?) {
        fun back() {
            if(recoveryMode && !RestoreRecovery.running && TerraArchive.restorePending(this))
                showRecoveryFailed()
        }
        if(uri==null) {back();return}
        Thread {
            val saved=runCatching {
                contentResolver.openOutputStream(uri)?.use{TerraArchive(this).copyRecoveryFile(it)}
                    ?:error("Cannot write file")
            }
            runOnUiThread {
                if(isFinishing || isDestroyed)return@runOnUiThread
                android.widget.Toast.makeText(this,
                    if(saved.isSuccess)"Recovery file saved" else "Recovery file could not be saved",
                    android.widget.Toast.LENGTH_LONG).show()
                back()
            }
        }.start()
    }

    private fun reportExport(result:Result<TerraArchive.BackupPreview>) {
        result.onSuccess {summary->
            val missing=summary.missing.size
            status.text="BACKUP / EXPORTED AND VERIFIED"+
                if(missing>0)" / $missing MEDIA MISSING" else ""
            if(missing>0)terraDialog().setTitle("BACKUP VERIFIED — MEDIA MISSING")
                .setMessage("The backup was verified, but $missing media files referenced by "+
                    "your journal were not found on this device and are not included.")
                .setPositiveButton("OK",null).show()
        }.onFailure {
            status.text="BACKUP / NOT VERIFIED — DO NOT RELY ON THIS FILE"
            terraDialog().setTitle("BACKUP NOT VERIFIED")
                .setMessage("Do not rely on this file. "+(it.message?:""))
                .setPositiveButton("OK",null).show()
        }
    }

    /** Once per process: bring back completed places that older releases evicted. */
    private fun repairCompletedPins() {
        if(!GlobalObjectiveStore.claimRepair())return
        globalObjectiveWorker.execute {
            val restored=runCatching {
                globalObjectiveStore.restoreCompletedPins(FieldNotes(applicationContext).load())
            }.getOrDefault(0)
            if(restored>0)runOnUiThread{if(!isFinishing && !isDestroyed)refresh()}
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        offline=getSharedPreferences("terra_privacy_v1",Context.MODE_PRIVATE).getBoolean("offline",false)
        TerraNetwork.offline=offline
        MapMarkerPolicy.iconOpacity=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
            .getInt("icon_opacity",MapMarkerPolicy.DEFAULT_OPACITY)
        MapMarkerPolicy.iconScale=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).getInt("icon_scale",100)
        discoveryProfile=DiscoveryPreferences.load(this)
        // An interrupted restore is rolled back BEFORE any store is loaded, off
        // the main thread. A previous Activity's active import is waited out too.
        if(TerraArchive.importInProgress || TerraArchive.restorePending(this)) {
            enterRecovery(savedInstanceState)
            return
        }
        try {DiscoveryStore(this).load()}
        catch(error:Exception) {
            android.util.Log.e("TERRA","Discovery history unavailable",error)
            showHistoryUnavailable(savedInstanceState)
            return
        }
        Thread{runCatching{TerraArchive(applicationContext).cleanStaging()}}.start()
        attachmentNoteTime=savedInstanceState?.getLong("attachment_note_time")?.takeIf{it!=0L}
        objectiveMediaTarget=savedInstanceState?.getString("objective_media_target")
        objectivePhotoTargetId=savedInstanceState?.getString("objective_photo_target")
        objectivePhotoPermissionId=savedInstanceState?.getString("objective_photo_permission")
        savedInstanceState?.getString("objective_camera_uri")?.let { cameraUri=Uri.parse(it) }
        savedInstanceState?.getString("snap_camera_uri")?.let {snapCameraUri=Uri.parse(it)}
        snapCaptureKind=savedInstanceState?.getString("snap_capture_kind")
        if(savedInstanceState?.containsKey("snap_fix_lat")==true) {
            snapPhotoFix=android.location.Location("snap").apply{
                latitude=savedInstanceState.getDouble("snap_fix_lat")
                longitude=savedInstanceState.getDouble("snap_fix_lon")
                accuracy=savedInstanceState.getFloat("snap_fix_accuracy")
                time=savedInstanceState.getLong("snap_fix_time")
            }
        }
        val restored=savedInstanceState?.getString("snap_draft_filename")
        val restoredKind=savedInstanceState?.getString("snap_draft_kind")
        if(restored!=null && restoredKind!=null && File(filesDir,restored).isFile)
            snapDraft=SnapDraft(restored,restoredKind,
                savedInstanceState.getString("snap_draft_title")?:"Quick capture")
        if(snapDraft==null) {
            val draft=getSharedPreferences("terra_snap_draft_v1",Context.MODE_PRIVATE)
            val filename=draft.getString("file",null)
            val kind=draft.getString("kind",null)
            if(filename!=null && kind!=null &&
                !filename.contains("/") && !filename.contains("\\") &&
                File(filesDir,filename).isFile)
                snapDraft=SnapDraft(filename,kind,
                    draft.getString("title","Quick capture")?:"Quick capture")
        }
        if(savedInstanceState?.containsKey("field_photo_lat")==true &&
           savedInstanceState.containsKey("field_photo_lon")) {
            attachmentPoint=GeoPoint(
                savedInstanceState.getDouble("field_photo_lat"),
                savedInstanceState.getDouble("field_photo_lon"))
        }
        window.statusBarColor = olive
        window.navigationBarColor = olive
        Configuration.getInstance().userAgentValue = packageName
        store = DiscoveryStore(this)
        fieldNotes=FieldNotes(this)
        objectiveStore=ObjectiveStore(this)
        objectiveStore.restorePublicDestinations()
        journeyStore=JourneyStore(this)
        metroStations.addAll(TransitStations(this).load())
        objectiveStore.enabled=true
        getSharedPreferences("terra_layer_filters",Context.MODE_PRIVATE).let {prefs->
            (objectiveLayerCategories+EventPolicy.categories+setOf("OTHER","ANCHORS","ESTIMATES","FOOTPATHS","GRID","BEACH_ACCESS"))
                .forEach{layerFilters[it]=prefs.getBoolean(it,true)}
            layerFilters["METRO"]=prefs.getBoolean("explore_metro",false)
        }
        notes.addAll(fieldNotes.load())
        pathStore = PathStore(this)
        segments.addAll(pathStore.load())
        records.addAll(store.load())
        repairCompletedPins()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(olive); fitsSystemWindows = true }
        window.statusBarColor=ExpeditionThemes.current.dark
        window.navigationBarColor=ExpeditionThemes.current.dark
        sensors=getSystemService(Context.SENSOR_SERVICE) as SensorManager
        compassEnabled=sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)!=null
        val rotationPrefs=getSharedPreferences("terra_map_orientation_v1",Context.MODE_PRIVATE)
        mapRotationMode=MapRotationMode.restore(rotationPrefs.getString("rotation_mode",null),
            rotationPrefs.getBoolean("heading_up",false),compassEnabled)
        compassView=label("N ---°",10,sand)
        weatherView=label("--°",10,sage)
        val cachedTemperature=if(BuildConfig.PLAY_DISTRIBUTION)Int.MIN_VALUE else weatherPrefs.getInt("last_temperature",Int.MIN_VALUE)
        expeditionHeader=ExpeditionHeaderView(this,
            onDayNight={toggleDayNight()},
            onExplore={showObjectives()},
            onExpeditions={showOperations()},
            onMap={chooseMapSource()},
            onSolar={showSolarDetails()},
            onNorth={status.text=when(mapRotationMode) {
                MapRotationMode.NORTH -> "NORTH-UP / CONTROL ON LEFT"
                MapRotationMode.COMPASS -> "COMPASS FOLLOW / CONTROL ON LEFT"
                MapRotationMode.FREE -> "FREE ROTATION / CONTROL ON LEFT"
            }}
        ).also {
            if(cachedTemperature!=Int.MIN_VALUE)it.temperature=cachedTemperature
            mapChrome.add(it)
            root.addView(it,LinearLayout.LayoutParams(-1,dp(58)))
        }
        // The status text remains available to services; no extra row obscures the map.
        status=label("GPS OFFLINE  |  FOG 82%  |  R 20m",10,sage).apply{
            setPadding(dp(12),dp(1),dp(8),dp(3))
            setBackgroundColor(ExpeditionThemes.current.dark)
        }
        status.gravity=Gravity.END or Gravity.CENTER_VERTICAL
        status.isSingleLine=true
        status.ellipsize=android.text.TextUtils.TruncateAt.END
        val statusRow=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setBackgroundColor(ExpeditionThemes.current.dark)
        }
        statusRow.addView(status,LinearLayout.LayoutParams(0,dp(23),1f))
        statusRow.addView(action("▤ LAYERS").apply{
            contentDescription="Map Layers"
            textSize=10f
            setTextColor(sand)
            background=GradientDrawable().apply{
                cornerRadius=dp(4).toFloat()
                setColor(ExpeditionThemes.current.surface)
            }
            setOnClickListener{showOverlayFilters()}
        },LinearLayout.LayoutParams(dp(84),dp(22)).apply{
            setMargins(dp(2),0,dp(8),0)
        })
        mapChrome.add(statusRow)
        root.addView(statusRow,LinearLayout.LayoutParams(-1,dp(23)))
        // Display initial attribution adjacent to, never on top of, the map.
        // OSM permits automatic collapse after five seconds; the full sources
        // and licence links remain permanently accessible in Settings > Data.
        val startupCredit=label("© OpenStreetMap contributors · © OpenMapTiles · OpenFreeMap",9,sand).apply {
            setBackgroundColor(ExpeditionThemes.current.dark)
            gravity=Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(8),dp(2),dp(8),dp(2))
            maxLines=2
            contentDescription="Map data credits. Full licences in Settings, Data, Map sources."
            setOnClickListener{showMapCredits()}
        }
        val hideCredit=Runnable{startupCredit.visibility=View.GONE}
        startupCredit.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View) {
                if(v.visibility==View.VISIBLE)v.postDelayed(hideCredit,5500L)
            }
            override fun onViewDetachedFromWindow(v:View){v.removeCallbacks(hideCredit)}
        })
        root.addView(startupCredit,LinearLayout.LayoutParams(-1,-2))
        map = FreeRotationMapView(this,
            canRotate={mapRotationMode==MapRotationMode.FREE && (mode=="VIEW" || mode=="MOVE")},
            canTilt={vectorBasemap?.isAvailable()==true},
            onRotate={northAnimation?.cancel();followUser=false
                updateMiniCompass()
                if(::followButton.isInitialized)followButton.text="LOCATE ○"
            },
            onTilt={dy->
                val next=((if(tiltedMap)freePitch else 0.0)-dy/dp(1).coerceAtLeast(1)*.34)
                    .coerceIn(0.0,FreeCameraGesture.MAX_PITCH)
                tiltedMap=next>0.0
                if(tiltedMap)freePitch=next
                applyPitch(next)
            },
            onTouch={cameraFlight?.cancel();cameraFlight=null},
            onMove={if(mode=="VIEW")releaseCamera()}).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setUseDataConnection(!offline)
            
            setMaxZoomLevel((TileSourceFactory.MAPNIK.maximumZoomLevel+2).coerceAtMost(22).toDouble())
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            if(mapRotationMode==MapRotationMode.FREE)
                setMapOrientation(MapHeadingPolicy.normalize(rotationPrefs.getFloat("free_angle",0f)),false)
            // Reopen where the user was last exploring. A fresh install
            // starts on a neutral world view, not the developer's Dubai map.
            val viewPrefs=getSharedPreferences("terra_map_view_v1",Context.MODE_PRIVATE)
            val lat=viewPrefs.getString("lat",null)?.toDoubleOrNull()
            val lon=viewPrefs.getString("lon",null)?.toDoubleOrNull()
            if(lat!=null && lon!=null && lat in -85.0..85.0 && lon in -180.0..180.0) {
                controller.setZoom(viewPrefs.getFloat("zoom",12f).toDouble()
                    .coerceIn(2.5,22.0))
                controller.setCenter(GeoPoint(lat,lon))
            } else {
                controller.setZoom(3.0)
                controller.setCenter(GeoPoint(18.0,0.0))
            }
        }
        // Normal play: reuse the actual lists (no 3,500-item filter/copy on
        // every map animation frame). The time-machine still filters as before.
        fogOverlay = DiscoveryFogOverlay(
            {if(historyCutoff==null)records else records.filter{it.timestamp<=historyCutoff!!}},
            {if(historyCutoff==null)demo else emptyList()},
            {if(historyCutoff==null)segments else emptyList()}
        )
        // First install: hide GPS route line, keep map reveal. A user who
        // explicitly enables ROUTE retains their choice after restart.
        fogOverlay.showRoute=getSharedPreferences(
            "terra_display_options_v1",Context.MODE_PRIVATE)
            .getBoolean("route_enabled",false)
        val mistPrefs=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
        fogOverlay.atmosphericMist=mistPrefs.getBoolean("atmospheric_mist",false)
        if(!mistPrefs.getBoolean("fog_hides_places",false))mistPrefs.edit().putBoolean("fog_hides_places",true).apply {
            if(mistPrefs.contains("fog_strength"))putInt("fog_strength",MistPolicy.denser(mistPrefs.getInt("fog_strength",0)))
        }.apply()
        fogOverlay.opacity=MistPolicy.restore(
            mistPrefs.getInt("fog_strength",-1).takeIf {it>=0},
            mistPrefs.getInt("mist_opacity",160))
        // Normal map actions get first refusal. Only an unhandled tap dismisses selection.
        map.overlays.add(object:Overlay() {
            override fun onSingleTapConfirmed(e:MotionEvent,mapView:MapView):Boolean {
                if(mode!="VIEW" || measure)return false
                return dismissMapSelection()
            }
        })
        map.overlays.add(fogOverlay)
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {if(!shadow)drawWalk(canvas,mapView)}
        })
        val hasInitialPosition=restoreLastKnownFix()
        if(hasInitialPosition &&
            !getSharedPreferences("terra_map_view_v1",Context.MODE_PRIVATE)
                .contains("lat")) {
            fogOverlay.currentPosition?.let {
                map.controller.setZoom(15.0)
                map.controller.setCenter(it)
            }
        }
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow)return
                val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color=Color.argb(160,212,196,134)
                    strokeWidth=dp(4).toFloat();style=Paint.Style.STROKE
                    strokeCap=Paint.Cap.ROUND
                    pathEffect=android.graphics.DashPathEffect(floatArrayOf(dp(7).toFloat(),dp(6).toFloat()),0f)
                }
                if(!layerVisible("ESTIMATES"))return
                // Map-matched guesses: visible dashed indication ONLY; no fog erase.
                inferredPaths.filter {historyCutoff==null || it.endTime<=historyCutoff!!}
                    .forEach {candidate->
                    val path=android.graphics.Path()
                    candidate.points.forEachIndexed {i,pos->
                        val p=mapView.projection.toPixels(GeoPoint(pos.first,pos.second),Point())
                        if(i==0)path.moveTo(p.x.toFloat(),p.y.toFloat()) else path.lineTo(p.x.toFloat(),p.y.toFloat())
                    }
                    canvas.drawPath(path,ink)
                    val lastPoint=candidate.points.getOrNull(candidate.points.size/2)
                    if(lastPoint!=null) {
                        val labelPt=mapView.projection.toPixels(
                            GeoPoint(lastPoint.first,lastPoint.second),Point())
                        val textInk=Paint(Paint.ANTI_ALIAS_FLAG).apply{
                            color=Color.rgb(235,213,141)
                            textSize=dp(9).toFloat()
                            textAlign=Paint.Align.CENTER
                        }
                        canvas.drawText("EST "+candidate.confidence+"/100",
                            labelPt.x.toFloat(),labelPt.y.toFloat()-dp(6),textInk)
                    }
                }
                // Short-lived weak Fused estimates, drawn as outlines, never
                // mistaken for already-visited territory.
                val now=System.currentTimeMillis()
                uncertainGps.filter{now-it.second<90000L}.forEach{(point,_)->
                    val px=mapView.projection.toPixels(point,Point())
                    val ring=Paint(Paint.ANTI_ALIAS_FLAG).apply{
                        color=Color.argb(140,235,185,105)
                        style=Paint.Style.STROKE
                        strokeWidth=dp(1).toFloat()
                        pathEffect=android.graphics.DashPathEffect(
                            floatArrayOf(dp(3).toFloat(),dp(4).toFloat()),0f)
                    }
                    canvas.drawCircle(px.x.toFloat(),px.y.toFloat(),dp(10).toFloat(),ring)
                }
            }
        })
        map.overlays.add(object:Overlay() {
            override fun onSingleTapConfirmed(e:MotionEvent,mapView:MapView):Boolean {
                if(mode!="VIEW")return false
                val pos=fogOverlay.currentPosition ?: return false
                val pixel=mapView.projection.toPixels(pos,Point())
                val distance=kotlin.math.hypot((e.x-pixel.x).toDouble(),(e.y-pixel.y).toDouble())
                if(distance>dp(25))return false
                if(measure){recordRulerPoint(pos);return true}
                setMyLocation();return true
            }
        })
        map.overlays.add(object : Overlay() {
            override fun onSingleTapConfirmed(event:MotionEvent,mapView:MapView):Boolean {
                if(mode!="VIEW") return false
                val clicked=fieldMarkAt(map.screenTouch(event))
                if(measure) {
                    val point=clicked?.let{GeoPoint(it.latitude,it.longitude)}
                        ?: mapView.projection.fromPixels(event.x.toInt(),event.y.toInt())
                            .let{GeoPoint(it.latitude,it.longitude)}
                    recordRulerPoint(point)
                    return true
                }
                if(clicked!=null) {showExisting(clicked);return true}
                return false
            }
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow || measurePoints.isEmpty())return
                val a=mapView.projection.toPixels(measurePoints[0],Point())
                val x=a.x.toFloat();val y=a.y.toFloat()
                val outline=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style=Paint.Style.STROKE
                    color=Color.argb(245,12,18,18)
                    strokeCap=Paint.Cap.ROUND
                    strokeWidth=dp(8).toFloat()
                    setShadowLayer(dp(3).toFloat(),0f,dp(1).toFloat(),Color.BLACK)
                }
                val luminous=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color=ExpeditionThemes.current.gold
                    strokeWidth=dp(4).toFloat()
                    strokeCap=Paint.Cap.ROUND
                    style=Paint.Style.STROKE
                }
                canvas.drawCircle(x,y,dp(6).toFloat(),outline)
                canvas.drawCircle(x,y,dp(5).toFloat(),luminous)
                if(measurePoints.size==2) {
                    val b=mapView.projection.toPixels(measurePoints[1],Point())
                    val bx=b.x.toFloat();val by=b.y.toFloat()
                    canvas.drawLine(x,y,bx,by,outline)
                    canvas.drawLine(x,y,bx,by,luminous)
                    canvas.drawCircle(bx,by,dp(6).toFloat(),outline)
                    canvas.drawCircle(bx,by,dp(5).toFloat(),luminous)
                    val metres=gap(measurePoints[0],measurePoints[1])
                    val caption=if(metres>=1000f)
                        "%.2f km".format(java.util.Locale.US,metres/1000f)
                        else "%.0f m".format(java.util.Locale.US,metres)
                    val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style=Paint.Style.FILL
                        color=ExpeditionThemes.current.light
                        textSize=dp(14).toFloat()
                        textAlign=Paint.Align.CENTER
                        typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD)
                    }
                    val midX=(x+bx)/2f
                    val midY=(y+by)/2f-dp(15)
                    val tw=ink.measureText(caption)
                    val rect=android.graphics.RectF(
                        midX-tw/2f-dp(12),midY-dp(20),
                        midX+tw/2f+dp(12),midY+dp(7))
                    val back=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color=ExpeditionThemes.current.dark
                        setShadowLayer(dp(3).toFloat(),0f,dp(2).toFloat(),Color.BLACK)
                    }
                    canvas.drawRoundRect(rect,dp(8).toFloat(),dp(8).toFloat(),back)
                    back.clearShadowLayer()
                    back.style=Paint.Style.STROKE
                    back.strokeWidth=dp(1).toFloat()
                    back.color=ExpeditionThemes.current.gold
                    canvas.drawRoundRect(rect,dp(8).toFloat(),dp(8).toFloat(),back)
                    canvas.drawText(caption,midX,midY,ink)
                }
            }
        })
        map.overlays.add(object : Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow || pending.isEmpty()) return
                val red=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color=Color.rgb(239,72,65);strokeWidth=3f;style=Paint.Style.STROKE
                }
                val dot=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(239,72,65)}
                var prev:Point?=null
                pending.forEach { p ->
                    val next=mapView.projection.toPixels(p,Point())
                    canvas.drawCircle(next.x.toFloat(),next.y.toFloat(),5f,dot)
                    prev?.let { canvas.drawLine(it.x.toFloat(),it.y.toFloat(),next.x.toFloat(),next.y.toFloat(),red) }
                    prev=next
                }
            }
            override fun onLongPress(e:MotionEvent,mapView:MapView):Boolean {
                // Never show the radial menu during SNAP placement or Journey
                // planning; those modes own map selection gestures exclusively.
                if(!MapTouchPolicy.canOpenRadialMenu(mode))
                    return MapTouchPolicy.usesTapToSelect(mode)
                val p=mapView.projection.fromPixels(e.x.toInt(),e.y.toInt())
                if(measure) {
                    recordRulerPoint(GeoPoint(p.latitude,p.longitude))
                    return true
                }
                showRadialMenu(e.x.toInt(),e.y.toInt(),GeoPoint(p.latitude,p.longitude))
                return true
            }
        })
        map.overlays.add(object : Overlay() {
            private var touchStartX=0f
            private var touchStartY=0f
            override fun onTouchEvent(event:MotionEvent,mapView:MapView):Boolean {
                if(mode!="VIEW")return false
                if(event.actionMasked==MotionEvent.ACTION_DOWN) {
                    touchStartX=event.x
                    touchStartY=event.y
                }
                // A tiny hand wobble while tapping the map must not disable
                // position lock. Only a real drag releases the follow mode.
                if(followUser && (event.actionMasked==MotionEvent.ACTION_POINTER_DOWN ||
                    (event.actionMasked==MotionEvent.ACTION_MOVE &&
                    event.pointerCount==1 &&
                    kotlin.math.hypot((event.x-touchStartX).toDouble(),
                        (event.y-touchStartY).toDouble())>dp(22)))) {
                    followUser=false
                    // Panning pauses auto-centering, not the compass lock:
                    // a small accidental drag should not reset orientation.
                    if(headingUp)status.text="HEADING-UP / PAN PAUSED / TAP LOCATE TO FOLLOW"
                    if(::followButton.isInitialized)followButton.text="LOCATE ○"
                }
                return false
            }
        })
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow || lasso.isEmpty())return
                val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color=sand;strokeWidth=dp(2).toFloat();style=Paint.Style.STROKE
                }
                val line=android.graphics.Path()
                lasso.forEachIndexed{i,p->
                    val pixel=mapView.projection.toPixels(p,Point())
                    if(i==0)line.moveTo(pixel.x.toFloat(),pixel.y.toFloat())
                    else line.lineTo(pixel.x.toFloat(),pixel.y.toFloat())
                    if(i==0 || i==lasso.lastIndex)canvas.drawCircle(pixel.x.toFloat(),pixel.y.toFloat(),dp(2).toFloat(),ink)
                }
                if(lassoFinished && lasso.size>=3)line.close()
                canvas.drawPath(line,ink)
            }
        })
        map.overlays.add(object : Overlay() {
            private var strokeLast: GeoPoint? = null
            private var multitouchGesture = false
            private var paintStart: GeoPoint? = null
            private var paintStarted = false
            private val brushPreview=ArrayList<GeoPoint>(128)

            private fun appendBrushPoint(point:GeoPoint) {
                val previous=brushPreview.lastOrNull()
                if(previous==null) {
                    brushPreview.add(point)
                    return
                }
                val distance=gap(previous,point)
                if(distance<.4f)return
                val stride=(radius*.28f).coerceAtLeast(1.5f)
                // Keep the end of long strokes instead of silently dropping
                // all samples after the original fixed-size cap.
                if(brushPreview.size>=1800) {
                    val last=brushPreview.last()
                    val compact=brushPreview.filterIndexed{index,_->index%2==0}
                    brushPreview.clear()
                    brushPreview.addAll(compact)
                    if(brushPreview.last()!=last)brushPreview.add(last)
                }
                val remaining=1800-brushPreview.size
                val steps=kotlin.math.ceil(distance/stride).toInt()
                    .coerceIn(1,minOf(remaining,250))
                for(i in 1..steps) {
                    val t=i.toFloat()/steps
                    brushPreview.add(GeoPoint(
                        FluidBrushSampling.lerp(previous.latitude,point.latitude,t),
                        FluidBrushSampling.lerp(previous.longitude,point.longitude,t)))
                }
            }
            override fun onTouchEvent(event: MotionEvent, mapView: MapView): Boolean {
                if(mode=="PAINT" || mode=="ERASE") {
                    if(event.actionMasked==MotionEvent.ACTION_POINTER_DOWN || event.pointerCount>1) {
                        multitouchGesture=true
                        strokeLast=null
                        paintStart=null
                        paintStarted=false
                        brushPreview.clear()
                        fogOverlay.cancelFluidReveal(mapView)
                        mapView.postInvalidateOnAnimation()
                        return false // Let osmdroid handle two-finger pan and pinch zoom.
                    }
                    if(multitouchGesture) {
                        if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL)multitouchGesture=false
                        return false // Do not resume painting mid-gesture.
                    }
                } else multitouchGesture=false
                // A prior non-VIEW check swallowed ACTION_UP for both SNAP
                // and Journey before osmdroid could recognize a normal tap.
                // Only manual drawing tools may consume raw gesture events.
                if(!MapTouchPolicy.drawsWithRawTouch(mode))return false
                if(mode=="LASSO") {
                    if(event.pointerCount>1)return true
                    val location=mapView.projection.fromPixels(event.x.toInt(),event.y.toInt())
                    val geo=GeoPoint(location.latitude,location.longitude)
                    when(event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            lassoFinished=false
                            lasso.clear()
                            confirmButton.visibility=View.GONE
                            lasso.add(geo)
                            status.text="LASSO / TRACE A FREEHAND AREA"
                            refresh()
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val last=lasso.lastOrNull()
                            if(last==null || gap(last,geo)>2.5f) {
                                if(lasso.size<1200)lasso.add(geo)
                                refresh()
                            }
                        }
                        MotionEvent.ACTION_UP -> {
                            if(lasso.size>=3) {
                                lasso.add(geo)
                                lassoFinished=true
                                confirmButton.contentDescription="Confirm lasso"
                                confirmButton.visibility=View.VISIBLE
                                status.text="LASSO / REVIEW OUTLINE THEN CONFIRM"
                            } else {lasso.clear();lassoFinished=false;status.text="LASSO / DRAW A LARGER AREA"}
                            refresh()
                        }
                        MotionEvent.ACTION_CANCEL -> {lasso.clear();lassoFinished=false;confirmButton.visibility=View.GONE;refresh()}
                    }
                    return true
                }
                if(event.actionMasked==MotionEvent.ACTION_UP ||
                    event.actionMasked==MotionEvent.ACTION_CANCEL) {
                    if(mode=="PAINT" && paintStart!=null) {
                        if(event.actionMasked==MotionEvent.ACTION_UP) {
                            val pt=mapView.projection.fromPixels(
                                event.x.toInt(),event.y.toInt())
                            val endPoint=GeoPoint(pt.latitude,pt.longitude)
                            if(brushPreview.isEmpty())brushPreview.add(paintStart!!)
                            appendBrushPoint(endPoint)
                            fogOverlay.moveFluidReveal(mapView,event.x,event.y)
                            // The original code serialized the entire history
                            // and reblurred all fog points for EVERY drag event.
                            // Commit the undo snapshot + both stores ONCE per
                            // complete stroke, not on each MotionEvent.
                            pushMark()
                            val spacing=(radius*.28f).coerceAtLeast(2.5f)
                            val savedPoints=ArrayList<GeoPoint>()
                            for(point in brushPreview) {
                                if(savedPoints.isEmpty() ||
                                    gap(savedPoints.last(),point)>=spacing)
                                    savedPoints.add(point)
                            }
                            val last=brushPreview.last()
                            if(savedPoints.isNotEmpty() && gap(savedPoints.last(),last)>1f)
                                savedPoints.add(last)
                            val stamp=System.currentTimeMillis()
                            val committed=ArrayList<DiscoveryPoint>(savedPoints.size)
                            savedPoints.forEachIndexed{index,p->
                                committed.add(DiscoveryPoint(
                                    p.latitude,p.longitude,true,stamp+index))
                                if(index>0) {
                                    val previous=savedPoints[index-1]
                                    segments.add(ManualSegment(previous.latitude,
                                        previous.longitude,p.latitude,p.longitude))
                                }
                            }
                            // One atomic append preserves GPS fixes written
                            // by the tracking service while the pen is moving.
                            if(committed.isNotEmpty()) {
                                // Persist the small stroke journal immediately;
                                // merge into the historical JSON off the UI
                                // thread to keep subsequent gestures responsive.
                                store.addAllDeferred(committed)
                                records.addAll(committed)
                            }
                            if(savedPoints.size>1)pathStore.save(segments)
                            fogOverlay.endFluidReveal(mapView)
                            fogOverlay.invalidateData()
                        } else fogOverlay.cancelFluidReveal(mapView)
                        brushPreview.clear()
                        refresh()
                    }
                    paintStart=null;paintStarted=false;strokeLast=null
                    return true
                }
                if(event.actionMasked!=MotionEvent.ACTION_DOWN && event.actionMasked!=MotionEvent.ACTION_MOVE)return false
                val projected=mapView.projection.fromPixels(event.x.toInt(),event.y.toInt())
                val geo=GeoPoint(projected.latitude,projected.longitude)
                if(mode=="PATH") {
                    if(event.actionMasked==MotionEvent.ACTION_DOWN) {
                        pending.add(geo)
                        confirmButton.visibility=if(pending.size>=2) View.VISIBLE else View.GONE
                        status.text="PATH / ${pending.size} VERTICES / CONFIRM"
                        refresh()
                    }
                    return true
                }
                if (mode == "PAINT") {
                    if(event.actionMasked==MotionEvent.ACTION_DOWN) {
                        // Freeze the camera before creating the brush's projected bitmap.
                        followUser=false
                        if(::followButton.isInitialized)followButton.text="LOCATE ○"
                        paintStart=geo
                        paintStarted=false
                        strokeLast=null
                        brushPreview.clear()
                        brushPreview.add(geo)
                        fogOverlay.beginFluidReveal(mapView,event.x,event.y)
                        mapView.postInvalidateOnAnimation()
                        return true
                    }
                    // Preview in the map's existing fog layer without touching
                    // permanent discoveries or JSON. The whole stroke is
                    // persisted only on ACTION_UP.
                    if(paintStart!=null) {
                        // MotionEvent may batch historical touch points.
                        // Interpolate each segment before saving so rapid
                        // swipes cannot create disconnected reveal islands.
                        for(index in 0 until event.historySize) {
                            val hx=event.getHistoricalX(index)
                            val hy=event.getHistoricalY(index)
                            val hit=mapView.projection.fromPixels(hx.toInt(),hy.toInt())
                            appendBrushPoint(GeoPoint(hit.latitude,hit.longitude))
                            fogOverlay.moveFluidReveal(mapView,hx,hy)
                        }
                        appendBrushPoint(geo)
                        fogOverlay.moveFluidReveal(mapView,event.x,event.y)
                        paintStarted=true
                    }
                    return true
                }
                if (mode == "ERASE") {
                    val before = records.size + segments.size
                    records.removeAll {it.manual &&
                        gap(GeoPoint(it.latitude, it.longitude), geo) < radius * 1.5f }
                    segments.removeAll {
                        gap(GeoPoint(it.aLat, it.aLon), geo) < radius * 1.5f ||
                        gap(GeoPoint(it.bLat, it.bLon), geo) < radius * 1.5f
                    }
                    if (records.size + segments.size != before) {
                        // Erase against the current canonical history under
                        // the same lock as incoming foreground GPS fixes.
                        val latest=store.updateAtomic{persisted->
                            persisted.filterNot {it.manual &&
                                gap(GeoPoint(it.latitude,it.longitude),geo)<radius*1.5f
                            }
                        }
                        records.clear();records.addAll(latest)
                        pathStore.save(segments)
                        fogOverlay.invalidateData();refresh()
                    }
                    return true
                }
                return false
            }
        })
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow)return
                MapMarkerPolicy.mapZoom=mapView.zoomLevelDouble
                MapMarkerPolicy.dayDistance=DayDistance.share(VectorCameraPolicy.zoom(mapView.projection.worldMapSize,resources.displayMetrics.density))
                val painter=markerArt
                val width=mapView.width.toFloat()
                val height=mapView.height.toFloat()
                val guided=mode!="JOURNEY_PLAN" && journeyStore.guided
                val journeyIds=if(mode=="JOURNEY_PLAN")journeyDraft.toList()
                    else if(guided)listOfNotNull(journeyStore.next(objectiveStore::completed)) else journeyStore.ids()
                // Compass rotation redraws the entire map. Reject far-away
                // world/Dubai pins by cheap geographic bounds before expensive
                // projection, Paint and canvas operations.
                val camera=mapView.mapCenter
                val radius=GlobalObjectivePolicy.nearbyRadiusMetres(
                    mapView.zoomLevelDouble)*1.4
                val latRange=(radius/111195.0).coerceAtMost(180.0)
                val lonRange=(latRange/
                    kotlin.math.cos(Math.toRadians(camera.latitude))
                        .coerceAtLeast(.12)).coerceAtMost(180.0)
                val activeId=objectiveStore.active
                val pendingId=pendingObjective?.id
                val candidates=allObjectives().filter{it.id==activeId ||
                    it.id==pendingId || it.id in journeyIds || (
                        kotlin.math.abs(it.latitude-camera.latitude)<=latRange &&
                        kotlin.math.abs(((it.longitude-camera.longitude+540)%360)-180)
                            <=lonRange)
                }.filter{objectiveVisible(it) && !hiddenByFog(it) && !unmarkedTower(it) && MapMarkerPolicy.objectiveVisible(mapView.zoomLevelDouble,it.id,
                    it.id==activeId || it.id==pendingId || it.id in journeyIds || it.id==hologramSelection?.id || it.id==movingObjectiveId)}
                // Prefer active, planned, completed and original mission IDs
                // when two catalogs describe the same real-world destination.
                val ordered=ObjectiveViewportOrder.order(candidates,activeId,pendingId,
                    journeyIds.toSet(),objectiveStore::completed) {
                    discoveryProfile.rank(it,GlobalObjectivePolicy.distanceMetres(
                        camera.latitude,camera.longitude,it.latitude,it.longitude))
                }
                val all=GlobalObjectivePolicy.distinct(emptyList(),ordered)
                val destinationId=SpatialLayoutPolicy.selectionId(hologramSelection?.id,pendingId,activeId,dismissedHologramId)
                val buildingDestination=if(mode=="VIEW" && movingObjectiveId==null && destinationId!=null) {
                    hologramSelection ?: all.firstOrNull {it.id==destinationId}
                } else null
                val basemap=vectorBasemap
                basemap?.selectDestination(buildingDestination)
                val hologram=basemap?.hologramFor(buildingDestination) ?: buildingDestination?.takeIf {
                    hologramHost.isLaidOut && hologramCard!=null
                }?.let {BuildingHologram(it,null)}
                buildingHologram?.update(hologram)
                buildingHologram?.updatePresentation(hologramCamera())
                val floating=basemap?.isAvailable()==true && mode=="VIEW" && movingObjectiveId==null
                val floatingTargets=if(floating)all.filter { o->
                    o.id!=hologram?.objective?.id || hologram?.building==null && hologram?.area==null
                } else emptyList()
                val qualified=if(floating) {
                    val viewCamera=basemap?.hologramCamera()
                    val zoom=mapView.zoomLevelDouble
                    floatingTargets.asSequence().filter {o->
                        val important=o.id==activeId || o.id in journeyIds || o.id==destinationId
                        MapMarkerPolicy.objectiveVisible(zoom,o.id,important) &&
                            viewCamera?.project(o.latitude,o.longitude,0.0)?.let {p->
                                p.x in -24f..(width+24f) && p.y in -24f..(height*1.25f)
                            }==true
                    }.take(MapMarkerPolicy.budget(zoom)+journeyIds.size).toList()
                } else emptyList()
                basemap?.prepareFloatingObjectives(qualified)
                buildingHologram?.updateMarkers(qualified.mapNotNull {o->
                    basemap?.floatingObjective(o,o.id==activeId || o.id in journeyIds)
                })
                drawExpedition(canvas,mapView)
                // Plan line is a straight visual sequence, NOT a navigable road.
                // Draw beneath all objective markers to keep numbers readable.
                if(journeyIds.size>=2) {
                    val objectiveById=all.associateBy{it.id}
                    val points=journeyIds.mapNotNull{id->
                        objectiveById[id]?.let{o->
                            mapView.projection.toPixels(GeoPoint(o.latitude,o.longitude),Point())
                        }
                    }
                    val dark=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color=Color.argb(235,15,20,21)
                        strokeWidth=dp(8).toFloat()
                        strokeCap=Paint.Cap.ROUND
                        style=Paint.Style.STROKE
                    }
                    val bright=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color=ExpeditionThemes.current.gold
                        strokeWidth=dp(3).toFloat()
                        strokeCap=Paint.Cap.ROUND
                        style=Paint.Style.STROKE
                        pathEffect=android.graphics.DashPathEffect(
                            floatArrayOf(dp(11).toFloat(),dp(6).toFloat()),0f)
                    }
                    points.zipWithNext().forEach{(a,b)->
                        val ax=a.x.toFloat();val ay=a.y.toFloat()
                        val bx=b.x.toFloat();val by=b.y.toFloat()
                        canvas.drawLine(ax,ay,bx,by,dark)
                        canvas.drawLine(ax,ay,bx,by,bright)
                        val length=kotlin.math.hypot((bx-ax).toDouble(),
                            (by-ay).toDouble()).toFloat()
                        if(length>dp(24)) {
                            val vx=(bx-ax)/length;val vy=(by-ay)/length
                            val midX=ax+(bx-ax)*.58f
                            val midY=ay+(by-ay)*.58f
                            val size=dp(8).toFloat()
                            val arrow=android.graphics.Path().apply {
                                moveTo(midX+vx*size,midY+vy*size)
                                lineTo(midX-vx*size*.7f-vy*size*.7f,
                                    midY-vy*size*.7f+vx*size*.7f)
                                lineTo(midX-vx*size*.7f+vy*size*.7f,
                                    midY-vy*size*.7f-vx*size*.7f)
                                close()
                            }
                            val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color=ExpeditionThemes.current.light
                                style=Paint.Style.FILL
                            }
                            canvas.drawPath(arrow,fill)
                        }
                    }
                }
                val occupied=mutableListOf<Pair<Float,Float>>()
                val rasterHits=ArrayList<ObjectiveHit>()
                val rendered=ArrayList<ReconObjective>()
                all.forEach {o->
                    val location:GeoPoint?=null
                    val p=mapView.projection.toPixels(location ?: GeoPoint(o.latitude,o.longitude),Point())
                    val x=p.x.toFloat();val y=p.y.toFloat()
                    val selected=objectiveStore.active==o.id || pendingObjective?.id==o.id
                    val journeyIndex=journeyIds.indexOf(o.id)
                    val inJourney=journeyIndex>=0
                    if(floating && !inJourney && (!selected || x in 0f..width && y in 0f..height))
                        return@forEach
                    if(x<0f||y<0f||x>width||y>height) {
                        if(selected) {
                            val cx=width/2f;val cy=height/2f
                            val dx=x-cx;val dy=y-cy
                            val factor=minOf((width/2f-dp(25))/maxOf(kotlin.math.abs(dx),1f),(height/2f-dp(35))/maxOf(kotlin.math.abs(dy),1f))
                            val edgeX=cx+dx*factor
                            val edgeY=cy+dy*factor
                            painter.edge(canvas,edgeX,edgeY,kotlin.math.atan2(dy.toDouble(),dx.toDouble()),true)
                            rasterHits.add(ObjectiveHit(o,map.toMapScreen(edgeX,edgeY)))
                        }
                    } else {
                        // All Journey stops remain visible at low zoom; other
                        // icons are de-cluttered as before.
                        if(!MapMarkerPolicy.objectiveVisible(mapView.zoomLevelDouble,o.id,selected || inJourney || o.id==movingObjectiveId))return@forEach
                        val spacing=dp(MapMarkerPolicy.spacing(mapView.zoomLevelDouble,
                            FoodPricePolicy.isFood(o.category)))
                        if(occupied.any{kotlin.math.hypot((it.first-x).toDouble(),(it.second-y).toDouble())<
                                if(selected || inJourney)dp(28) else if(FoodPricePolicy.isFood(o.category))dp(19) else spacing})
                            return@forEach
                        if(!floating && (hologram?.objective?.id!=o.id || hologram?.building==null)) {
                            val muted=hologram!=null && hologram.objective.id!=o.id && !selected && !inJourney
                            canvas.save()
                            canvas.rotate(-mapView.mapOrientation,x,y)
                            designKitArt.draw(canvas,KitObjectiveCategory.of(o),x,y-dp(11),
                                dp(if(selected)42 else 34).toFloat()*MapMarkerPolicy.iconScale/100f,
                                (255*MapMarkerPolicy.iconOpacity/100f*if(muted).88f else 1f).toInt(),objectiveStore.completed(o.id),
                                selected || nearPosition(o))
                            canvas.restore()
                            val center=map.toMapScreen(x,y)
                            center.offset(0f,-dp(11).toFloat())
                            rasterHits.add(ObjectiveHit(o,center))
                        }
                        rendered.add(o)
                        if(inJourney && !guided) {
                            // Ordered Journey badge: the line between stops is
                            // intentionally NOT painted as a navigable road.
                            val bx=x+dp(14)
                            val by=y-dp(19)
                            val r=dp(10).toFloat()
                            val back=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color=ExpeditionThemes.current.dark
                                style=Paint.Style.FILL
                            }
                            val edge=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color=ExpeditionThemes.current.gold
                                style=Paint.Style.STROKE
                                strokeWidth=dp(2).toFloat()
                            }
                            val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color=ExpeditionThemes.current.light
                                textSize=dp(10).toFloat()
                                typeface=Typeface.DEFAULT_BOLD
                                textAlign=Paint.Align.CENTER
                                style=Paint.Style.FILL
                            }
                            rasterHits.add(ObjectiveHit(o,map.toMapScreen(bx,by)))
                            canvas.drawCircle(bx,by,r,back)
                            canvas.drawCircle(bx,by,r,edge)
                            canvas.drawText((journeyIndex+1).toString(),bx,by+dp(3),ink)
                        }
                        occupied.add(x to y)
                    }
                }
                drawnObjectiveTargets=if(floating)(qualified+rendered+listOfNotNull(buildingDestination)).distinctBy{it.id} else rendered
                rasterObjectiveHits=rasterHits
            }
            override fun onSingleTapConfirmed(event:MotionEvent,mapView:MapView):Boolean {
                if(!objectiveStore.enabled || mode!="VIEW")return false
                val screen=map.screenTouch(event)
                val hit=vectorBasemap?.objectiveAtBuilding(screen,tappableObjectives()) ?: return false
                return selectTappedObjective(hit)
            }
            override fun onLongPress(event:MotionEvent,mapView:MapView):Boolean {
                if(mode!="VIEW")return false
                val screen=map.screenTouch(event)
                val hit=buildingHologram?.hitMarker(screen.x,screen.y) ?: rasterObjectiveAt(screen)
                    ?: vectorBasemap?.objectiveAtBuilding(screen,tappableObjectives())
                    ?: return false
                if(measure)return selectTappedObjective(hit)
                showRadialMenu(event.x.toInt(),event.y.toInt(),GeoPoint(hit.latitude,hit.longitude),hit)
                return true
            }
        })
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow)return
                val point=previewLocation ?: return
                val p=mapView.projection.toPixels(point,Point())
                val brush=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color=sand;style=Paint.Style.STROKE;strokeWidth=dp(2).toFloat()
                }
                canvas.drawCircle(p.x.toFloat(),p.y.toFloat(),dp(22).toFloat(),brush)
                canvas.drawCircle(p.x.toFloat(),p.y.toFloat(),dp(7).toFloat(),brush)
                brush.style=Paint.Style.FILL
                canvas.drawCircle(p.x.toFloat(),p.y.toFloat(),dp(2).toFloat(),brush)
            }
        })
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow)return
                stationHits.clear()
                val zoom=mapView.zoomLevelDouble
                if(!layerVisible("METRO") || zoom<12.5)return
                map.drawInViewport(canvas) {
                    val scale=MapMarkerPolicy.iconScale/100f
                    val separation=dp(MapMarkerPolicy.metroGap(zoom))*maxOf(1f,scale)
                    val camera=vectorBasemap?.hologramCamera()
                    for((code,station) in metroOrdered) {
                        val transfer=code.contains(" / ")
                        if(!MapMarkerPolicy.metroVisible(zoom,transfer))continue
                        val screen=if(camera!=null) {
                            val pos=camera.project(station.lat,station.lon,0.0) ?: continue
                            android.graphics.PointF(pos.x,pos.y)
                        } else uprightMarkerPosition(station.lat,station.lon)
                        val x=screen.x;val y=screen.y
                        if(x<0f || y<0f || x>mapView.width || y>mapView.height)continue
                        if(stationHits.any{(it.x-x)*(it.x-x)+(it.y-y)*(it.y-y)<separation*separation})continue
                        if(buildingHologram?.nearDiscovery(x,y,dp(32)*maxOf(1f,scale))==true)continue
                        val r=dp(if(transfer)12 else 10)*scale
                        val tint=if(transfer)ExpeditionThemes.current.accent else Color.rgb(128,190,213)
                        stationText.style=Paint.Style.FILL
                        stationText.color=MapMarkerPolicy.passive(ExpeditionThemes.current.dark)
                        canvas.drawCircle(x,y,r,stationText)
                        stationText.color=MapMarkerPolicy.passive(tint)
                        stationText.style=Paint.Style.STROKE
                        stationText.strokeWidth=resources.displayMetrics.density*1.15f
                        canvas.drawCircle(x,y,r,stationText)
                        stationText.style=Paint.Style.FILL
                        stationText.textSize=r*1.12f
                        canvas.drawText("M",x,y-(stationText.ascent()+stationText.descent())*.5f,stationText)
                        stationHits.add(StationHit(station,x,y))
                    }
                }
            }
            override fun onSingleTapConfirmed(e:MotionEvent,mapView:MapView):Boolean {
                if(mode!="VIEW" || !layerVisible("METRO"))return false
                val screen=map.screenTouch(e)
                val picked=stationHits.minByOrNull {kotlin.math.hypot(screen.x-it.x,screen.y-it.y)} ?: return false
                if(kotlin.math.hypot(screen.x-picked.x,screen.y-picked.y)>dp(21))return false
                val hit=picked.station
                if(measure)recordRulerPoint(GeoPoint(hit.lat,hit.lon))
                else showTransitStation(picked)
                return true
            }
        })
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow)return
                val showAnchors=layerVisible("ANCHORS")
                if(!showAnchors)return
                map.drawInViewport(canvas) {
                    if(showAnchors) {
                        val prefs=getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
                        for(name in listOf("HOME","OFFICE")) {
                            val lat=prefs.getString(name+"_lat",null)?.toDoubleOrNull()
                            val lon=prefs.getString(name+"_lon",null)?.toDoubleOrNull()
                            if(lat!=null && lon!=null)drawUprightMarker(canvas,lat,lon,name)
                        }
                    }
                }
            }
            override fun onSingleTapConfirmed(event:MotionEvent,mapView:MapView):Boolean {
                if(mode!="VIEW")return false
                val screen=map.screenTouch(event)
                if(layerVisible("ANCHORS")) {
                    val prefs=getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
                    for(name in listOf("HOME","OFFICE")) {
                        val lat=prefs.getString(name+"_lat",null)?.toDoubleOrNull()
                        val lon=prefs.getString(name+"_lon",null)?.toDoubleOrNull()
                        if(lat==null || lon==null || !hitUprightMarker(screen,lat,lon))continue
                        if(measure)recordRulerPoint(GeoPoint(lat,lon)) else showKnownLocationActions(name)
                        return true
                    }
                }
                return false
            }
        })
        // The user's own marks stand upright above the buildings and the fog.
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {if(!shadow)drawFieldMarks(canvas,mapView)}
        })
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(shadow)return
                val upcoming=if(mapView.zoomLevelDouble<9.5)emptyList() else {
                    val now=System.currentTimeMillis()
                    eventPlaces.filter {eventInSight(it) && layerVisible(it.category) && EventPolicy.upcoming(it,now) &&
                        MapMarkerPolicy.eventVisible(mapView.zoomLevelDouble,EventPolicy.imminent(it,now))}
                }
                buildingHologram?.updateEvents(upcoming)
            }
        })
        // Last drawing layer: user location stays above all other markers.
        map.overlays.add(object:Overlay() {
            override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                if(!shadow) {
                    val camera=vectorBasemap?.hologramCamera()
                    if(camera==null || camera.pitch<8.0)fogOverlay.drawCurrentPosition(canvas,mapView)
                    val preview=fogOverlay.livePreview()
                    buildingHologram?.updateUserPosition(preview ?: fogOverlay.currentPosition,
                        if(preview!=null)fogOverlay.previewAccuracy else 0f)
                }
            }
        })
        // The highest-priority tap listener handles temporary map workflows
        // without changing existing single-tap and long-press interactions.
        map.overlays.add(object:Overlay() {
            // Installed last: osmdroid dispatches map taps in reverse overlay
            // order, so selection outranks notes, objectives and transit.
            override fun onSingleTapConfirmed(e:MotionEvent,mapView:MapView):Boolean {
                when(mode) {
                    "SNAP_PICK" -> {
                        val geo=mapView.projection.fromPixels(e.x.toInt(),e.y.toInt())
                        saveSnapAt(GeoPoint(geo.latitude,geo.longitude))
                        return true
                    }
                    "JOURNEY_PLAN" -> {
                        toggleJourneyStopOnMap(e.x,e.y,mapView)
                        return true
                    }
                }
                if(mode!="VIEW")return false
                val screen=map.screenTouch(e)
                val hud=buildingHologram
                val selected=hud?.hit(screen.x,screen.y)
                if(selected!=null && !selected.category.startsWith("EVENT_"))return selectTappedObjective(selected)
                if(selected!=null && !measure)selectedEventGroup?.let {(point,items)->
                    showEventSelection(point,items)
                    return true
                }
                if(!measure)hud?.hitEvent(screen.x,screen.y)?.let {(pos,items)->
                    val visible=items.filter {layerVisible(it.category)}
                    if(visible.isNotEmpty()) {
                        showEventSelection(pos,visible)
                        return true
                    }
                }
                val hit=hud?.hitMarker(screen.x,screen.y) ?: rasterObjectiveAt(screen)
                return hit!=null && objectiveStore.enabled && selectTappedObjective(hit)
            }
            override fun onLongPress(e:MotionEvent,mapView:MapView):Boolean {
                if(MapTouchPolicy.usesTapToSelect(mode))return true
                if(mode!="VIEW")return false
                val screen=map.screenTouch(e)
                val raw=mapView.projection.fromPixels(e.x.toInt(),e.y.toInt())
                val point=vectorBasemap?.groundAt(screen) ?: GeoPoint(raw.latitude,raw.longitude)
                if(measure){recordRulerPoint(point);return true}
                val hit=buildingHologram?.hitMarker(screen.x,screen.y) ?: rasterObjectiveAt(screen)
                    ?: vectorBasemap?.objectiveAtBuilding(screen,tappableObjectives())
                showRadialMenu(e.x.toInt(),e.y.toInt(),point,hit,screen)
                return true
            }
        })
        val mapArea=FrameLayout(this)
        basemapLabels=BasemapLabels.restore(getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
            .getString("basemap_labels",null))
        vectorBasemap=try {
            VectorBasemap(this,map) {visible->
                map.overlayManager.tilesOverlay.isEnabled=false
                atmosphereView?.alpha=if(visible && tiltedMap)mapAtmosphereAlpha(freePitch) else 0f
                map.invalidate()
            }
        } catch(error:LinkageError) {
            android.util.Log.e("TERRA","Vector basemap unavailable",error)
            null
        } catch(error:RuntimeException) {
            android.util.Log.e("TERRA","Vector basemap unavailable",error)
            null
        }
        vectorBasemap?.let { basemap ->
            mapArea.addView(basemap.view,FrameLayout.LayoutParams(-1,-1))
            map.overlays.add(0,object:Overlay() {
                override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
                    if(!shadow){basemap.syncCamera();updateMiniCompass()}
                }
            })
        }
        atmosphereView=View(this).apply {
            background=horizonHaze()
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }.also { sky ->
            mapArea.addView(sky,FrameLayout.LayoutParams(-1,1))
            mapArea.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
                val desired=(mapArea.height*.44f).toInt().coerceAtLeast(1)
                if(sky.layoutParams.height!=desired)sky.layoutParams=sky.layoutParams.apply {height=desired}
                // The last row of the gradient is drawn in its first color.
                sky.clipBounds=android.graphics.Rect(0,0,mapArea.width,desired-2)
            }
        }
        mapArea.addView(map,FrameLayout.LayoutParams(-1,-1))
        val displayPrefs=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
        interfaceTransparency=displayPrefs.getInt("interface_transparency",0).coerceIn(0,75)
        buildingTransparency=displayPrefs.getInt("building_transparency",0).coerceIn(0,100)
        displayPrefs.edit().remove("building_height_step").remove("detailed_towers").remove("living_world").apply()
        tiltedMap=displayPrefs.getBoolean("tilted_map",true)
        freePitch=displayPrefs.getFloat("last_pitch",48f).toDouble()
            .coerceIn(1.0,FreeCameraGesture.MAX_PITCH)
        hologramHost=FrameLayout(this)
        buildingHologram=BuildingHologramView(this,::hologramCamera).also {
            it.isVisited={id->objectiveStore.completed(id)}
            hologramHost.addView(it,FrameLayout.LayoutParams(-1,-1))
        }
        mapArea.addView(hologramHost,FrameLayout.LayoutParams(-1,-1))
        applyPitch(if(tiltedMap)freePitch else 0.0)
        // Tactical grid temporarily disabled.
        // Always-visible ruler overlay with clear and exit actions. It does not
        // change saved map data and only occupies a small strip above the map.
        val measureBar=LinearLayout(this).apply {
            contentDescription=ExpeditionWording.measure
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            visibility=View.GONE
            setPadding(dp(10),dp(4),dp(4),dp(4))
            background=KitChrome.capsule(ExpeditionThemes.current,false,dp(9).toFloat())
        }
        rulerBar=measureBar
        val rulerText=label("Tap the starting point",13,sand).apply{
            maxLines=2
            ellipsize=android.text.TextUtils.TruncateAt.END
        }
        rulerCaption=rulerText
        measureBar.addView(rulerText,LinearLayout.LayoutParams(0,-2,1f))
        measureBar.addView(action("Clear").apply{
            textSize=12f
            setOnClickListener {
                measurePoints.clear()
                updateRulerCaption()
                refresh()
            }
        },LinearLayout.LayoutParams(dp(56),dp(44)).apply{rightMargin=dp(5)})
        measureBar.addView(action("Done").apply{
            textSize=12f
            setOnClickListener{toggleRuler(false)}
        },LinearLayout.LayoutParams(dp(60),dp(44)))
        mapArea.addView(measureBar,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply{
            setMargins(dp(8),dp(58),dp(8),0)
        })
        confirmButton=action("✓").apply {
            visibility=View.GONE
            textSize=22f
            contentDescription="Confirm marked area"
            background=KitChrome.capsule(ExpeditionThemes.current,true,dp(9).toFloat())
        }
        mapArea.addView(confirmButton,FrameLayout.LayoutParams(dp(48),dp(44),Gravity.BOTTOM or Gravity.END).apply{
            rightMargin=dp(8);bottomMargin=dp(42)
        })
        val previewControls=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER
            background=GradientDrawable().apply {
                cornerRadius=dp(12).toFloat();setColor(Color.argb(120,28,40,32))
                setStroke(uiStroke(),Color.argb(80,160,183,140))
            }
            visibility=View.GONE
        }
        previewBar=previewControls
        previewControls.addView(action("× CANCEL").apply {setOnClickListener {clearMapPreview()}},LinearLayout.LayoutParams(0,dp(48),1f))
        previewControls.addView(action("⌖ USE AS DESTINATION").apply {setOnClickListener {
            val point=previewLocation ?: return@setOnClickListener
            val chosen=pendingObjective?.takeIf(PublicExplorationPolicy::allowed)
            if(!GpsDisplayPolicy.validCoordinate(point.latitude,point.longitude)) {
                status.text=PublicExplorationPolicy.UNAVAILABLE;return@setOnClickListener
            }
            val target=chosen ?: objectiveStore.addPlace(
                previewLabel.ifBlank{"Map destination"},point.latitude,point.longitude,"Map search destination")
            objectiveStore.active=target.id
            objectiveStore.enabled=true
            clearMapPreview()
            status.text="ACTIVE DESTINATION / "+target.name.take(32)
            refresh()
        }},LinearLayout.LayoutParams(0,dp(48),1.2f))
        previewControls.addView(action("＋ SAVE PIN").apply {setOnClickListener {
            val point=previewLocation ?: return@setOnClickListener
            if(!GpsDisplayPolicy.validCoordinate(point.latitude,point.longitude))return@setOnClickListener
            notes.add(FieldNote(point.latitude,point.longitude,
                previewLabel.ifBlank{"Saved location"},"POI","Saved from map search",
                System.currentTimeMillis(),"◆"))
            fieldNotes.save(notes)
            clearMapPreview()
            status.text="PIN SAVED / "+terms.journal
            refresh()
        }},LinearLayout.LayoutParams(0,dp(48),1f))
        mapArea.addView(previewControls,FrameLayout.LayoutParams(-1,dp(54),Gravity.BOTTOM))
        // SNAP placement stays visible as a small high-contrast overlay.
        val snapBar=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(8),dp(5),dp(8),dp(5))
            background=tacticalPanel()
            visibility=View.GONE
        }
        snapPickBar=snapBar
        snapBar.addView(label("SNAP / TAP A MAP POSITION",11,sand),
            LinearLayout.LayoutParams(0,dp(42),1f))
        snapBar.addView(action("× CANCEL").apply {
            applyExpeditionStyle(this)
            setOnClickListener{cancelSnapMapPick()}
        },LinearLayout.LayoutParams(dp(100),dp(40)))
        mapArea.addView(snapBar,FrameLayout.LayoutParams(-1,dp(54),Gravity.BOTTOM))
        // A compact floating Journey planning toolbar, not a modal checklist.
        val planBar=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER_VERTICAL
            background=tacticalPanel().apply {alpha=216}
            setPadding(dp(8),dp(5),dp(8),dp(6))
            visibility=View.GONE
        }
        journeyPlanBar=planBar
        val planLabel=label("",12,sand).apply{
            setTypeface(Typeface.DEFAULT,Typeface.BOLD)
            setSingleLine(true)
            ellipsize=android.text.TextUtils.TruncateAt.END
        }
        journeyPlanSummary=planLabel
        planBar.addView(planLabel,LinearLayout.LayoutParams(-1,dp(30)))
        val planButtons=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        fun plannerButton(title:String,run:()->Unit) {
            planButtons.addView(action(title).apply {
                textSize=10f
                applyExpeditionStyle(this)
                setOnClickListener{run()}
            },LinearLayout.LayoutParams(0,dp(43),1f).apply {
                setMargins(dp(2),0,dp(2),0)
            })
        }
        plannerButton("✓ SAVE"){saveJourneyPlan()}
        plannerButton("× CLEAR"){clearJourneyPlan()}
        plannerButton("↕ ORDER"){showJourneyReorder()}
        plannerButton("EXIT"){finishJourneyPlan(false)}
        planBar.addView(planButtons)
        mapArea.addView(planBar,FrameLayout.LayoutParams(-1,dp(85),Gravity.BOTTOM).apply{
            // Leave the independent 44dp interface toggle and its margin free.
            setMargins(dp(10),0,dp(10),dp(60))
        })
        confirmButton.setOnClickListener {
            if(mode=="LASSO"){commitLasso();confirmButton.visibility=View.GONE;return@setOnClickListener}
            pushMark()
            pending.zipWithNext().forEach { (a,b) ->
                segments.add(ManualSegment(a.latitude,a.longitude,b.latitude,b.longitude))
            }
            pathStore.save(segments)
            pending.clear()
            confirmButton.visibility=View.GONE
            status.text="PATH CONFIRMED"
            refresh()
        }
        // The journal tab and its panel form ONE sliding, book-like drawer.
        val journalWidth=dp(230)
        val journalTabWidth=dp(31)
        val journalDrawer=FrameLayout(this)
        markJournalDrawer=journalDrawer
        var journalTabRef:ExpeditionJournalTab?=null
        val drawerPanel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(13),dp(12),dp(13),dp(12))
            background=tacticalPanel()
            clipToOutline=true
        }
        drawerPanel.addView(label(terms.journal,16,sand).apply {
            setTypeface(Typeface.SERIF,Typeface.BOLD)
        })
        fun slideJournal(open:Boolean) {
            journalTabRef?.open=open
            journalDrawer.animate().cancel()
            journalDrawer.animate()
                .translationX(if(open)0f else journalWidth.toFloat())
                .setDuration(360L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.4f))
                .start()
        }
        drawerPanel.addView(action("▤  "+terms.journal).apply {
            applyExpeditionStyle(this)
            setOnClickListener{slideJournal(false);showExpeditionJournal()}
        },LinearLayout.LayoutParams(-1,dp(46)))
        drawerPanel.addView(action("⌖  "+terms.savedPlaces).apply {
            applyExpeditionStyle(this)
            setOnClickListener{slideJournal(false);showKnownLocations()}
        },LinearLayout.LayoutParams(-1,dp(46)))
        drawerPanel.addView(action("◈  "+terms.statistics).apply {
            applyExpeditionStyle(this)
            setOnClickListener{slideJournal(false);showExplorationStats()}
        },LinearLayout.LayoutParams(-1,dp(46)))
        drawerPanel.addView(action("× CLOSE").apply {
            applyExpeditionStyle(this)
            setOnClickListener{slideJournal(false)}
        },LinearLayout.LayoutParams(-1,dp(42)))
        journalDrawer.addView(drawerPanel,FrameLayout.LayoutParams(journalWidth,-2,Gravity.END or Gravity.CENTER_VERTICAL))
        val journalTab=ExpeditionJournalTab(this,
            onToggle={
                val opening=journalDrawer.translationX>journalWidth/2f
                slideJournal(opening)
            },
            onLongPress={
                slideJournal(false)
                showKnownLocations()
            }
        )
        journalTabRef=journalTab
        journalDrawer.addView(journalTab,FrameLayout.LayoutParams(journalTabWidth,dp(90),Gravity.START or Gravity.CENTER_VERTICAL))
        journalDrawer.translationX=journalWidth.toFloat()
        mapArea.addView(journalDrawer,FrameLayout.LayoutParams(
            journalWidth+journalTabWidth,dp(272),Gravity.END or Gravity.CENTER_VERTICAL))
        // One control cycles North, Compass, Free; free mode supports twist gestures.
        val headingToggle=android.widget.ImageButton(this).apply {
            scaleType=android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(0,0,0,0)
            background=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            imageTintList=null
            contentDescription="Cycle map orientation: north, compass, free"
            setOnClickListener{toggleHeadingLock()}
        }
        headingButton=headingToggle
        mapArea.addView(headingToggle,
            FrameLayout.LayoutParams(dp(31),dp(31),
                Gravity.TOP or Gravity.START).apply {
                topMargin=dp(8)
                leftMargin=dp(8)
            })
        val cameraControls=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            val north=object:android.widget.ImageButton(this@MainActivity) {
                private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
                private val needle=android.graphics.Path()
                override fun onDraw(canvas:Canvas) {
                    super.onDraw(canvas)
                    val theme=ExpeditionThemes.current
                    val cx=width/2f;val cy=height/2f
                    val radius=minOf(width,height)*.36f
                    ink.style=Paint.Style.STROKE
                    ink.strokeWidth=resources.displayMetrics.density
                    ink.color=theme.muted
                    canvas.drawCircle(cx,cy,radius,ink)
                    val save=canvas.save()
                    canvas.rotate(if(compassMapAngle.isFinite())compassMapAngle else 0f,cx,cy)
                    ink.style=Paint.Style.FILL
                    needle.rewind()
                    needle.moveTo(cx,cy-radius*.93f)
                    needle.lineTo(cx-radius*.33f,cy+radius*.05f)
                    needle.lineTo(cx+radius*.33f,cy+radius*.05f)
                    needle.close()
                    ink.color=0xFFFF786D.toInt()
                    canvas.drawPath(needle,ink)
                    needle.rewind()
                    needle.moveTo(cx,cy+radius*.84f)
                    needle.lineTo(cx-radius*.30f,cy+radius*.14f)
                    needle.lineTo(cx+radius*.30f,cy+radius*.14f)
                    needle.close()
                    ink.color=theme.light
                    canvas.drawPath(needle,ink)
                    canvas.restoreToCount(save)
                    if(compassDeviceAngle.isFinite()) {
                        val direction=compassMapAngle+compassDeviceAngle
                        val rad=Math.toRadians(direction.toDouble())
                        ink.color=theme.accent
                        canvas.drawCircle(cx+(kotlin.math.sin(rad)*radius).toFloat(),
                            cy-(kotlin.math.cos(rad)*radius).toFloat(),radius*.13f,ink)
                    }
                }
            }.apply {
                setPadding(0,0,0,0)
                contentDescription="Live compass. Tap to return map north."
                setOnClickListener {returnMapNorth()}
            }
            northButton=north
            addView(north,LinearLayout.LayoutParams(dp(31),dp(31)))
            angleButton=action(if(tiltedMap)"3D" else "2D").apply {
                textSize=10f
                contentDescription="Toggle overhead and tilted map"
                setOnClickListener {toggleMapPitch()}
            }.also {addView(it,LinearLayout.LayoutParams(dp(32),dp(31)).apply {leftMargin=dp(5)})}
        }
        styleCameraButtons()
        mapArea.addView(cameraControls,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.END)
            .apply {topMargin=dp(8);rightMargin=dp(8)})
        mapChrome.add(journalDrawer)
        mapControlsToggle=action("⌄").apply {
            textSize=18f
            setTextColor(Color.WHITE)
            setOnClickListener {
                mapControlsHidden=!mapControlsHidden
                updateMapChrome()
            }
        }.also {toggle->
            mapArea.addView(toggle,FrameLayout.LayoutParams(dp(44),dp(44),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {bottomMargin=dp(8)})
            // The bars and sheets at the bottom edge need this spot for their own text.
            mapArea.viewTreeObserver.addOnGlobalLayoutListener {
                val busy=expeditionCard!=null || walkCard!=null || previewBar?.visibility==View.VISIBLE || snapPickBar?.visibility==View.VISIBLE
                // The guide steps aside for everything the user opens.
                guideCard?.let {
                    val shown=if(busy || hologramCard!=null || mode!="VIEW" || expeditionPalette?.visibility==View.VISIBLE)View.GONE else View.VISIBLE
                    if(it.visibility!=shown)it.visibility=shown
                }
                val wanted=if(busy || guideCard?.visibility==View.VISIBLE)View.GONE else View.VISIBLE
                if(toggle.visibility!=wanted)toggle.visibility=wanted
                placeJournalTab()
            }
        }

        updateHeadingLockUi()
        root.addView(mapArea,LinearLayout.LayoutParams(-1,0,1f))
        // Hidden adapter buttons preserve existing activity actions; visual chrome is Canvas based.
        trackButton=action("TRACK")
        followButton=action("LOCATE")
        val markButton=action("MARK")
        val snapButton=action("SNAP")
        val eraseButton=action("ERASE")
        val viewButton=action("VIEW")
        lateinit var palette:ExpeditionMarkPanelView
        val controls=ExpeditionBottomView(this){index->
            when(index) {
                0->trackButton.performClick()
                1->followButton.performClick()
                2->snapButton.performClick()
                3->showMapLookup()
                4->markButton.performClick()
                5->eraseButton.performClick()
                6->viewButton.performClick()
            }
        }
        expeditionBottom=controls
        controls.selected=-1
        controls.trackingActive=tracking
        controls.gpsSearching=tracking && fogOverlay.currentPosition==null
        fun chooseMark(next:String) {
            fogOverlay.cancelFluidReveal(map)
            mode=next
            if(MapTouchPolicy.drawsWithRawTouch(next)) {
                followUser=false
                map.controller.stopAnimation(false)
                if(::followButton.isInitialized)followButton.text="LOCATE ○"
            }
            pending.clear();lasso.clear();lassoFinished=false
            confirmButton.visibility=View.GONE
            palette.selected=when(next){"PATH"->2;"PAINT"->3;"LASSO"->4;else->-1}
            confirmButton.contentDescription=if(next=="LASSO")"Confirm lasso" else "Confirm path"
            status.text=when(next){
                "PATH"->"MARK / TAP VERTICES THEN CONFIRM"
                "PAINT"->"MARK / PAINT TO REVEAL"
                "LASSO"->"MARK / DRAW FREEHAND THEN CONFIRM"
                else->"MARK / SELECT A TOOL"
            }
            refresh()
        }
        palette=ExpeditionMarkPanelView(this){index->
            when(index){
                0->markUndoAction()
                1->markRedoAction()
                2->chooseMark("PATH")
                3->if(mode=="PAINT")chooseMark("VIEW") else chooseMark("PAINT")
                4->chooseMark("LASSO")
            }
            palette.canUndo=markUndo.isNotEmpty()
            palette.canRedo=markRedo.isNotEmpty()
        }
        expeditionPalette=palette
        palette.visibility=View.GONE
        val paletteParams=FrameLayout.LayoutParams(dp(49),dp(225),Gravity.BOTTOM or Gravity.END)
        paletteParams.rightMargin=dp(8)
        paletteParams.bottomMargin=dp(92)
        mapArea.addView(palette,paletteParams)
        // Field actions occupy the left group; lookup and settings the right.
        // Native accessibility targets use exactly the same visual order.
        val accessibleBottom=FrameLayout(this)
        controls.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        accessibleBottom.addView(controls,FrameLayout.LayoutParams(-1,-1))
        val semanticBar=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL
        }
        val descriptions=listOf(
            "Start or stop recording my GPS journey",
            "Find my location and follow me on the map",
            "Capture a quick photo, video or voice note",
            "Search for a city, attraction, address or coordinates",
            "Choose manual map drawing and marking tools",
            "Erase a previously discovered map area",
            "Open application settings and data controls")
        ExpeditionBottomView.slotOrder.forEach{index->
            val description=descriptions[index]
            semanticBar.addView(Button(this).apply{
                text=""
                contentDescription=description
                background=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                stateListAnimator=null
                minWidth=0;minimumWidth=0
                minHeight=0;minimumHeight=0
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                setOnClickListener{controls.onSelect(index)}
            },LinearLayout.LayoutParams(0,-1,1f))
        }
        accessibleBottom.addView(semanticBar,FrameLayout.LayoutParams(-1,-1))
        mapChrome.add(accessibleBottom)
        root.addView(accessibleBottom,LinearLayout.LayoutParams(-1,dp(48)))
        updateMapChrome()
        setContentView(root)
        if(layerVisible("METRO") && metroStations.isEmpty() && !offline)handler.post{refreshMetro()}
        handler.postDelayed({maybeRecoverPaths()},12000L)
        trackButton.setOnClickListener {
            val tappedAt=android.os.SystemClock.elapsedRealtime()
            if(tappedAt-lastTrackTapElapsed<650L)return@setOnClickListener
            lastTrackTapElapsed=tappedAt
            if(tracking)stopTracking() else {
                requestTrackingWithDisclosure()
            }
            controls.trackingActive=tracking
            controls.gpsSearching=tracking && fogOverlay.currentPosition==null
        }
        followButton.setOnClickListener {
            if(MapTouchPolicy.drawsWithRawTouch(mode)) {
                status.text="FINISH DRAWING / SWITCH TO VIEW TO LOCATE"
                return@setOnClickListener
            }
            followUser=true
            followButton.text="LOCATE ●"
            val age=System.currentTimeMillis()-lastKnownFixTime
            val point=fogOverlay.currentPosition
            if(point!=null && lastKnownFixTime>0L && age in 0L..25000L) {
                zoomToUser(point)
                status.text="LOCATE / FOLLOW ACTIVE"
            } else {
                val approximate=fogOverlay.livePreview()
                if(approximate!=null) {
                    zoomToUser(approximate,fogOverlay.previewAccuracy)
                    status.text="APPROXIMATE / ±${fogOverlay.previewAccuracy.toInt()}m / NO REVEAL"
                }
                // Also request a bounded fresh fix when tracking is in low-power rest.
                // This camera action does not start tracking or reveal territory.
                locateOnce()
            }
        }
        markButton.setOnClickListener {
            val opening=palette.visibility!=View.VISIBLE
            palette.visibility=if(opening)View.VISIBLE else View.GONE
            if(opening){
                mode="VIEW"
                palette.selected=-1
                palette.canUndo=markUndo.isNotEmpty()
                palette.canRedo=markRedo.isNotEmpty()
                status.text="MARK / SELECT TOOL"
            }else{
                mode="VIEW";pending.clear();lasso.clear();confirmButton.visibility=View.GONE
            }
            controls.selected=if(opening)4 else -1
            refresh()
        }
        snapButton.setOnClickListener {showSnapOptions()}
        eraseButton.setOnClickListener {
            if(mode!="ERASE"){
                mode="ERASE";palette.visibility=View.GONE
                controls.selected=5;status.text="ERASE / MANUAL MARKS ONLY / GPS SAFE"
            }else{
                mode="VIEW";controls.selected=-1;status.text="MAP READY"
            }
        }
        viewButton.setOnClickListener {showLayers(viewButton)}
        map.addMapListener(object:org.osmdroid.events.MapListener {
            private var previousZoom=map.zoomLevelDouble
            override fun onScroll(event:org.osmdroid.events.ScrollEvent?):Boolean {
                stationPopup?.dismiss()
                // or queue one bubble calculation per scroll event.
                fogOverlay.onMapPanned()
                scheduleGlobalObjectiveRefresh()
                scheduleEventRefresh()
                return false
            }
            override fun onZoom(event:org.osmdroid.events.ZoomEvent?):Boolean {
                stationPopup?.dismiss()
                val zoom=map.zoomLevelDouble
                fogOverlay.onMapZoomed(zoom,previousZoom)
                previousZoom=zoom
                scheduleGlobalObjectiveRefresh()
                scheduleEventRefresh()
                return false
            }
        })
        map.setUseDataConnection(!offline)
        scheduleGlobalObjectiveRefresh(180L)
        loadDubaiTemperature()
        applyMapSource(getSharedPreferences("terra_map_source",Context.MODE_PRIVATE).getInt("selected",0))
        updateEventPlaces()
        scheduleEventRefresh(0L)
        handler.post{if(!isFinishing && !isDestroyed)showFirstRunGuide()}
    }


    /**
     * SNAP is capture-first, location-second. Never bind a camera capture to
     * a stale phone position, and never silently clear a pending recording.
     * Existing notes, visited fog and verified objectives are not affected.
     */
    private fun persistSnapDraft() {
        val edit=getSharedPreferences("terra_snap_draft_v1",Context.MODE_PRIVATE)
            .edit()
        val draft=snapDraft
        if(draft==null)edit.clear()
        else edit.putString("file",draft.filename)
            .putString("kind",draft.kind).putString("title",draft.title)
        edit.apply()
    }

    private fun mediaNote(o:ReconObjective):FieldNote? =
        notes.lastOrNull{it.kind=="POI" && (it.body=="DESTINATION_MEDIA:"+o.id ||
            it.attachments.any{file->file.startsWith("place_media_"+o.id+"_")})}

    private fun attachObjectiveMedia(o:ReconObjective,kind:String,fromFiles:Boolean=false) {
        if(!PublicExplorationPolicy.allowed(o)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        if(snapDraft!=null || snapCameraUri!=null || objectiveMediaTarget!=null) {
            status.text="FINISH OR DISCARD CURRENT CAPTURE FIRST"
            return
        }
        globalObjectiveStore.remember(o)
        objectiveMediaTarget=o.id
        if(fromFiles) {
            val mime=when(kind){"PHOTO"->"image/*";"VIDEO"->"video/mp4";else->"audio/mp4"}
            runCatching {startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{
                addCategory(Intent.CATEGORY_OPENABLE);type=mime
            },94)}.onFailure{objectiveMediaTarget=null;status.text="MEDIA PICKER UNAVAILABLE"}
            return
        }
        if(kind=="VOICE") {
            voiceNoteTime=null
            startVoice(null,forSnap=true)
        } else launchSnapCamera(kind)
    }
    private fun chooseObjectiveMedia(o:ReconObjective,kind:String) {
        val caption=when(kind){"PHOTO"->"Photo";"VIDEO"->"Video";else->"Audio"}
        terraDialog().setTitle("ATTACH "+caption.uppercase(java.util.Locale.US))
            .setItems(arrayOf(if(kind=="PHOTO")"Take photo" else "Record "+caption.lowercase(java.util.Locale.US), "Choose existing file")){_,which->
                attachObjectiveMedia(o,kind,which==1)
            }.setNegativeButton("CANCEL",null).show()
    }
    private fun saveObjectiveMediaDraft():Boolean {
        val id=objectiveMediaTarget?:return false
        val draft=snapDraft?:return false
        val o=knownObjectives().firstOrNull{it.id==id} ?: return false
        val file=File(filesDir,draft.filename)
        if(!file.isFile || file.length()==0L)return false
        if(!o.id.matches(Regex("[A-Za-z0-9_-]{1,120}")))return false
        val linked=File(filesDir,"place_media_"+o.id+"_"+draft.filename)
        if(!file.renameTo(linked))return false
        notes.clear();notes.addAll(fieldNotes.load())
        val current=mediaNote(o)
        if(current==null)notes.add(FieldNote(o.latitude,o.longitude,o.name,"POI",
            "Destination media",System.currentTimeMillis(),"◆",listOf(linked.name)))
        else {
            val index=notes.indexOf(current)
            notes[index]=current.copy(attachments=(current.attachments+linked.name).distinct())
        }
        fieldNotes.save(notes)
        objectiveMediaTarget=null
        snapDraft=null;persistSnapDraft();snapPhotoFix=null
        status.text="MEDIA ATTACHED / "+o.name
        runCatching {refresh();showObjectiveDetails(o)}
        return true
    }
    private fun showObjectiveMedia(o:ReconObjective) {
        if(!PublicExplorationPolicy.allowed(o)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        val note=mediaNote(o)?:return
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        note.attachments.filter{File(it).name==it && File(filesDir,it).isFile}.forEachIndexed{index,filename->
            val caption=when {
                SnapCapture.isPhoto(filename)->"Photo"
                SnapCapture.isVideo(filename)->"Video"
                SnapCapture.isVoice(filename)->"Audio"
                else->"Attachment"
            }
            panel.addView(action(caption+" "+(index+1)).apply{
                setOnClickListener{
                    when {
                        SnapCapture.isPhoto(filename)->{
                            val bitmap=loadOrientedPhoto(File(filesDir,filename),1200)
                            if(bitmap!=null)terraDialog()
                                .setTitle(o.name).setView(android.widget.ImageView(this@MainActivity).apply{
                                    setImageBitmap(bitmap);adjustViewBounds=true
                                }).setPositiveButton("CLOSE",null).show()
                        }
                        SnapCapture.isVideo(filename)->playSnapVideo(filename)
                        SnapCapture.isVoice(filename)->playVoiceMemo(filename)
                    }
                }
            })
        }
        terraDialog().setTitle(o.name+" / MEDIA")
            .setView(ScrollView(this).apply{addView(panel)})
            .setPositiveButton("CLOSE",null).show()
    }

    private fun showSnapOptions() {
        if(mode=="JOURNEY_PLAN" || mode=="MOVE") {
            status.text="FINISH THE CURRENT MAP EDIT BEFORE SNAP"
            return
        }
        if(snapDraft!=null) {
            if(snapDraft?.kind=="PHOTO" && snapPhotoFixToken==null)
                attachSnapPhotoAutomatically()
            else if(snapPhotoFixToken==null)showSnapPlacement()
            return
        }
        terraDialog()
            .setTitle("Quick capture")
            .setItems(arrayOf("Take a photo","Record a video",
                "Record a voice memo")) {_,which->
                when(which) {
                    0->launchSnapCamera("PHOTO")
                    1->launchSnapCamera("VIDEO")
                    2->{
                        snapVoicePermissionPending=true
                        voiceNoteTime=null
                        startVoice(null,forSnap=true)
                    }
                }
            }.setNegativeButton("CANCEL",null).show()
    }

    private fun launchSnapCamera(kind:String) {
        snapCaptureKind=kind
        val video=kind=="VIDEO"
        snapPhotoFix=if(video)null else recentSnapPhotoFix()
        val collection=if(video)
            android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val stamp=System.currentTimeMillis()
        val values=android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                "terra_snap_$stamp"+if(video)".mp4" else ".jpg")
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE,
                if(video)"video/mp4" else "image/jpeg")
        }
        val uri=contentResolver.insert(collection,values)
        if(uri==null) {
            snapCaptureKind=null
            objectiveMediaTarget=null
            status.text="SNAP / CAMERA STORAGE UNAVAILABLE"
            return
        }
        snapCameraUri=uri
        try {
            val intent=Intent(if(video)android.provider.MediaStore.ACTION_VIDEO_CAPTURE
                else android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(android.provider.MediaStore.EXTRA_OUTPUT,uri)
                clipData=android.content.ClipData.newRawUri("TERRA capture",uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                if(video) {
                    putExtra(android.provider.MediaStore.EXTRA_DURATION_LIMIT,30)
                    putExtra(android.provider.MediaStore.EXTRA_VIDEO_QUALITY,0)
                    putExtra(android.provider.MediaStore.EXTRA_SIZE_LIMIT,24_000_000L)
                }
            }
            startActivityForResult(intent,if(video)93 else 92)
            status.text="SNAP / "+(if(video)"RECORD VIDEO" else "TAKE PHOTO")
        } catch(error:Exception) {
            runCatching{contentResolver.delete(uri,null,null)}
            snapCameraUri=null
            snapCaptureKind=null
            objectiveMediaTarget=null
            status.text="SNAP / CAMERA UNAVAILABLE"
        }
    }

    private fun finishSnapCamera(
        requestCode:Int,resultCode:Int,data:Intent?
    ) {
        val uri=if(requestCode==93) data?.data?:snapCameraUri else snapCameraUri
        val storedUri=snapCameraUri
        if(resultCode==RESULT_OK && uri!=null) {
            val video=requestCode==93
            val file=File(filesDir,"snap_"+System.currentTimeMillis()+
                if(video)".mp4" else ".jpg")
            runCatching {
                contentResolver.openInputStream(uri)?.use {input->
                    file.outputStream().use{output->
                        val buffer=ByteArray(8192)
                        var total=0L
                        while(true) {
                            val n=input.read(buffer)
                            if(n<0)break
                            total+=n
                            require(total<=24_000_000L) {"SNAP too large"}
                            output.write(buffer,0,n)
                        }
                    }
                } ?:error("SNAP camera file unavailable")
                require(file.length()>0L) {"SNAP empty"}
                snapDraft=SnapDraft(file.name,if(video)"VIDEO" else "PHOTO",
                    if(video)"Quick video" else "Quick photo")
                persistSnapDraft()
                if(saveObjectiveMediaDraft()) { /* linked to selected objective */ }
                else if(video) {
                    status.text="SNAP CAPTURED / SELECT LOCATION"
                    showSnapPlacement()
                } else {
                    // Keep the camera result, attach to verified current GPS
                    // automatically, and use the normal field-photo detail UI.
                    attachSnapPhotoAutomatically()
                }
            }.onFailure {
                file.delete()
                status.text="SNAP / SAVE FAILED"
            }
        } else status.text="SNAP / CAPTURE CANCELLED"
        storedUri?.let{runCatching{contentResolver.delete(it,null,null)}}
        snapCameraUri=null
        snapCaptureKind=null
        objectiveMediaTarget=null
    }

    private fun recentSnapPhotoFix():android.location.Location? {
        val now=System.currentTimeMillis()
        val p=fogOverlay.currentPosition
        if(!SnapCapture.canUseMyLocation(now,lastKnownFixTime,
                fogOverlay.positionAccuracy,p!=null) || p==null)return null
        return android.location.Location("terra").apply {
            latitude=p.latitude;longitude=p.longitude
            accuracy=fogOverlay.positionAccuracy;time=lastKnownFixTime
        }
    }

    private fun attachSnapPhotoAutomatically() {
        val draft=snapDraft?.takeIf{it.kind=="PHOTO"}?:return
        val now=System.currentTimeMillis()
        // The tracker may have acquired a newer fix while the camera was open.
        // Do not relocate the photograph using an old map center.
        val recent=recentSnapPhotoFix()
        val captured=snapPhotoFix?.takeIf{SnapCapture.canUseMyLocation(
            now,it.time,it.accuracy,true)}
        val fix=listOfNotNull(recent,captured).maxByOrNull{it.time}
        fun attach(location:android.location.Location) {
            if(snapDraft!=draft || isFinishing || isDestroyed)return
            snapPhotoFix=null
            saveSnapAt(GeoPoint(location.latitude,location.longitude))
        }
        if(fix!=null){attach(fix);return}
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=
                PackageManager.PERMISSION_GRANTED) {
            showSnapPlacement();return
        }
        status.text="SNAP / ACQUIRING GPS"
        snapPhotoFixToken?.cancel()
        val token=com.google.android.gms.tasks.CancellationTokenSource()
        snapPhotoFixToken=token
        var finished=false
        fun fallback() {
            if(finished)return
            finished=true;token.cancel();snapPhotoFixToken=null
            if(!isFinishing && !isDestroyed && snapDraft==draft) {
                status.text="SNAP / NO VERIFIED GPS / PHOTO KEPT"
                showSnapPlacement()
            }
        }
        handler.postDelayed({fallback()},8000L)
        try {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY,token.token)
                .addOnSuccessListener{location->
                    if(!finished && location!=null && location.hasAccuracy() &&
                        SnapCapture.canUseMyLocation(System.currentTimeMillis(),
                            location.time,location.accuracy,true)) {
                        finished=true;snapPhotoFixToken=null;attach(location)
                    } else fallback()
                }.addOnFailureListener{fallback()}
        } catch(error:SecurityException){fallback()}
    }

    private fun showSnapPlacement() {
        val draft=snapDraft?:return
        val loc=fogOverlay.currentPosition
        val fresh=SnapCapture.canUseMyLocation(System.currentTimeMillis(),
            lastKnownFixTime,fogOverlay.positionAccuracy,loc!=null)
        terraDialog()
            .setTitle("SNAP / CHOOSE LOCATION")
            .setMessage(draft.title+" captured. Choose where to save it in "+
                terms.journal+". No pin will be created until you choose.")
            .setItems(arrayOf(
                if(fresh)"⌖  MY CURRENT GPS LOCATION"
                    else "⌖  MY LOCATION (WAITING FOR FRESH GPS)",
                "◎  PICK A POSITION ON THE MAP",
                "▣  KEEP CAPTURE FOR LATER"
            )) {_,which->
                when(which) {
                    0 -> {
                        if(fresh && loc!=null)saveSnapAt(loc)
                        else {
                            status.text="SNAP / FRESH GPS REQUIRED / PICK ON MAP"
                            beginSnapMapPick()
                        }
                    }
                    1 ->beginSnapMapPick()
                    2 ->status.text="SNAP SAVED AS DRAFT / TAP SNAP TO PLACE"
                }
            }
            .setNegativeButton("DISCARD") {_,_->discardSnap()}
            .setCancelable(false).show()
    }

    private fun beginSnapMapPick() {
        if(snapDraft==null)return
        radialMenu?.dismiss()
        snapPickingMap=true
        mode="SNAP_PICK"
        followUser=false
        snapPickBar?.visibility=View.VISIBLE
        status.text="SNAP / TAP MAP TO PLACE THE CAPTURE"
        refresh()
    }

    private fun cancelSnapMapPick() {
        snapPickingMap=false
        mode="VIEW"
        snapPickBar?.visibility=View.GONE
        showSnapPlacement()
        refresh()
    }

    private fun saveSnapAt(point:GeoPoint) {
        if(!GpsDisplayPolicy.validCoordinate(point.latitude,point.longitude))return
        val draft=snapDraft?:return
        val file=File(filesDir,draft.filename)
        if(!file.isFile || file.length()==0L) {
            discardSnap()
            status.text="SNAP / FILE MISSING"
            return
        }
        val icon=when(draft.kind) {
            "VIDEO"->"▶"
            "VOICE"->"●"
            else->"▣"
        }
        val note=if(draft.kind=="PHOTO")
            FieldNote(point.latitude,point.longitude,"Field photo","PHOTO",
                draft.filename,System.currentTimeMillis(),"▣")
            else FieldNote(point.latitude,point.longitude,draft.title,
                draft.kind,"",System.currentTimeMillis(),icon,listOf(draft.filename))
        notes.add(note)
        fieldNotes.save(notes)
        snapDraft=null
        persistSnapDraft()
        snapPickingMap=false
        snapPickBar?.visibility=View.GONE
        mode="VIEW"
        status.text="SNAP / "+draft.kind+" ADDED TO "+terms.journal
        refresh()
        handler.post{if(!isFinishing && !isDestroyed)showExisting(note)}
    }

    private fun discardSnap() {
        snapPhotoFixToken?.cancel();snapPhotoFixToken=null;snapPhotoFix=null
        snapDraft?.let{File(filesDir,it.filename).delete()}
        snapDraft=null
        persistSnapDraft()
        snapPickingMap=false
        snapPickBar?.visibility=View.GONE
        if(mode=="SNAP_PICK")mode="VIEW"
        status.text="SNAP / DISCARDED"
        refresh()
    }

    private fun showMapPhotoOptions(where:GeoPoint) {
        if(!GpsDisplayPolicy.validCoordinate(where.latitude,where.longitude))return
        terraDialog()
            .setTitle("PHOTO / FIELD LOCATION")
            .setItems(arrayOf("TAKE PHOTO", "ATTACH FROM GALLERY")) {_,choice->
                attachmentPoint=where
                if(choice==1) {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type="image/*"
                    },82)
                } else {
                    val values=android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                            "terra_photo_"+System.currentTimeMillis()+".jpg")
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
                    }
                    val uri=contentResolver.insert(
                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
                    if(uri==null) {
                        attachmentPoint=null
                        status.text="PHOTO / STORAGE UNAVAILABLE"
                    } else {
                        cameraUri=uri
                        try {
                            startActivityForResult(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                                putExtra(android.provider.MediaStore.EXTRA_OUTPUT,uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                            },88)
                        } catch(e:Exception) {
                            runCatching{contentResolver.delete(uri,null,null)}
                            cameraUri=null;attachmentPoint=null
                            status.text="PHOTO / CAMERA UNAVAILABLE"
                        }
                    }
                }
            }.setNegativeButton("CANCEL",null).show()
    }

    private fun showRadialMenu(x:Int,y:Int,where:GeoPoint,existing:ReconObjective?=null,
        touchScreen:android.graphics.PointF?=null) {
        if(!MapTouchPolicy.canOpenRadialMenu(mode))return
        radialMenu?.dismiss()
        val anchor=touchScreen ?: map.toMapScreen(Point(x,y))
        // A tilted roof may be far from its ground coordinate. Prefer the
        // picked rendered footprint when it can supply an interior point.
        val target=existing?.takeIf(PublicExplorationPolicy::allowed)
        val building=if(target==null)vectorBasemap?.pickedBuilding(anchor) else null
        val destinationPoint=target?.let{GeoPoint(it.latitude,it.longitude)} ?: building?.first ?: vectorBasemap?.groundAt(anchor) ?: where
        if(hologramCard!=null || hologramSelection!=null)closeHologramCard(false,restoreCamera=false)
        releaseCamera()
        if(previewLocation!=null)clearMapPreview()
        val ring=RadialMenuView(this,anchor,{radialMenu?.dismiss()}) { choice ->
            radialMenu?.dismiss()
            when(choice) {
                0 -> showMarkSheet(destinationPoint,target?.name ?: building?.second)
                1 -> showMapPhotoOptions(destinationPoint)
                2 -> showMapLookup()
                3 -> showMarkSheet(destinationPoint,target?.name ?: building?.second,"CHECKPOINT")
                4 -> toggleRuler(!measure)
                5 -> showCreateMapObjective(destinationPoint,target,building?.second)
            }
        }
        val location=IntArray(2)
        map.getLocationInWindow(location)
        radialMenu=PopupWindow(ring,map.width,map.height,true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            showAtLocation(map,Gravity.TOP or Gravity.START,location[0],location[1])
        }
    }
    private fun showCreateMapObjective(point:GeoPoint,existing:ReconObjective?=null,suggestedName:String?=null) {
        if(existing!=null && !PublicExplorationPolicy.allowed(existing)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        if(!GpsDisplayPolicy.validCoordinate(point.latitude,point.longitude)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        if(existing!=null) {
            objectiveStore.hide(existing.id,false)
            objectiveStore.enabled=true
            objectiveStore.active=existing.id
            globalObjectiveStore.remember(existing)
            refresh();showObjective(existing)
            status.text="ACTIVE DESTINATION / "+existing.name
            return
        }
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),dp(8),dp(16),dp(8))
        }
        val initialName=suggestedName?.takeIf{it.isNotBlank()} ?: "Map destination"
        var identified:ReconObjective?=null
        var savedPin:ReconObjective?=null
        val name=EditText(this).apply {
            hint="Destination name"
            setSingleLine(true)
            setText(initialName)
            selectAll()
        }
        panel.addView(name)
        val details=label(if(offline)"Offline" else "Looking up building…",13,Color.DKGRAY).apply {
            setTextColor(name.currentHintTextColor);setPadding(0,dp(3),0,dp(6))
        }
        panel.addView(details)
        panel.addView(label("%.5f, %.5f".format(java.util.Locale.US,point.latitude,point.longitude),11,name.currentHintTextColor))
        val follow=android.widget.CheckBox(this).apply {
            text="Set as destination";isChecked=true
        }
        panel.addView(follow)
        val dialog=terraDialog().setTitle("ADD OBJECTIVE")
            .setView(panel).setNegativeButton("CANCEL",null).setPositiveButton("SAVE",null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title=name.text.toString().trim().take(100)
                if(title.isBlank()){name.error="Enter a name";return@setOnClickListener}
                val same=objectiveStore.customPlaces().firstOrNull {
                    title!="Map destination" && it.name.equals(title,true) && GlobalObjectivePolicy.distanceMetres(
                        point.latitude,point.longitude,it.latitude,it.longitude)<15.0
                }
                val target=same ?: objectiveStore.addPlace(title,point.latitude,point.longitude,identified?.brief ?: "Saved from map")
                if(same==null)savedPin=target
                setLayerVisible("SAVED",true)
                objectiveStore.enabled=true
                objectiveStore.hide(target.id,false)
                if(follow.isChecked)objectiveStore.active=target.id
                dialog.dismiss()
                clearMapPreview();refresh();showObjective(target)
                status.text="DESTINATION SAVED / "+target.name
            }
        }
        dialog.show()
        if(!offline) {
            buildingLookup.execute {
                val place=runCatching {BuildingNameResolver.resolvePlace(point.latitude,point.longitude)}.getOrNull()
                handler.post {
                    if(isDestroyed || isFinishing)return@post
                    if(dialog.isShowing) {
                        identified=place
                        details.text=place?.brief ?: "No building details available"
                        if(place!=null && name.text.toString()==initialName &&
                            (suggestedName.isNullOrBlank() || place.name!=place.brief.substringBefore(" · "))) {
                            name.setText(place.name);name.selectAll()
                        }
                    } else if(place!=null) {
                        val pin=savedPin ?: return@post
                        val updated=objectiveStore.enrich(pin,place,pin.name=="Map destination") ?: return@post
                        if(hologramSelection?.id==pin.id && hologramCard!=null) {
                            if(compactHologram)showObjective(updated) else showObjectiveDetails(updated)
                        }
                        refresh()
                    }
                }
            }
        }
    }

    private val buildingLookup=java.util.concurrent.Executors.newSingleThreadExecutor()
    private var poiPopup:PopupWindow?=null
    private fun showCheckpointPanel() {
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(10),dp(10),dp(10),dp(10))
            background=tacticalPanel()
            clipToOutline=true
        }
        panel.addView(label(terms.journal+" / "+visibleJournalNotes().size,12,sand))
        for(kind in listOf("CHECKPOINT","POI")) {
            panel.addView(action("+ ${terms.noteKind(kind)}").apply {setOnClickListener {
                poiPopup?.dismiss()
                val c=map.mapCenter
                showNoteEditor(GeoPoint(c.latitude,c.longitude),kind)
            }})
        }
        visibleJournalNotes().takeLast(5).reversed().forEach { note ->
            panel.addView(action("${terms.noteKind(note.kind)}: ${note.title.take(15)}").apply {
                setOnClickListener {
                    poiPopup?.dismiss()
                    map.controller.animateTo(GeoPoint(note.latitude,note.longitude))
                }
            })
        }
        poiPopup?.dismiss()
        poiPopup=PopupWindow(panel,dp(230),-2,true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            showAtLocation(map,Gravity.START or Gravity.CENTER_VERTICAL,dp(8),0)
        }
    }
    private fun showNoteEditor(where:GeoPoint,kind:String="POI")=showMarkSheet(where,null,kind)

    private val markArt by lazy {FieldMarkArt(this)}
    private val markHits=ArrayList<Pair<FieldNote,android.graphics.PointF>>()
    /** A mark that is being placed, and the one whose sheet is open. */
    private var markDraft:FieldNote?=null
    private var openMark:Long?=null

    private fun drawFieldMarks(canvas:Canvas,mapView:MapView) {
        markHits.clear()
        val draft=markDraft
        val moving=mode=="MOVE"
        if(!fogOverlay.showCheckpoints && draft==null && openMark==null && !moving)return
        val size=MapMarkerPolicy.iconScale/100f
        val zoom=mapView.zoomLevelDouble
        val far=zoom<15.0
        map.drawInViewport(canvas) {
            val camera=vectorBasemap?.hologramCamera()
            fun place(latitude:Double,longitude:Double):android.graphics.PointF? {
                if(camera==null)return uprightMarkerPosition(latitude,longitude)
                return camera.project(latitude,longitude,0.0)?.let {android.graphics.PointF(it.x,it.y)}
            }
            fun inside(p:android.graphics.PointF)=p.x>=-dp(30) && p.x<=mapView.width+dp(30) && p.y>=0f && p.y<=mapView.height+dp(60)
            val head=dp(FieldMarkArt.HEAD.toInt())*size
            if(fogOverlay.showCheckpoints) {
                val gap=dp(if(far)30 else 26)*size
                val shown=ArrayList<Pair<FieldNote,android.graphics.PointF>>()
                // The newest mark wins where several would cover each other, the others stay as dots; from close by all are drawn.
                for(note in visibleJournalNotes().asReversed()) {
                    if(note.kind=="EXPEDITION" || note.time==openMark || moving && note.time==movingPinTime)continue
                    val p=place(note.latitude,note.longitude) ?: continue
                    if(!inside(p))continue
                    if(zoom<18 && shown.any {kotlin.math.hypot(it.second.x-p.x,it.second.y-p.y)<gap}) {markArt.dot(canvas,p.x,p.y);continue}
                    shown.add(note to p)
                }
                shown.sortBy {it.second.y}
                val quiet=if(draft!=null || openMark!=null || moving)110 else 255*MapMarkerPolicy.iconOpacity/100
                shown.forEach {(note,p)->
                    markArt.draw(canvas,p.x,p.y,FieldMark.of(note),if(far).8f*size else size,quiet,far)
                    markHits.add(note to android.graphics.PointF(p.x,p.y-head*(if(far).8f else 1f)))
                }
            }
            openMark?.let {id->notes.find {it.time==id}}?.let {note->
                place(note.latitude,note.longitude)?.let {markArt.draw(canvas,it.x,it.y,FieldMark.of(note),1.3f*size)}
            }
            if(draft!=null)place(draft.latitude,draft.longitude)?.let {markArt.draw(canvas,it.x,it.y,FieldMark.of(draft),1.3f*size)}
            if(moving) {
                val mark=movingPinTime?.let {id->notes.find {it.time==id}}?.let {FieldMark.of(it)} ?: FieldMark.PLACE
                place(mapView.mapCenter.latitude,mapView.mapCenter.longitude)?.let {markArt.draw(canvas,it.x,it.y,mark,1.45f*size)}
            }
        }
        if(moving)handler.post {updateMoveCaption()}
    }

    private fun fieldMarkAt(screen:android.graphics.PointF):FieldNote? =markHits.minByOrNull {
        kotlin.math.hypot(screen.x-it.second.x,screen.y-it.second.y)
    }?.takeIf {kotlin.math.hypot(screen.x-it.second.x,screen.y-it.second.y)<=dp(26)}?.first

    private fun markChoices(selected:FieldMark?,pick:(FieldMark)->Unit)=LinearLayout(this).apply {
        orientation=LinearLayout.HORIZONTAL
        FieldMark.choices.forEach {mark->
            addView(FieldMarkButton(context,mark).apply {
                isSelected=mark==selected
                setOnClickListener {
                    for(i in 0 until (parent as android.view.ViewGroup).childCount)(parent as android.view.ViewGroup).getChildAt(i).isSelected=false
                    isSelected=true
                    pick(mark)
                }
            },LinearLayout.LayoutParams(0,dp(52),1f).apply {setMargins(dp(3),0,dp(3),0)})
        }
    }

    /** Leaving a mark: it already stands on the map while its meaning is chosen. A name, a note and a photo are optional. */
    private fun showMarkSheet(where:GeoPoint,name:String?=null,kind:String="POI") {
        if(!GpsDisplayPolicy.validCoordinate(where.latitude,where.longitude))return
        dismissMapSelection()
        closeWalkCard()
        closeExpeditionCard()
        val visited=kind=="CHECKPOINT"
        val start=if(visited)FieldMark.VISITED else if(kind=="MEMORY")FieldMark.NOTE else FieldMark.WORTH
        markDraft=FieldNote(where.latitude,where.longitude,name.orEmpty(),if(visited)kind else "POI","",0L,start.icon)
        val theme=ExpeditionThemes.current
        val area=vectorBasemap?.districtNear(where.latitude,where.longitude)
        expeditionSheet(true) {
            val title=expeditionTitle(name ?: if(visited)"You were here" else "Mark this place")
            addView(title)
            if(!area.isNullOrBlank())addView(label(area,14,theme.muted).apply {setPadding(0,dp(4),0,0)})
            if(!visited) {
                val meaning=label(start.title,18,0xfff8efe0.toInt()).apply {typeface=Typeface.SERIF;setPadding(0,dp(12),0,0)}
                val line=expeditionLine(start.line).apply {textSize=15f;setPadding(0,dp(3),0,0)}
                addView(markChoices(start) {mark->
                    markDraft=markDraft?.copy(icon=mark.icon)
                    meaning.text=mark.title;line.text=mark.line
                    map.invalidate()
                },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(14)})
                addView(meaning);addView(line)
            }
            val words=label("Add a name or a note",14,FieldMarkArt.BRASS).apply {
                gravity=Gravity.CENTER_VERTICAL;isClickable=true
                setOnClickListener {
                    val draft=markDraft ?: return@setOnClickListener
                    askForWords(draft.title,draft.body) {newTitle,newBody->
                        markDraft=markDraft?.copy(title=newTitle,body=newBody)
                        if(newTitle.isNotBlank())title.text=newTitle
                        text=newBody.ifBlank {"Change the name or the note"}
                        maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
                    }
                }
            }
            addView(words,LinearLayout.LayoutParams(-1,dp(44)))
            addView(LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                addView(expeditionButton("Leave the mark",true) {saveMarkDraft()?.let {status.text="MARK SAVED / "+terms.journal}},LinearLayout.LayoutParams(0,dp(50),1.7f))
                addView(expeditionButton("Add photo",false) {saveMarkDraft()?.let(::addNotePhoto)},LinearLayout.LayoutParams(0,dp(50),1f))
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(6)})
            addView(label("Cancel",14,theme.muted).apply {
                gravity=Gravity.CENTER;isClickable=true;setOnClickListener {closeExpeditionCard()}
            },LinearLayout.LayoutParams(-1,dp(44)))
        }
        bringIntoView(where)
    }

    private fun saveMarkDraft():FieldNote? {
        val draft=markDraft ?: return null
        val mark=FieldMark.of(draft)
        val note=draft.copy(title=draft.title.ifBlank {mark.title},time=System.currentTimeMillis())
        notes.clear();notes.addAll(fieldNotes.load())
        notes.add(note)
        fieldNotes.save(notes)
        closeExpeditionCard()
        refresh()
        return note
    }

    private fun askForWords(title:String,body:String,done:(String,String)->Unit) {
        fun field(value:String,hintText:String)=EditText(this).apply {
            setText(value);hint=hintText;textSize=16f
            setTextColor(ExpeditionThemes.current.light);setHintTextColor(ExpeditionThemes.current.muted)
        }
        val name=field(title,"Name").apply {setSingleLine(true)}
        val words=field(body,"What should you remember?").apply {minLines=2;maxLines=5}
        terraDialog().setView(LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(14),dp(18),dp(6))
            addView(name);addView(words)
        }).setNegativeButton("Cancel",null).setPositiveButton("Keep") {_,_->
            done(name.text.toString().trim(),words.text.toString().trim())
        }.show()
    }

    /** Take or choose a photo for a note. Earlier photos stay with it. */
    private fun addNotePhoto(note:FieldNote) {
        terraDialog().setItems(arrayOf("Take photo","Choose from gallery")) {_,choice->
            attachmentNoteTime=note.time
            val started=runCatching {
                if(choice==1)startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE);type="image/*"
                },83) else startActivityForResult(cameraIntent() ?: error("No storage"),84)
            }.isSuccess
            if(!started) {attachmentNoteTime=null;status.text="CAMERA OR GALLERY UNAVAILABLE"}
        }.setNegativeButton("Cancel",null).show()
    }

    private fun cameraIntent():Intent? {
        val uri=contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,"terra_"+System.currentTimeMillis()+".jpg")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
        }) ?: return null
        cameraUri=uri
        return Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(android.provider.MediaStore.EXTRA_OUTPUT,uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    /** A visit belongs to its place, so a new photo has to show up on the card of the place as well. */
    private fun changeNotePhoto(note:FieldNote) {
        val place=if(note.kind!="CHECKPOINT")null else knownObjectives().filter {objectiveStore.completed(it.id)}.firstOrNull {o->
            note.attachments.any {it.startsWith("mission_${o.id}_")} || o.name.equals(note.title,true) &&
                GlobalObjectivePolicy.distanceMetres(o.latitude,o.longitude,note.latitude,note.longitude)<100
        }
        if(place!=null)changeObjectivePhoto(place) else addNotePhoto(note)
    }

    /** The newest photo stands for the note. */

    private fun mainPhoto(note:FieldNote):String? =note.attachments.lastOrNull {it in photoFiles(note)} ?: photoFiles(note).firstOrNull()

    /** Moves the map so that the place stands above an open sheet; [near] also comes close to it. */
    private fun bringIntoView(point:GeoPoint,near:Boolean=false) {
        frameOnMap(listOf(point),.2,if(near)maxOf(map.zoomLevelDouble,16.6) else map.zoomLevelDouble)
    }

    private fun photoFiles(note:FieldNote):List<String> =
        (note.attachments+
            (if(note.kind=="PHOTO" && SnapCapture.isPhoto(note.body))
                listOf(note.body) else emptyList()))
            .distinct().filter{SnapCapture.isPhoto(it) && File(filesDir,it).isFile}

    private fun videoFiles(note:FieldNote):List<String> =
        note.attachments.distinct().filter{
            SnapCapture.isVideo(it) && File(filesDir,it).isFile
        }

    private fun voiceFiles(note:FieldNote):List<String> =
        (note.attachments+
            (if(note.kind=="VOICE" && SnapCapture.isVoice(note.body))
                listOf(note.body) else emptyList()))
            .distinct().filter{SnapCapture.isVoice(it) && File(filesDir,it).isFile}

    private var audioPlayback:MediaPlayer?=null
    private var activeVoiceMeterTick:Runnable?=null
    private fun playVoiceMemo(filename:String) {
        audioPlayback?.let{runCatching{it.stop()};it.release()}
        audioPlayback=null
        val file=File(filesDir,filename)
        if(!file.isFile) {status.text="VOICE MEMO / FILE MISSING";return}
        runCatching {
            audioPlayback=MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener{it.release();audioPlayback=null}
                prepare();start()
            }
            status.text="VOICE MEMO / PLAYING"
        }.onFailure {status.text="VOICE MEMO / PLAYBACK FAILED"}
    }

    private fun playSnapVideo(filename:String) {
        val file=File(filesDir,filename)
        if(!file.isFile)return
        val uri=androidx.core.content.FileProvider.getUriForFile(
            this,packageName+".fileprovider",file)
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri,"video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }.onFailure{status.text="VIDEO / NO PLAYER AVAILABLE"}
    }

    /** Decode a suitably sampled, EXIF-correct image rather than a full-res bitmap. */
    private fun loadOrientedPhoto(file:File,maxDimension:Int=1400):android.graphics.Bitmap? {
        if(!file.isFile)return null
        return runCatching {
            val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
            android.graphics.BitmapFactory.decodeFile(file.absolutePath,bounds)
            var sample=1
            while(bounds.outWidth/sample>maxDimension*2 ||
                bounds.outHeight/sample>maxDimension*2) sample*=2
            val options=android.graphics.BitmapFactory.Options().apply {
                inSampleSize=sample
                inPreferredConfig=android.graphics.Bitmap.Config.RGB_565
            }
            val bitmap=android.graphics.BitmapFactory.decodeFile(file.absolutePath,options)
                ?: return@runCatching null
            val orientation=runCatching{android.media.ExifInterface(file.absolutePath)
                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1)}.getOrDefault(1)
            val angle=when(orientation) {
                6 -> 90f
                3 -> 180f
                8 -> 270f
                else -> 0f
            }
            if(angle==0f)bitmap else android.graphics.Bitmap.createBitmap(
                bitmap,0,0,bitmap.width,bitmap.height,
                android.graphics.Matrix().apply{postRotate(angle)},true)
        }.getOrNull()
    }
    private fun updateNavigation() {
        val target=notes.firstOrNull {it.time==navigationTarget} ?: return
        val user=fogOverlay.currentPosition ?: return
        val readings=FloatArray(2)
        android.location.Location.distanceBetween(user.latitude,user.longitude,target.latitude,target.longitude,readings)
        val distance=if(readings[0]>=1000f) "%.1f km".format(readings[0]/1000f) else "%.0f m".format(readings[0])
        status.text="NAV / "+target.title.take(12)+" / "+distance+" / "+readings[1].toInt()+"°"
    }
    private fun focusObjective(o:ReconObjective,extent:Boolean=false) {
        if(!PublicExplorationPolicy.allowed(o)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        globalObjectiveStore.remember(o)
        // The MISSIONS list only flies to the target. Its icon opens the detail actions.
        clearMapPreview()
        releaseCamera()
        followUser=false
        if(extent && map.zoomLevelDouble<17.0)map.controller.setZoom(17.0)
        map.controller.animateTo(GeoPoint(o.latitude,o.longitude))
        status.text=terms.single+" / "+o.name.take(36)
        refresh()
        // Details stay attached to the marker and open only when it is tapped.
    }
    private fun showObjectiveHint(o:ReconObjective) { showObjective(o) }
    private fun clearMapPreview() {
        previewLocation=null;previewLabel="";pendingObjective=null
        previewBar?.visibility=View.GONE
        refresh()
    }
    private fun tacticalPanel():GradientDrawable =
        KitChrome.panel(ExpeditionThemes.current,dp(KitChrome.PANEL_RADIUS_DP).toFloat(),interfaceTransparency)
    private val photonSearch by lazy {PhotonSearchProvider(java.util.Locale.getDefault().language)}
    private val searchWorker=java.util.concurrent.Executors.newSingleThreadExecutor {job->
        Thread(job,"terra-search").apply {isDaemon=true}
    }
    private val FOUND_PLACE_ID="found_place"
    /** A search result outside exploration: shown on its own card, never stored or marked as visited. */
    private var foundPlace:SearchResult?=null

    /** Everything searchable that is already on the phone. Read on the UI thread, used by the worker. */
    private fun localSearchPlaces():List<SearchResult> {
        val anchors=getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
        val own=listOf("HOME","OFFICE").mapNotNull {name->
            val lat=anchors.getString(name+"_lat",null)?.toDoubleOrNull() ?: return@mapNotNull null
            val lon=anchors.getString(name+"_lon",null)?.toDoubleOrNull() ?: return@mapNotNull null
            SearchResult(name.lowercase().replaceFirstChar(Char::uppercase),"Saved place","",lat,lon,local=true)
        }
        val catalogue=knownObjectives().filter {!objectiveStore.isHidden(it.id)}.map {o->
            SearchResult(o.name,when {
                FoodPricePolicy.isFood(o.category)->SearchCategory.RESTAURANT.label
                o.category=="ARCH"->"Architecture"
                o.category=="SAVED"->"Saved place"
                o.category=="POI"->"Place"
                else->o.category.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase)
            },"",o.latitude,o.longitude,objective=o.takeIf(ExplorationFocus::suggest),sourceId=o.id,local=true)
        }
        val pins=notes.filter {it.title.isNotBlank()}.map {
            SearchResult(it.title,terms.journal.lowercase().replaceFirstChar(Char::uppercase)+" pin","",it.latitude,it.longitude,local=true)
        }
        val stations=metroStations.map {
            SearchResult(it.name,SearchCategory.METRO.label,"Dubai Metro",it.lat,it.lon,local=true)
        }
        val events=eventPlaces.map {SearchResult(it.title,"Event",it.venue,it.lat,it.lon,local=true)}
        return (own+catalogue+pins+stations+events).filter {GpsDisplayPolicy.validCoordinate(it.latitude,it.longitude)}
    }

    /** The user's position, unless the map shows another region and the user did not ask for "near me". */
    private fun searchOrigin(query:String):Pair<SearchPoint,Boolean> {
        val center=SearchPoint(map.mapCenter.latitude,map.mapCenter.longitude)
        val user=(fogOverlay.currentPosition ?: fogOverlay.livePreview())?.let {SearchPoint(it.latitude,it.longitude)}
            ?: return center to false
        val apart=GlobalObjectivePolicy.distanceMetres(user.latitude,user.longitude,center.latitude,center.longitude)
        return if(apart<30_000 || SearchIntent.parse(query).atUser)user to true else center to false
    }

    private fun searchDistance(metres:Double)=when {
        metres<1000->"${metres.toInt()} m"
        metres<100_000->"%.1f km".format(java.util.Locale.US,metres/1000)
        else->"%,d km".format(java.util.Locale.US,(metres/1000).toInt())
    }

    private fun selectMapResult(place:SearchResult) {
        if(!GpsDisplayPolicy.validCoordinate(place.latitude,place.longitude)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        clearMapPreview()
        val objective=place.objective
        if(objective!=null) {
            foundPlace=null
            showObjective(objective)
            status.text=terms.single+" / "+objective.name.take(45)
            return
        }
        showFoundPlace(place)
    }

    private fun showFoundPlace(place:SearchResult) {
        val point=GeoPoint(place.latitude,place.longitude)
        val marker=ReconObjective(FOUND_PLACE_ID,place.title,"POI",place.latitude,place.longitude,place.kind,"")
        showCompactObjective(marker,listOf(place.kind,place.address).filter(String::isNotBlank).joinToString("  ·  ")) {openFoundPlace()}
        foundPlace=place
        // Borders can include far islands, so each kind of area also has a closest useful view.
        val overview=when(place.kind) {"Country"->4.0;"State"->8.0;"City"->11.0;"Town","District"->13.5;else->null}
        val fitting=place.bounds?.let {(west,north,east,south)->
            val scale=tilesScale()
            CameraJumpPolicy.zoomForBounds(west,north,east,south,(map.width/scale).toInt(),(map.height/scale).toInt())
                .coerceIn(3.0,CameraJumpPolicy.CLOSE_ZOOM)
        }
        val area=if(fitting!=null && overview!=null)maxOf(fitting,overview) else fitting ?: overview
        focusMapOn(point,if(area==null)marker else null,area)
        val away=fogOverlay.currentPosition?.let {
            " / "+searchDistance(GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,place.latitude,place.longitude))
        }.orEmpty()
        status.text="FOUND / "+place.title.take(32)+away
    }

    private fun openFoundPlace() {
        val place=foundPlace ?: return
        val point=GeoPoint(place.latitude,place.longitude)
        val distance=fogOverlay.currentPosition?.let {
            searchDistance(GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,place.latitude,place.longitude))+" from you"
        }
        terraDialog().setTitle(place.title)
            .setMessage(listOfNotNull(place.kind,place.address.ifBlank {null},distance,
                "%.5f, %.5f".format(java.util.Locale.US,place.latitude,place.longitude),
                if(place.local)null else "© OpenStreetMap contributors").joinToString("\n"))
            .setPositiveButton("ADD OBJECTIVE"){_,_->showCreateMapObjective(point,null,place.title)}
            .setNeutralButton("SAVE PIN"){_,_->
                notes.add(FieldNote(point.latitude,point.longitude,place.title,"POI","Saved from map search",System.currentTimeMillis(),"◆"))
                fieldNotes.save(notes)
                status.text="PIN SAVED / "+terms.journal
                refresh()
            }
            .setNegativeButton("CLOSE",null).show()
    }

    private fun showMapLookup() {
        clearMapPreview()
        mapSearchGeneration++
        val engine=localSearchPlaces().let {places->
            PlaceSearchEngine(LocalSearchProvider {places},listOf(photonSearch))
        }
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(12),dp(12),dp(12))
            background=tacticalPanel()
        }
        box.addView(label("⌕ MAP / LOCATION SEARCH",13,sand))
        val query=EditText(this).apply {
            hint="Place, address, category or coordinates"
            setSingleLine(true)
            imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setTextColor(sand)
            setHintTextColor(sage)
            textSize=14f
        }
        box.addView(query,LinearLayout.LayoutParams(-1,dp(49)))
        val feedback=label("",11,sage)
        box.addView(feedback)
        val results=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        box.addView(android.widget.ScrollView(this).apply {
            isFillViewport=false
            addView(results)
        },LinearLayout.LayoutParams(-1,0,1f))
        box.addView(label(engine.attribution,9,sage))
        val actions=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        box.addView(actions)
        val popup=PopupWindow(box,minOf(dp(350),map.width-dp(16)).coerceAtLeast(1),
            minOf(dp(390),map.height-dp(16)).coerceAtLeast(1),true).apply {
            isOutsideTouchable=true
            inputMethodMode=PopupWindow.INPUT_METHOD_NEEDED
            softInputMode=android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(7).toFloat()
        }
        var pending:Runnable?=null
        fun isLink(text:String)=Regex("https?://",RegexOption.IGNORE_CASE).containsMatchIn(text)
        fun show(answer:SearchAnswer,fromUser:Boolean) {
            results.removeAllViews()
            for(place in answer.results) {
                val row=LinearLayout(this).apply {
                    orientation=LinearLayout.VERTICAL
                    minimumHeight=dp(52)
                    setPadding(dp(10),dp(7),dp(10),dp(7))
                    background=KitChrome.capsule(ExpeditionThemes.current,false,dp(8).toFloat())
                    setOnClickListener {
                        mapSearchGeneration++
                        popup.dismiss()
                        selectMapResult(place)
                    }
                }
                row.addView(label(place.title,13,sand).apply {maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END})
                row.addView(label(listOfNotNull(place.kind,place.distance?.let(::searchDistance)).joinToString("  ·  "),11,ExpeditionThemes.current.accent))
                if(place.address.isNotBlank())row.addView(label(place.address,11,sage).apply {
                    maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END})
                results.addView(row,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(4)})
            }
            if(answer.results.isNotEmpty())feedback.text=(answer.note ?: "RESULTS")+" / "+answer.results.size+
                (if(answer.results.any {it.distance!=null})if(fromUser)" · DISTANCE FROM YOU" else " · DISTANCE FROM MAP CENTER" else "")
        }
        fun showKinds() {
            results.removeAllViews()
            feedback.text="NEARBY / OR TYPE A NAME"
            listOf(SearchCategory.RESTAURANT,SearchCategory.CAFE,SearchCategory.SUPERMARKET,SearchCategory.PHARMACY,
                SearchCategory.ATM,SearchCategory.FUEL,SearchCategory.METRO,SearchCategory.PARKING,
                SearchCategory.LANDMARK,SearchCategory.PARK).chunked(2).forEach {pair->
                val row=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
                for(kind in pair)row.addView(action(kind.label).apply {
                    applyExpeditionStyle(this);textSize=11f
                    setOnClickListener {query.setText(kind.label);query.setSelection(query.length())}
                },LinearLayout.LayoutParams(0,dp(42),1f).apply {setMargins(dp(2),dp(2),dp(2),dp(2))})
                results.addView(row)
            }
        }
        fun search(delay:Long) {
            pending?.let{handler.removeCallbacks(it)}
            val generation=++mapSearchGeneration
            val text=query.text.toString().trim()
            if(text.isEmpty()){showKinds();return}
            if(isLink(text)){results.removeAllViews();feedback.text="PRESS SEARCH TO OPEN THE LINK";return}
            val (origin,fromUser)=searchOrigin(text)
            val known=engine.offline(text,origin)
            show(known,fromUser)
            val coordinates=SearchIntent.parse(text).coordinates!=null
            if(coordinates || text.length<3) {
                if(known.results.isEmpty())feedback.text="TYPE 3+ LETTERS"
                return
            }
            if(offline) {
                if(known.results.isEmpty())feedback.text="OFFLINE / PLACES ON THIS PHONE OR COORDINATES ONLY"
                return
            }
            if(known.results.isEmpty())feedback.text="SEARCHING…"
            val work=Runnable {
                searchWorker.execute {
                    fun stale()=generation!=mapSearchGeneration
                    if(stale())return@execute
                    val answer=runCatching {engine.search(text,origin,cancelled=::stale)}.getOrElse {SearchAnswer(emptyList(),failed=true)}
                    runOnUiThread {
                        if(stale() || !popup.isShowing)return@runOnUiThread
                        when {
                            answer.results.isNotEmpty()->show(answer,fromUser)
                            known.results.isNotEmpty()->Unit
                            answer.failed->feedback.text="ONLINE SEARCH UNAVAILABLE / TRY AGAIN"
                            else->feedback.text="NOTHING FOUND / TRY ANOTHER SPELLING OR ADD A CITY"
                        }
                    }
                }
            }
            pending=work
            handler.postDelayed(work,delay)
        }
        fun submit() {
            val value=query.text.toString().trim()
            if(value.isEmpty())return
            if(isLink(value)){popup.dismiss();resolveMapLocation(value);return}
            SearchIntent.parse(value).coordinates?.let {(lat,lon)->
                popup.dismiss();showFoundLocation(value.take(60),lat,lon);return
            }
            search(0L)
            (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(query.windowToken,0)
        }
        actions.addView(action("⌕ SEARCH").apply{setOnClickListener{submit()}},
            LinearLayout.LayoutParams(0,dp(45),1f))
        actions.addView(action("▣ PASTE").apply{setOnClickListener{
            val clipboard=getSystemService(Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            val content=clipboard.primaryClip?.getItemAt(0)
                ?.coerceToText(this@MainActivity)?.toString()
            if(content.isNullOrBlank())status.text="CLIPBOARD / EMPTY"
            else {
                query.setText(content)
                query.setSelection(query.length())
                // Preserve the existing coordinate / Google Maps URL handling.
                submit()
            }
        }},LinearLayout.LayoutParams(0,dp(45),1f))
        actions.addView(action("× CANCEL").apply{setOnClickListener{popup.dismiss()}},
            LinearLayout.LayoutParams(0,dp(45),1f))
        query.setOnEditorActionListener {_,_,_->submit();true}
        query.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(t:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(t:CharSequence?,start:Int,before:Int,count:Int){search(550L)}
            override fun afterTextChanged(t:android.text.Editable?){}
        })
        popup.setOnDismissListener{
            pending?.let{handler.removeCallbacks(it)}
            mapSearchGeneration++
        }
        showKinds()
        popup.showAtLocation(map,Gravity.TOP or Gravity.CENTER_HORIZONTAL,0,dp(112))
        box.alpha=0f
        box.animate().alpha(1f).setDuration(170L).start()
    }
    private fun resolveMapLocation(raw:String) {
        if(raw.isBlank())return
        val shortLink=Regex("""https?://(?:maps\.app\.goo\.gl|goo\.gl/maps)/[^\s]+""").find(raw)?.value
        if(shortLink!=null) {
            status.text="MAP / RESOLVING GOOGLE MAPS LINK..."
            Thread {
                runCatching {
                    val conn=TerraNetwork.open(java.net.URL(shortLink.replaceFirst("http:","https:"))).apply {
                        instanceFollowRedirects=true;connectTimeout=7000;readTimeout=7000
                    }
                    val resolved=try {conn.inputStream.use { };conn.url.toString()} finally {conn.disconnect()}
                    runOnUiThread {
                        if(resolved!=shortLink)resolveMapLocation(resolved)
                        else status.text="MAP / SHORT LINK NOT RESOLVED"
                    }
                }.onFailure {runOnUiThread {status.text="MAP / LINK UNAVAILABLE"}}
            }.start()
            return
        }
        val url=Regex("""https?://[^\s]+""").find(raw)?.value
        val decoded=runCatching {java.net.URLDecoder.decode(raw,"UTF-8")}.getOrDefault(raw)
        val coords=listOf(
            Regex("""!3d(-?\d+(?:\.\d+)?)!4d(-?\d+(?:\.\d+)?)"""),
            Regex("""[?&](?:q|query|ll|center)=(-?\d+(?:\.\d+)?),\s*(-?\d+(?:\.\d+)?)""")
        ).firstNotNullOfOrNull {it.find(decoded)}
        if(coords!=null) {
            showFoundLocation("Google Maps destination",
                coords.groupValues[1].toDouble(),coords.groupValues[2].toDouble())
            return
        }
        val placeName=runCatching{java.net.URI(url.orEmpty()).path.orEmpty().substringAfter("/place/","").substringBefore("/").replace("+"," ")}.getOrDefault("")
        if(placeName.isNotBlank()){resolveAddress(placeName);return}
        val center=Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""").find(decoded)
        if(center!=null) {
            showFoundLocation("Google Maps location",center.groupValues[1].toDouble(),center.groupValues[2].toDouble())
            return
        }
        val query=raw.substringAfter("query=",raw).substringBefore("&").replace("+"," ")
        resolveAddress(query)
    }
    /** Opens the best match of a name that came with a link. */
    private fun resolveAddress(query:String) {
        status.text="MAP / LOCATING..."
        val generation=++mapSearchGeneration
        val places=localSearchPlaces()
        val origin=searchOrigin(query).first
        // A place already on the phone opens at once, also without a connection.
        val known=PlaceSearchEngine(LocalSearchProvider {places},emptyList()).offline(query,origin).results
            .firstOrNull {SearchText.normalize(query) in setOf(SearchText.normalize(it.title),SearchText.normalize(it.alias))}
        if(known!=null){selectMapResult(known);return}
        searchWorker.execute {
            val answer=runCatching {
                PlaceSearchEngine(LocalSearchProvider {places},if(offline)emptyList() else listOf(photonSearch))
                    .search(query,origin) {generation!=mapSearchGeneration}
            }.getOrElse {SearchAnswer(emptyList(),failed=true)}
            runOnUiThread {
                if(generation!=mapSearchGeneration || isDestroyed)return@runOnUiThread
                val match=answer.results.firstOrNull()
                if(match!=null)selectMapResult(match)
                else status.text=if(answer.failed)"MAP SEARCH UNAVAILABLE / TRY COORDINATES" else PublicExplorationPolicy.UNAVAILABLE
            }
        }
    }
    private fun showFoundLocation(name:String,lat:Double,lon:Double) {
        if(!GpsDisplayPolicy.validCoordinate(lat,lon)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        clearMapPreview()
        showFoundPlace(SearchResult(name,"Coordinates","",lat,lon,local=true))
    }
    private fun validObjectiveIds():Set<String> = knownObjectives().map{it.id}.toSet()

    /**
     * A Journey is one ordered collection of independently verifiable goals.
     * No changes to GPS/photo completion rules or actual road routing.
     */
    /**
     * On-map journey editor: tap objective markers in sequence. Saved objective
     * state and previously planned Journey are untouched until SAVE.
     */
    private fun showJourneyPlanner() {
        objectivesPopup?.dismiss()
        radialMenu?.dismiss()
        objectiveBubble?.dismiss()
        if(mode=="JOURNEY_PLAN")return
        if(mode=="SNAP_PICK") {
            status.text="PLACE OR DISCARD YOUR SNAP FIRST"
            return
        }
        if(mode=="MOVE")cancelPinMove()
        journeyDraft.clear()
        journeyDraft.addAll(journeyStore.ids().filter{it in validObjectiveIds()})
        mode="JOURNEY_PLAN"
        followUser=false
        expeditionPalette?.visibility=View.GONE
        journeyPlanBar?.visibility=View.VISIBLE
        snapPickBar?.visibility=View.GONE
        updateJourneyPlanBar()
        status.text="PLAN "+terms.journey+" / TAP DESTINATION ICONS ON MAP"
        refresh()
    }

    private fun updateJourneyPlanBar() {
        val done=journeyDraft.count{objectiveStore.completed(it)}
        journeyPlanSummary?.text=if(journeyDraft.isEmpty())
            terms.journey+" · TAP MAP ICONS IN ORDER"
            else journeyDraft.size.toString()+" STOPS · "+done+" DONE · TAP TO ADD / REMOVE"
    }

    private fun toggleJourneyStopOnMap(x:Float,y:Float,mapView:MapView) {
        val candidate=drawnObjectiveTargets
            .map {o->
                val p=mapView.projection.toPixels(GeoPoint(o.latitude,o.longitude),Point())
                val distance=kotlin.math.hypot(
                    (p.x-x).toDouble(),(p.y-y).toDouble())
                o to distance
            }.minByOrNull{it.second}
        if(candidate==null || candidate.second>dp(50)) {
            status.text="TAP DIRECTLY ON A DESTINATION MARKER"
            return
        }
        val selected=candidate.first
        globalObjectiveStore.remember(selected)
        if(selected.id in journeyDraft) {
            journeyDraft.remove(selected.id)
            status.text=terms.journey+" / REMOVED "+selected.name.take(24)
        } else if(journeyDraft.size>=JourneyPlanner.MAX_STOPS) {
            status.text=terms.journey+" / MAXIMUM 40 STOPS"
            return
        } else {
            journeyDraft.add(selected.id)
            status.text=terms.journey+" / STOP "+journeyDraft.size+
                " / "+selected.name.take(24)
        }
        updateJourneyPlanBar()
        refresh()
    }

    private fun finishJourneyPlan(saved:Boolean) {
        mode="VIEW"
        journeyPlanBar?.visibility=View.GONE
        journeyDraft.clear()
        status.text=if(saved)terms.journey+" / READY"
            else terms.journey+" / EDITING CANCELLED"
        refresh()
    }

    private fun saveJourneyPlan() {
        if(journeyDraft.isEmpty() && journeyStore.ids().isNotEmpty()) {
            terraDialog()
                .setTitle("REMOVE SAVED "+terms.journey+"?")
                .setMessage("Only the stop list will be removed. Completed places and exploration are kept.")
                .setNegativeButton("KEEP",null)
                .setPositiveButton("REMOVE"){_,_->
                    if(objectiveStore.active in journeyStore.ids())objectiveStore.active=null
                    journeyStore.clear()
                    finishJourneyPlan(true)
                    status.text=terms.journey+" / CLEARED"
                }.show()
            return
        }
        if(journeyDraft.size<2) {
            status.text=terms.journey+" / SELECT AT LEAST TWO STOPS"
            journeyPlanSummary?.text="CHOOSE 2+ DESTINATIONS / CURRENT: "+journeyDraft.size
            return
        }
        journeyStore.save(journeyDraft.toList(),validObjectiveIds(),true)
        objectiveStore.enabled=true
        val next=journeyStore.ids().firstOrNull{it in validObjectiveIds() && !objectiveStore.completed(it)}
        objectiveStore.active=next
        val count=journeyDraft.size
        finishJourneyPlan(true)
        status.text=terms.journey+" STARTED / "+count+" STOPS"
    }

    private fun clearJourneyPlan() {
        if(journeyDraft.isEmpty())return
        // Reset only the draft: EXIT leaves the saved operation unchanged.
        journeyDraft.clear()
        updateJourneyPlanBar()
        status.text=terms.journey+" / TAP ICONS IN NEW ORDER / SAVE TO APPLY"
        refresh()
    }

    private fun showJourneyReorder() {
        if(mode!="JOURNEY_PLAN")return
        val all=knownObjectives().associateBy{it.id}
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(10))
            background=tacticalPanel()
        }
        root.addView(label("DRAG AND DROP OR USE ↑ / ↓ TO REORDER",11,sage))
        val rows=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val scroller=android.widget.ScrollView(this).apply{addView(rows)}
        root.addView(scroller,LinearLayout.LayoutParams(-1,dp(320)))
        lateinit var render:()->Unit
        render={
            rows.removeAllViews()
            journeyDraft.toList().forEachIndexed{index,id->
                val item=all[id]
                val row=LinearLayout(this).apply {
                    orientation=LinearLayout.HORIZONTAL
                    gravity=Gravity.CENTER_VERTICAL
                    setPadding(dp(4),dp(3),dp(4),dp(3))
                    background=GradientDrawable().apply {
                        cornerRadius=dp(6).toFloat()
                        setColor(ExpeditionThemes.current.surface)
                        setStroke(uiStroke(),subtleOutline(ExpeditionThemes.current.gold))
                    }
                }
                val name=label("${index+1}.  "+(item?.name?:id).take(23),12,sand)
                row.addView(name,LinearLayout.LayoutParams(0,dp(43),1f))
                val handle=action("≡").apply {
                    textSize=20f
                    contentDescription="Drag stop ${index+1} to a new position"
                    setOnLongClickListener {
                        row.startDragAndDrop(android.content.ClipData.newPlainText(
                            "journey_stop",id),View.DragShadowBuilder(row),id,0)
                        true
                    }
                }
                row.addView(handle,LinearLayout.LayoutParams(dp(37),dp(40)))
                row.addView(action("↑").apply {
                    textSize=15f
                    isEnabled=index>0
                    setOnClickListener {
                        if(index>0) {
                            java.util.Collections.swap(journeyDraft,index,index-1)
                            updateJourneyPlanBar();render();refresh()
                        }
                    }
                },LinearLayout.LayoutParams(dp(35),dp(40)))
                row.addView(action("↓").apply {
                    textSize=15f
                    isEnabled=index<journeyDraft.lastIndex
                    setOnClickListener {
                        if(index<journeyDraft.lastIndex) {
                            java.util.Collections.swap(journeyDraft,index,index+1)
                            updateJourneyPlanBar();render();refresh()
                        }
                    }
                },LinearLayout.LayoutParams(dp(35),dp(40)))
                row.addView(action("×").apply {
                    setOnClickListener {
                        journeyDraft.remove(id)
                        updateJourneyPlanBar();render();refresh()
                    }
                },LinearLayout.LayoutParams(dp(35),dp(40)))
                row.setOnLongClickListener {
                    row.startDragAndDrop(android.content.ClipData.newPlainText(
                        "journey_stop",id),View.DragShadowBuilder(row),id,0)
                    true
                }
                row.setOnDragListener{_,event->
                    when(event.action) {
                        android.view.DragEvent.ACTION_DRAG_STARTED->true
                        android.view.DragEvent.ACTION_DROP->{
                            val dragged=event.localState as? String
                            if(dragged!=null && dragged!=id &&
                                dragged in journeyDraft && id in journeyDraft) {
                                journeyDraft.remove(dragged)
                                journeyDraft.add(journeyDraft.indexOf(id),dragged)
                                updateJourneyPlanBar();render();refresh()
                            }
                            true
                        }
                        else->true
                    }
                }
                rows.addView(row,LinearLayout.LayoutParams(-1,dp(50)).apply{
                    bottomMargin=dp(5)
                })
            }
        }
        render()
        val pauseTitle=if(journeyStore.enabled)"PAUSE SAVED PLAN" else "RESUME SAVED PLAN"
        terraDialog()
            .setTitle(terms.journey+" / STOP ORDER")
            .setView(root)
            .setNeutralButton(pauseTitle) {_,_->
                if(journeyStore.ids().isNotEmpty()) {
                    journeyStore.enabled=!journeyStore.enabled
                    status.text=terms.journey+
                        (if(journeyStore.enabled)" / RESUMED" else " / PAUSED")
                }
            }
            .setPositiveButton("DONE",null).show()
    }

    private fun focusNextJourneyStop() {
        if(!journeyStore.enabled) {
            status.text=terms.journey+" / START OR RESUME A PLAN FIRST"
            showJourneyPlanner()
            return
        }
        val all=knownObjectives().associateBy{it.id}
        val next=journeyStore.ids().firstOrNull{
            it in all && !objectiveStore.completed(it)
        }
        if(next==null) {
            status.text=terms.journey+" / ALL STOPS COMPLETE"
            return
        }
        val o=all[next]
        if(o==null) {
            status.text=terms.journey+
                " / STOP NOT LOADED. RETURN ONLINE OR VIEW SAVED GOALS."
            return
        }
        objectiveStore.active=o.id
        objectivesPopup?.dismiss()
        focusObjective(o,true)
        status.text=terms.journey+" / NEXT: "+o.name.take(26)
    }

    private var expeditionCard:View?=null
    private var expeditionOffer:ExpeditionPlanner.Route?=null
    private var expeditionSeed=0
    private var afterPlaceCard:(()->Unit)?=null
    private var guideKey:List<String> =emptyList()
    private var guidePlaces:List<ReconObjective> =emptyList()

    private fun guideStops():List<ReconObjective> {
        if(!journeyStore.guided)return emptyList()
        val ids=journeyStore.ids()
        if(ids!=guideKey) {
            val known=knownObjectives().associateBy {it.id}
            guidePlaces=ids.mapNotNull {known[it]}
            guideKey=ids
        }
        return guidePlaces
    }

    /** An expedition under way continues; otherwise a new walk is offered at once. */
    private fun showOperations() {
        if(mode=="JOURNEY_PLAN")return
        if(mode!="VIEW") {status.text="FINISH THE CURRENT MAP EDIT FIRST";return}
        objectivesPopup?.dismiss()
        radialMenu?.dismiss()
        closeExpeditionCard()
        dismissMapSelection()
        closeWalkCard()
        if(journeyStore.guided)showExpeditionUnderWay() else {
            expeditionSeed=(System.currentTimeMillis()/1000).toInt()
            offerExpedition()
        }
    }

    private fun closeExpeditionCard() {
        expeditionCard?.let {hologramHost.removeView(it)}
        expeditionCard=null
        if(expeditionOffer!=null) {expeditionOffer=null;map.invalidate()}
        markDraft=null
        openMark=null
        if(mode=="MOVE")cancelPinMove()
        if(walkCard==null)mapControlsToggle?.visibility=View.VISIBLE
    }

    private val expeditionGold=0xffffd79a.toInt()
    private fun expeditionButton(caption:String,main:Boolean,click:()->Unit)=action(caption).apply {
        textSize=if(main)16f else 14f
        isAllCaps=false
        if(main) {
            setTextColor(0xff1a2030.toInt());typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            background=GradientDrawable().apply {cornerRadius=dp(14).toFloat();setColor(expeditionGold)}
        } else {setTextColor(ExpeditionThemes.current.light);background=null}
        setOnClickListener {click()}
    }
    private fun expeditionTitle(text:String)=label(text,23,0xfff8efe0.toInt()).apply {
        typeface=Typeface.SERIF;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
    }
    private fun expeditionLine(text:String)=label(text,17,ExpeditionThemes.current.light).apply {
        typeface=Typeface.create(Typeface.SERIF,Typeface.ITALIC);setPadding(0,dp(10),0,dp(4))
        breakStrategy=android.text.Layout.BREAK_STRATEGY_BALANCED
    }
    private fun expeditionSheet(animate:Boolean,fill:LinearLayout.()->Unit) {
        expeditionCard?.let {hologramHost.removeView(it)}
        val card=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(16),dp(20),dp(12))
            background=KitChrome.panel(ExpeditionThemes.current,dp(20).toFloat())
            isClickable=true
            fill()
        }
        expeditionCard=card
        hologramHost.addView(card,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {setMargins(dp(12),0,dp(12),dp(14))})
        mapControlsToggle?.visibility=View.GONE
        if(animate) {
            card.alpha=0f;card.translationY=dp(24).toFloat()
            card.animate().alpha(1f).translationY(0f).setDuration(260L).start()
        }
        map.invalidate()
    }

    private fun expeditionTime()=getSharedPreferences("terra_journey_v1",Context.MODE_PRIVATE).getString("time",null)
        ?.let {saved->ExpeditionTime.entries.firstOrNull {it.name==saved}} ?: ExpeditionTime.TWO_HOURS

    private fun offerExpedition(refreshing:Boolean=false) {
        val theme=ExpeditionThemes.current
        val time=expeditionTime()
        val position=fogOverlay.currentPosition
        val start=position ?: GeoPoint(map.mapCenter.latitude,map.mapCenter.longitude)
        val towers=ordinaryTowers()
        val places=GlobalObjectivePolicy.distinct(emptyList(),(explorationSeeds+
            globalObjectiveStore.nearby(start.latitude,start.longitude,15.0)+regionalObjectives).distinctBy {it.id}.filter {
                ExplorationFocus.suggest(it) && objectiveVisible(it) && profileVisible(it) && !objectiveStore.completed(it.id) &&
                    it.id !in towers && it.category!="SAVED" && !it.category.startsWith("EVENT_")
            })
        val route=ExpeditionPlanner.compose(start.latitude,start.longitude,places,time,expeditionSeed)
        expeditionOffer=route
        val title=ExpeditionPlanner.title(vectorBasemap?.districtNear(start.latitude,start.longitude),
            java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
        expeditionSheet(!refreshing) {
            addView(LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                addView(label("You have",14,theme.muted),LinearLayout.LayoutParams(0,-2,1f))
                ExpeditionTime.entries.forEach {option->
                    addView(label(option.label,14,if(option==time)0xff1a2030.toInt() else theme.light).apply {
                        gravity=Gravity.CENTER;setPadding(dp(14),0,dp(14),0)
                        isClickable=true;isSelected=option==time;contentDescription="You have ${option.label}"
                        background=GradientDrawable().apply {
                            cornerRadius=dp(20).toFloat()
                            if(option==time)setColor(expeditionGold) else setStroke(dp(1),subtleOutline(theme.muted,130))
                        }
                        setOnClickListener {
                            getSharedPreferences("terra_journey_v1",Context.MODE_PRIVATE).edit().putString("time",option.name).apply()
                            offerExpedition(true)
                        }
                    },LinearLayout.LayoutParams(-2,dp(40)).apply {leftMargin=dp(6)})
                }
            },LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(14)})
            if(route==null) {
                addView(expeditionTitle("Nothing new within reach"))
                addView(expeditionLine(if(time==ExpeditionTime.HALF_DAY)"Move the map or come back when more places have loaded." else "Give yourself a little more time."))
            } else {
                addView(expeditionTitle(title))
                addView(label("${route.stops.size} places · about ${ExpeditionPlanner.distance(route.metres)} on foot"+
                    (if(position==null)" · from the middle of the map" else ""),14,theme.muted).apply {setPadding(0,dp(4),0,0)})
                addView(expeditionLine(ObjectiveTeasers.forObjective(route.stops.first())))
                addView(LinearLayout(context).apply {
                    orientation=LinearLayout.HORIZONTAL
                    addView(expeditionButton("Set out",true) {beginExpedition(route,title)},LinearLayout.LayoutParams(0,dp(50),1.7f))
                    addView(expeditionButton("Another",false) {expeditionSeed++;offerExpedition(true)},LinearLayout.LayoutParams(0,dp(50),1f))
                },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
            }
            addView(label("Plan my own",14,theme.muted).apply {
                gravity=Gravity.CENTER;isClickable=true
                setOnClickListener {closeExpeditionCard();showJourneyPlanner()}
            },LinearLayout.LayoutParams(-1,dp(44)))
        }
        if(route!=null)frameOnMap(listOf(start)+route.stops.map {GeoPoint(it.latitude,it.longitude)},.24)
    }

    private fun beginExpedition(route:ExpeditionPlanner.Route,title:String) {
        fun start() {
            route.stops.forEach {globalObjectiveStore.remember(it)}
            journeyStore.begin(route.stops.map {it.id},title,System.currentTimeMillis())
            objectiveStore.enabled=true
            objectiveStore.active=route.stops.first().id
            closeExpeditionCard()
            showExpeditionUnderWay()
            refresh()
        }
        if(journeyStore.ids().isEmpty())start()
        else terraDialog().setTitle("Replace your own plan?")
            .setMessage("Your saved list of stops will be replaced. Visited places are kept.")
            .setNegativeButton("Keep it",null).setPositiveButton("Replace") {_,_->start()}.show()
    }

    private fun showExpeditionUnderWay() {
        val stops=guideStops()
        val done=stops.count {objectiveStore.completed(it.id)}
        val next=stops.firstOrNull {!objectiveStore.completed(it.id)}
        if(next==null) {finishExpedition();return}
        val theme=ExpeditionThemes.current
        expeditionSheet(true) {
            addView(expeditionTitle(journeyStore.title))
            addView(label(listOfNotNull("Light ${done+1} of ${stops.size}",ObjectiveTeasers.kind(next),distanceLabel(next)).joinToString(" · "),14,theme.muted)
                .apply {setPadding(0,dp(4),0,0)})
            addView(expeditionLine(ObjectiveTeasers.forObjective(next)))
            addView(LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                addView(expeditionButton("Show the light",true) {
                    closeExpeditionCard()
                    objectiveStore.active=next.id
                    focusObjective(next)
                    showObjective(next)
                },LinearLayout.LayoutParams(0,dp(50),1.7f))
                addView(expeditionButton("Skip it",false) {
                    journeyStore.drop(next.id)
                    objectiveStore.active=journeyStore.next(objectiveStore::completed)
                    refresh();showExpeditionUnderWay()
                },LinearLayout.LayoutParams(0,dp(50),1f))
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
            addView(label("End expedition",14,theme.muted).apply {
                gravity=Gravity.CENTER;isClickable=true
                setOnClickListener {
                    terraDialog().setTitle("End this expedition?")
                        .setMessage("Visited places are kept. The remaining lights return to the fog.")
                        .setNegativeButton("Keep going",null).setPositiveButton("End") {_,_->finishExpedition()}.show()
                }
            },LinearLayout.LayoutParams(-1,dp(44)))
        }
        val from=fogOverlay.currentPosition
        frameOnMap(listOfNotNull(from)+GeoPoint(next.latitude,next.longitude),.2)
    }

    /** Writes the walk into the journal. An expedition without a single visit leaves nothing behind. */
    private fun finishExpedition() {
        val visited=guideStops().filter {objectiveStore.completed(it.id)}
        val started=journeyStore.started;val title=journeyStore.title;val now=System.currentTimeMillis()
        if(objectiveStore.active in journeyStore.ids())objectiveStore.active=null
        journeyStore.clear()
        closeExpeditionCard()
        if(visited.isEmpty()) {status.text="EXPEDITION ENDED";refresh();return}
        val walked=ExplorationStats.eligibleSteps(records.filter {!it.manual && it.timestamp in started..now}).sumOf {(a,b)->
            GlobalObjectivePolicy.distanceMetres(a.latitude,a.longitude,b.latitude,b.longitude)
        }
        val between=visited.zipWithNext().sumOf {(a,b)->GlobalObjectivePolicy.distanceMetres(a.latitude,a.longitude,b.latitude,b.longitude)}
        val distance=if(walked>=between*.8 && walked>50)ExpeditionPlanner.distance(walked)
            else "about "+ExpeditionPlanner.distance(between*ExpeditionPlanner.STREETS)
        val last=visited.last()
        // The time of setting out is kept as the first visit, so notes and backups need no new format.
        val entry=FieldNote(last.latitude,last.longitude,title,"EXPEDITION",
            ExpeditionPlanner.record(visited.map {it.name},distance,now-started),now,"✦",emptyList(),listOf(started))
        notes.clear();notes.addAll(fieldNotes.load())
        notes.add(entry);fieldNotes.save(notes)
        status.text="EXPEDITION / IN YOUR JOURNAL"
        refresh()
        showExpeditionRecap(entry)
    }

    private fun expeditionVisits(entry:FieldNote):List<FieldNote> =ExpeditionPlanner.names(entry.body).mapNotNull {name->
        notes.filter {it.kind=="CHECKPOINT" && it.title==name}.minByOrNull {
            GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,entry.latitude,entry.longitude)
        }
    }
    private fun expeditionPhotos(entry:FieldNote)=expeditionVisits(entry).mapNotNull(::mainPhoto)

    private fun showExpeditionRecap(entry:FieldNote) {
        val theme=ExpeditionThemes.current
        dismissMapSelection()
        closeExpeditionCard()
        closeWalkCard()
        val started=entry.visits.firstOrNull() ?: entry.time
        val visits=expeditionVisits(entry)
        val steps=records.filter {!it.manual && it.timestamp in started..entry.time}
        val stops=visits.map {GeoPoint(it.latitude,it.longitude)}.ifEmpty {listOf(GeoPoint(entry.latitude,entry.longitude))}
        val trail=if(steps.size<10)listOf(stops) else {
            val parts=ArrayList<MutableList<GeoPoint>>()
            steps.forEachIndexed {i,p->
                if(i==0 || !joinsTrace(steps,i))parts.add(ArrayList())
                parts.last().add(GeoPoint(p.latitude,p.longitude))
            }
            parts
        }
        walkTrail=trail
        val card=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(16),dp(20),dp(12))
            background=KitChrome.panel(theme,dp(20).toFloat())
            isClickable=true
        }
        card.addView(label(java.text.SimpleDateFormat("d MMMM yyyy",java.util.Locale.ENGLISH).format(java.util.Date(started)),14,theme.muted))
        card.addView(expeditionTitle(entry.title))
        card.addView(label(ExpeditionPlanner.facts(entry.body),14,expeditionGold).apply {setPadding(0,dp(4),0,0)})
        val photos=visits.mapNotNull {visit->mainPhoto(visit)?.let {visit to it}}
        if(photos.isNotEmpty())card.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false
            addView(LinearLayout(context).apply {
                photos.forEach {(visit,file)->
                    addView(android.widget.ImageView(context).apply {
                        scaleType=android.widget.ImageView.ScaleType.CENTER_CROP
                        background=GradientDrawable().apply {cornerRadius=dp(10).toFloat();setColor(theme.dark)}
                        clipToOutline=true
                        contentDescription="Show where this photo was taken: "+visit.title
                        setImageBitmap(runCatching {loadOrientedPhoto(File(filesDir,file),360)}.getOrNull())
                        setOnClickListener {showExisting(visit,near=true)}
                    },LinearLayout.LayoutParams(dp(104),dp(104)).apply {rightMargin=dp(8)})
                }
            })
        },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
        card.addView(expeditionLine(ExpeditionPlanner.names(entry.body).joinToString(ExpeditionPlanner.ARROW)).apply {
            textSize=15f;maxLines=4;ellipsize=android.text.TextUtils.TruncateAt.END
        })
        card.addView(LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            addView(expeditionButton("Close",true) {closeWalkCard()},LinearLayout.LayoutParams(0,dp(50),1.7f))
            addView(expeditionButton("Remove",false) {
                terraDialog().setTitle("Remove this entry?").setMessage("Only this journal entry is removed. Visited places and photos are kept.")
                    .setNegativeButton("Keep",null).setPositiveButton("Remove") {_,_->
                        notes.clear();notes.addAll(fieldNotes.load().filterNot {it.kind=="EXPEDITION" && it.time==entry.time})
                        fieldNotes.save(notes);closeWalkCard();refresh()
                    }.show()
            },LinearLayout.LayoutParams(0,dp(50),1f))
        },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(10)})
        walkCard=card
        hologramHost.addView(card,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {setMargins(dp(12),0,dp(12),dp(14))})
        mapControlsToggle?.visibility=View.GONE
        frameOnMap(trail.flatten(),.24)
        map.invalidate()
    }

    /** Brings [points] into the part of the map above a card. */
    private fun frameOnMap(points:List<GeoPoint>,lift:Double,exact:Double?=null,done:()->Unit={}) {
        if(points.isEmpty() || map.width==0 || map.height==0)return
        releaseCamera()
        followUser=false
        if(::followButton.isInitialized)followButton.text="LOCATE ○"
        val north=points.maxOf {it.latitude};val south=points.minOf {it.latitude}
        val west=points.minOf {it.longitude};val east=points.maxOf {it.longitude}
        val scale=tilesScale()
        val zoom=exact ?: (CameraJumpPolicy.zoomForBounds(west,north,east,south,(map.width/scale).toInt(),(map.height/scale).toInt())-.5)
            .coerceIn(9.0,16.4)
        val latitude=(north+south)/2
        val metres=map.height*lift*40075016.0*kotlin.math.cos(Math.toRadians(latitude))/(256*Math.pow(2.0,zoom)*scale)
        val down=Math.toRadians(VectorCameraPolicy.bearing(map.mapOrientation)+180)
        flyCamera(GeoPoint(latitude+metres*kotlin.math.cos(down)/111320,
            (west+east)/2+metres*kotlin.math.sin(down)/(111320*kotlin.math.cos(Math.toRadians(latitude)).coerceAtLeast(.01))),zoom) {done()}
    }

    private val expeditionInk=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND}
    private val expeditionDots by lazy {android.graphics.DashPathEffect(floatArrayOf(1f,dp(8).toFloat()),0f)}
    private val expeditionPath=android.graphics.Path()
    /** Lights joined by a thin thread. It shows the order of the places and is not a street to follow. */
    private fun drawExpedition(canvas:Canvas,mapView:MapView) {
        val offer=expeditionOffer
        if(offer==null && (mode=="JOURNEY_PLAN" || !journeyStore.guided))return
        val stops=offer?.stops ?: guideStops()
        fun visited(o:ReconObjective)=offer==null && objectiveStore.completed(o.id)
        val next=stops.indexOfFirst {!visited(it)}
        if(next<0)return
        val points=stops.map {mapView.projection.toPixels(GeoPoint(it.latitude,it.longitude),Point())}
        fun thread(a:Point,b:Point,bend:Float,alpha:Int,dotted:Boolean) {
            expeditionPath.rewind()
            expeditionPath.moveTo(a.x.toFloat(),a.y.toFloat())
            expeditionPath.quadTo((a.x+b.x)/2f-(b.y-a.y)*bend,(a.y+b.y)/2f+(b.x-a.x)*bend,b.x.toFloat(),b.y.toFloat())
            expeditionInk.color=if(MapMarkerPolicy.night)0xffffdca6.toInt() else 0xff8a4d12.toInt()
            expeditionInk.alpha=alpha
            expeditionInk.strokeWidth=dp(2).toFloat()
            expeditionInk.pathEffect=if(dotted)expeditionDots else null
            canvas.drawPath(expeditionPath,expeditionInk)
        }
        for(i in 1 until points.size) {
            val bend=if(i%2==0).12f else -.12f
            if(i<next)thread(points[i-1],points[i],bend,120,false)
            else if(i>next)thread(points[i-1],points[i],bend,190,true)
        }
        fogOverlay.currentPosition?.let {thread(mapView.projection.toPixels(it,Point()),points[next],.1f,235,false)}
        stops.forEachIndexed {i,o->
            if(i<next || i==next && offer==null)return@forEachIndexed
            val last=i==stops.lastIndex
            canvas.save()
            canvas.rotate(-mapView.mapOrientation,points[i].x.toFloat(),points[i].y.toFloat())
            designKitArt.draw(canvas,"attraction",points[i].x.toFloat(),points[i].y.toFloat(),
                dp(if(last)64 else if(i==next)56 else 40).toFloat(),if(last || i==next)255 else 170)
            canvas.restore()
        }
    }

    private fun showObjectives() {
        objectivesPopup?.dismiss()
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(11),dp(12),dp(11))
            background=tacticalPanel()
            clipToOutline=true
        }
        panel.addView(label("◎ "+terms.plural,14,sand))
        if(objectiveStore.hasRemoved())panel.addView(action("Restore removed map places").apply {
            setOnClickListener {objectiveStore.restoreRemoved();refresh();showObjectives()}
        },LinearLayout.LayoutParams(-1,dp(40)))
        panel.addView(action(if(discoveryProfile.enabled)"MY PROFILE · SHOW ALL" else "ALL PLACES · USE PROFILE").apply{
            applyExpeditionStyle(this,discoveryProfile.enabled)
            setOnClickListener{
                setProfileEnabled(!discoveryProfile.enabled)
                text=if(discoveryProfile.enabled)"MY PROFILE · SHOW ALL" else "ALL PLACES · USE PROFILE"
                applyExpeditionStyle(this,discoveryProfile.enabled)
            }
        },LinearLayout.LayoutParams(-1,dp(37)))
        val search=EditText(this).apply {
            hint="⌕ Search "+terms.plural.lowercase(java.util.Locale.US);setSingleLine(true)
            setTextColor(sand);setHintTextColor(sage);textSize=13f
        }
        panel.addView(search)
        val lookup=action("↻ REFRESH PLACES NEAR MAP CENTER").apply {
            applyExpeditionStyle(this)
            setOnClickListener {
                if(map.zoomLevelDouble<7.0) {
                    map.controller.setZoom(10.0)
                    status.text="ZOOMED IN TO FIND NEARBY PLACES"
                }
                reportWorldRefresh=true
                scheduleGlobalObjectiveRefresh(0L)
                status.text="LOOKING FOR NEARBY PLACES"
            }
        }
        panel.addView(lookup,LinearLayout.LayoutParams(-1,dp(40)).apply {
            topMargin=dp(4)
            bottomMargin=dp(4)
        })
        val list=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        val scroll=android.widget.ScrollView(this).apply {addView(list)}
        panel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        fun populate(query:String) {
            list.removeAllViews()
            val center=map.mapCenter
            val radius=GlobalObjectivePolicy.nearbyRadiusMetres(map.zoomLevelDouble)
            val nearby=allObjectives().filter { goal ->
                GlobalObjectivePolicy.distanceMetres(center.latitude,center.longitude,
                    goal.latitude,goal.longitude)<radius ||
                    goal.id in journeyStore.ids() || goal.id==objectiveStore.active
            }
            val candidates=if(query.isNotBlank())knownObjectives() else nearby
            // The list does not give away what is still in the fog; a search by name finds everything.
            val (unknown,known)=candidates.filterNot {objectiveStore.isHidden(it.id)}
                .partition {query.isBlank() && hiddenByFog(it)}
            val undiscovered=unknown.count {ExplorationFocus.suggest(it) && profileVisible(it)}
            if(undiscovered>0)list.addView(label("$undiscovered more "+(if(undiscovered==1)"place is" else "places are")+
                " hidden in the fog nearby",12,sage).apply {setPadding(dp(10),dp(8),dp(8),dp(10))})
            val visible=known
                .filter{it.id==objectiveStore.active || it.id in journeyStore.ids() || ExplorationFocus.suggest(it)}
                .filter{query.isNotBlank() || profileVisible(it)}
                .filter {it.name.contains(query,true)||it.category.contains(query,true)||
                    FoodPricePolicy.label(it.category).contains(query,true)||
                    ObjectiveTeasers.forObjective(it).contains(query,true)}
            if(visible.isEmpty() && undiscovered==0) {
                val detail=if(query.isNotBlank())
                    "NO MATCHING PLACES. TRY A DIFFERENT SEARCH."
                    else if(map.zoomLevelDouble<7.0)
                    "ZOOM IN TO FIND NEARBY PLACES."
                    else if(offline)
                    "OFFLINE / NO CACHED PLACES IN THIS AREA."
                    else if(globalObjectiveLoading)
                    "SEARCHING OPENSTREETMAP FOR LOCAL PLACES…"
                    else "NO LOCAL PLACES YET. TAP REFRESH OR ZOOM IN."
                list.addView(label(detail,12,sage).apply{
                    setPadding(dp(10),dp(14),dp(8),dp(14))
                    maxLines=3
                })
            }
            visible.sortedWith(compareBy<ReconObjective> {
                    if(objectiveStore.completed(it.id))2
                    else if(objectiveStore.active==it.id)0 else 1
                }.thenBy{discoveryProfile.rank(it,GlobalObjectivePolicy.distanceMetres(center.latitude,
                    center.longitude,it.latitude,it.longitude))}.thenBy{it.name})
                .forEach {o ->
                    val state=when {
                        objectiveStore.completed(o.id)->"✓ DONE"
                        objectiveStore.active==o.id->"● ACTIVE"
                        else->"◇ NEW"
                    }
                    val card=LinearLayout(this).apply{
                        orientation=LinearLayout.VERTICAL
                        setPadding(dp(8),dp(6),dp(8),dp(6))
                        background=GradientDrawable().apply {
                            cornerRadius=dp(6).toFloat()
                            setColor(if(objectiveStore.active==o.id)
                                ExpeditionThemes.current.raised else ExpeditionThemes.current.moss)
                        }
                        isClickable=true
                        isFocusable=true
                        contentDescription=o.name+", "+state+", "+ObjectiveTeasers.forObjective(o)
                        setOnClickListener{objectivesPopup?.dismiss();focusObjective(o)}
                        setOnLongClickListener{objectivesPopup?.dismiss();focusObjective(o,true);true}
                    }
                    val line=LinearLayout(this).apply{
                        orientation=LinearLayout.HORIZONTAL
                        gravity=Gravity.CENTER_VERTICAL
                    }
                    line.addView(label(o.name,13,sand).apply {
                        setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                        maxLines=2
                    },LinearLayout.LayoutParams(0,-2,1f))
                    line.addView(label(state,9,sage).apply{
                        gravity=Gravity.END or Gravity.CENTER_VERTICAL
                        setPadding(dp(5),0,0,0)
                    })
                line.addView(placeIcon(R.drawable.tu_trash,"Remove objective",danger=true){confirmDeleteObjective(o)},
                    LinearLayout.LayoutParams(dp(44),dp(44)))
                    card.addView(line)
                    card.addView(label(FoodPricePolicy.label(o.category),9,sage))
                    card.addView(label(if(o.id.startsWith("dining_"))o.brief else ObjectiveTeasers.forObjective(o),11,sand).apply{
                        maxLines=2
                        ellipsize=android.text.TextUtils.TruncateAt.END
                    })
                    list.addView(card,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(4)})
                }
        }
        search.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {populate(s.toString())}
            override fun afterTextChanged(s:android.text.Editable?) {}
        })
        populate("")
        refreshOpenObjectives={
            if(objectivesPopup?.isShowing==true &&
                objectivesPopup?.contentView===panel)populate(search.text.toString())
        }
        if(!offline)scheduleGlobalObjectiveRefresh(0L)
        val objectivesWidth=dp(310).coerceAtMost(
            resources.displayMetrics.widthPixels-dp(16))
        val objectivesHeight=dp(480).coerceAtMost(
            (resources.displayMetrics.heightPixels-dp(150)).coerceAtLeast(dp(280)))
        objectivesPopup=PopupWindow(panel,objectivesWidth,objectivesHeight,true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(8).toFloat()
            setOnDismissListener {
                if(objectivesPopup?.contentView===panel) {
                    objectivesPopup=null
                    refreshOpenObjectives=null
                }
            }
            showAtLocation(map,Gravity.TOP or Gravity.START,dp(8),dp(84))
        }
    }
    private var proofGpsPending=false
    /** A visited place stays visited: a nicer photo needs neither GPS nor being there. */
    private fun changeObjectivePhoto(o:ReconObjective) {
        if(!objectiveStore.completed(o.id) || objectivePhotoTargetId!=null || proofGpsPending)return
        terraDialog().setTitle(o.name).setItems(arrayOf("Take photo","Choose from gallery")) {_,choice->
            objectivePhotoTargetId=o.id
            val started=runCatching {
                if(choice==1)startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE);type="image/*"
                },REQUEST_PLACE_PHOTO) else startActivityForResult(cameraIntent() ?: error("No storage"),87)
            }.isSuccess
            if(!started) {objectivePhotoTargetId=null;status.text="CAMERA OR GALLERY UNAVAILABLE"}
        }.setNegativeButton("Cancel",null).show()
    }

    private fun requestObjectiveProofPhoto(o:ReconObjective) {

        if(!PublicExplorationPolicy.allowed(o)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        // Completed destinations can receive a new verified photo. The old
        // photograph and original completion remain intact until save succeeds.
        if(objectivePhotoTargetId!=null || proofGpsPending)return
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            objectivePhotoPermissionId=o.id
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),12)
            return
        }
        proofGpsPending=true
        status.text=terms.single+" / VERIFYING LIVE GPS..."
        // Never use map center, an old location, or a manually placed marker as proof.
        val token=com.google.android.gms.tasks.CancellationTokenSource()
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY,token.token)
            .addOnSuccessListener {fix->
                proofGpsPending=false
                if(isFinishing || isDestroyed)return@addOnSuccessListener
                if(fix==null || !fix.hasAccuracy() || !fix.accuracy.isFinite() || fix.accuracy<=0f || fix.accuracy>CheckInPolicy.MAX_ACCURACY_METRES ||
                    !fix.latitude.isFinite() || !fix.longitude.isFinite()) {
                    status.text=terms.single+" / GPS ACCURACY REQUIRED (35m OR BETTER)"
                    showGpsProofHelp(o,"Your GPS accuracy is not yet within 35m.")
                    return@addOnSuccessListener
                }
                val fixAgeMillis=(android.os.SystemClock.elapsedRealtimeNanos()-fix.elapsedRealtimeNanos)/1000000L
                if(fixAgeMillis<0L || fixAgeMillis>CheckInPolicy.MAX_FIX_AGE_MS) {
                    status.text=terms.single+" / WAIT FOR A FRESH GPS FIX"
                    showGpsProofHelp(o,"The location reading is too old.")
                    return@addOnSuccessListener
                }
                val distance=FloatArray(1)
                android.location.Location.distanceBetween(
                    fix.latitude,fix.longitude,o.latitude,o.longitude,distance)
                if(CheckInPolicy.state(distance[0],fix.accuracy,fixAgeMillis)!=CheckInPolicy.State.READY) {
                    status.text=terms.single+" LOCKED / "+distance[0].toInt()+"m AWAY / NEED 200m"
                    showGpsProofHelp(o,"You are currently outside the 200m check-in range.")
                    return@addOnSuccessListener
                }
                val values=android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                        "terra_mission_"+System.currentTimeMillis()+".jpg")
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
                }
                val uri=contentResolver.insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
                if(uri==null) {
                    status.text=terms.single+" / CAMERA STORAGE UNAVAILABLE"
                    return@addOnSuccessListener
                }
                cameraUri=uri
                objectivePhotoTargetId=o.id
                try {
                    startActivityForResult(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                        putExtra(android.provider.MediaStore.EXTRA_OUTPUT,uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    },87)
                } catch(ex:Exception) {
                    contentResolver.delete(uri,null,null)
                    cameraUri=null
                    objectivePhotoTargetId=null
                    status.text=terms.single+" / CAMERA UNAVAILABLE"
                }
            }.addOnFailureListener {
                proofGpsPending=false
                status.text=terms.single+" / LIVE GPS UNAVAILABLE"
            }
    }

    private fun confirmDeleteObjective(o:ReconObjective) {
        val saved=o.id.startsWith("saved_")
        terraDialog()
            .setTitle(if(saved)"Delete objective?" else "Remove from map?")
            .setMessage(o.name+"\n\n"+(if(saved)"Your saved pin will be deleted." else "You can restore this place from the objectives list.")+
                " Photos and notes will be kept.")
            .setNegativeButton("CANCEL",null)
            .setPositiveButton(if(saved)"DELETE" else "REMOVE") {_,_->
                if(objectiveStore.removeLocal(o.id)) {
                    journeyDraft.remove(o.id)
                    if(hologramSelection?.id==o.id)closeHologramCard(false)
                    journeyStore.save(journeyStore.ids().filterNot{it==o.id},
                        validObjectiveIds(),journeyStore.enabled,keepGuide=true)
                    if(movingObjectiveId==o.id)cancelPinMove()
                    if(pendingObjective?.id==o.id)clearMapPreview()
                    objectiveBubble?.dismiss()
                    objectivesPopup?.dismiss()
                    status.text="REMOVED / "+o.name.take(28)
                    refresh()
                } else status.text=terms.single+" / DELETE FAILED"
            }.show().getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            .setTextColor(Color.rgb(227,128,112))
    }

    private fun hologramCardWidth():Int = minOf(dp(280),(map.width*.84f).toInt(),map.width-dp(16))
        .coerceAtLeast(1)

    /** [exact] is used for areas, which should fit the screen instead of being entered. */
    private fun focusMapOn(point:GeoPoint,building:ReconObjective?=null,exact:Double?=null) {
        if(map.width==0 || map.height==0)return
        cameraFlight?.cancel()
        cameraFlight=null
        val zoom=map.zoomLevelDouble
        val limit=if(building==null)CameraJumpPolicy.CLOSE_ZOOM else vectorBasemap?.hologramCamera()?.let {
            CameraJumpPolicy.zoomForHeight(zoom,it.altitude,vectorBasemap?.buildingHeight(building))
        } ?: CameraJumpPolicy.CLOSE_ZOOM
        val target=exact?.coerceIn(map.minZoomLevel,map.maxZoomLevel) ?: CameraJumpPolicy.targetZoom(zoom,map.maxZoomLevel,limit)
        val screen=map.toMapScreen(map.projection.toPixels(point,Point()))
        val earlier=cameraBeforeCard ?: cameraReturn
        cameraReturn=null
        cameraBeforeCard=earlier
        if(CameraJumpPolicy.staysPut(zoom,target,screen.x,screen.y,map.width,map.height))return
        if(earlier==null) {
            val center=map.mapCenter
            cameraBeforeCard=CardCamera(GeoPoint(center.latitude,center.longitude),
                zoom,map.mapOrientation,tiltedMap,freePitch,followUser)
        }
        followUser=false
        if(::followButton.isInitialized)followButton.text="LOCATE ○"
        flyCamera(point,target) {if(environmentChoice()==MapEnvironmentChoice.AUTO)applyAdaptiveMapStyle()}
    }

    private var openDetailsFor:String?=null
    private fun expandObjective(o:ReconObjective) {
        if(!PublicExplorationPolicy.allowed(o)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        focusMapOn(GeoPoint(o.latitude,o.longitude),o)
        showObjectiveDetails(o)
    }

    private fun hostObjectiveCard(body:View) {
        hologramCard=body
        val compact=compactHologram
        val widthDp=map.width/resources.displayMetrics.density
        val width=if(compact)dp(SpatialLayoutPolicy.compactWidthDp(widthDp))
            else dp(SpatialLayoutPolicy.detailWidthDp(widthDp))
        val gravity=if(compact)Gravity.TOP or Gravity.START else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        body.clipToOutline=true
        val short=!compact && SpatialLayoutPolicy.scrollWholeSheet(map.height/resources.displayMetrics.density)
        val holder=if(short)ScrollView(this).apply {
            isFillViewport=false;isVerticalScrollBarEnabled=false
            clipToPadding=true;addView(body,FrameLayout.LayoutParams(-1,-2))
        } else body
        val height=if(short)dp(SpatialLayoutPolicy.detailHeightDp(map.height/resources.displayMetrics.density)) else -2
        hologramHost.addView(holder,FrameLayout.LayoutParams(width.coerceAtLeast(1),height,gravity).apply {
            if(!compact)bottomMargin=dp(SpatialLayoutPolicy.BOTTOM_RESERVE_DP)
        })
        body.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->buildingHologram?.invalidate()}
        buildingHologram?.attachCard(if(compact)body else null,centered=!compact)
        if(!compact)body.visibility=View.VISIBLE
        if(android.animation.ValueAnimator.areAnimatorsEnabled()) {
            body.alpha=0f
            if(!compact)body.translationY=dp(8).toFloat()
            body.animate().alpha(1f).translationY(0f).setDuration(200L).start()
        }
        refresh()
    }

    private fun showObjective(o:ReconObjective) {
        if(!PublicExplorationPolicy.allowed(o)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        globalObjectiveStore.remember(o)
        openDetailsFor=null
        val detail=if(objectiveStore.completed(o.id))"Visited" else ObjectiveTeasers.kind(o)
        showCompactObjective(o,detail) {expandObjective(o)}
        focusMapOn(GeoPoint(o.latitude,o.longitude),o)
    }

    private fun objectiveNameUnique(o:ReconObjective):Boolean =
        knownObjectives().none{it.id!=o.id && it.name.trim().equals(o.name.trim(),true)}

    private fun objectivePhotoCandidates(o:ReconObjective):List<String> =
        ObjectivePhotoPolicy.candidates(o,fieldNotes.load(),objectiveNameUnique(o))

    private fun bindObjectivePhoto(o:ReconObjective,owner:View,thumb:android.widget.ImageView,
        maxDimension:Int,onLoaded:((String)->Unit)?=null,onMissing:(()->Unit)?=null) {
        val files=objectivePhotoCandidates(o)
        if(files.isEmpty()){onMissing?.invoke();return}
        objectivePhotoWorker.execute {
            var chosen:String?=null
            var bitmap:android.graphics.Bitmap?=null
            for(name in files) {
                val candidate=loadOrientedPhoto(File(filesDir,name),maxDimension)
                if(candidate!=null){chosen=name;bitmap=candidate;break}
            }
            val decoded=bitmap
            val file=chosen
            handler.post {
                if(isDestroyed || hologramCard!==owner){decoded?.recycle();return@post}
                if(decoded!=null && file!=null) {
                    thumb.setImageBitmap(decoded)
                    thumb.visibility=View.VISIBLE
                    onLoaded?.invoke(file)
                } else onMissing?.invoke()
            }
        }
    }
    private val objectivePhotoWorker=java.util.concurrent.ThreadPoolExecutor(1,1,0L,
        java.util.concurrent.TimeUnit.MILLISECONDS,java.util.concurrent.ArrayBlockingQueue<Runnable>(2),
        java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy())

    private fun placeIcon(icon:Int,description:String,selected:Boolean=false,danger:Boolean=false,
                          click:()->Unit):android.widget.ImageButton {
        val colors=ExpeditionThemes.current
        return android.widget.ImageButton(this).apply {
            setImageResource(icon)
            contentDescription=description
            tooltipText=description
            isSelected=selected
            scaleType=android.widget.ImageView.ScaleType.CENTER
            setPadding(0,0,0,0)
            setColorFilter(when {danger->Color.rgb(250,144,129);selected->colors.accent;else->colors.light})
            val tile=if(danger)GradientDrawable().apply{
                cornerRadius=dp(KitChrome.ACTION_RADIUS_DP).toFloat();setColor(subtleOutline(Color.RED,45))
            }else KitChrome.capsule(colors,selected,dp(KitChrome.ACTION_RADIUS_DP).toFloat())
            background=android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(subtleOutline(colors.accent,80)),tile,null)
            setOnClickListener {click()}
        }
    }

    private fun nearPosition(o:ReconObjective)=fogOverlay.currentPosition?.let {
        GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,o.latitude,o.longitude)<=KitObjectiveArtwork.NEAR_METRES
    }==true
    private fun distanceLabel(o:ReconObjective):String?=fogOverlay.currentPosition?.let {
        val metres=GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,o.latitude,o.longitude)
        if(metres<1000)"${metres.toInt()} m away" else "%.1f km away".format(java.util.Locale.US,metres/1000)
    }

    private fun checkInDistance(o:ReconObjective):Float?=fogOverlay.currentPosition?.let {position->
        val result=FloatArray(1)
        android.location.Location.distanceBetween(position.latitude,position.longitude,o.latitude,o.longitude,result)
        result[0]
    }

    private fun checkInControl(o:ReconObjective,compact:Boolean=false):TextView {
        val palette=ExpeditionThemes.current
        var previous:CheckInPolicy.State?=null
        val button=label("",if(compact)12 else 17,palette.light).apply {
            gravity=Gravity.CENTER
            minimumHeight=dp(48)
            setPadding(dp(10),dp(6),dp(10),dp(6))
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            setOnClickListener {
                if(compact){expandObjective(o);return@setOnClickListener}
                if(previous==CheckInPolicy.State.VISITED)changeObjectivePhoto(o)
                else if(previous==CheckInPolicy.State.READY)requestObjectiveProofPhoto(o)
                else {
                    val heading=objectiveStore.active==o.id
                    objectiveStore.active=if(heading)null else o.id
                    status.text=if(heading)"DESTINATION CLEARED" else "DESTINATION SET / "+o.name.take(30)
                    showObjectiveDetails(o)
                }
            }
        }
        var lastCaption=""
        var lastLocate=0L
        val ticker=object:Runnable {
            override fun run() {
                if(!button.isAttachedToWindow || isDestroyed)return
                if(!mapResumed){button.postDelayed(this,1000L);return}
                val distance=checkInDistance(o)
                val now=System.currentTimeMillis()
                val state=CheckInPolicy.state(distance,fogOverlay.positionAccuracy,
                    now-lastKnownFixTime,objectiveStore.completed(o.id))
                val ready=state==CheckInPolicy.State.READY
                val title=when(state) {
                    CheckInPolicy.State.VISITED->if(compact)"Visited" else "Change photo"
                    CheckInPolicy.State.READY->if(compact)"Check in" else "Take a photo"
                    CheckInPolicy.State.OUT_OF_RANGE->if(compact)"Check in" else if(objectiveStore.active==o.id)"On your way" else "I want to go there"
                    else->if(compact)"Check in" else if(objectiveStore.active==o.id)"On your way" else "I want to go there"
                }
                if(title!=lastCaption){button.text=title;lastCaption=title}
                if(state!=previous) {
                    button.background=KitChrome.checkIn(palette,dp(KitChrome.ACTION_RADIUS_DP).toFloat(),
                        ready || state==CheckInPolicy.State.VISITED)
                    button.setTextColor(if(ready || state==CheckInPolicy.State.VISITED)KitChrome.READY_COLOR else palette.light)
                    button.contentDescription=title
                    if(ready && mapResumed) {
                        button.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        if(android.animation.ValueAnimator.areAnimatorsEnabled()) {
                            button.animate().cancel();button.alpha=.70f
                            button.animate().alpha(1f).setDuration(220L).start()
                        }
                    }
                    previous=state
                }
                // Use the existing bounded foreground location acquisition; do
                // not start tracking or reveal territory for a check-in.
                if(!compact && !tracking && mapResumed && state!=CheckInPolicy.State.VISITED &&
                    now-lastLocate>=15000L && locateToken==null && !proofGpsPending &&
                    objectivePhotoTargetId==null) {
                    lastLocate=now;locateOnce(false)
                }
                button.postDelayed(this,1000L)
            }
        }
        button.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View){button.post(ticker)}
            override fun onViewDetachedFromWindow(v:View){button.removeCallbacks(ticker);button.animate().cancel()}
        })
        return button
    }

    private fun showCompactObjective(o:ReconObjective,detail:String,openDetails:()->Unit) {
        objectiveBubble?.dismiss()
        closeExpeditionCard()
        closeHologramCard()
        hologramSelection=o
        dismissedHologramId=null
        compactHologram=true
        val theme=ExpeditionThemes.current
        val body=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(14),dp(10),dp(6),dp(10))
            background=KitChrome.panel(theme,dp(16).toFloat(),interfaceTransparency)
            isClickable=true
            visibility=View.INVISIBLE
        }
        val contents=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            minimumHeight=dp(38)
            gravity=Gravity.CENTER_VERTICAL
            contentDescription="Details for "+o.name
            setOnClickListener {openDetails()}
        }
        contents.addView(label(o.name,16,theme.light).apply {
            typeface=Typeface.create("sans-serif-medium",Typeface.BOLD)
            maxLines=1
            ellipsize=android.text.TextUtils.TruncateAt.END
        })
        contents.addView(label(ObjectiveTeasers.forObjective(o),13,theme.light).apply {
            maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END
            setPadding(0,dp(3),0,dp(5))
        })
        contents.addView(label(listOfNotNull(detail,distanceLabel(o)).joinToString("  ·  "),12,theme.muted).apply {maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
        body.addView(contents,LinearLayout.LayoutParams(0,-2,1f))
        body.addView(placeIcon(R.drawable.tu_right,"Open place details",click=openDetails),
            LinearLayout.LayoutParams(dp(34),dp(38)).apply{leftMargin=dp(3)})
        hostObjectiveCard(body)
    }

    private fun showObjectiveDetails(o:ReconObjective) {
        if(!PublicExplorationPolicy.allowed(o)){status.text=PublicExplorationPolicy.UNAVAILABLE;return}
        closeExpeditionCard()
        closeWalkCard()
        globalObjectiveStore.remember(o)
        objectiveBubble?.dismiss()
        closeHologramCard(restoreCamera=hologramSelection?.id!=o.id)
        hologramSelection=o
        val palette=ExpeditionThemes.current
        val saved=o.id.startsWith("saved_")
        val stopIndex=(if(mode=="JOURNEY_PLAN")journeyDraft else journeyStore.ids()).indexOf(o.id)
        val completed=objectiveStore.completed(o.id)
        // One rounded background; measure against the map, keeping the action
        // row fully visible while longer information can scroll naturally.
        val body=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(10),dp(18),dp(10))
            background=KitChrome.panel(palette,dp(KitChrome.PANEL_RADIUS_DP).toFloat(),interfaceTransparency)
            foreground=null
            clipChildren=true
            clipToPadding=true
            isClickable=true
            visibility=View.INVISIBLE
        }
        body.addView(View(this).apply {
            background=GradientDrawable().apply{cornerRadius=dp(2).toFloat();setColor(subtleOutline(palette.muted,150))}
        },LinearLayout.LayoutParams(dp(32),dp(4)).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(10)})
        val info=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(0,0,dp(3),dp(4))
        }
        // Measure the scrolling body separately: no weighted wrap_content
        // child can consume the space reserved for the fixed action footer.
        val roll=object:ScrollView(this) {
            override fun onMeasure(w:Int,h:Int) {
                val heightDp=map.height/resources.displayMetrics.density
                val cap=if(SpatialLayoutPolicy.scrollWholeSheet(heightDp))dp(490)
                    else dp(SpatialLayoutPolicy.informationHeightDp(heightDp)).coerceAtLeast(1)
                val available=if(View.MeasureSpec.getMode(h)==View.MeasureSpec.UNSPECIFIED)cap
                    else minOf(cap,View.MeasureSpec.getSize(h))
                super.onMeasure(w,View.MeasureSpec.makeMeasureSpec(available,View.MeasureSpec.AT_MOST))
            }
        }.apply {
            addView(info,android.widget.FrameLayout.LayoutParams(-1,-2))
            isFillViewport=false
            isVerticalScrollBarEnabled=true
            overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS
            contentDescription="Place information"
        }
        body.addView(roll,LinearLayout.LayoutParams(-1,-2))
        val header=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        val statusLabel=label("",13,palette.muted)
        fun updateCardStatus() {
            statusLabel.text=listOfNotNull(if(completed)"Visited" else null,
                if(saved)"Saved place" else ObjectiveTeasers.kind(o),distanceLabel(o)).joinToString("  ·  ")
        }
        updateCardStatus()
        header.addView(statusLabel,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(placeIcon(R.drawable.tu_down,"Collapse location details"){showObjective(o)},
            LinearLayout.LayoutParams(dp(44),dp(44)))
        info.addView(header)
        val opening=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
        opening.addView(LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            addView(label(o.name,22,palette.light).apply {
                typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
                setPadding(0,0,0,dp(8))
            })
            addView(label(ObjectiveTeasers.forObjective(o),17,palette.light).apply {                breakStrategy=android.text.Layout.BREAK_STRATEGY_BALANCED;setPadding(0,0,0,dp(10))            })
        },LinearLayout.LayoutParams(0,-2,1f))
        PlaceGuardian.of(o)?.let {guardian->
            opening.addView(PlaceCardView(this,guardian,o.name,"",small=true).apply {
                clear=if(completed)1f else 0f
                setOnClickListener {showPlaceCard(o)}
            },LinearLayout.LayoutParams(dp(74),-2).apply {leftMargin=dp(12);topMargin=dp(4);bottomMargin=dp(8)})
        }
        info.addView(opening)
        // Everything that is only useful to some people waits behind MORE.
        val extra=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            visibility=if(openDetailsFor==o.id)View.VISIBLE else View.GONE
        }
        val left=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        val right=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        extra.addView(left,LinearLayout.LayoutParams(-1,-2))
        extra.addView(right,LinearLayout.LayoutParams(-1,-2))
        info.addView(extra,LinearLayout.LayoutParams(-1,-2))
        val district=when(o.id){
            "almas","jltpark"->"Jumeirah Lakes Towers"
            "marinamall","marinawalk","pier7","skydive"->"Dubai Marina"
            "jbrwalk","marinabeach"->"Jumeirah Beach Residence"
            else->null
        }
        val districtLabel=label(district.orEmpty(),13,palette.secondary).apply {
            visibility=if(district==null)View.GONE else View.VISIBLE
        }
        left.addView(districtLabel)
        val brief=(o.brief.takeIf{it.isNotBlank()} ?: ObjectiveTeasers.forObjective(o))
            .removePrefix("OpenStreetMap • ").replace(Regex("""(\d+)\.\d{3,} m""")){it.groupValues[1]+" m"}
        left.addView(label(brief,14,palette.light).apply {
            setPadding(0,dp(5),0,dp(5))
        })
        val expandedInfo=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
        }
        if(stopIndex>=0)left.addView(label("Adventure stop "+(stopIndex+1),13,palette.muted))
        val coordinates=String.format(java.util.Locale.US,"%.5f, %.5f",o.latitude,o.longitude)
        expandedInfo.addView(label(coordinates,12,palette.muted))
        left.addView(expandedInfo)
        // Shared activity section for every destination card. A mapped nearby
        // feature is explicitly distinguished from a verified on-site amenity.
        val activityBlock=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(0,dp(8),0,0)}
        right.addView(activityBlock)
        fun renderActivities(scan:PlaceActivities.Scan?,state:String) {
            activityBlock.removeAllViews()
            activityBlock.addView(label("Around here",13,palette.accent).apply {setPadding(0,dp(4),0,dp(4))})
            fun addSection(title:String,ids:Set<String>) {
                val experiences=ids.intersect(ExplorationFocus.activities)
                if(experiences.isEmpty())return
                activityBlock.addView(label(title,12,palette.muted).apply {setPadding(0,dp(5),0,dp(4))})
                for(item in PlaceActivities.items(experiences)) {
                    val line=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                    line.addView(label(item.glyph,15,palette.accent).apply {gravity=Gravity.CENTER},LinearLayout.LayoutParams(dp(24),dp(26)))
                    line.addView(label(item.title,14,palette.light),LinearLayout.LayoutParams(0,-2,1f))
                    line.contentDescription=item.title
                    activityBlock.addView(line)
                }
            }
            addSection("At this place",o.amenities)
            addSection(if(scan?.inside==true)"Inside the area" else "Within 150 m",scan?.items.orEmpty()-o.amenities)
            activityBlock.visibility=if(activityBlock.childCount>1)View.VISIBLE else View.GONE
        }
        val cachedActivity=activityCache[o.id]?.takeIf{System.currentTimeMillis()-it.first<3600000L}
        if(cachedActivity!=null)renderActivities(cachedActivity.second,
            if(cachedActivity.second.items.isEmpty() && o.amenities.isEmpty())"No mapped activities found" else "")
        else if(offline)renderActivities(null,"Nearby data unavailable offline")
        else {
            renderActivities(null,"Loading mapped activities…")
            activityWorker.execute {
                val fetched=runCatching{PlaceActivities.scan(o)}.getOrNull()
                handler.post {
                    if(isDestroyed || isFinishing)return@post
                    if(fetched!=null)activityCache[o.id]=System.currentTimeMillis() to fetched
                    if(hologramCard===body)renderActivities(fetched,when {
                        fetched==null->"Nearby data unavailable"
                        fetched.items.isEmpty() && o.amenities.isEmpty()->"No mapped activities found"
                        else->""
                    })
                }
            }
        }

        val actions=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
        }
        val active=objectiveStore.active==o.id
        fun namedAction(title:String,description:String,weight:Float=1f,click:()->Unit) {
            actions.addView(action(title).apply {
                textSize=12f;maxLines=2;contentDescription=description
                setOnClickListener{click()}
            },LinearLayout.LayoutParams(0,dp(48),weight).apply{leftMargin=dp(2);rightMargin=dp(2)})
        }
        namedAction(if(active)"Clear route" else "Navigate","Set or clear destination",1.2f) {
            objectiveStore.active=if(active)null else o.id
            status.text=if(active)"DESTINATION CLEARED" else "DESTINATION SET / "+o.name.take(30)
            showObjectiveDetails(o)
        }
        namedAction(if(stopIndex>=0)"Remove stop" else "Adventure","Add or remove adventure stop",1.2f) {
            journeyStore.addOrRemove(o.id,validObjectiveIds());showObjectiveDetails(o)
        }
        namedAction("Options","More place actions",.9f) {
            val options=mutableListOf<Pair<String,()->Unit>>()
            options.add("Attach a photo" to {chooseObjectiveMedia(o,"PHOTO")})
            options.add("Attach a video" to {chooseObjectiveMedia(o,"VIDEO")})
            options.add("Record audio" to {chooseObjectiveMedia(o,"VOICE")})
            if(mediaNote(o)!=null)options.add("View saved media" to {showObjectiveMedia(o)})
            options.add("Open adventures" to {closeHologramCard();showOperations()})
            if(saved)options.add("Move pin" to {
                closeHologramCard(false,restoreCamera=false)
                restoreCardCamera(false)
                movingObjectiveId=o.id;movingPinTime=null
                startPinMove(GeoPoint(o.latitude,o.longitude))
            })
            options.add("Remove objective" to {confirmDeleteObjective(o)})
            terraDialog().setTitle(o.name).setItems(options.map{it.first}.toTypedArray()){_,index->
                options[index].second.invoke()
            }.setNegativeButton("Cancel",null).show()
        }
        extra.addView(label(if(completed)"Visited, with a photo" else "Take a photo within 200 m to mark this place as visited",13,
            if(completed)KitChrome.READY_COLOR else palette.muted).apply {
            setPadding(0,dp(8),0,dp(8))
        })
        extra.addView(actions,LinearLayout.LayoutParams(-1,dp(48)))
        body.addView(checkInControl(o),LinearLayout.LayoutParams(-1,dp(52)).apply{topMargin=dp(6)})
        body.addView(label("",14,palette.muted).apply {
            gravity=Gravity.CENTER
            isClickable=true
            fun caption(){text=if(extra.visibility==View.VISIBLE)"Less" else "More"}
            caption()
            setOnClickListener {
                val open=extra.visibility!=View.VISIBLE
                extra.visibility=if(open)View.VISIBLE else View.GONE
                openDetailsFor=if(open)o.id else null
                caption()
            }
        },LinearLayout.LayoutParams(-1,dp(48)))

        if(!saved) {
            fun detailLink(caption:String,click:()->Unit)=label(caption,14,palette.accent).apply {
                minimumHeight=dp(40)
                setPadding(0,dp(3),dp(2),dp(3))
                setOnClickListener {click()}
            }
            val links=objectiveLinkResolver.cached(o)
            fun openLink(url:String) {
                closeHologramCard()
                startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))
            }
            val linksRow=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
            linksRow.addView(detailLink("Map source") {openLink(links.source)})
            expandedInfo.addView(linksRow)
            var website=links.website
            val websiteButton=detailLink("Official website") {website?.let(::openLink)}
            websiteButton.visibility=if(website!=null)View.VISIBLE else View.GONE
            linksRow.addView(websiteButton)
            if(objectiveLinkResolver.needsRefresh(o))Thread {
                val resolved=runCatching {objectiveLinkResolver.refresh(o)}.getOrNull()
                runOnUiThread {
                    if(hologramCard===body && !isDestroyed) {
                        website=resolved?.website ?: website
                        websiteButton.visibility=if(website!=null)View.VISIBLE else View.GONE
                    }
                }
            }.start()
        }
        if(district==null)Thread {
            val area=runCatching {
                @Suppress("DEPRECATION")
                android.location.Geocoder(this,java.util.Locale.ENGLISH)
                    .getFromLocation(o.latitude,o.longitude,1)?.firstOrNull()?.let {it.subLocality ?: it.locality}
            }.getOrNull()
            runOnUiThread {
                if(hologramCard===body && !isDestroyed && !area.isNullOrBlank()) {
                    districtLabel.text=area
                    districtLabel.visibility=View.VISIBLE
                }
            }
        }.start()
        if(completed) {
            val photoPanel=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(0,0,0,dp(9))
            }
            val thumb=android.widget.ImageView(this).apply {
                scaleType=android.widget.ImageView.ScaleType.CENTER_CROP
                contentDescription="Check-in photo for "+o.name
                visibility=View.GONE
            }
            photoPanel.addView(thumb,LinearLayout.LayoutParams(-1,dp(116)))
            // The button below changes the photo; this line only speaks when there is none.
            val photoStatus=label("",13,palette.muted).apply {visibility=View.GONE}
            photoPanel.addView(photoStatus)
            info.addView(photoPanel,2)
            hostObjectiveCard(body)
            bindObjectivePhoto(o,body,thumb,560,onLoaded={name->
                thumb.setOnClickListener {
                    objectivePhotoWorker.execute {
                        val bitmap=loadOrientedPhoto(File(filesDir,name),1200)
                        handler.post {
                            if(isDestroyed || hologramCard!==body){bitmap?.recycle();return@post}
                            if(bitmap!=null)terraDialog()
                                .setTitle(o.name).setView(android.widget.ImageView(this).apply {
                                    setImageBitmap(bitmap);adjustViewBounds=true
                                }).setPositiveButton("CLOSE",null).show()
                        }
                    }
                }
            },onMissing={
                photoStatus.text="No photo saved yet";photoStatus.visibility=View.VISIBLE
            })
            return
        }
        hostObjectiveCard(body)
    }
    private var placeCard:android.app.Dialog?=null
    /** The card fills the screen until it is touched. [reveal] clears the fog after the first visit. */
    private fun showPlaceCard(o:ReconObjective,reveal:Boolean=false) {
        val guardian=PlaceGuardian.of(o)
        if(guardian==null) {afterPlaceCard?.let {afterPlaceCard=null;it()};return}
        placeCard?.dismiss()
        val visited=objectiveStore.completed(o.id)
        val card=PlaceCardView(this,guardian,o.name,ObjectiveTeasers.forObjective(o))
        val moving=reveal && visited && android.animation.ValueAnimator.areAnimatorsEnabled()
        card.clear=if(visited && !moving)1f else 0f
        val hint=label(if(reveal)"You cleared the fog" else if(visited)"" else "Visit and take a photo to clear the fog",15,Color.WHITE).apply {
            gravity=Gravity.CENTER
            setPadding(dp(8),dp(16),dp(8),0)
        }
        val dialog=android.app.Dialog(this,android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setContentView(LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER
            setBackgroundColor(Color.argb(224,5,9,17))
            setPadding(dp(28),dp(28),dp(28),dp(28))
            addView(card,LinearLayout.LayoutParams(minOf(dp(330),resources.displayMetrics.widthPixels-dp(56),
                (resources.displayMetrics.heightPixels-dp(150))*304/560),-2).apply {gravity=Gravity.CENTER_HORIZONTAL})
            addView(hint,LinearLayout.LayoutParams(-1,-2))
            setOnClickListener {dialog.dismiss()}
        })
        dialog.setOnDismissListener {
            if(placeCard===dialog)placeCard=null
            if(!isFinishing && !isDestroyed)afterPlaceCard?.let {afterPlaceCard=null;it()}
        }
        placeCard=dialog
        dialog.show()
        if(moving)android.animation.ValueAnimator.ofFloat(0f,1f).apply {
            startDelay=500L;duration=1400L
            addUpdateListener {card.clear=it.animatedValue as Float}
            dialog.setOnCancelListener {cancel()}
            start()
        }
    }

    private fun showObjectiveActions(anchor:View,options:List<Pair<Int,String>>,select:(Int)->Unit) {
        objectiveActionsMenu?.dismiss()
        val theme=ExpeditionThemes.current
        val rows=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(7),dp(6),dp(7),dp(6))
        }
        val scroll=ScrollView(this).apply {
            background=KitChrome.capsule(theme,false,dp(13).toFloat())
            clipToOutline=true
            addView(rows)
        }
        val popup=PopupWindow(scroll,minOf(dp(218),map.width-dp(16)).coerceAtLeast(1),
            minOf(dp(options.size*52+12),(map.height-dp(28)).coerceAtLeast(1)),true).apply {
            elevation=dp(8).toFloat()
            isOutsideTouchable=true
            if(android.os.Build.VERSION.SDK_INT>=29)setTouchModal(false)
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        }
        options.forEach { (id,title) ->
            rows.addView(action(title).apply {
                textSize=13f
                gravity=Gravity.START or Gravity.CENTER_VERTICAL
                minimumHeight=dp(48)
                setPadding(dp(11),dp(6),dp(11),dp(6))
                setTextColor(if(id==4)0xffffa9a0.toInt() else theme.light)
                background=KitChrome.capsule(theme,false,dp(8).toFloat())
                setOnClickListener {popup.dismiss();select(id)}
            },LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(4)})
        }
        objectiveActionsMenu=popup
        popup.setOnDismissListener {if(objectiveActionsMenu===popup)objectiveActionsMenu=null}
        val visible=android.graphics.Rect()
        map.getWindowVisibleDisplayFrame(visible)
        val mapScreen=IntArray(2)
        val mapWindow=IntArray(2)
        val anchorWindow=IntArray(2)
        map.getLocationOnScreen(mapScreen)
        map.getLocationInWindow(mapWindow)
        anchor.getLocationInWindow(anchorWindow)
        val insetX=mapScreen[0]-mapWindow[0]
        val insetY=mapScreen[1]-mapWindow[1]
        visible.offset(-insetX,-insetY)
        val left=maxOf(mapWindow[0],visible.left)+dp(8)
        val right=minOf(mapWindow[0]+map.width,visible.right)-dp(8)
        val top=maxOf(mapWindow[1],visible.top)+dp(8)
        val bottom=minOf(mapWindow[1]+map.height,visible.bottom)-dp(8)
        val preferredTop=if(anchorWindow[1]+anchor.height+popup.height<=bottom)
            anchorWindow[1]+anchor.height else anchorWindow[1]-popup.height
        popup.showAtLocation(map,Gravity.TOP or Gravity.START,
            (anchorWindow[0]+anchor.width-popup.width).coerceIn(left,(right-popup.width).coerceAtLeast(left)),
            preferredTop.coerceIn(top,(bottom-popup.height).coerceAtLeast(top)))
        if(android.animation.ValueAnimator.areAnimatorsEnabled()) {
            scroll.alpha=0f
            scroll.translationY=dp(5).toFloat()
            scroll.animate().alpha(1f).translationY(0f).setDuration(170).start()
        }
    }

    private fun showExpeditionJournal() {
        notes.clear();notes.addAll(fieldNotes.load())
        val theme=ExpeditionThemes.current
        val ink=theme.light
        val sepia=theme.secondary
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),dp(16),dp(16),dp(16))
            background=KitChrome.capsule(theme,false,dp(14).toFloat())
        }
        panel.addView(label(terms.journal,21,ink).apply {
            setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL),Typeface.NORMAL)
        })
        val search=EditText(this).apply {
            hint="Search journal";setSingleLine(true);textSize=14f
            setTextColor(ink);setHintTextColor(sepia)
            setPadding(dp(12),dp(9),dp(12),dp(9))
            background=KitChrome.capsule(theme,false,dp(9).toFloat())
        }
        panel.addView(search,LinearLayout.LayoutParams(-1,-2).apply {setMargins(0,dp(8),0,dp(10))})
        val list=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        panel.addView(android.widget.ScrollView(this).apply {addView(list)},LinearLayout.LayoutParams(-1,minOf(dp(350),(map.height*.48f).toInt().coerceAtLeast(dp(96)))))
        val dialog=terraDialog().setView(panel).create()
        panel.addView(action("Close").apply {
            applyExpeditionStyle(this)
            setOnClickListener {dialog.dismiss()}
        },LinearLayout.LayoutParams(-1,dp(44)).apply {topMargin=dp(8)})
        fun populate(query:String) {
            list.removeAllViews()
            // Unlike the map, the journal also lists visits whose place has its own light.
            val entries=notes.filter {GpsDisplayPolicy.validCoordinate(it.latitude,it.longitude)}.filter{it.title.contains(query,true)||it.body.contains(query,true)}
                .sortedByDescending{maxOf(it.time,it.visits.lastOrNull()?:0L)}
            if(entries.isEmpty())list.addView(label("Save a pin, photo or note to see it here.",12,sepia))
            entries.forEach {entry->
                val date=java.text.SimpleDateFormat("dd MMM yyyy",java.util.Locale.getDefault()).format(java.util.Date(entry.time))
                val photos=entry.attachments.count{!it.endsWith(".m4a")}+(if(entry.kind=="PHOTO")1 else 0)
                val card=LinearLayout(this).apply {
                    orientation=LinearLayout.VERTICAL
                    setPadding(dp(10),dp(8),dp(10),dp(8))
                    background=KitChrome.capsule(theme,false,dp(9).toFloat())
                }
                val contents=LinearLayout(this).apply{
                    orientation=LinearLayout.HORIZONTAL
                    gravity=Gravity.CENTER_VERTICAL
                }
                (if(entry.kind=="EXPEDITION")expeditionPhotos(entry).firstOrNull() else mainPhoto(entry))?.let{filename->
                    contents.addView(android.widget.ImageView(this).apply{
                        scaleType=android.widget.ImageView.ScaleType.CENTER_CROP
                        setImageBitmap(runCatching {loadOrientedPhoto(File(filesDir,filename),180)}.getOrNull())
                    },LinearLayout.LayoutParams(dp(62),dp(62)).apply{rightMargin=dp(9)})
                }
                val summary=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
                summary.addView(label(entry.title,15,ink).apply{
                    maxLines=2
                    ellipsize=android.text.TextUtils.TruncateAt.END
                })
                summary.addView(label(if(entry.kind=="EXPEDITION")"$date · "+ExpeditionPlanner.facts(entry.body)
                    else listOfNotNull(date,"${entry.visits.size} visits".takeIf {entry.visits.size>1},(if(photos==1)"1 photo" else "$photos photos").takeIf {photos>0}).joinToString(" · "),11,sepia))
                if(entry.kind=="EXPEDITION")summary.addView(label(ExpeditionPlanner.names(entry.body).joinToString(ExpeditionPlanner.ARROW),12,ink).apply {
                    maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
                })
                else if(entry.body.isNotBlank()&&entry.kind!="VOICE"&&entry.kind!="PHOTO")
                    summary.addView(label(entry.body.take(100),12,ink))
                contents.addView(summary,LinearLayout.LayoutParams(0,-2,1f))
                card.addView(contents)
                card.setOnClickListener {dialog.dismiss();showExisting(entry,near=true)}
                list.addView(card,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(7)})
            }
        }
        search.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){populate(s.toString())}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        populate("")
        dialog.show()
    }
    /** The sheet of a mark: its photo first, then its name and words. [near] flies to where it was left. */
    private fun showExisting(note:FieldNote,near:Boolean=false) {
        if(note.kind=="EXPEDITION") {showExpeditionRecap(note);return}
        if(!GpsDisplayPolicy.validCoordinate(note.latitude,note.longitude) || mode!="VIEW")return
        val current=notes.find {it.time==note.time} ?: return
        dismissMapSelection()
        closeWalkCard()
        closeExpeditionCard()
        openMark=current.time
        val theme=ExpeditionThemes.current
        val mark=FieldMark.of(current)
        val photo=mainPhoto(current)
        expeditionSheet(true) {
            if(photo!=null)addView(FrameLayout(context).apply {
                background=GradientDrawable().apply {cornerRadius=dp(12).toFloat();setColor(theme.dark)}
                clipToOutline=true
                addView(android.widget.ImageView(context).apply {
                    scaleType=android.widget.ImageView.ScaleType.CENTER_CROP
                    contentDescription="Photo of "+current.title
                    setImageBitmap(runCatching {loadOrientedPhoto(File(filesDir,photo),900)}.getOrNull())
                    setOnClickListener {showPhotoLarge(photo)}
                },FrameLayout.LayoutParams(-1,-1))
                addView(photoPill("Change photo") {changeNotePhoto(current)},FrameLayout.LayoutParams(-2,dp(40),Gravity.BOTTOM or Gravity.END).apply {setMargins(0,0,dp(8),dp(8))})
            },LinearLayout.LayoutParams(-1,dp(170)).apply {bottomMargin=dp(12)})
            addView(expeditionTitle(current.title))
            val away=fogOverlay.currentPosition?.let {
                val metres=GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,current.latitude,current.longitude)
                if(metres<1000)"${metres.toInt()} m away" else "%.1f km away".format(java.util.Locale.US,metres/1000)
            }
            addView(label(listOfNotNull(mark.title.takeIf {it!=current.title},
                java.text.SimpleDateFormat("d MMMM yyyy",java.util.Locale.ENGLISH).format(java.util.Date(current.time)),away).joinToString(" · "),14,theme.muted)
                .apply {setPadding(0,dp(4),0,0)})
            val words=current.body.takeUnless {it.isBlank() || current.kind=="PHOTO" || current.kind=="VOICE" || it.startsWith("OpenStreetMap") || it.startsWith("DESTINATION_MEDIA")}
            (words ?: mark.line.takeIf {it.isNotEmpty() && photo==null})?.let {addView(expeditionLine(it).apply {textSize=16f;maxLines=4;ellipsize=android.text.TextUtils.TruncateAt.END})}
            val others=photoFiles(current).size-1
            val media=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL}
            fun extra(text:String,click:()->Unit)=media.addView(label(text,14,FieldMarkArt.BRASS).apply {
                gravity=Gravity.CENTER_VERTICAL;isClickable=true;setPadding(0,0,dp(20),0);setOnClickListener {click()}
            },LinearLayout.LayoutParams(-2,dp(44)))
            voiceFiles(current).firstOrNull()?.let {file->extra("Play voice memo") {playVoiceMemo(file)}}
            videoFiles(current).firstOrNull()?.let {file->extra("Play video") {playSnapVideo(file)}}
            if(others>0)extra(if(others==1)"1 earlier photo" else "$others earlier photos") {editNote(current)}
            if(media.childCount>0)addView(media)
            addView(LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                addView(if(photo==null)expeditionButton("Add photo",true) {changeNotePhoto(current)} else expeditionButton("Close",true) {closeExpeditionCard()},
                    LinearLayout.LayoutParams(0,dp(50),1.5f))
                addView(expeditionButton("Move",false) {moveFieldPin(current)},LinearLayout.LayoutParams(0,dp(50),1f))
                addView(expeditionButton("Edit",false) {closeExpeditionCard();editNote(current)},LinearLayout.LayoutParams(0,dp(50),.9f))
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
            if(photo==null)addView(label("Close",14,theme.muted).apply {
                gravity=Gravity.CENTER;isClickable=true;setOnClickListener {closeExpeditionCard()}
            },LinearLayout.LayoutParams(-1,dp(44)))
        }
        bringIntoView(GeoPoint(current.latitude,current.longitude),near)
    }

    private fun photoPill(text:String,click:()->Unit)=label(text,13,0xfffff3d2.toInt()).apply {
        gravity=Gravity.CENTER;isClickable=true;setPadding(dp(14),0,dp(14),0)
        background=GradientDrawable().apply {cornerRadius=dp(20).toFloat();setColor(0xe00b1626.toInt())}
        setOnClickListener {click()}
    }

    private fun showPhotoLarge(file:String) {
        loadOrientedPhoto(File(filesDir,file))?.let {picture->
            terraDialog().setView(android.widget.ImageView(this).apply {setImageBitmap(picture);adjustViewBounds=true}).setNegativeButton("Close",null).show()
        }
    }

    private fun editNote(note:FieldNote) {
        if(!GpsDisplayPolicy.validCoordinate(note.latitude,note.longitude))return
        val current=notes.find { it.time==note.time } ?: return
        val ink=sand
        val sepia=sage
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(13),dp(12),dp(13),dp(12))
            background=tacticalPanel()
            isClickable=true
            alpha=1f
        }
        panel.addView(label("Edit mark",14,ink).apply {
            setTypeface(Typeface.SERIF,Typeface.BOLD)
        })
        panel.addView(label("RECORDED / "+java.text.SimpleDateFormat("dd MMM yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date(current.time))+" / "+current.visits.size+" VISITS",11,sepia))

        fogOverlay.currentPosition?.let {position->
            val out=FloatArray(1)
            android.location.Location.distanceBetween(position.latitude,position.longitude,current.latitude,current.longitude,out)
            panel.addView(label("DISTANCE / "+(if(out[0]>=1000f)"%.1f km".format(java.util.Locale.US,out[0]/1000f) else "${out[0].toInt()} m"),12,sepia))
        }
        val name=EditText(this).apply {
            setText(current.title);textSize=15f;setSingleLine(true)
            setTextColor(ink);setHintTextColor(sepia);hint="Marker title"
        }
        panel.addView(name,LinearLayout.LayoutParams(-1,dp(45)))
        val memo=EditText(this).apply {
            setText(if(current.kind=="PHOTO"||current.kind=="VOICE") "" else current.body)
            minLines=2;maxLines=4
            setTextColor(ink);setHintTextColor(sepia)
            textSize=13f
            hint="Field notes / observations..."
        }
        if(current.kind!="PHOTO"&&current.kind!="VOICE")panel.addView(memo)
        var selected=current.icon
        panel.addView(markChoices(FieldMark.of(current).takeIf {it in FieldMark.choices}) {selected=it.icon},LinearLayout.LayoutParams(-1,-2).apply {
            topMargin=dp(8);bottomMargin=dp(6)
        })
        val count=label("PHOTOS / "+photoFiles(current).size+
            "    VIDEO / "+videoFiles(current).size+
            "    AUDIO / "+voiceFiles(current).size,11,sepia)
        panel.addView(count,LinearLayout.LayoutParams(-1,dp(29)).apply{
            topMargin=dp(5)
        })
        val photoStrip=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
        photoFiles(current).forEach { filename ->
            val thumb=android.widget.ImageView(this).apply {
                scaleType=android.widget.ImageView.ScaleType.CENTER_CROP
                setImageBitmap(loadOrientedPhoto(File(filesDir,filename),280))
                setOnClickListener {
                    val bitmap=loadOrientedPhoto(File(filesDir,filename))
                    if(bitmap!=null)terraDialog()
                        .setView(android.widget.ImageView(this@MainActivity).apply {setImageBitmap(bitmap);adjustViewBounds=true})
                        .setNegativeButton("CLOSE",null)
                        .setNeutralButton("REMOVE") {_,_->
                            val idx=notes.indexOfFirst {it.time==current.time}
                            if(idx>=0){
                                notes[idx]=notes[idx].copy(attachments=notes[idx].attachments.filterNot {it==filename})
                                fieldNotes.save(notes);refresh()
                            }
                            File(filesDir,filename).delete()
                        }.show()
                }
            }
            photoStrip.addView(thumb,LinearLayout.LayoutParams(dp(84),dp(79)).apply{
                rightMargin=dp(5)
            })
        }
        if(photoStrip.childCount>0) {
            val scroller=android.widget.HorizontalScrollView(this)
            scroller.addView(photoStrip)
            panel.addView(scroller,LinearLayout.LayoutParams(-1,dp(85)))
        }
        lateinit var dialog:android.app.AlertDialog
        fun deleteMedia(filename:String) {
            terraDialog()
                .setTitle("REMOVE ATTACHMENT?")
                .setMessage("Permanently remove this local recording from the pin?")
                .setNegativeButton("KEEP",null)
                .setPositiveButton("REMOVE") {_,_->
                    val idx=notes.indexOfFirst{it.time==current.time}
                    if(idx>=0) {
                        val entry=notes[idx]
                        val revised=entry.copy(
                            attachments=entry.attachments.filterNot{it==filename},
                            body=if(entry.body==filename)"" else entry.body)
                        notes[idx]=revised
                        fieldNotes.save(notes)
                        audioPlayback?.let{runCatching{it.stop()};it.release()}
                        audioPlayback=null
                        File(filesDir,filename).delete()
                        refresh()
                        dialog.dismiss()
                        showExisting(revised)
                    }
                }.show()
        }
        voiceFiles(current).forEachIndexed{i,file->
            val row=LinearLayout(this).apply{
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            }
            val playButton=action("▶ VOICE ${i+1}").apply{
                applyExpeditionStyle(this)
                setOnClickListener{playVoiceMemo(file)}
            }
            row.addView(playButton,LinearLayout.LayoutParams(0,dp(42),1f))
            row.addView(action("× REMOVE").apply{
                applyExpeditionStyle(this)
                setOnClickListener{deleteMedia(file)}
            },LinearLayout.LayoutParams(dp(104),dp(42)).apply{
                leftMargin=dp(5)
            })
            panel.addView(row,LinearLayout.LayoutParams(-1,dp(44)).apply{
                topMargin=dp(4)
            })
        }
        videoFiles(current).forEachIndexed{i,file->
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            row.addView(action("▸ PLAY VIDEO ${i+1}").apply{
                applyExpeditionStyle(this)
                setOnClickListener{playSnapVideo(file)}
            },LinearLayout.LayoutParams(0,dp(42),1f))
            row.addView(action("× REMOVE").apply{
                applyExpeditionStyle(this)
                setOnClickListener{deleteMedia(file)}
            },LinearLayout.LayoutParams(dp(104),dp(42)).apply{
                leftMargin=dp(5)
            })
            panel.addView(row,LinearLayout.LayoutParams(-1,dp(44)).apply{
                topMargin=dp(4)
            })
        }
        val actions=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
        fun updateNote():FieldNote {
            val edited=current.copy(title=name.text.toString().ifBlank{"Untitled"},
                body=if(current.kind=="PHOTO"||current.kind=="VOICE")current.body else memo.text.toString(),
                icon=selected)
            val index=notes.indexOfFirst {it.time==current.time}
            if(index>=0){notes[index]=edited;fieldNotes.save(notes);refresh()}
            return edited
        }
        val journalScroll=android.widget.ScrollView(this).apply {
            isFillViewport=false
            // Opaque background fixes the transparent dialog that appeared
            // after returning from voice memo recording or media attachments.
            addView(panel)
        }
        dialog=terraDialog().setView(journalScroll)
            .setNegativeButton("CLOSE",null)
            .setPositiveButton("SAVE") {_,_->updateNote()}
            .setNeutralButton("DELETE") {_,_->
                notes.removeAll{it.time==current.time}
                fieldNotes.save(notes);refresh()
            }.create()
        actions.addView(action("＋ ATTACH").apply {
            setOnClickListener {
                updateNote();attachmentNoteTime=current.time
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE);type="image/*"
                },83)
                dialog.dismiss()
            }
        },LinearLayout.LayoutParams(0,dp(44),1f))
        actions.addView(action("▣ QUICK PHOTO").apply {
            setOnClickListener {
                updateNote();attachmentNoteTime=current.time
                val values=android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,"terra_"+System.currentTimeMillis()+".jpg")
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
                }
                cameraUri=contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
                val target=cameraUri
                if(target!=null) {
                    startActivityForResult(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                        putExtra(android.provider.MediaStore.EXTRA_OUTPUT,target)
                        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },84)
                }else status.text="CAMERA STORAGE UNAVAILABLE"
                dialog.dismiss()
            }
        },LinearLayout.LayoutParams(0,dp(44),1f))
        panel.addView(actions)
        panel.addView(action("● ADD VOICE MEMO").apply {
            setOnClickListener {
                updateNote();voiceNoteTime=current.time
                startVoice(GeoPoint(current.latitude,current.longitude))
                dialog.dismiss()
            }
        })
        dialog.show()
    }
    /** Record first, review sound and waveform, then explicitly save. */
    private fun startVoice(where:GeoPoint?,forSnap:Boolean=false) {
        voicePoint=where
        snapVoiceRecording=forSnap
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            snapVoicePermissionPending=forSnap
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),11)
            return
        }
        snapVoicePermissionPending=false
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(14),dp(13),dp(14),dp(13))
            background=tacticalPanel()
        }
        panel.addView(label("● VOICE MEMO / RECORD & REVIEW",15,sand))
        val state=label("MIC ACTIVE / 00:00",12,sage)
        panel.addView(state,LinearLayout.LayoutParams(-1,dp(33)))
        val meter=VoiceMeterView(this).apply{
            minimumHeight=dp(64)
            setBackgroundColor(ExpeditionThemes.current.dark)
        }
        panel.addView(meter,LinearLayout.LayoutParams(-1,dp(64)))
        val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        val extra=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        panel.addView(row,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        panel.addView(extra,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(5)})
        val stop=action("■ STOP");val play=action("▶ PLAY")
        val retry=action("↻ RETAKE");val discard=action("× DELETE")
        val save=action("✓ SAVE")
        fun append(parent:LinearLayout,button:Button) {
            applyExpeditionStyle(button)
            parent.addView(button,LinearLayout.LayoutParams(0,dp(43),1f).apply{
                setMargins(dp(2),0,dp(2),0)
            })
        }
        append(row,stop);append(row,play)
        append(extra,retry);append(extra,discard);append(extra,save)
        lateinit var dialog:android.app.AlertDialog
        var recording=false;var recorded=false;var began=0L
        var player:MediaPlayer?=null
        var ticker:Runnable?=null
        fun stopTicker() {
            ticker?.let{handler.removeCallbacks(it)}
            activeVoiceMeterTick?.let{handler.removeCallbacks(it)}
            ticker=null
            activeVoiceMeterTick=null
        }
        fun stopPlayer() {player?.let{runCatching{it.stop()};it.release()};player=null}
        fun stopTake() {
            if(!recording)return
            recording=false;stopTicker()
            val stopped=runCatching{recorder?.stop()}.isSuccess
            runCatching{recorder?.release()};recorder=null
            recorded=stopped && audioFile?.let{it.isFile&&it.length()>100L}==true
            if(!recorded)audioFile?.delete()
            state.text=if(recorded)"READY / REVIEW OR SAVE" else "NO AUDIO / RETAKE"
            stop.visibility=View.GONE
            play.isEnabled=recorded;save.isEnabled=recorded
            retry.isEnabled=true
        }
        fun startTake() {
            stopPlayer();stopTake()
            audioFile?.delete()
            val file=File(filesDir,"voice_"+System.currentTimeMillis()+".m4a")
            val started=runCatching {
                recorder=MediaRecorder().apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setOutputFile(file.absolutePath);prepare();start()
                }
            }.isSuccess
            if(!started) {
                runCatching{recorder?.release()};recorder=null
                file.delete();state.text="MIC ERROR / RETAKE";save.isEnabled=false
                return
            }
            audioFile=file;recording=true;recorded=false
            began=android.os.SystemClock.elapsedRealtime()
            meter.reset();stop.visibility=View.VISIBLE
            play.isEnabled=false;save.isEnabled=false;retry.isEnabled=false
            val tick=object:Runnable {
                override fun run() {
                    if(!recording)return
                    meter.sample(runCatching{recorder?.maxAmplitude?:0}.getOrDefault(0))
                    val elapsed=(android.os.SystemClock.elapsedRealtime()-began)/1000L
                    state.text="● RECORDING / %02d:%02d".format(
                        java.util.Locale.US,elapsed/60,elapsed%60)
                    handler.postDelayed(this,95L)
                }
            }
            ticker=tick
            activeVoiceMeterTick=tick
            handler.post(tick)
        }
        fun clean(delete:Boolean) {
            stopTake();stopTicker();stopPlayer()
            runCatching{recorder?.release()};recorder=null
            if(delete)audioFile?.delete()
            audioFile=null;voicePoint=null;voiceNoteTime=null
            snapVoiceRecording=false;snapVoicePermissionPending=false
        }
        stop.setOnClickListener{stopTake()}
        retry.setOnClickListener{startTake()}
        play.setOnClickListener{
            if(recording)return@setOnClickListener
            val file=audioFile?:return@setOnClickListener
            stopPlayer()
            runCatching {
                player=MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    setOnCompletionListener{it.release();player=null;state.text="PLAYBACK DONE"}
                    prepare();start()
                }
                state.text="▶ PLAYING"
            }.onFailure{stopPlayer();state.text="PLAYBACK FAILED / RETAKE"}
        }
        discard.setOnClickListener{
            clean(true);dialog.dismiss()
            objectiveMediaTarget=null
            status.text="VOICE MEMO / DISCARDED"
        }
        save.setOnClickListener{
            if(recording || !recorded)return@setOnClickListener
            val file=audioFile?:return@setOnClickListener
            if(snapVoiceRecording) {
                snapDraft=SnapDraft(file.name,"VOICE","Quick voice memo")
                persistSnapDraft()
                clean(false);dialog.dismiss()
                if(!saveObjectiveMediaDraft()){objectiveMediaTarget=null;showSnapPlacement()}
                return@setOnClickListener
            }
            val index=voiceNoteTime?.let{id->notes.indexOfFirst{it.time==id}}?:-1
            val updated=if(index>=0) {
                notes[index]=notes[index].copy(
                    attachments=notes[index].attachments+file.name)
                notes[index]
            } else {
                voicePoint?.let{point->
                    FieldNote(point.latitude,point.longitude,"Voice memo",
                        "VOICE","",System.currentTimeMillis(),"●",listOf(file.name))
                        .also{notes.add(it)}
                }
            }
            if(updated==null) {state.text="PIN LOCATION MISSING";return@setOnClickListener}
            fieldNotes.save(notes);refresh()
            clean(false);dialog.dismiss()
            status.text="VOICE MEMO / SAVED"
            showExisting(updated)
        }
        dialog=terraDialog().setView(panel)
            .setCancelable(false).create()
        dialog.show()
        startTake()
    }
    /**
     * LOCATE is separate from TRACK. A one-shot permission only centres the
     * camera; it never adds any visited territory or starts background GPS.
     */
    private var locateGeneration=0
    private var locateToken:com.google.android.gms.tasks.CancellationTokenSource?=null
    private var locateBalancedToken:com.google.android.gms.tasks.CancellationTokenSource?=null
    private var locateSources:PlatformLocationSources?=null
    private var locateTimeout:Runnable?=null
    private var locateRecenters=false

    private fun cancelLocate() {
        locateGeneration++
        locateToken?.cancel();locateToken=null
        locateBalancedToken?.cancel();locateBalancedToken=null
        locateSources?.stop();locateSources=null
        locateTimeout?.let{handler.removeCallbacks(it)}
        locateTimeout=null
    }

    private var locateCameraUntil=0L
    private fun zoomToUser(point:GeoPoint,previewAccuracy:Float?=null) {
        if(!followUser || MapTouchPolicy.drawsWithRawTouch(mode))return
        releaseCamera()
        val target=LocateZoomPolicy.next(map.zoomLevelDouble,map.maxZoomLevel,previewAccuracy)
        map.controller.stopAnimation(false)
        if(map.zoomLevelDouble<9.0) {
            // From the whole world down to the street in one flight. The view shows a few blocks around the user.
            locateCameraUntil=android.os.SystemClock.elapsedRealtime()+3000L
            flyCamera(point,minOf(target,16.4))
            return
        }
        locateCameraUntil=android.os.SystemClock.elapsedRealtime()+650L
        map.controller.animateTo(point,target,520L)
    }

    private fun locateOnce(recenter:Boolean=true) {
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=
            PackageManager.PERMISSION_GRANTED) {
            if(recenter)requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION),14)
            return
        }
        val manager=getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        val enabled=runCatching {
            manager.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
        if(!enabled) {
            if(recenter) {
                status.text="LOCATE / ENABLE PHONE LOCATION"
                startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            return
        }
        // Returning from the permission question must not replace the search that was just asked for.
        if(!recenter && locateRecenters && locateTimeout!=null)return
        cancelLocate()
        locateRecenters=recenter
        val generation=locateGeneration
        if(recenter && fogOverlay.livePreview()==null)status.text="LOCATE / SEARCHING FOR POSITION"
        var previewZoomed=recenter && fogOverlay.livePreview()!=null
        fun accept(fix:android.location.Location?,source:String) {
            if(generation!=locateGeneration || !mapResumed || isFinishing || isDestroyed ||
                fix==null || !fix.hasAccuracy())return
            val age=(android.os.SystemClock.elapsedRealtimeNanos()-fix.elapsedRealtimeNanos)/1000000L
            val now=System.currentTimeMillis()
            val measuredAt=now-age.coerceIn(0L,120000L)
            if(age !in 0L..GpsDisplayPolicy.PREVIEW_MAX_AGE || !GpsDisplayPolicy.validCoordinate(fix.latitude,fix.longitude))return
            // Wi-Fi/cell and balanced fused requests are ALWAYS preview-only.
            val trusted=source in setOf("GNSS","FUSED_HIGH") &&
                GpsDisplayPolicy.accepts(false,fix.accuracy,measuredAt,now,lastKnownFixTime)
            if(!trusted) {
                val point=GeoPoint(fix.latitude,fix.longitude)
                if(showPositionPreview(point,fix.accuracy,measuredAt,false)) {
                    if(recenter && !previewZoomed && followUser) {
                        previewZoomed=true
                        zoomToUser(point,fix.accuracy)
                    }
                    if(!tracking)status.text="APPROXIMATE / ±${fogOverlay.previewAccuracy.toInt()}m / NO REVEAL"
                }
                return
            }
            cancelLocate()
            fogOverlay.clearPreview()
            val position=GeoPoint(fix.latitude,fix.longitude)
            fogOverlay.currentPosition=position
            fogOverlay.positionAccuracy=fix.accuracy
            lastKnownFixTime=measuredAt
            getSharedPreferences("terra_last_fix",Context.MODE_PRIVATE).edit()
                .putLong("time",measuredAt)
                .putLong("latBits",java.lang.Double.doubleToRawLongBits(fix.latitude))
                .putLong("lonBits",java.lang.Double.doubleToRawLongBits(fix.longitude))
                .putFloat("accuracy",fix.accuracy).apply()
            if(recenter && followUser && !MapTouchPolicy.drawsWithRawTouch(mode)) {
                zoomToUser(position)
            }
            if(!tracking)status.text="POSITION FOUND / ±"+fix.accuracy.toInt()+"m / NOT RECORDING"
            refresh()
        }
        // Fused and direct GNSS run concurrently for a bounded foreground
        // acquisition. Network-only estimates must not unlock exploration.
        locateSources=PlatformLocationSources(this,{fix,source->
            accept(fix,source)
        },{})
        locateSources?.start()
        val token=com.google.android.gms.tasks.CancellationTokenSource()
        locateToken=token
        try {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY,token.token)
                .addOnSuccessListener {fix->accept(fix,"FUSED_HIGH")}
            val balanced=com.google.android.gms.tasks.CancellationTokenSource()
            locateBalancedToken=balanced
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY,balanced.token)
                .addOnSuccessListener {fix->accept(fix,"FUSED_BALANCED")}
            // Fresh cached network fixes can provide an immediate indoor hint.
            client.lastLocation.addOnSuccessListener {fix->accept(fix,"CACHE")}
        } catch(_:SecurityException) {}
        locateTimeout=Runnable {
            if(generation==locateGeneration) {
                cancelLocate()
                if(recenter)status.text=if(fogOverlay.livePreview()!=null)
                    "APPROXIMATE / ±${fogOverlay.previewAccuracy.toInt()}m / NO REVEAL"
                    else "LOCATE / NO PRECISE FIX / CHECK OPEN SKY"
                updateGuide()
            }
        }.also {handler.postDelayed(it,25000L)}
    }

    private fun showDiscoveryProfile() {
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(14),dp(6),dp(14),dp(6))
        }
        fun heading(text:String) {
            root.addView(label(text,13,sand).apply{
                setTypeface(Typeface.DEFAULT,Typeface.BOLD)
                setPadding(0,dp(10),0,dp(4))
            })
        }
        fun choices(values:List<String>,selected:String):android.widget.Spinner {
            val spinner=android.widget.Spinner(this)
            spinner.adapter=android.widget.ArrayAdapter(this,
                android.R.layout.simple_spinner_dropdown_item,values)
            spinner.setSelection(values.indexOf(selected).coerceAtLeast(0))
            root.addView(spinner,LinearLayout.LayoutParams(-1,dp(46)))
            return spinner
        }
        heading("1 / WHAT INTERESTS YOU?")
        val checks=DiscoveryPreferences.interests.map{(id,name)->
            id to android.widget.CheckBox(this).apply{
                text=name
                isChecked=id in discoveryProfile.interests
                root.addView(this)
            }
        }
        heading("2 / HOW DO YOU EXPLORE?")
        val travel=choices(DiscoveryPreferences.travelModes,discoveryProfile.travel)
        heading("3 / WHAT MOTIVATES YOU?")
        val motivation=choices(DiscoveryPreferences.motivations,discoveryProfile.motivation)
        val enabled=android.widget.CheckBox(this).apply {
            text="Personalize map / recommendations"
            isChecked=discoveryProfile.enabled
        }
        root.addView(enabled)
        root.addView(label("Optional. Change or disable anytime. Profile is stored locally; tracking is independent.",11,sage))
        val scroll=android.widget.ScrollView(this).apply{addView(root)}
        val dialog=terraDialog()
            .setTitle("YOUR TERRA PROFILE")
            .setView(scroll)
            .setPositiveButton("SAVE"){_,_->
                discoveryProfile=DiscoveryPreferences.Profile(enabled.isChecked,
                    checks.filter{it.second.isChecked}.map{it.first}.toSet(),
                    travel.selectedItem.toString(),motivation.selectedItem.toString())
                DiscoveryPreferences.save(this,discoveryProfile)
                refresh()
                refreshOpenObjectives?.invoke()
            }
            .setNegativeButton("CANCEL",null)
            .create()
        dialog.show()
    }

    private val guidePrefs by lazy {getSharedPreferences("terra_first_run_v1",Context.MODE_PRIVATE)}
    private var guideCard:LinearLayout?=null
    private var guideShown:Pair<FirstWalk.Step,String>?=null
    private val guideActive get()=guidePrefs.getBoolean("guide",false)

    private fun showFirstRunGuide() {
        if(guidePrefs.getBoolean("seen",false)) {
            // The first walk may be spread over several starts.
            if(guideActive && locationGranted() && !tracking && fogOverlay.currentPosition==null)locateOnce()
            updateGuide()
            return
        }
        val theme=ExpeditionThemes.current
        val welcome=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(17),dp(20),dp(13))
            background=KitChrome.capsule(theme,false,dp(13).toFloat())
        }
        welcome.addView(label("TERRA",23,theme.light).apply {
            typeface=Typeface.DEFAULT_BOLD
            letterSpacing=.14f
        })
        welcome.addView(label("The world is still unexplored.",16,theme.light).apply {
            setPadding(0,dp(4),0,dp(12))
        })
        welcome.addView(label("A fog lies over the city. It lifts only where you walk, and what it hides you find yourself.",15,theme.light))
        welcome.addView(label("Your walks stay on this phone. Nothing is recorded until you start.",13,theme.muted).apply {
            setPadding(0,dp(10),0,dp(14))
        })
        val scroll=ScrollView(this).apply {addView(welcome)}
        val dialog=terraDialog().setView(scroll).create()
        fun start(locate:Boolean) {
            guidePrefs.edit().putBoolean("seen",true).putBoolean("guide",true).apply()
            dialog.dismiss()
            if(locate)findMe() else lookAround()
        }
        welcome.addView(action("FIND ME").apply {
            background=KitChrome.capsule(theme,true,dp(9).toFloat())
            minimumHeight=dp(52)
            textSize=15f
            setOnClickListener {start(true)}
        },LinearLayout.LayoutParams(-1,-2))
        welcome.addView(action("Look around first").apply {
            textSize=14f
            minimumHeight=dp(48)
            background=null
            setOnClickListener {start(false)}
        },LinearLayout.LayoutParams(-1,-2))
        dialog.setOnCancelListener {start(false)}
        dialog.show()
    }

    private fun locationGranted()=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED

    private fun findMe() {
        followUser=true
        followButton.text="LOCATE ●"
        locateOnce()
        updateGuide()
    }

    /** Without a position the first view is the city the app knows best, not the whole globe. */
    private fun lookAround() {
        if(map.zoomLevelDouble<8.0) {
            followUser=false
            followButton.text="LOCATE ○"
            map.controller.setZoom(12.4)
            map.controller.setCenter(GeoPoint(25.0790,55.1360))
            flyCamera(GeoPoint(25.0790,55.1360),15.2)
        }
        updateGuide()
    }

    private fun endGuide() {
        guidePrefs.edit().remove("guide").apply()
        guideCard?.let {hologramHost.removeView(it)}
        guideCard=null
        guideShown=null
    }

    /** Ground walked since TRACK was tapped. Only asked during the first walk, when the list is short. */
    private fun walkedMetres():Double {
        val since=getSharedPreferences("terra_tracking_state",Context.MODE_PRIVATE).getLong(WALK_START,Long.MAX_VALUE)
        val walk=records.filter {!it.manual && it.timestamp>=since}
        return (1 until walk.size).filter {joinsTrace(walk,it)}.sumOf {metres(walk[it-1],walk[it]).toDouble()}
    }

    private fun updateGuide() {
        if(!guideActive || recoveryMode || !::hologramHost.isInitialized)return
        val here=fogOverlay.currentPosition
        val step=FirstWalk.step(tracking,if(tracking)walkedMetres() else 0.0,here!=null,locateTimeout!=null)
        val nearest=here?.takeIf {step==FirstWalk.Step.FOUND || step==FirstWalk.Step.WALK}?.let {
            FirstWalk.nearest(it.latitude,it.longitude,allObjectives().filter {o->objectiveVisible(o) && hiddenByFog(o)})
        }
        val text=FirstWalk.text(step,nearest)
        if(guideCard!=null && guideShown==step to text)return
        guideShown=step to text
        val theme=ExpeditionThemes.current
        val card=guideCard ?: LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(12),dp(8),dp(16))
            background=KitChrome.panel(theme,dp(20).toFloat())
            isClickable=true
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
            hologramHost.addView(this,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {setMargins(dp(12),0,dp(12),dp(14))})
            guideCard=this
        }
        card.removeAllViews()
        card.addView(LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            addView(label(FirstWalk.title(step),20,theme.light).apply {typeface=Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(0,-2,1f))
            addView(action("×").apply {
                textSize=22f;background=null;contentDescription="Close the guide"
                setOnClickListener {endGuide()}
            },LinearLayout.LayoutParams(dp(48),dp(48)))
        })
        card.addView(label(text,15,theme.light).apply {setPadding(0,0,dp(10),0)})
        FirstWalk.button(step)?.let {caption->
            card.addView(action(caption).apply {
                textSize=15f;setTextColor(theme.dark);typeface=Typeface.DEFAULT_BOLD
                background=GradientDrawable().apply {cornerRadius=dp(KitChrome.ACTION_RADIUS_DP).toFloat();setColor(0xff4deeff.toInt())}
                setOnClickListener {
                    when(step) {
                        FirstWalk.Step.LOOK -> findMe()
                        FirstWalk.Step.FOUND -> trackButton.performClick()
                        else -> endGuide()
                    }
                }
            },LinearLayout.LayoutParams(-1,dp(50)).apply {topMargin=dp(12);rightMargin=dp(10)})
        }
    }

    private fun showLocationPermissionHelp() {
        terraDialog()
            .setTitle("LOCATION IS OPTIONAL")
            .setMessage("TERRA needs precise location to reveal visited "+
                "territory. Without it you can still explore the map, "+
                "but walking will not be recorded. Grant permission in "+
                "Android Settings whenever you're ready.")
            .setPositiveButton("APP SETTINGS"){_,_->
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:"+packageName)))
            }
            .setNegativeButton("NOT NOW",null).show()
    }

    private fun showGpsProofHelp(o:ReconObjective,reason:String) {
        terraDialog()
            .setTitle("CHECK-IN NEEDS RELIABLE GPS")
            .setMessage(reason+"\n\nGo outdoors if possible, keep "+
                "location services enabled and wait for a better fix. "+
                "Your check-in needs to be verified; "+
                "your existing progress is safe.")
            .setPositiveButton("RETRY"){_,_->requestObjectiveProofPhoto(o)}
            .setNegativeButton("LATER",null).show()
    }

    private fun gap(a: GeoPoint, b: GeoPoint): Float {
        val out = FloatArray(1)
        android.location.Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, out)
        return out[0]
    }
    private fun showPaintSettings() {
        paintPopup?.dismiss()
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            background=tacticalPanel()
            clipToOutline=true
        }
        val caption=label("PAINT / RADIUS "+radius+"m",12,sand)
        panel.addView(caption)
        panel.addView(SeekBar(this).apply {
            max=95;progress=radius-5
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar:SeekBar?,value:Int,user:Boolean) {
                    radius=value+5;fogOverlay.radiusMeters=radius.toDouble()
                    caption.text="PAINT / RADIUS "+radius+"m";refresh()
                }
                override fun onStartTrackingTouch(bar:SeekBar?) {}
                override fun onStopTrackingTouch(bar:SeekBar?) {}
            })
        })
        paintPopup=PopupWindow(panel,dp(235),dp(98),true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            showAtLocation(map,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,0,dp(61))
        }
    }
    private fun showExplorationStats() {
        val stats=ExplorationStats.calculate(records,notes,historyCutoff ?: Long.MAX_VALUE)
        val panel=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(14),dp(18),dp(14));background=tacticalPanel()}
        panel.addView(label("◈ "+terms.statistics,14,sand))
        listOf(
            "DISTANCE  /  %.2f km".format(stats.distanceMeters/1000.0),
            "GPS SAMPLES  /  "+stats.gpsFixes,
            "ACTIVE DAYS  /  "+stats.sessions,
            "DISCOVERY CELLS  /  "+stats.exploredCells,
            "APPROX. COVERAGE  /  %.2f km²".format(stats.exploredCells*400/1000000.0),
            "VISITED MARKERS  /  "+stats.visitedMarkers,
            "PHOTOS  /  "+stats.photoCount,
            "GPS GAPS TO REVIEW  /  "+ExplorationStats.gpsGaps(records),
            "DISTANCE THIS MONTH / %.2f km".format(ExplorationStats.distanceThisMonth(records)/1000.0),
            "DISTANCE TODAY / %.2f km".format(ExplorationStats.distanceToday(records)/1000.0)
        ).forEach {panel.addView(label(it,12,sand))}
        panel.addView(label("EXPEDITION MILESTONES",13,sand))
        val goals=listOf(
            Triple("FIRST 5 KM",stats.distanceMeters,5000.0),
            Triple("10 FIELD DAYS",stats.sessions.toDouble(),10.0),
            Triple("20 LOCATIONS",notes.size.toDouble(),20.0),
            Triple("100 DISCOVERY CELLS",stats.exploredCells.toDouble(),100.0)
        )
        goals.forEach { (name,progress,target)->
            val done=progress>=target
            val amount=if(target>=1000.0)"%.1f / %.0f".format(java.util.Locale.US,progress/1000.0,target/1000.0) else "${progress.toInt()} / ${target.toInt()}"
            panel.addView(label((if(done)"✓ " else "○ ")+name+"  "+amount,11,if(done)sage else sand))
        }
        panel.addView(label("Coverage is a 20m grid estimate, not surveyed area.",10,sage))
        val window=PopupWindow(android.widget.ScrollView(this).apply{addView(panel)},dp(310),dp(430),true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(6).toFloat()
        }
        panel.addView(action("CLOSE").apply {setOnClickListener {window.dismiss()}})
        window.showAtLocation(map,Gravity.CENTER,0,0)
    }
    private fun showTimeMachine() {
        timeMachinePopup?.dismiss()
        val gps=records.filter {it.timestamp>0}.sortedBy {it.timestamp}
        if(gps.isEmpty()) {status.text="TIME MACHINE / NO RECORDED HISTORY";return}
        val earliest=gps.first().timestamp
        val latest=maxOf(gps.last().timestamp,System.currentTimeMillis())
        val panel=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(14),dp(12),dp(14),dp(12));background=tacticalPanel()}
        panel.addView(label("◷ TIME MACHINE",14,sand))
        val date=label("",12,sage);panel.addView(date)
        val slider=SeekBar(this).apply {max=1000;progress=if(historyCutoff==null)1000 else (((historyCutoff!!-earliest).toDouble()/(latest-earliest).coerceAtLeast(1)*1000).toInt().coerceIn(0,1000))}
        fun showAt(progress:Int) {
            val time=earliest+((latest-earliest)*progress/1000L)
            historyCutoff=if(progress==1000)null else time
            date.text=if(historyCutoff==null)"LIVE / FULL MAP" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(time))
            refresh()
        }
        slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar:SeekBar?,progress:Int,fromUser:Boolean) {if(fromUser)showAt(progress)}
            override fun onStartTrackingTouch(seekBar:SeekBar?) {}
            override fun onStopTrackingTouch(seekBar:SeekBar?) {}
        })
        panel.addView(slider)
        showAt(slider.progress)
        panel.addView(label("Slide to replay discoveries. GPS recording continues; no data is deleted.",10,sage))
        panel.addView(action("STATS AT SELECTED DATE").apply {setOnClickListener {showExplorationStats()}})
        val window=PopupWindow(panel,dp(325),dp(230),true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(6).toFloat()
            setOnDismissListener {historyCutoff=null;refresh();timeMachinePopup=null}
        }
        panel.addView(action("RETURN TO LIVE").apply {setOnClickListener {window.dismiss()}})
        timeMachinePopup=window
        window.showAtLocation(map,Gravity.TOP or Gravity.CENTER_HORIZONTAL,0,dp(110))
    }
    private fun refreshMetro() {
        if(stationLoading)return
        stationLoading=true;status.text="TRANSIT / LOADING STATIONS"
        Thread {
            val stations=runCatching {TransitStations(this).refresh()}.getOrDefault(emptyList())
            runOnUiThread {
                stationLoading=false
                if(stations.isNotEmpty()) {metroStations.clear();metroStations.addAll(stations);refresh()}
                status.text=if(stations.isEmpty())"TRANSIT / OFFLINE STATIONS ("+metroStations.size+")" else "TRANSIT / "+metroStations.size+" STATIONS"
            }
        }.start()
    }
    private fun showTransitStation(hit:StationHit) {
        stationPopup?.dismiss()
        val station=hit.station
        val colors=ExpeditionThemes.current
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(13),dp(10),dp(13),dp(10))
            background=KitChrome.panel(colors,dp(KitChrome.PANEL_RADIUS_DP).toFloat(),interfaceTransparency)
        }
        panel.addView(label(station.name,14,colors.light).apply {setTypeface(Typeface.DEFAULT,Typeface.BOLD)})
        val details=mutableListOf(DubaiMetroCatalog.lines(station))
        fogOverlay.currentPosition?.let {origin->
            val d=GlobalObjectivePolicy.distanceMetres(origin.latitude,origin.longitude,station.lat,station.lon)
            details.add(if(d>=1000)"%.1f km".format(d/1000.0) else "%.0f m".format(d))
        }
        panel.addView(label(details.filter{it.isNotBlank()}.joinToString("  ·  "),11,colors.muted).apply{setPadding(0,dp(3),0,0)})
        val maxWidth=minOf(dp(254),map.width-dp(16)).coerceAtLeast(1)
        panel.measure(View.MeasureSpec.makeMeasureSpec(maxWidth,View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        val w=panel.measuredWidth;val h=panel.measuredHeight
        val offset=IntArray(2);map.getLocationInWindow(offset)
        val x=(hit.x.toInt()-w/2).coerceIn(dp(8),maxOf(dp(8),map.width-w-dp(8)))
        val gap=dp(22)
        val y=if(hit.y>h+gap+dp(6))hit.y.toInt()-h-gap else hit.y.toInt()+gap
        val popup=PopupWindow(panel,w,h,true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable=true;elevation=dp(4).toFloat()
            setOnDismissListener{stationPopup=null}
        }
        stationPopup=popup
        panel.setOnClickListener{popup.dismiss()}
        popup.showAtLocation(map,Gravity.TOP or Gravity.START,offset[0]+x,offset[1]+y)
    }
    private fun setMyLocation() {
        val current=fogOverlay.currentPosition
        if(current==null){status.text="GPS / LOCATION NOT AVAILABLE";return}
        val choices=arrayOf("HOME","OFFICE","OTHER / CUSTOM PIN")
        terraDialog().setTitle("SET LOCATION")
            .setItems(choices) {_,index->
                when(index) {
                    0,1 -> {
                        val key=choices[index]
                        val prefs=getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
                        prefs.edit().putString(key+"_lat",current.latitude.toString())
                            .putString(key+"_lon",current.longitude.toString()).apply()
                        status.text=key+" / GPS POSITION SAVED";refresh()
                    }
                    else -> showNoteEditor(current,"POI")
                }
            }.setNegativeButton("CANCEL",null).show()
    }
    private val scooterMapSource by lazy {
        XYTileSource("CyclOSM", 0, 20, 256, ".png",
            arrayOf("https://a.tile-cyclosm.openstreetmap.fr/cyclosm/",
                    "https://b.tile-cyclosm.openstreetmap.fr/cyclosm/",
                    "https://c.tile-cyclosm.openstreetmap.fr/cyclosm/"),
            "© OpenStreetMap contributors · CyclOSM")
    }
    private fun updateSolarDial() {
        // Use a real GPS position when available; Dubai until first GPS lock.
        val position=fogOverlay.currentPosition
        val lat=position?.latitude ?: 25.2048
        val lon=position?.longitude ?: 55.2708
        expeditionHeader?.solarSnapshot=SolarCycle.snapshot(lat,lon)
        applyAdaptiveMapStyle()
    }

    private fun showSolarDetails() {
        solarPopup?.dismiss()
        updateSolarDial()
        val gps=fogOverlay.currentPosition
        val lat=gps?.latitude ?: 25.2048
        val lon=gps?.longitude ?: 55.2708
        val snapshot=SolarCycle.snapshot(lat,lon)
        val solar=snapshot.day
        val zone=java.time.ZoneId.systemDefault()
        val clock=java.time.format.DateTimeFormatter.ofPattern("HH:mm",java.util.Locale.getDefault())
        fun time(value:java.time.Instant?):String=
            value?.atZone(zone)?.format(clock) ?: "--:--"
        fun interval(from:java.time.Instant?,to:java.time.Instant?):String=
            if(from==null || to==null)"Unavailable" else time(from)+" – "+time(to)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(15),dp(13),dp(15),dp(13))
            background=tacticalPanel()
        }
        panel.addView(label("☼ SOLAR DIAL / "+(if(gps!=null)"GPS LOCATION" else "DUBAI"),12,sage))
        panel.addView(label(
            (if(snapshot.isDay)"DAYLIGHT" else "NIGHT")+
            "  /  NEXT "+snapshot.nextEvent+" "+time(snapshot.nextTime),13,sand))
        panel.addView(label("↑ SUNRISE   "+time(solar.sunrise),15,sand))
        panel.addView(label("↓ SUNSET    "+time(solar.sunset),15,sand))
        val duration=snapshot.durationMinutes
        panel.addView(label("DAY LENGTH   "+(if(duration!=null)
            "${duration/60}h ${duration%60}m" else "Unavailable"),12,sage))
        panel.addView(label("GOLDEN HOUR / MORNING",11,sage))
        panel.addView(label(interval(solar.sunrise,solar.morningGoldenEnd),12,sand))
        panel.addView(label("GOLDEN HOUR / EVENING",11,sage))
        panel.addView(label(interval(solar.eveningGoldenStart,solar.sunset),12,sand))
        panel.addView(label("BLUE HOUR / MORNING",11,sage))
        panel.addView(label(interval(solar.morningBlueStart,solar.morningBlueEnd),12,sand))
        panel.addView(label("BLUE HOUR / EVENING",11,sage))
        panel.addView(label(interval(solar.eveningBlueStart,solar.eveningBlueEnd),12,sand))
        panel.addView(label("Approximate astronomical times • offline • device timezone",10,sage))
        val popup=PopupWindow(panel,dp(300),-2,true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(7).toFloat()
        }
        panel.addView(action("CLOSE").apply {setOnClickListener{popup.dismiss()}})
        solarPopup=popup
        popup.setOnDismissListener{if(solarPopup===popup)solarPopup=null}
        popup.showAtLocation(map,Gravity.TOP or Gravity.RIGHT,dp(9),dp(105))
    }

    private fun loadDubaiTemperature() {
        // Free weather endpoint is for non-commercial use; leave it disabled in the Play build until a suitable agreement is in place.
        if(offline || BuildConfig.PLAY_DISTRIBUTION)return
        val now=System.currentTimeMillis()
        if(now-weatherLastFetch<5L*60L*1000L)return
        weatherLastFetch=now
        val loc=if(::fogOverlay.isInitialized)fogOverlay.currentPosition else null
        val latitude=TerraNetwork.approximateCoordinate(loc?.latitude ?: 25.2048)
        val longitude=TerraNetwork.approximateCoordinate(loc?.longitude ?: 55.2708)
        Thread {
            val result=runCatching {
                val url="https://api.open-meteo.com/v1/forecast?latitude="+latitude+
                    "&longitude="+longitude+"&current=temperature_2m,weather_code"
                val conn=TerraNetwork.open(java.net.URL(url)).apply {
                    connectTimeout=8000;readTimeout=8000
                    setRequestProperty("User-Agent","TerraUnlocked/Android")
                }
                try {
                    if(conn.responseCode!=200)throw java.io.IOException("Weather unavailable")
                    org.json.JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
                        .getJSONObject("current").let{it.getDouble("temperature_2m") to it.optInt("weather_code",0)}
                } finally {conn.disconnect()}
            }
            runOnUiThread {
                result.onSuccess {(temperature,code)->
                    atmosphereWeather=if(code>=45)1 else 0
                    applyAdaptiveMapStyle()
                    if(!temperature.isFinite())return@onSuccess
                    val rounded=kotlin.math.round(temperature).toInt()
                    weatherPrefs.edit().putInt("last_temperature",rounded).apply()
                    if(::weatherView.isInitialized)weatherView.text="${rounded}°"
                    expeditionHeader?.temperature=rounded
                    weatherLastFetch=System.currentTimeMillis()+25L*60L*1000L
                }
                result.onFailure {
                    // Keep cached temperature visible; retry next time the app resumes.
                    weatherLastFetch=System.currentTimeMillis()
                }
            }
        }.start()
    }
    private fun chooseMapSource() {
        val names=arrayOf("Filtered vector map")
        val prefs=getSharedPreferences("terra_map_source",Context.MODE_PRIVATE)
        terraDialog().setTitle("MAP SOURCE")
            .setSingleChoiceItems(names,0) {dialog,i->
                applyMapSource(i)
                prefs.edit().putInt("selected",i).apply()
                status.text="MAP SOURCE / "+names[i]
                dialog.dismiss()
            }.setNegativeButton("CANCEL",null).show()
    }
    private fun toggleAtmosphereOption(key:String){
        val p=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
        val enabled=!p.getBoolean(key,true)
        p.edit().putBoolean(key,enabled).apply()
        applyAdaptiveMapStyle(true)
        status.text=key.replace("_"," ").uppercase()+" / "+if(enabled)"ON" else "OFF"
    }
    private var atmosphereWeather=0
    private var appliedMapLight=""
    private var environment:MapEnvironment?=null
    private fun environmentChoice():String=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).let {
        MapEnvironmentChoice.restore(it.getString(MapEnvironmentChoice.PREFERENCE,null),
            it.getString("map_light",null))
    }
    private var towerSource:List<ReconObjective>?=null
    private var towerChoice=LandmarkPolicy.Choice(emptySet(),emptySet())

    /** Chosen again only when the loaded places change, not on every frame. */
    private fun ordinaryTowers():Set<String> {
        if(towerSource!==regionalObjectives) {
            towerSource=regionalObjectives
            towerChoice=LandmarkPolicy.choose(allObjectives())
            vectorBasemap?.setLandmarkBuildings(LandmarkPolicy.tileIds(towerChoice.landmarks))
        }
        return towerChoice.ordinary
    }

    /** An ordinary tower without its own marker until the user is beside it or has something to do with it. */
    private fun unmarkedTower(o:ReconObjective):Boolean {
        if(o.id !in ordinaryTowers() || mode=="JOURNEY_PLAN")return false
        if(o.id==objectiveStore.active || o.id==pendingObjective?.id || o.id==hologramSelection?.id ||
            o.id==movingObjectiveId || o.id in journeyStore.ids() || objectiveStore.completed(o.id))return false
        val here=fogOverlay.currentPosition ?: return true
        return GlobalObjectivePolicy.distanceMetres(here.latitude,here.longitude,o.latitude,o.longitude)>LandmarkPolicy.REVEAL_METRES
    }

    /** Buildings answer to a tap even while they carry no marker. */
    private fun tappableObjectives():List<ReconObjective> {
        val towers=ordinaryTowers()
        return (drawnObjectiveTargets+allObjectives().filter {it.id in towers && objectiveVisible(it) && !hiddenByFog(it)}).distinctBy {it.id}
    }

    private fun horizonHaze():GradientDrawable {
        val sky=environment?.atmosphere
        fun tone(color:Int,alpha:Int)=color and 0xffffff or (alpha shl 24)
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if(sky!=null && sky.sky!=sky.horizon)
                // Blue above, a narrow warm band and blue haze below it.
                intArrayOf(tone(sky.sky,0xC8),tone(sky.horizon,0x88),tone(sky.haze,0x70),tone(sky.haze,0x30),tone(sky.haze,0))
            else intArrayOf(tone(sky?.horizon ?: 0x0B203C,0xDC),tone(sky?.haze ?: 0x1B4161,0x68),tone(sky?.haze ?: 0x1B4161,0)))
    }
    private fun toggleDayNight(){
        val centre=map.mapCenter
        val bySun=MapEnvironmentChoice.resolve(MapEnvironmentChoice.AUTO,centre.latitude,centre.longitude,java.time.Instant.now())
        val choice=MapEnvironmentChoice.toggled(environment ?: bySun,bySun)
        getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).edit()
            .putString(MapEnvironmentChoice.PREFERENCE,choice).apply()
        applyAdaptiveMapStyle(true)
        status.text=(environment ?: bySun).title+if(choice==MapEnvironmentChoice.AUTO)" / AUTO" else " / STAYS ON"
    }
    private fun chooseEnvironment(done:()->Unit){
        val choices=MapEnvironmentChoice.order
        terraDialog().setTitle("DAY / NIGHT")
            .setSingleChoiceItems(choices.map(MapEnvironmentChoice::title).toTypedArray(),
                choices.indexOf(environmentChoice())){dialog,i->
                getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).edit()
                    .putString(MapEnvironmentChoice.PREFERENCE,choices[i]).apply()
                applyAdaptiveMapStyle(true);done();dialog.dismiss()
            }.setNegativeButton("CANCEL",null).show()
    }
    private fun renderDetailChoice()=RenderDetail.restore(getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
        .getString(RenderDetail.PREFERENCE,null))
    private val deviceMemory by lazy {
        val manager=getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info=android.app.ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        manager.isLowRamDevice to info.totalMem/1e9
    }
    private fun litWindows()=NightLighting.read(getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)).windows
    private fun applyRenderDetail() {
        vectorBasemap?.setLitWindows(litWindows())
        val chosen=renderDetailChoice()
        val saving=(getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode
        vectorBasemap?.setDetail(chosen ?: RenderDetail.automatic(deviceMemory.first,deviceMemory.second,
            Runtime.getRuntime().availableProcessors(),saving),chosen==null)
    }
    private fun chooseRenderDetail(done:()->Unit){
        val choices=listOf<RenderDetail?>(null)+RenderDetail.entries
        terraDialog().setTitle("MAP DETAIL")
            .setSingleChoiceItems(choices.map {it?.title ?: "AUTO"}.toTypedArray(),choices.indexOf(renderDetailChoice())){dialog,i->
                getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE).edit()
                    .putString(RenderDetail.PREFERENCE,choices[i]?.name).apply()
                applyRenderDetail();done();dialog.dismiss()
            }.setNegativeButton("CANCEL",null).show()
    }
    private fun applyAdaptiveMapStyle(force:Boolean=false){
        if(!::map.isInitialized)return
        // The sun of the viewed place, so a distant city keeps its own local time.
        val choice=environmentChoice()
        val scene=MapEnvironmentChoice.resolve(choice,map.mapCenter.latitude,map.mapCenter.longitude,java.time.Instant.now())
        if(environment!=scene) {
            environment=scene
            atmosphereView?.background=horizonHaze()
        }
        val night=scene.dark
        expeditionHeader?.dayMode=!night
        MapMarkerPolicy.night=night
        atmosphereView?.alpha=if(tiltedMap && vectorBasemap?.isAvailable()==true)mapAtmosphereAlpha(freePitch) else 0f
        updateVectorBasemap()
        val options=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
        MapMarkerPolicy.focusEnabled=options.getBoolean("focus_mode",true)
        MapMarkerPolicy.pulseEnabled=false
        val key=scene.name
        if(!force && appliedMapLight==key)return
        appliedMapLight=key
        if(::fogOverlay.isInitialized)fogOverlay.setAtmosphere(night,scene)
        val filter=if(night)viceCityMapFilter() else null
        map.overlayManager.tilesOverlay.setColorFilter(filter)
        map.invalidate()
    }
    private fun viceCityMapFilter() = android.graphics.ColorMatrixColorFilter(floatArrayOf(
        -.15f,-.22f,-.20f,0f,155f,
        -.32f,-.35f,.28f,0f,120f,
        -.15f,-.22f,-.05f,0f,170f,
        0f,0f,0f,1f,0f))
    private fun updateVectorBasemap() {
        vectorBasemap?.setBuildingTransparency(buildingTransparency)
        applyRenderDetail()
        vectorBasemap?.setEnvironment(environment)
        vectorBasemap?.setLivingEvents(eventPlaces)
        vectorBasemap?.setFootpathsVisible(layerVisible("FOOTPATHS"))
        vectorBasemap?.configure(mapSourceIndex==0,offline,MapMarkerPolicy.night,basemapLabels)
    }

    private fun chooseBasemapLabels(refreshOptions:()->Unit) {
        val choices=listOf(BasemapLabels.ALL,BasemapLabels.PUBLIC,BasemapLabels.NONE)
        terraDialog().setTitle("BASE MAP LABELS")
            .setSingleChoiceItems(choices.map {it.title}.toTypedArray(),choices.indexOf(basemapLabels).coerceAtLeast(0)) {dialog,index->
                basemapLabels=choices[index]
                getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                    .edit().putString("basemap_labels",basemapLabels.name).apply()
                updateVectorBasemap()
                refreshOptions()
                dialog.dismiss()
            }
            .setNegativeButton("CANCEL",null).show()
    }

    private fun applyMapSource(index:Int) {
        mapSourceIndex=0
        val source=when(mapSourceIndex) {
            1 -> TileSourceFactory.OpenTopo
            2 -> scooterMapSource
            else -> TileSourceFactory.MAPNIK
        }
        map.setTileSource(source)
        map.overlayManager.tilesOverlay.isEnabled=false
        applyAdaptiveMapStyle(true)
        val maxZoom=if(index==0 && vectorBasemap!=null)22.0
            else (source.maximumZoomLevel+2).coerceAtMost(22).toDouble()
        map.setMaxZoomLevel(maxZoom)
        if(map.zoomLevelDouble>maxZoom)map.controller.setZoom(maxZoom)
        fogOverlay.onMapPanned()
        map.invalidate()
    }
    private fun moveFieldPin(note:FieldNote) {
        movingObjectiveId=null
        closeExpeditionCard()
        movingPinTime=note.time
        startPinMove(GeoPoint(note.latitude,note.longitude))
    }
    /**
     * Long-press Journal or choose Known Locations in its drawer.
     * Stage 1 chooses HOME or OFFICE; stage 2 offers clear, non-destructive
     * actions on that specific saved destination.
     */
    private fun showKnownLocations() {
        val prefs=getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
        val names=arrayOf("HOME","OFFICE")
        val choices=names.map { name ->
            val saved=prefs.getString(name+"_lat",null)?.toDoubleOrNull()!=null &&
                prefs.getString(name+"_lon",null)?.toDoubleOrNull()!=null
            (if(name=="HOME")"⌂  " else "▣  ")+name+
                (if(saved)"  /  SAVED" else "  /  NOT SET")
        }.toTypedArray()
        terraDialog()
            .setTitle(terms.savedPlaces)
            .setItems(choices) {_,index-> showKnownLocationActions(names[index]) }
            .setNegativeButton("CLOSE",null).show()
    }
    private fun showKnownLocationActions(name:String) {
        val prefs=getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
        val lat=prefs.getString(name+"_lat",null)?.toDoubleOrNull()
        val lon=prefs.getString(name+"_lon",null)?.toDoubleOrNull()
        val current=fogOverlay.currentPosition
        val options=arrayOf(
            "Go to "+name.lowercase(),
            "Save GPS position as "+name.lowercase(),
            "Save map center as "+name.lowercase(),
            "Remove "+name.lowercase()
        )
        terraDialog()
            .setTitle(name.lowercase().replaceFirstChar{it.uppercase()}+" location")
            .setItems(options) {_,chosen->
                when(chosen) {
                    0 -> {
                        if(lat!=null && lon!=null) {
                            followUser=false
                            map.controller.animateTo(GeoPoint(lat,lon))
                            status.text="$name / DESTINATION"
                        } else {
                            status.text="$name / NOT YET SET"
                            showKnownLocationActions(name)
                        }
                    }
                    1 -> {
                        if(current!=null) {
                            prefs.edit().putString(name+"_lat",current.latitude.toString())
                                .putString(name+"_lon",current.longitude.toString()).apply()
                            status.text="$name / GPS POSITION SAVED";refresh()
                        } else status.text="$name / NO CURRENT GPS"
                    }
                    2 -> anchor(name,true)
                    3 -> terraDialog()
                        .setTitle("REMOVE $name?")
                        .setMessage("Only the saved HOME/OFFICE marker will be removed. Notes and discovered map remain unchanged.")
                        .setNegativeButton("KEEP",null)
                        .setPositiveButton("REMOVE") {_,_->
                            prefs.edit().remove(name+"_lat").remove(name+"_lon").apply()
                            status.text="$name / REMOVED";refresh()
                        }.show()
                }
            }.setNegativeButton("BACK") {_,_->showKnownLocations()}.show()
    }

    private fun anchor(name:String,save:Boolean) {
        val prefs=getSharedPreferences("terra_anchors_v1",Context.MODE_PRIVATE)
        if(save) {
            val point=map.mapCenter
            prefs.edit().putString(name+"_lat",point.latitude.toString()).putString(name+"_lon",point.longitude.toString()).apply()
            status.text=name+" / SAVED AT MAP CENTER"
        } else {
            val lat=prefs.getString(name+"_lat",null)?.toDoubleOrNull()
            val lon=prefs.getString(name+"_lon",null)?.toDoubleOrNull()
            if(lat!=null&&lon!=null) {followUser=false;map.controller.animateTo(GeoPoint(lat,lon));status.text=name+" / DESTINATION"}
            else status.text=name+" / NOT SET"
        }
    }
    private fun checkPrivateUpdates(silent:Boolean=false) {
        if(offline){if(!silent)status.text="OFFLINE / CHECK UPDATES WHEN ONLINE";return}
        if(!cloudCatalog.configured()) {
            if(!silent)configureCloudCatalog()
            return
        }
        if(!silent)status.text="PRIVATE UPDATES / CHECKING..."
        cloudWorker.execute {
            val result=runCatching{cloudCatalog.privateUpdate()}
            handler.post {
                if(isFinishing || isDestroyed)return@post
                if(result.isFailure) {
                    if(!silent) {
                        status.text="PRIVATE UPDATES / CHECK FAILED"
                        terraDialog().setTitle("PRIVATE UPDATES")
                            .setMessage("Check your connection or sign in again to TERRA Studio.")
                            .setPositiveButton("SIGN IN"){_,_->configureCloudCatalog()}
                            .setNegativeButton("CLOSE",null).show()
                    }
                    return@post
                }
                val update=result.getOrNull()
                if(update==null || update.optLong("version_code",0L)<=BuildConfig.VERSION_CODE.toLong()) {
                    if(!silent) {
                        status.text="PRIVATE UPDATES / UP TO DATE"
                        terraDialog().setTitle("PRIVATE CHANNEL / UP TO DATE")
                            .setMessage("Installed: "+BuildConfig.VERSION_NAME+"\nNo newer private APK is listed. Use Experience Packs to sync content.")
                            .setPositiveButton("OK",null).show()
                    }
                    return@post
                }
                val id=update.optString("library_file_id")
                if(!id.matches(Regex("^libfile_[A-Za-z0-9_-]{10,200}$")))return@post
                status.text="PRIVATE UPDATE / "+update.optString("version_name")
                terraDialog().setTitle("PRIVATE TERRA UPDATE")
                    .setMessage("New version: "+update.optString("version_name")+"\nOpen your private ChatGPT Library to download the signed APK. Android will verify its signature.")
                    .setPositiveButton("OPEN PRIVATE APK"){_,_->
                        startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://chatgpt.com/library?file_id="+id+"&account_id=personal")))
                    }.setNegativeButton("LATER",null).show()
            }
        }
    }

    private fun checkForUpdates(silent:Boolean=false) {
        if(BuildConfig.PRIVATE_TEST){checkPrivateUpdates(silent);return}
        if(BuildConfig.CLOUD_DEVELOPMENT) {
            if(!silent)status.text="CLOUD DEV / PUBLIC APK UPDATES DISABLED"
            return
        }
        if(BuildConfig.PLAY_DISTRIBUTION) {
            if(!silent) {
                if(offline){status.text="OFFLINE / USE GOOGLE PLAY WHEN ONLINE";return}
                val market=Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id="+packageName))
                runCatching{startActivity(market)}.onFailure{
                    startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id="+packageName)))
                }
            }
            return
        }
        if(offline){if(!silent)status.text="OFFLINE / CHECK UPDATES WHEN ONLINE";return}
        if(!silent)status.text="UPDATES / CHECKING..."
        Thread {
            val result=runCatching {
                val conn=TerraNetwork.open(java.net.URL("https://api.github.com/repos/nemanjaz1343-crypto/TerraUnlocked/releases/latest")).apply {
                    connectTimeout=12000;readTimeout=12000
                    setRequestProperty("Accept","application/vnd.github+json")
                    setRequestProperty("User-Agent","TerraUnlocked-Android")
                }
                try {
                    if(conn.responseCode!=200)throw java.io.IOException("GitHub returned "+conn.responseCode)
                    org.json.JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
                } finally {conn.disconnect()}
            }
            runOnUiThread {
                val latest=result.getOrNull()
                if(latest==null) {
                    if(silent)return@runOnUiThread
                    status.text="UPDATES / CHECK FAILED"
                    terraDialog().setTitle("TERRA / UPDATES")
                        .setMessage("GitHub update check failed: "+(result.exceptionOrNull()?.message ?: "Unknown error")+"\n\nYou can open the official releases page in your browser.")
                        .setPositiveButton("OPEN RELEASES") {_,_->
                            startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/nemanjaz1343-crypto/TerraUnlocked/releases/latest")))
                        }
                        .setNegativeButton("CLOSE",null).show()
                    return@runOnUiThread
                }
                val tag=latest.optString("tag_name")
                val remote=tag.removePrefix("v").split(".").mapNotNull{it.toIntOrNull()}
                val local=(packageManager.getPackageInfo(packageName,0).versionName ?: "0").split(".").mapNotNull{it.toIntOrNull()}
                val cmp=(0..2).firstNotNullOfOrNull{i->
                    val difference=(remote.getOrElse(i){0}).compareTo(local.getOrElse(i){0})
                    if(difference==0)null else difference
                } ?: 0
                val assets=latest.optJSONArray("assets")
                var apkUrl=""
                if(assets!=null)for(i in 0 until assets.length()) {
                    val asset=assets.optJSONObject(i) ?: continue
                    if(asset.optString("name").endsWith(".apk")){apkUrl=asset.optString("browser_download_url");break}
                }
                if(cmp<=0) {
                    if(silent)return@runOnUiThread
                    status.text="UPDATES / UP TO DATE"
                    terraDialog().setTitle("TERRA / UP TO DATE")
                        .setMessage("Installed: "+packageManager.getPackageInfo(packageName,0).versionName+"\nLatest: "+tag)
                        .setPositiveButton("OK",null).show()
                } else if(apkUrl.startsWith("https://")) {
                    status.text="UPDATES / "+tag+" AVAILABLE"
                    terraDialog().setTitle("TERRA / UPDATE AVAILABLE")
                        .setMessage("Installed: "+packageManager.getPackageInfo(packageName,0).versionName+"\nNew version: "+tag+"\n\nDownload and install the update? Your map history will stay on this device.")
                        .setPositiveButton("UPDATE") {_,_->downloadUpdateApk(apkUrl)}
                        .setNegativeButton("LATER",null).show()
                } else {
                    if(silent)return@runOnUiThread
                    status.text="UPDATES / APK NOT FOUND"
                    terraDialog().setTitle("TERRA / UPDATES")
                        .setMessage("Release "+tag+" has no downloadable APK yet.")
                        .setPositiveButton("OK",null).show()
                }
            }
        }.start()
    }

    private fun downloadUpdateApk(url:String) {
        if(BuildConfig.PLAY_DISTRIBUTION || BuildConfig.CLOUD_DEVELOPMENT || offline)return
        status.text="UPDATES / DOWNLOADING..."
        Thread {
            val outcome=runCatching {
                val connection=TerraNetwork.open(java.net.URL(url)).apply{
                    connectTimeout=15000;readTimeout=30000
                    instanceFollowRedirects=true
                    setRequestProperty("User-Agent","TerraUnlocked-Android")
                }
                try {
                    if(connection.responseCode !in 200..299)throw java.io.IOException("Download error "+connection.responseCode)
                    val file=File(cacheDir,"terra-update.apk")
                    connection.inputStream.use{source->file.outputStream().use{sink->source.copyTo(sink)}}
                    if(file.length()<100_000)throw java.io.IOException("Invalid APK download")
                    val info=packageManager.getPackageArchiveInfo(file.absolutePath,0)
                    if(info?.packageName!=packageName)throw java.io.IOException("APK package does not match TerraUnlocked")
                    file
                } finally {connection.disconnect()}
            }
            runOnUiThread {
                val file=outcome.getOrNull()
                if(file==null) {
                    status.text="UPDATES / DOWNLOAD FAILED"
                    terraDialog().setTitle("TERRA / UPDATE ERROR")
                        .setMessage(outcome.exceptionOrNull()?.message ?: "Download failed")
                        .setPositiveButton("OK",null).show()
                    return@runOnUiThread
                }
                status.text="UPDATES / READY TO INSTALL"
                try {
                    val uri=androidx.core.content.FileProvider.getUriForFile(
                        this, packageName + ".fileprovider", file
                    )
                    val install=Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri,"application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(install)
                } catch(e:Exception) {
                    status.text="UPDATES / INSTALL ERROR"
                    terraDialog().setTitle("TERRA / INSTALL ERROR")
                        .setMessage("Android installer could not start: "+(e.message ?: "Unknown error"))
                        .setPositiveButton("OK",null).show()
                }
            }
        }.start()
    }
    private fun preloadOfflineArea() {
        terraDialog().setTitle("OFFLINE MAPS")
            .setMessage("GPS, your journal and saved exploration can work without TERRA's online data. Downloadable 3D maps are not yet available. Public map tile servers cannot be bulk downloaded; a licensed offline map package is required.")
            .setPositiveButton("OK",null).show()
    }

    private fun confirmExplorationReset() {
        terraDialog()
            .setTitle("RESET EXPLORATION?")
            .setMessage("All GPS discoveries, manually revealed areas and drawn paths will be permanently erased.\n\nSaved places, pins, notes, attachments and settings will remain untouched. GPS tracking will stop.")
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("CONTINUE") {_,_->
                val warning=terraDialog()
                    .setTitle("FINAL CONFIRMATION")
                    .setMessage("Return the entire map to fog? This action CANNOT be undone. Only exploration history will be deleted.")
                    .setNegativeButton("KEEP MAP",null)
                    .setPositiveButton("ERASE MAP") {_,_->
                        status.text="RESETTING EXPLORATION / STOPPING GPS..."
                        // The service stops location callbacks and erases both persistent
                        // discovery stores, then acknowledges completion to the UI.
                        startService(Intent(this,TrackingService::class.java).apply {
                            action=TrackingService.ACTION_RESET_EXPLORATION
                        })
                    }.show()
                warning.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                    .setTextColor(Color.rgb(215,112,93))
            }.show()
    }

    private fun backgroundGpsGranted():Boolean =
        android.os.Build.VERSION.SDK_INT<29 ||
        checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)==PackageManager.PERMISSION_GRANTED

    private fun batteryExemptForTracking():Boolean =
        (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun openTrackingBatterySettings() {
        runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:"+packageName)))
        }
    }

    private fun explainBackgroundGps() {
        val permission=backgroundGpsGranted()
        val battery=batteryExemptForTracking()
        val message="TERRA collects precise location to record your journey and reveal visited areas even when the app is closed or the screen is off, while TRACK is active. It stores your GPS history locally. Use STOP to end recording.\n\n"+
            "Background location: "+(if(permission)"GRANTED" else "NEEDS ALLOW ALL THE TIME")+"\n"+
            "Battery optimization: "+(if(battery)"EXEMPT" else "MAY INTERRUPT TRACKING")+"\n\n"+
            "For reliable recording, allow location all the time and set Terra battery use to Unrestricted. "+
            "On Samsung, also remove Terra from Sleeping/Deep sleeping apps. Force stop, revoked permissions or unavailable GPS can still interrupt recording."
        terraDialog().setTitle("TERRA / BACKGROUND GPS")
            .setMessage(message)
            .setPositiveButton(if(permission)"BATTERY SETTINGS" else "LOCATION SETTINGS") {_,_->
                if(permission)openTrackingBatterySettings()
                else if(android.os.Build.VERSION.SDK_INT==29)
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),13)
                else startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+packageName)))
            }
            .setNeutralButton(if(permission)"APP SETTINGS" else "BATTERY SETTINGS") {_,_->
                if(permission)startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+packageName)))
                else openTrackingBatterySettings()
            }
            .setNegativeButton("CLOSE",null).show()
    }

    private fun configureCloudCatalog() {
        if(!BuildConfig.CLOUD_DEVELOPMENT)return
        if(BuildConfig.PRIVATE_TEST) {
            if(offline){status.text="OFFLINE / SIGN IN WHEN ONLINE";return}
            val form=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(6),dp(20),dp(6))}
            val email=EditText(this).apply{hint="TERRA Studio email";setSingleLine(true)
                inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS}
            val password=EditText(this).apply{hint="Studio password";setSingleLine(true)
                inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD}
            form.addView(email);form.addView(password)
            val dialog=terraDialog().setTitle("TERRA STUDIO / PRIVATE PREVIEW")
                .setMessage("Sign in with your Studio account. Draft packs remain private. The password is not saved.")
                .setView(form).setPositiveButton("SIGN IN",null).setNegativeButton("CANCEL",null).create()
            dialog.setOnShowListener{
                dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val address=email.text.toString().trim()
                    val secret=password.text.toString()
                    if(address.isBlank() || secret.isBlank()){password.error="Enter your Studio credentials";return@setOnClickListener}
                    password.text.clear();dialog.dismiss()
                    status.text="STUDIO / SIGNING IN..."
                    cloudWorker.execute {
                        val result=runCatching{cloudCatalog.signIn(address,secret)}
                        handler.post {
                            if(isFinishing || isDestroyed)return@post
                            if(result.isSuccess)syncCloudCatalog(force=true,openAfter=true)
                            else {
                                status.text="STUDIO / SIGN IN FAILED"
                                android.widget.Toast.makeText(this,"Could not sign in. Check Studio access and credentials.",android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
            dialog.show()
            return
        }
        val field=EditText(this).apply{
            hint="sb_publishable_…"
            setSingleLine(true)
            inputType=android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val dialog=terraDialog().setTitle("TERRA CLOUD / DEVELOPMENT")
            .setMessage("Paste only the Supabase publishable key from Project Settings > API Keys. Never use a database password, secret or service-role key.")
            .setView(field).setPositiveButton("CONNECT",null)
            .setNegativeButton("CANCEL",null).create()
        dialog.setOnShowListener{
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val key=field.text.toString().trim()
                if(!CloudCatalogClient.validKey(key)){field.error="Use sb_publishable_…";return@setOnClickListener}
                cloudCatalog.setKey(key);dialog.dismiss()
                syncCloudCatalog(force=true,openAfter=true)
            }
        }
        dialog.show()
    }

    private fun syncCloudCatalog(force:Boolean=false,openAfter:Boolean=false,packId:String?=null) {
        if(!BuildConfig.CLOUD_DEVELOPMENT || !cloudCatalog.configured())return
        if(offline || TerraNetwork.offline) {
            if(force)status.text="CLOUD / OFFLINE — USING CACHE"
            if(openAfter)showCloudCatalog()
            return
        }
        if(cloudBusy){if(force)status.text="CLOUD / SYNC IN PROGRESS";return}
        if(!force && !cloudCatalog.due())return
        cloudBusy=true
        if(force)status.text="CLOUD / SYNCING…"
        cloudWorker.execute {
            val result=runCatching {
                if(packId==null)cloudCatalog.refresh(force) else cloudCatalog.install(packId)
            }
            handler.post{
                cloudBusy=false
                if(isFinishing || isDestroyed)return@post
                cloudFailed=result.isFailure
                if(result.isSuccess) {
                    val snapshot=result.getOrThrow()
                    refresh();map.invalidate()
                    refreshOpenObjectives?.invoke()
                    if(force)status.text=if(snapshot.manifest?.enabled==true)
                        "CLOUD / CATALOG v"+snapshot.manifest.version
                        else "CLOUD / CONNECTED — NO PUBLISHED PACKS"
                } else if(force) {
                    status.text="CLOUD / SYNC FAILED — CACHE RETAINED"
                    android.widget.Toast.makeText(this,if(BuildConfig.PRIVATE_TEST)"Preview sync failed. Check your internet or sign in again." else "Cloud sync failed. Check your publishable key and internet connection.",android.widget.Toast.LENGTH_LONG).show()
                }
                if(openAfter && mapResumed)showCloudCatalog()
            }
        }
    }

    private fun showCloudCatalog() {
        if(!BuildConfig.CLOUD_DEVELOPMENT)return
        val snapshot=cloudCatalog.snapshot()
        val manifest=snapshot.manifest
        val options=mutableListOf<Pair<String,()->Unit>>()
        options.add((if(BuildConfig.PRIVATE_TEST) "Sign in to TERRA Studio" else if(cloudCatalog.configured())"Change publishable key" else "Connect to TERRA Cloud") to {configureCloudCatalog()})
        if(BuildConfig.PRIVATE_TEST)options.add("Sign out and clear private preview cache" to {
            cloudWorker.execute { cloudCatalog.signOut();handler.post { if(!isDestroyed&&!isFinishing){refresh();showCloudCatalog()} } }
        })
        if(cloudCatalog.configured())options.add("Sync catalog now" to {syncCloudCatalog(force=true,openAfter=true)})
        snapshot.pack?.let{pack->options.add("Open installed pack · "+pack.info.name to {showCloudPack(pack)})}
        manifest?.packs?.filter{it.id!=snapshot.pack?.info?.id}?.forEach{p->
            options.add(p.country+" · "+p.name+" · "+p.objectiveCount+" objectives" to {
                syncCloudCatalog(force=true,openAfter=true,packId=p.id)
            })
        }
        val detail=when {
            !cloudCatalog.configured()->if(BuildConfig.PRIVATE_TEST)"Sign in to private preview" else "Not configured"
            offline->"Offline · using cached catalog"
            cloudBusy->"Sync in progress"
            cloudFailed->"Last sync failed · cached data"
            manifest==null->"Not yet connected"
            !manifest.enabled->"Connected · publishing paused"
            else->(if(BuildConfig.PRIVATE_TEST)"Private preview v" else "Catalog v")+manifest.version+" · "+manifest.packs.size+" packs"
        }
        terraDialog().setTitle("EXPERIENCE PACKS / "+detail)
            .setItems(options.map{it.first}.toTypedArray()){_,i->options[i].second()}
            .setNegativeButton("CLOSE",null).show()
    }

    private fun showCloudPack(pack:CloudPack) {
        val items=mutableListOf<Pair<String,()->Unit>>()
        for(experience in pack.experiences)items.add(experience.name+" · "+experience.destinationIds.size+" objectives" to {
            val goals=experience.destinationIds.mapNotNull{pack.byId["cloud_"+it]}
            showCloudDestinations(experience.name,goals)
        })
        items.add("All destinations · "+pack.destinations.size to {showCloudDestinations(pack.info.name,pack.destinations)})
        terraDialog().setTitle(pack.info.name)
            .setItems(items.map{it.first}.toTypedArray()){_,i->items[i].second()}
            .setNegativeButton("BACK"){_,_->showCloudCatalog()}.show()
    }

    private fun showCloudDestinations(title:String,goals:List<CloudDestination>) {
        if(goals.isEmpty()) {
            terraDialog().setTitle(title).setMessage("No destinations in this experience.")
                .setPositiveButton("CLOSE",null).show();return
        }
        terraDialog().setTitle(title)
            .setItems(goals.map{g->(if(objectiveStore.completed(g.objective.id))"✓ " else "")+g.objective.name}.toTypedArray()){_,i->
                val g=goals[i];val o=g.objective
                terraDialog().setTitle(o.name)
                    .setMessage(listOf(o.brief,g.attribution,g.sourceLicense,o.source).filter{it.isNotBlank()}.joinToString("\n\n"))
                    .setPositiveButton("SHOW ON MAP"){_,_->
                        followUser=false
                        map.controller.setZoom(maxOf(15.0,g.minimumZoom).coerceAtMost(map.maxZoomLevel))
                        map.controller.setCenter(GeoPoint(o.latitude,o.longitude))
                        handler.post{showObjective(o)}
                    }.setNegativeButton("BACK"){_,_->showCloudDestinations(title,goals)}.show()
            }.setNegativeButton("CLOSE",null).show()
    }

    private fun showDataMenu() {
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(12),dp(12),dp(12));background=tacticalPanel()
        }
        panel.addView(label("▣ DATA / SOURCES & BACKUP",14,sand))
        fun option(name:String,fn:()->Unit) {panel.addView(action(name).apply {setOnClickListener {fn()}})}
        option("CHECK FOR UPDATES") {checkForUpdates()}
        if(BuildConfig.CLOUD_DEVELOPMENT)option(if(BuildConfig.PRIVATE_TEST)"EXPERIENCE PACKS / PRIVATE PREVIEW" else "EXPERIENCE PACKS / CLOUD") {showCloudCatalog()}
        option("REPORT A PROBLEM") {
            startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(
                "https://github.com/nemanjaz1343-crypto/TerraUnlocked/issues/new")))
        }
        option("PRIVACY / NETWORK DATA") {showPrivacyAndNetwork()}
        option("BACKGROUND GPS PERMISSION") {explainBackgroundGps()}
        option("GPS DIAGNOSTICS / EXPORT CSV") {
            terraDialog().setTitle("TERRA / GPS DIAGNOSTICS")
                .setMessage(GpsDiagnostics(this).summary()+"\n\nThe CSV includes precise locations and is saved only on your phone until you export it.")
                .setPositiveButton("EXPORT CSV") {_,_->
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type="text/csv"
                        putExtra(Intent.EXTRA_TITLE,"Terra-GPS-diagnostics.csv")
                    },91)
                }.setNegativeButton("CLOSE",null).show()
        }
        option("CLEAR GPS DIAGNOSTICS") {
            terraDialog().setTitle("CLEAR GPS DIAGNOSTICS?")
                .setMessage("Delete the local GPS diagnostic history? Your discovered map is not affected.")
                .setPositiveButton("CLEAR") {_,_->
                    GpsDiagnostics(this).clear()
                    status.text="GPS DIAGNOSTICS / CLEARED"
                }.setNegativeButton("CANCEL",null).show()
        }
        option("EXPORT BACKUP ZIP") {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type="application/zip"
                putExtra(Intent.EXTRA_TITLE,"TerraUnlocked-backup.zip")
            },85)
        }
        option("IMPORT BACKUP ZIP") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type="application/zip"
            },86)
        }
        option("IMPORT OFFLINE MAP") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, 81)
        }

        val scroll=android.widget.ScrollView(this).apply{
            isFillViewport=true
            addView(panel)
        }
        val window=PopupWindow(scroll,
            dp(305).coerceAtMost(resources.displayMetrics.widthPixels-dp(20)),
            dp(430).coerceAtMost(
                (resources.displayMetrics.heightPixels-dp(130)).coerceAtLeast(dp(240))),
            true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        }
        window.showAtLocation(map,Gravity.CENTER,0,0)
    }
    private fun maybeRecoverPaths() {
        val now=System.currentTimeMillis()
        if(!getSharedPreferences("terra_privacy_v1",Context.MODE_PRIVATE).getBoolean("auto_recovery",false))return
        if(recoveryRunning || offline || records.size<3 ||
            records.size<lastRecoveryPointCount+10)return
        if(now-lastRecoveryScan<480000L)return
        lastRecoveryScan=now
        lastRecoveryPointCount=records.size
        scanSmartPaths(silent=true)
    }
    private fun scanSmartPaths(silent:Boolean=false) {
        if(recoveryRunning)return
        if(offline){if(!silent)status.text="OFFLINE / ONLINE RECOVERY DISABLED";return}
        recoveryRunning=true
        if(!silent)status.text="SMART PATH / SCANNING OSM..."
        val snapshot=records.toList()
        val center=map.mapCenter
        Thread {
            val outcome=runCatching {SmartPathRecovery.scan(snapshot,center.latitude,center.longitude)}
            runOnUiThread {
                recoveryRunning=false
                if(outcome.isFailure) {
                    if(!silent)status.text="SMART PATH / OSM UNAVAILABLE"
                } else {
                    inferredPaths=outcome.getOrDefault(emptyList())
                    if(!silent)status.text="SMART PATH / "+inferredPaths.size+" INFERRED GAPS"
                    refresh()
                }
            }
        }.start()
    }
    private fun applyExpeditionStyle(button:Button,selected:Boolean=false) {
        button.setTextColor(if(selected)ExpeditionThemes.current.light else sand)
        button.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL))
        button.background=KitChrome.capsule(ExpeditionThemes.current,selected,dp(KitChrome.ACTION_RADIUS_DP).toFloat())
    }

    private fun showLayers(anchor: View) {
        if(layersPopup?.isShowing==true){layersPopup?.dismiss();return}
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=tacticalPanel()
            clipToOutline=true
            setPadding(dp(11),dp(10),dp(11),dp(10))
        }
        panel.addView(label("SETTINGS",19,sand).apply {
            gravity=Gravity.CENTER
            setTypeface(Typeface.SERIF,Typeface.BOLD)
            letterSpacing=.11f
        },LinearLayout.LayoutParams(-1,dp(30)))
        panel.addView(label("TOOLS & DISPLAY",10,sage).apply {
            gravity=Gravity.CENTER
        },LinearLayout.LayoutParams(-1,dp(20)))
        val tabBar=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
        panel.addView(tabBar,LinearLayout.LayoutParams(-1,dp(40)))
        // Quick updater stays visible in FIELD, DISPLAY and DATA tabs.
        // Route Play builds exclusively through Google Play; standalone builds retain GitHub updates.
        panel.addView(action("↻  CHECK FOR UPDATES").apply {
            applyExpeditionStyle(this,true)
            textSize=11f
            setOnClickListener {
                layersPopup?.dismiss()
                checkForUpdates()
            }
        },LinearLayout.LayoutParams(-1,dp(44)).apply {
            setMargins(dp(2),dp(6),dp(2),dp(6))
        })
        val optionGrid=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        panel.addView(optionGrid,LinearLayout.LayoutParams(-1,-2))
        val tabs=listOf("FIELD","DISPLAY","DATA")
        val tabButtons=mutableListOf<Button>()
        var selectedTab="FIELD"
        fun render(tab:String) {
            selectedTab=tab
            tabButtons.forEachIndexed {i,button->applyExpeditionStyle(button,tabs[i]==tab)}
            optionGrid.removeAllViews()
            val operations:List<Pair<String,()->Unit>> = when(tab) {
                "FIELD"->listOf(
                    "PROFILE / EDIT" to {showDiscoveryProfile()},
                    (if(discoveryProfile.enabled)"PROFILE ON / SHOW ALL" else "PROFILE OFF / ENABLE") to {
                        setProfileEnabled(!discoveryProfile.enabled)
                    },
                    "⌁  RECOVER GPS" to {
                        terraDialog().setTitle("ONLINE GPS RECOVERY")
                            .setMessage("Recovery requests nearby road geometry from OpenStreetMap Overpass using the visible map region. Your recorded track and timestamps are processed locally; inferred paths never count as verified exploration.")
                            .setPositiveButton("CONTINUE"){_,_->scanSmartPaths()}
                            .setNegativeButton("CANCEL",null).show()
                    },
                    "×  CLEAR PREVIEW" to {inferredPaths=emptyList();refresh()},
                    "◈  STATISTICS" to {showExplorationStats()},
                    "◷  TIME MACHINE" to {showTimeMachine()}
                )
                "DISPLAY"->listOf(
                    "MODE  "+MapEnvironmentChoice.title(environmentChoice()).substringBefore(" /") to {chooseEnvironment {render(tab)}},
                    "MAP DETAIL  ${renderDetailChoice()?.title ?: "AUTO"}" to {chooseRenderDetail {render(tab)}},
                    "LIT WINDOWS  ${if(litWindows()) "ON" else "OFF"}" to {
                        getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                            .edit().putBoolean(NightLighting.WINDOWS,!litWindows()).apply()
                        applyRenderDetail();render(tab)
                    },
                    "MAP LABELS  ${basemapLabels.title}" to {chooseBasemapLabels {render(tab)}},
                    "MAP ANGLE  ${if(tiltedMap)"3D" else "2D"}" to {toggleMapPitch()},
                    "FOCUS MODE" to {toggleAtmosphereOption("focus_mode")},
                    "FOG  ${if(fogEnabled) "ON" else "OFF"}" to {
                        fogEnabled=!fogEnabled;fogOverlay.fogVisible=fogEnabled;refresh()
                    },
                    "MARKERS  ${if(fogOverlay.showCheckpoints) "ON" else "OFF"}" to {
                        fogOverlay.showCheckpoints=!fogOverlay.showCheckpoints;refresh()
                    },
                    "BACKTRACK  ${if(fogOverlay.backtrack) "ON" else "OFF"}" to {
                        fogOverlay.backtrack=!fogOverlay.backtrack;refresh()
                    },
                    "ROUTE  ${if(fogOverlay.showRoute) "ON" else "OFF"}" to {
                        fogOverlay.showRoute=!fogOverlay.showRoute
                        getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                            .edit().putBoolean("route_enabled",fogOverlay.showRoute).apply()
                        refresh()
                    }
                )
                else->listOf(
                    "OFFLINE  ${if(offline) "ON" else "OFF"}" to {
                        offline=!offline
                        TerraNetwork.offline=offline
                        getSharedPreferences("terra_privacy_v1",Context.MODE_PRIVATE)
                            .edit().putBoolean("offline",offline).apply()
                        map.setUseDataConnection(!offline)
                        if(!offline){scheduleGlobalObjectiveRefresh(0L);scheduleEventRefresh(0L);loadDubaiTemperature();syncCloudCatalog()}
                        updateVectorBasemap()
                        status.text=if(offline)"OFFLINE / LIMITED MAP DATA"
                            else "ONLINE / MAP TILES ENABLED"
                    },
                    "OFFLINE MAP INFO" to {preloadOfflineArea()},
                    "BACKUP / DATA" to {showDataMenu()},
                    "Map sources" to {showMapCredits()},
                    "RESET EXPLORATION" to {confirmExplorationReset()}
                )
            }
            operations.chunked(2).forEach {items->
                val row=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
                items.forEach {(name,callback)->
                    val button=action(name).apply {
                        applyExpeditionStyle(this)
                        textSize=10f
                        if(name=="RESET EXPLORATION")setTextColor(Color.rgb(234,146,120))
                        setOnClickListener {
                            callback()
                            if(tab=="DISPLAY" || (tab=="DATA" && name.startsWith("OFFLINE"))) {
                                render(tab)
                            } else {
                                layersPopup?.dismiss()
                            }
                        }
                    }
                    val params=LinearLayout.LayoutParams(0,dp(49),1f).apply {
                        setMargins(dp(2),dp(3),dp(2),dp(3))
                    }
                    row.addView(button,params)
                }
                if(items.size==1)row.addView(View(this),LinearLayout.LayoutParams(0,dp(49),1f))
                optionGrid.addView(row)
            }
            if(tab=="DISPLAY") {
                val displayPrefs=getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                optionGrid.addView(android.widget.Switch(this).apply {
                    text="Atmospheric 3D mist (experimental)"
                    setTextColor(sand)
                    minimumHeight=dp(48)
                    isChecked=fogOverlay.atmosphericMist
                    setOnCheckedChangeListener {_,enabled->
                        fogOverlay.atmosphericMist=enabled
                        displayPrefs.edit().putBoolean("atmospheric_mist",enabled).apply()
                        refresh()
                    }
                },LinearLayout.LayoutParams(-1,-2))
                optionGrid.addView(label("Soft height-layered mist in tilted view. Classic fog remains in 2D.",11,sage))
                val interfaceLabel=label("Interface transparency · $interfaceTransparency%",12,sand)
                optionGrid.addView(interfaceLabel)
                optionGrid.addView(SeekBar(this).apply {
                    max=75
                    progress=interfaceTransparency
                    contentDescription="Interface transparency"
                    setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) {
                            if(!fromUser)return
                            interfaceTransparency=value
                            interfaceLabel.text="Interface transparency · $value%"
                            updateMapChrome()
                            displayPrefs.edit().putInt("interface_transparency",value).apply()
                        }
                        override fun onStartTrackingTouch(bar:SeekBar?) {}
                        override fun onStopTrackingTouch(bar:SeekBar?) {}
                    })
                },LinearLayout.LayoutParams(-1,dp(48)))
                val strengthLabel=label("",12,sand)
                fun showStrength(value:Int) {
                    strengthLabel.text="FOG INTENSITY  "+String.format(java.util.Locale.US,"%.2f",value/100.0)
                }
                showStrength(fogOverlay.opacity)
                optionGrid.addView(strengthLabel)
                optionGrid.addView(SeekBar(this).apply {
                    max=MistPolicy.MAX
                    progress=fogOverlay.opacity
                    contentDescription="Fog intensity"
                    progressTintList=android.content.res.ColorStateList.valueOf(ExpeditionThemes.current.accent)
                    thumbTintList=progressTintList
                    setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) {
                            if(!fromUser)return
                            fogOverlay.opacity=value
                            showStrength(value)
                            getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                                .edit().putInt("fog_strength",value).apply()
                            map.invalidate()
                        }
                        override fun onStartTrackingTouch(bar:SeekBar?) {}
                        override fun onStopTrackingTouch(bar:SeekBar?) {}
                    })
                },LinearLayout.LayoutParams(-1,dp(48)))
                val iconLabel=label("ICON TRANSPARENCY / "+(100-MapMarkerPolicy.iconOpacity)+"%",12,sand)
                optionGrid.addView(iconLabel)
                optionGrid.addView(android.widget.SeekBar(this).apply{
                    max=90
                    progress=100-MapMarkerPolicy.iconOpacity
                    setOnSeekBarChangeListener(object:android.widget.SeekBar.OnSeekBarChangeListener{
                        override fun onProgressChanged(bar:android.widget.SeekBar?,value:Int,fromUser:Boolean){
                            MapMarkerPolicy.iconOpacity=100-value
                            iconLabel.text="ICON TRANSPARENCY / "+value+"%"
                            if(fromUser)refresh()
                        }
                        override fun onStartTrackingTouch(bar:android.widget.SeekBar?){}
                        override fun onStopTrackingTouch(bar:android.widget.SeekBar?){
                            getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                                .edit().putInt("icon_opacity",MapMarkerPolicy.iconOpacity).apply()
                        }
                    })
                },LinearLayout.LayoutParams(-1,dp(42)))
                val buildingLabel=label("BUILDING TRANSPARENCY / "+buildingTransparency+"%",12,sand)
                optionGrid.addView(buildingLabel)
                optionGrid.addView(SeekBar(this).apply {
                    max=100
                    progress=buildingTransparency
                    contentDescription="Building transparency"
                    progressTintList=android.content.res.ColorStateList.valueOf(ExpeditionThemes.current.accent)
                    thumbTintList=progressTintList
                    setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) {
                            if(!fromUser)return
                            buildingTransparency=value
                            buildingLabel.text="BUILDING TRANSPARENCY / "+value+"%"
                            vectorBasemap?.setBuildingTransparency(value)
                            getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                                .edit().putInt("building_transparency",value).apply()
                        }
                        override fun onStartTrackingTouch(bar:SeekBar?) {}
                        override fun onStopTrackingTouch(bar:SeekBar?) {}
                    })
                },LinearLayout.LayoutParams(-1,dp(48)))
                if(BuildConfig.LOCAL_TEST)optionGrid.addView(label(vectorBasemap?.frameReport() ?: "",11,sage))
                val scaleLabel=label("ICON SCALE /"+MapMarkerPolicy.iconScale+"%",12,sand)
                optionGrid.addView(scaleLabel)
                optionGrid.addView(android.widget.SeekBar(this).apply {
                    max=100
                    progress=MapMarkerPolicy.iconScale-50
                    setOnSeekBarChangeListener(object:android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar:android.widget.SeekBar?,value:Int,fromUser:Boolean) {
                            MapMarkerPolicy.iconScale=value+50
                            scaleLabel.text="ICON SCALE / "+MapMarkerPolicy.iconScale+"%"
                            map.invalidate()
                        }
                        override fun onStartTrackingTouch(bar:android.widget.SeekBar?){}
                        override fun onStopTrackingTouch(bar:android.widget.SeekBar?){
                            getSharedPreferences("terra_display_options_v1",Context.MODE_PRIVATE)
                                .edit().putInt("icon_scale",MapMarkerPolicy.iconScale).apply()
                        }
                    })
                },LinearLayout.LayoutParams(-1,dp(42)))
            }
        }
        tabs.forEach {tab->
            val button=action(tab).apply{
                textSize=10f
                setOnClickListener {render(tab)}
            }
            tabButtons.add(button)
            tabBar.addView(button,LinearLayout.LayoutParams(0,dp(35),1f).apply{
                setMargins(dp(2),dp(1),dp(2),dp(1))
            })
        }
        render("FIELD")
        panel.addView(label("TAP OUTSIDE TO CLOSE",9,sage).apply{
            gravity=Gravity.CENTER
        },LinearLayout.LayoutParams(-1,dp(21)))
        val viewport=android.widget.ScrollView(this).apply {
            isFillViewport=false
            addView(panel)
        }
        val width=dp(312).coerceAtMost(resources.displayMetrics.widthPixels-dp(22))
        layersPopup=PopupWindow(viewport,width,-2,true).apply {
            isOutsideTouchable=true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation=dp(8).toFloat()
            setOnDismissListener {
                if(expeditionBottom?.selected==6)expeditionBottom?.selected=-1
            }
            expeditionBottom?.selected=6
            showAtLocation(map,Gravity.END or Gravity.BOTTOM,dp(9),dp(66))
        }
    }
    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        if(recoveryMode) {
            // Pending captures wait, untouched, until the data is recovered.
            recoveryState?.let{outState.putAll(it)}
            return
        }
        attachmentPoint?.let {
            outState.putDouble("field_photo_lat",it.latitude)
            outState.putDouble("field_photo_lon",it.longitude)
        }
        if(attachmentNoteTime!=null)outState.putLong("attachment_note_time",attachmentNoteTime!!)
        outState.putString("objective_media_target",objectiveMediaTarget)
        outState.putString("objective_photo_target",objectivePhotoTargetId)
        outState.putString("objective_photo_permission",objectivePhotoPermissionId)
        cameraUri?.let {outState.putString("objective_camera_uri",it.toString())}
        snapCameraUri?.let{outState.putString("snap_camera_uri",it.toString())}
        outState.putString("snap_capture_kind",snapCaptureKind)
        snapPhotoFix?.let{fix->
            outState.putDouble("snap_fix_lat",fix.latitude)
            outState.putDouble("snap_fix_lon",fix.longitude)
            outState.putFloat("snap_fix_accuracy",fix.accuracy)
            outState.putLong("snap_fix_time",fix.time)
        }
        snapDraft?.let{
            outState.putString("snap_draft_filename",it.filename)
            outState.putString("snap_draft_kind",it.kind)
            outState.putString("snap_draft_title",it.title)
        }
    }

    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==REQUEST_RECOVERY_FILE) {
            saveRecoveryFile(if(resultCode==RESULT_OK)data?.data else null)
            return
        }
        if(recoveryMode)return

        if(requestCode==94) {
            val uri=data?.data
            if(resultCode==RESULT_OK && uri!=null && objectiveMediaTarget!=null) {
                val mime=contentResolver.getType(uri).orEmpty().lowercase(java.util.Locale.US)
                val spec=when(mime) {
                    "image/jpeg"->"PHOTO" to ".jpg"
                    "image/png"->"PHOTO" to ".png"
                    "image/webp"->"PHOTO" to ".webp"
                    "video/mp4"->"VIDEO" to ".mp4"
                    "audio/mp4","audio/m4a","audio/x-m4a"->"VOICE" to ".m4a"
                    else->null
                }
                if(spec==null)status.text="MEDIA FORMAT NOT SUPPORTED"
                else {
                    val file=File(filesDir,"snap_"+System.currentTimeMillis()+spec.second)
                    runCatching {
                        contentResolver.openInputStream(uri)?.use{input->
                            file.outputStream().use{output->
                                val buffer=ByteArray(8192);var total=0L
                                while(true) {
                                    val n=input.read(buffer);if(n<0)break
                                    total+=n;require(total<=24_000_000L){"File too large"}
                                    output.write(buffer,0,n)
                                }
                            }
                        } ?: error("Cannot open attachment")
                        require(file.length()>0L)
                        snapDraft=SnapDraft(file.name,spec.first,"Attached media")
                        persistSnapDraft()
                        if(!saveObjectiveMediaDraft())status.text="MEDIA KEPT AS DRAFT / TAP SNAP TO PLACE"
                    }.onFailure {
                        file.delete();snapDraft=null;persistSnapDraft()
                        status.text="MEDIA SAVE FAILED / MAX 24 MB"
                    }
                }
            }
            objectiveMediaTarget=null
            return
        }
        if(requestCode==92 || requestCode==93) {
            finishSnapCamera(requestCode,resultCode,data)
            return
        }
        if(requestCode==87 || requestCode==REQUEST_PLACE_PHOTO) {
            val id=objectivePhotoTargetId
            val uri=if(requestCode==REQUEST_PLACE_PHOTO)data?.data else cameraUri
            // A picture from the gallery only replaces a photo; it never marks a place as visited.
            if(resultCode==RESULT_OK && id!=null && uri!=null && (requestCode==87 || objectiveStore.completed(id))) {
                val objective=knownObjectives()
                    .firstOrNull{it.id==id}
                if(objective!=null) {
                    val wasCompleted=objectiveStore.completed(id)
                    val file=File(filesDir,ObjectivePhotoPolicy.filename(id,System.currentTimeMillis()))
                    runCatching {
                        contentResolver.openInputStream(uri)?.use {input->
                            file.outputStream().use {output->input.copyTo(output)}
                        } ?: error("Cannot read camera image")
                        require(file.length()>0L) {"Empty camera image"}
                        val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                        android.graphics.BitmapFactory.decodeFile(file.absolutePath,bounds)
                        require(bounds.outWidth>0 && bounds.outHeight>0) {"Invalid camera image"}
                        notes.clear();notes.addAll(fieldNotes.load())
                        val idx=ObjectivePhotoPolicy.noteIndex(objective,notes,objectiveNameUnique(objective))
                        if(idx>=0) {
                            notes[idx]=notes[idx].copy(attachments=notes[idx].attachments+file.name)
                        } else {
                            notes.add(FieldNote(objective.latitude,objective.longitude,
                                objective.name,"CHECKPOINT",objective.brief,
                                System.currentTimeMillis(),"⚑",listOf(file.name)))
                        }
                        // Completion is still gated by fresh GPS + a newly
                        // captured, successfully saved photo for EACH stop.
                        fieldNotes.save(notes)
                        objectiveStore.complete(id)
                        // A completed place stays on the map and in backups.
                        runCatching{globalObjectiveStore.remember(objective)}
                        if(wasCompleted) {
                            status.text=terms.single+" / PHOTO UPDATED / COMPLETION KEPT"
                        } else if(journeyStore.enabled && id in journeyStore.ids()) {
                            val next=journeyStore.ids().firstOrNull{it in validObjectiveIds() && !objectiveStore.completed(it)}
                            objectiveStore.active=next
                            val (done,total)=journeyStore.progress{objectiveStore.completed(it)}
                            status.text=if(next==null)
                                terms.journey+" COMPLETE / "+done+"/"+total+" STOPS"
                            else terms.single+" COMPLETE / "+terms.journey+
                                " "+done+"/"+total+" / NEXT READY"
                        } else status.text=terms.single+" COMPLETED / GPS + PHOTO VERIFIED"
                    }.onSuccess {
                        // UI failure must never delete a successfully stored image.
                        runCatching {
                            refresh();showObjectiveDetails(objective)
                            if(!wasCompleted && journeyStore.guided && id in journeyStore.ids())
                                afterPlaceCard={dismissMapSelection();showExpeditionUnderWay()}
                            if(!wasCompleted)showPlaceCard(objective,reveal=true)
                        }
                    }.onFailure {
                        file.delete()
                        notes.clear();notes.addAll(fieldNotes.load())
                        status.text=if(wasCompleted)"PHOTO UPDATE FAILED / COMPLETION KEPT" else terms.single+" NOT COMPLETED / PHOTO SAVE FAILED"
                    }
                } else status.text=terms.single+" NOT COMPLETED / DESTINATION NOT FOUND"
            } else status.text=if(id!=null && objectiveStore.completed(id))
                "PHOTO UPDATE CANCELLED / COMPLETION KEPT" else terms.single+" NOT COMPLETED / PHOTO CANCELLED"
            if(requestCode==87) {
                uri?.let {runCatching{contentResolver.delete(it,null,null)}}
                cameraUri=null
            }
            objectivePhotoTargetId=null
            return
        }

        if(requestCode==88) {
            val uri=cameraUri
            val point=attachmentPoint
            if(resultCode==RESULT_OK && uri!=null && point!=null) {
                val file=File(filesDir,"field_photo_"+System.currentTimeMillis()+".jpg")
                runCatching {
                    contentResolver.openInputStream(uri)?.use {source->
                        file.outputStream().use{destination->source.copyTo(destination)}
                    } ?: error("Photo unavailable")
                    require(file.length()>0L){"Empty photo"}
                    val newPhoto=FieldNote(point.latitude,point.longitude,"Field photo",
                        "PHOTO",file.name,System.currentTimeMillis(),"▣")
                    notes.add(newPhoto)
                    fieldNotes.save(notes)
                    status.text="PHOTO SAVED / THUMBNAIL READY"
                    refresh()
                    handler.post{if(!isFinishing && !isDestroyed)showExisting(newPhoto)}
                }.onFailure {
                    file.delete()
                    status.text="PHOTO / SAVE FAILED"
                }
            } else status.text="PHOTO / CANCELLED"
            uri?.let{runCatching{contentResolver.delete(it,null,null)}}
            cameraUri=null
            attachmentPoint=null
            return
        }
        if(requestCode==91) {
            val uri=data?.data
            if(resultCode==RESULT_OK && uri!=null) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use{GpsDiagnostics(this).exportTo(it)}
                        ?: error("Cannot write diagnostics")
                    status.text="GPS DIAGNOSTICS / CSV EXPORTED"
                }.onFailure {status.text="GPS DIAGNOSTICS / EXPORT FAILED"}
            }
            return
        }
        if(requestCode==85 || requestCode==86) {
            val uri=data?.data
            if(resultCode==RESULT_OK && uri!=null) {
                if(requestCode==85) {
                    status.text="BACKUP / EXPORTING IN BACKGROUND"
                    Thread {
                        val result=runCatching {
                            val archive=TerraArchive(this)
                            val written=contentResolver.openOutputStream(uri)?.use{
                                archive.exportTo(it)
                            }?:error("Cannot write backup")
                            // Read the finished file back: every byte, CRC and count.
                            val stored=contentResolver.openInputStream(uri)?.use{
                                archive.preview(it)
                            }?:error("Cannot reopen backup")
                            check(stored.sameContents(written)) {"Backup contents do not match"}
                            written
                        }
                        runOnUiThread {
                            if(!isFinishing && !isDestroyed)reportExport(result)
                        }
                    }.start()
                } else {
                    // Never import while GPS can modify the same preferences.
                    if(tracking || TrackingService.running) {
                        terraDialog()
                            .setTitle("STOP TRACKING BEFORE RESTORE")
                            .setMessage("Stop TRACK, then choose your backup again. "+
                                "This prevents new GPS fixes mixing with restored data.")
                            .setPositiveButton("OK",null).show()
                        return
                    }
                    status.text="BACKUP / CHECKING ARCHIVE"
                    Thread {
                        val inspect=runCatching {
                            contentResolver.openInputStream(uri)?.use{
                                TerraArchive(this).preview(it)
                            }?:error("Cannot open backup")
                        }
                        runOnUiThread {
                            if(isFinishing || isDestroyed)return@runOnUiThread
                            inspect.onFailure {
                                status.text="BACKUP / INVALID FILE"
                                terraDialog()
                                    .setTitle("BACKUP NOT VALID")
                                    .setMessage("Could not validate that ZIP. "+
                                        "Nothing was changed. "+(it.message?:""))
                                    .setPositiveButton("OK",null).show()
                            }
                            inspect.onSuccess {summary->
                                terraDialog()
                                    .setTitle("REPLACE TERRA DATA?")
                                    .setMessage("Selected archive contains:\n"+
                                        summary.describe()+"\n\n"+
                                        "Restoring replaces your current map, "+
                                        "Saved places, expeditions and check-ins. "+
                                        "A recovery snapshot will be staged first. "+
                                        "Export a separate backup before continuing.")
                                    .setNegativeButton("CANCEL",null)
                                    .setPositiveButton("REPLACE DATA"){_,_->
                                        if(tracking || TrackingService.running) {
                                            status.text="BACKUP / STOP TRACK FIRST"
                                        } else {
                                            status.text="BACKUP / RESTORING / DO NOT EXIT"
                                            restoreProgressDialog?.dismiss()
                                            restoreProgressDialog=terraDialog()
                                                .setTitle("RESTORING TERRA PROFILE")
                                                .setMessage("Your data is being restored and verified. "+
                                                    "Map tools are temporarily unavailable.")
                                                .setCancelable(false).create().also{it.show()}
                                            Thread {
                                                val restored=runCatching {
                                                    contentResolver.openInputStream(uri)?.use{
                                                        TerraArchive(this).importFrom(it)
                                                    }?:error("Cannot read backup")
                                                }
                                                runOnUiThread {
                                                    restoreProgressDialog?.dismiss()
                                                    restoreProgressDialog=null
                                                    if(isFinishing || isDestroyed)return@runOnUiThread
                                                    if(restored.isSuccess) {
                                                        // A profile restore also changes cached
                                                        // world objectives, Journey, themes and
                                                        // mission progress. Recreate the Activity
                                                        // instead of keeping stale in-memory stores
                                                        // and overlays from the previous profile.
                                                        android.widget.Toast.makeText(this,
                                                            "Backup restored — reloading map",
                                                            android.widget.Toast.LENGTH_SHORT).show()
                                                        recreate()
                                                    } else if(TerraArchive.restorePending(this)) {
                                                        // Same recovery screen as after a restart.
                                                        android.widget.Toast.makeText(this,
                                                            "Restore failed — recovering your previous data",
                                                            android.widget.Toast.LENGTH_LONG).show()
                                                        recreate()
                                                    } else {
                                                        status.text="BACKUP / ORIGINAL DATA RESTORED"
                                                        terraDialog()
                                                            .setTitle("RESTORE FAILED — ORIGINAL DATA PRESERVED")
                                                            .setMessage("The archive could not be imported. "+
                                                                (restored.exceptionOrNull()?.message
                                                                    ?.let{"$it. "} ?: "")+
                                                                "Your previous profile was restored.")
                                                            .setPositiveButton("OK",null).show()
                                                    }
                                                }
                                            }.start()
                                        }
                                    }.show()
                            }
                        }
                    }.start()
                }
            }
            return
        }
        if(requestCode==83 || requestCode==84) {
            val id=attachmentNoteTime
            val uri=if(requestCode==84) cameraUri else data?.data
            if(resultCode==RESULT_OK && id!=null && uri!=null) {
                runCatching {
                    val file=File(filesDir,"marker_"+id+"_"+System.currentTimeMillis()+".jpg")
                    contentResolver.openInputStream(uri)?.use { input->
                        file.outputStream().use { output->input.copyTo(output) }
                    } ?: error("Cannot read photo")
                    val idx=notes.indexOfFirst {it.time==id}
                    if(idx>=0) {
                        notes[idx]=notes[idx].copy(attachments=notes[idx].attachments+file.name)
                        fieldNotes.save(notes);refresh()
                        status.text="PHOTO ATTACHED / THUMBNAIL READY"
                        val updated=notes[idx]
                        handler.post {if(!isFinishing && !isDestroyed)showExisting(updated)}
                    } else file.delete()
                }.onFailure {status.text="PHOTO SAVE FAILED"}
            }
            if(requestCode==84) {
                cameraUri?.let {contentResolver.delete(it,null,null)}
                cameraUri=null
            }
            attachmentNoteTime=null
            return
        }
        if(requestCode==82 && resultCode==RESULT_OK) {
            val point=attachmentPoint
            val uri=data?.data
            if(point!=null && uri!=null) {
                try {
                    val file=File(filesDir,"photo_"+System.currentTimeMillis()+".jpg")
                    contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Cannot open image")
                    val newPhoto=FieldNote(point.latitude,point.longitude,"Photo",
                        "PHOTO",file.name,System.currentTimeMillis(),"▣")
                    notes.add(newPhoto)
                    fieldNotes.save(notes)
                    status.text="PHOTO ATTACHED / THUMBNAIL READY"
                    refresh()
                    handler.post{if(!isFinishing && !isDestroyed)showExisting(newPhoto)}
                } catch(e:Exception) {status.text="PHOTO IMPORT FAILED"}
            }
            attachmentPoint=null
            return
        }
        if(requestCode!=81 || resultCode!=RESULT_OK) return
        val uri = data?.data ?: return
        val filename = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "offline.mbtiles"
        val extension = filename.substringAfterLast('.', "").lowercase()
        if(extension !in setOf("mbtiles","sqlite","zip","gemf")) {
            status.text = "UNSUPPORTED ARCHIVE / USE MBTILES, SQLITE, ZIP OR GEMF"
            return
        }
        try {
            val dir = Configuration.getInstance().osmdroidBasePath
            dir.mkdirs()
            val dest = File(dir,"terra_import_${System.currentTimeMillis()}.$extension")
            contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Cannot read selected file" }
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            status.text = "OFFLINE MAP IMPORTED / RESTART APP TO LOAD"
        } catch(e:Exception) {
            status.text = "MAP IMPORT FAILED / ${e.javaClass.simpleName}"
        }
    }
    private fun updateHeadingLockUi() {
        headingButton?.apply {
            if(ExpeditionThemes.current.id=="VICE_CITY") {
                val mode=mapRotationMode
                setImageDrawable(object:android.graphics.drawable.Drawable(){
                    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
                    override fun draw(canvas:Canvas){
                        val x=bounds.exactCenterX();val y=bounds.exactCenterY()
                        val r=minOf(bounds.width(),bounds.height())*.43f
                        ink.color=if(mode==MapRotationMode.FREE)ExpeditionThemes.current.accent else ExpeditionThemes.current.secondary
                        ink.style=Paint.Style.STROKE;ink.strokeWidth=r*.065f
                        canvas.drawCircle(x,y,r,ink)
                        val arrow=android.graphics.Path().apply{
                            moveTo(x,y-r*.68f);lineTo(x-r*.35f,y+r*.45f)
                            lineTo(x,y+r*.18f);lineTo(x+r*.35f,y+r*.45f);close()
                        }
                        canvas.drawPath(arrow,ink)
                    }
                    override fun setAlpha(alpha:Int){ink.alpha=alpha}
                    override fun setColorFilter(filter:android.graphics.ColorFilter?){ink.colorFilter=filter}
                    override fun getOpacity()=android.graphics.PixelFormat.TRANSLUCENT
                    override fun getIntrinsicWidth()=48
                    override fun getIntrinsicHeight()=48
                })
            } else setImageResource(rotationIconResource(mapRotationMode))
            contentDescription=when(mapRotationMode) {
                MapRotationMode.NORTH -> "North up. Tap for next rotation mode."
                MapRotationMode.COMPASS -> "Compass follow. Tap for free rotation."
                MapRotationMode.FREE -> "Free rotation. Twist with two fingers. Tap for north up."
            }
        }
        expeditionHeader?.rotationMode=mapRotationMode
    }

    private fun applyMapAngle(angle:Float) {
        map.setMapOrientation(MapHeadingPolicy.normalize(angle),false)
        // false suppresses BOTH layout and invalidation in osmdroid 6.1.20.
        // Invalidate explicitly; a sensor tick must never request layout.
        updateMiniCompass()
        map.postInvalidateOnAnimation()
    }

    private fun toggleHeadingLock() {
        if(MapTouchPolicy.drawsWithRawTouch(mode)) {
            status.text="FINISH DRAWING / SWITCH TO VIEW TO CHANGE ROTATION"
            return
        }
        mapRotationMode=mapRotationMode.next(compassEnabled)
        lastHeadingRotationAt=0L
        getSharedPreferences("terra_map_orientation_v1",Context.MODE_PRIVATE)
            .edit().putString("rotation_mode",mapRotationMode.name)
            .putBoolean("heading_up",headingUp).apply()
        when(mapRotationMode) {
            MapRotationMode.NORTH -> {
                applyMapAngle(0f)
                status.text="NORTH-UP / FIXED COMPASS"
            }
            MapRotationMode.COMPASS -> {
                followUser=true
                if(::followButton.isInitialized)followButton.text="LOCATE ●"
                if(!MapTouchPolicy.drawsWithRawTouch(mode)) {
                    fogOverlay.currentPosition?.let{map.controller.setCenter(it)}
                    latestTrueHeading?.let{applyMapAngle(MapHeadingPolicy.headingUpOrientation(it))}
                }
                filteredHeading=latestTrueHeading
                status.text="COMPASS FOLLOW / MAP FOLLOWS YOUR DIRECTION"
            }
            MapRotationMode.FREE -> {
                followUser=false
                if(::followButton.isInitialized)followButton.text="LOCATE ○"
                status.text="FREE ROTATION / TWIST WITH TWO FINGERS"
            }
        }
        updateHeadingLockUi()
    }

    private fun trueHeading(magneticDegrees:Float,now:Long):Float {
        val position=fogOverlay.currentPosition
        if(position!=null && (now-lastDeclinationLookup>15L*60_000L ||
                lastDeclinationLookup==0L)) {
            trueNorthDeclination=android.hardware.GeomagneticField(
                position.latitude.toFloat(),position.longitude.toFloat(),0f,
                System.currentTimeMillis()).declination
            lastDeclinationLookup=now
        }
        return MapHeadingPolicy.normalize(magneticDegrees+trueNorthDeclination)
    }

    override fun onSensorChanged(event:SensorEvent) {
        if(event.sensor.type!=Sensor.TYPE_ROTATION_VECTOR)return
        SensorManager.getRotationMatrixFromVector(rotation,event.values)
        // Compass azimuth is in device coordinates. Remap it to screen-top
        // when Android rotates the UI, so left/right remain intuitive.
        val displayRotation=window.decorView.display?.rotation
            ?:android.view.Surface.ROTATION_0
        val adjusted=when(displayRotation) {
            android.view.Surface.ROTATION_90 ->
                SensorManager.remapCoordinateSystem(rotation,
                    SensorManager.AXIS_Y,SensorManager.AXIS_MINUS_X,correctedRotation)
            android.view.Surface.ROTATION_180 ->
                SensorManager.remapCoordinateSystem(rotation,
                    SensorManager.AXIS_MINUS_X,SensorManager.AXIS_MINUS_Y,correctedRotation)
            android.view.Surface.ROTATION_270 ->
                SensorManager.remapCoordinateSystem(rotation,
                    SensorManager.AXIS_MINUS_Y,SensorManager.AXIS_X,correctedRotation)
            else->false
        }
        SensorManager.getOrientation(if(adjusted)correctedRotation else rotation,orientation)
        val magnetic=MapHeadingPolicy.normalize(
            Math.toDegrees(orientation[0].toDouble()).toFloat())
        val now=android.os.SystemClock.uptimeMillis()
        val current=trueHeading(magnetic,now)
        latestTrueHeading=current
        val previous=filteredHeading
        val delta=if(lastHeadingSampleAt==0L)100L else now-lastHeadingSampleAt
        lastHeadingSampleAt=now
        val smooth=if(previous==null)current else
            MapHeadingPolicy.filteredSample(previous,current,delta)
        filteredHeading=smooth
        val degrees=smooth.toInt()
        val change=if(lastCompassHeading<0)360
            else kotlin.math.abs((degrees-lastCompassHeading+540)%360-180)
        // UI labels have their own slower cadence, never gate camera motion.
        if(lastCompassHeading<0 || (change>=1 && now-lastCompassPaintElapsed>=150L)) {
            lastCompassHeading=degrees
            lastCompassPaintElapsed=now
            updateMiniCompass()
            compassView.text="▲ N %03d°".format(degrees)
            expeditionHeader?.bearing=degrees
        }
        fogOverlay.northAzimuth=smooth
        if(headingUp && !MapTouchPolicy.drawsWithRawTouch(mode)) {
            val target=MapHeadingPolicy.headingUpOrientation(smooth)
            if(MapHeadingPolicy.shouldRender(map.mapOrientation,target,now-lastHeadingRotationAt)) {
                lastHeadingRotationAt=now
                applyMapAngle(target)
            }
        } else {
            // Update only the position arrow when necessary, not every sensor event.
            val old=lastPointerHeading
            if(fogOverlay.currentPosition!=null && (old==null ||
                (now-lastPointerRedrawAt>=150L &&
                 kotlin.math.abs(MapHeadingPolicy.shortestTurn(old,smooth))>=4f))) {
                lastPointerRedrawAt=now
                lastPointerHeading=smooth
                map.postInvalidateOnAnimation()
            }
        }
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int) {}
    private fun requestTrackingWithDisclosure() {
        val prefs=getSharedPreferences("terra_privacy_v1",Context.MODE_PRIVATE)
        fun proceed(){
            if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)
                startTracking()
            else requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),10)
        }
        if(prefs.getBoolean("tracking_disclosed_v1",false)){proceed();return}
        terraDialog().setTitle("TERRA / LOCATION & RECORDING")
            .setMessage("TERRA collects precise location to reveal your explored territory and record your journey, even when the app is closed or the screen is off while TRACK is enabled. Recorded GPS history is stored on your device. Online map and discovery services may receive the viewed region and network metadata. You can stop tracking at any time from the app or notification. Location is optional.")
            .setPositiveButton("CONTINUE"){_,_->
                prefs.edit().putBoolean("tracking_disclosed_v1",true).apply()
                proceed()
            }.setNegativeButton("NOT NOW",null).show()
    }

    private fun showPrivacyAndNetwork() {
        val prefs=getSharedPreferences("terra_privacy_v1",Context.MODE_PRIVATE)
        val auto=prefs.getBoolean("auto_recovery",false)
        terraDialog().setTitle("TERRA / PRIVACY & NETWORK")
            .setMessage("Your GPS history, journal and photos are stored on your device. Export only to a destination you trust. Online maps, place search, regional weather, optional events and updates use external services, which may receive your IP address, map region or search text. Settings > Data > Offline stops new TERRA HTTP requests and requests offline mode from map SDKs; in-flight requests and system location/network services may still operate. Full offline 3D maps are not yet available. Automatic GPS recovery is optional and requests road geometry for the visible map region." + if(BuildConfig.CLOUD_DEVELOPMENT) "\n\nCloud development downloads the catalog and selected pack using a publishable key; the host receives IP address and requested pack ID, not your GPS history or journal." else "")
            .setPositiveButton(if(auto)"DISABLE AUTO RECOVERY" else "ENABLE AUTO RECOVERY"){_,_->
                prefs.edit().putBoolean("auto_recovery",!auto).apply()
                status.text=if(auto)"AUTO RECOVERY / OFF" else "AUTO RECOVERY / ON"
            }.setNegativeButton("CLOSE",null).show()
    }

    private fun startTracking() {
        if(TerraArchive.importInProgress ||
            getSharedPreferences("terra_restore_transaction_v1",Context.MODE_PRIVATE)
                .getBoolean("in_progress",false)) {
            status.text="TRACK / WAIT FOR BACKUP RESTORE TO FINISH"
            return
        }
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)return
        try {
            startForegroundService(Intent(this,TrackingService::class.java).apply {
                action=TrackingService.ACTION_START
            })
        } catch(error:Exception) {
            tracking=false
            expeditionBottom?.trackingActive=false
            status.text="TRACK COULD NOT START / CHECK LOCATION PERMISSION"
            showLocationPermissionHelp()
            return
        }
        cancelLocate()
        tracking=true
        lastVerifiedGpsElapsed=android.os.SystemClock.elapsedRealtime()
        expeditionBottom?.trackingActive=true
        expeditionBottom?.gpsSearching=true
        val walk=getSharedPreferences("terra_tracking_state",Context.MODE_PRIVATE)
        // Continuing after an interruption is still the same walk.
        if(System.currentTimeMillis()-walk.getLong(WALK_START,0L)>12*60*60*1000L)
            walk.edit().putLong(WALK_START,System.currentTimeMillis()).apply()
        closeWalkCard()
        trackButton.text="STOP GPS"
        status.text="TRACKING ACTIVE / CONTINUOUS GPS"
        updateGuide()
        if(!backgroundGpsGranted() || !batteryExemptForTracking()) {
            val prefs=getSharedPreferences("terra_tracking_state",Context.MODE_PRIVATE)
            // The first walk starts without a wall of settings; the explanation comes with the next one.
            if(!guideActive && !prefs.getBoolean("continuous_tracking_explained",false)) {
                prefs.edit().putBoolean("continuous_tracking_explained",true).apply()
                handler.postDelayed({if(!isFinishing && !isDestroyed && mapResumed && tracking)explainBackgroundGps()},650L)
            }
        }
    }
    private fun stopTracking() {
        startService(Intent(this,TrackingService::class.java).apply {action=TrackingService.ACTION_STOP})
        tracking=false
        expeditionBottom?.trackingActive=false
        expeditionBottom?.gpsSearching=false
        trackButton.text="TRACK"
        status.text="TRACK STOPPED"
        finishWalk()
        updateGuide()
    }
    private val WALK_START="walk_start"
    private var walkCard:View?=null
    private var walkTrail:List<List<GeoPoint>> =emptyList()

    /** The end of a walk, also when it was stopped from the notification. */
    private fun finishWalk() {
        val prefs=getSharedPreferences("terra_tracking_state",Context.MODE_PRIVATE)
        val since=prefs.getLong(WALK_START,0L)
        if(since==0L)return
        prefs.edit().remove(WALK_START).apply()
        val fixes=records.toList();val drawn=segments.toList()
        val places=allObjectives().filter {objectiveVisible(it) && it.category!="SAVED"}
        Thread({
            val summary=runCatching {
                WalkSummary.of(fixes,drawn,since,places) {walk->
                    ExplorationStats.eligibleSteps(walk).sumOf {(a,b)->
                        GlobalObjectivePolicy.distanceMetres(a.latitude,a.longitude,b.latitude,b.longitude)
                    }
                }
            }.getOrNull()
            handler.post {
                if(summary!=null && summary.worthShowing && mapResumed && !tracking && !isFinishing && !isDestroyed)showWalk(summary)
            }
        },"terra-walk-summary").start()
    }

    private fun showWalk(walk:WalkSummary) {
        val points=walk.trail.flatten()
        if(points.isEmpty() || map.width==0 || map.height==0)return
        endGuide()
        dismissMapSelection()
        closeExpeditionCard()
        releaseCamera()
        closeWalkCard()
        followUser=false
        if(::followButton.isInitialized)followButton.text="LOCATE ○"
        walkTrail=walk.trail.map {part->
            part.filterIndexed {i,_->i==part.lastIndex || i%(points.size/400+1)==0}.map {GeoPoint(it.latitude,it.longitude)}
        }
        val north=points.maxOf {it.latitude};val south=points.minOf {it.latitude}
        val west=points.minOf {it.longitude};val east=points.maxOf {it.longitude}
        val scale=tilesScale()
        val zoom=(CameraJumpPolicy.zoomForBounds(west,north,east,south,(map.width/scale).toInt(),(map.height/scale).toInt())-.4)
            .coerceIn(9.0,16.4)
        // The card covers the lower part of the map: bring the walk into the part that stays free.
        val latitude=(north+south)/2
        val metres=map.height*.2*40075016.0*kotlin.math.cos(Math.toRadians(latitude))/(256*Math.pow(2.0,zoom)*scale)
        val down=Math.toRadians(VectorCameraPolicy.bearing(map.mapOrientation)+180)
        val centre=GeoPoint(latitude+metres*kotlin.math.cos(down)/111320,
            (west+east)/2+metres*kotlin.math.sin(down)/(111320*kotlin.math.cos(Math.toRadians(latitude)).coerceAtLeast(.01)))
        val middle=points[points.size/2]
        flyCamera(centre,zoom) {
            handler.postDelayed({
                if(!isFinishing && !isDestroyed && !tracking && walkTrail.isNotEmpty())
                    showWalkCard(walk,vectorBasemap?.districtNear(middle.latitude,middle.longitude))
            },500L)
        }
    }

    private fun showWalkCard(walk:WalkSummary,district:String?) {
        walkCard?.let {hologramHost.removeView(it)}
        val theme=ExpeditionThemes.current
        val warm=0xffffcf85.toInt()
        val card=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(16),dp(18),dp(16))
            background=KitChrome.panel(theme,dp(20).toFloat())
            isClickable=true
        }
        card.addView(label("WALK COMPLETE",12,theme.secondary).apply {letterSpacing=.12f;typeface=Typeface.DEFAULT_BOLD})
        card.addView(label(walk.title(district),22,theme.light).apply {
            typeface=Typeface.DEFAULT_BOLD;maxLines=2;setPadding(0,dp(4),0,dp(12))
        })
        val numbers=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL}
        fun number(value:String,unit:String,caption:String) {
            numbers.addView(LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                contentDescription="$value $unit $caption"
                addView(label(value,22,warm).apply {
                    typeface=Typeface.DEFAULT_BOLD
                    if(unit.isNotEmpty())text=android.text.SpannableString("$value $unit").apply {
                        setSpan(android.text.style.RelativeSizeSpan(.6f),value.length,length,0)
                    }
                })
                addView(label(caption,12,theme.muted))
            },LinearLayout.LayoutParams(0,-2,1f))
        }
        number(walk.areaValue,walk.areaUnit,"newly revealed")
        number(walk.distanceValue,walk.distanceUnit,"walked")
        number(walk.places.size.toString(),"",if(walk.places.size==1)"place found" else "places found")
        card.addView(numbers)
        if(walk.places.isNotEmpty())card.addView(label(walk.places.take(3).joinToString("  ·  ") {it.name}+
            (if(walk.places.size>3)"  ·  +${walk.places.size-3}" else ""),13,theme.light).apply {
            maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(0,dp(12),0,0)
        })
        val buttons=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;setPadding(0,dp(14),0,0)}
        buttons.addView(action("ADD PHOTO").apply {textSize=14f;setOnClickListener {closeWalkCard();showSnapOptions()}},
            LinearLayout.LayoutParams(0,dp(48),1f).apply {rightMargin=dp(10)})
        buttons.addView(action("KEEP EXPLORING").apply {
            textSize=14f;setTextColor(theme.dark);typeface=Typeface.DEFAULT_BOLD
            background=GradientDrawable().apply {cornerRadius=dp(KitChrome.ACTION_RADIUS_DP).toFloat();setColor(0xff4deeff.toInt())}
            setOnClickListener {closeWalkCard()}
        },LinearLayout.LayoutParams(0,dp(48),1f))
        card.addView(buttons)
        walkCard=card
        hologramHost.addView(card,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {setMargins(dp(12),0,dp(12),dp(14))})
        mapControlsToggle?.visibility=View.GONE
        card.alpha=0f;card.translationY=dp(24).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(260L).start()
        map.invalidate()
    }

    private fun closeWalkCard() {
        walkCard?.let {hologramHost.removeView(it)}
        walkCard=null
        mapControlsToggle?.visibility=View.VISIBLE
        if(walkTrail.isNotEmpty()) {walkTrail=emptyList();map.invalidate()}
    }

    private val walkInk=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
    }
    private fun drawWalk(canvas:Canvas,mapView:MapView) {
        if(walkTrail.isEmpty())return
        val path=android.graphics.Path()
        val at=Point()
        walkTrail.forEach {part->part.forEachIndexed {i,p->
            mapView.projection.toPixels(p,at)
            if(i==0)path.moveTo(at.x.toFloat(),at.y.toFloat()) else path.lineTo(at.x.toFloat(),at.y.toFloat())
        }}
        walkInk.color=0x38ffb85e;walkInk.strokeWidth=dp(11).toFloat();canvas.drawPath(path,walkInk)
        walkInk.color=0xffffd89a.toInt();walkInk.strokeWidth=dp(3).toFloat();canvas.drawPath(path,walkInk)
    }
    private fun stopSimulation() {
        simulating = false
        handler.removeCallbacks(simulationStep)
        demo.clear()
        simulationOrigin = null
        status.text = "SIMULATION ENDED  |  NO TEST DATA SAVED"
        refresh()
    }
    private fun refresh() {
        placeJournalTab()
        updateGuide()
        map.invalidate()
    }
    private fun metres(a: DiscoveryPoint, b: DiscoveryPoint): Float {
        val out = FloatArray(1)
        android.location.Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, out)
        return out[0]
    }
    private fun uiStroke():Int =
        (.55f*resources.displayMetrics.density+.5f).toInt().coerceAtLeast(1)
    private fun subtleOutline(color:Int,alpha:Int=95):Int =
        (color and 0x00ffffff) or (alpha.coerceIn(0,255) shl 24)
    private fun terraDialog():TerraDialogBuilder=TerraDialogBuilder(this,interfaceTransparency)
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun label(t: String, size: Int, color: Int) = TextView(this).apply {
        text = t; textSize = size.toFloat(); setTextColor(color); gravity = Gravity.CENTER_VERTICAL
    }
    private fun action(t: String) = Button(this).apply {
        text=t
        maxLines=2
        ellipsize=android.text.TextUtils.TruncateAt.END
        textSize=11.5f
        isAllCaps=false
        gravity=Gravity.CENTER
        includeFontPadding=false
        setTextColor(sand)
        minHeight=0
        minimumHeight=0
        minWidth=0
        minimumWidth=0
        setPadding(dp(6),dp(3),dp(6),dp(3))
        background=KitChrome.capsule(ExpeditionThemes.current,false,dp(KitChrome.ACTION_RADIUS_DP).toFloat())
    }
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, permissions, grants)
        if(recoveryMode)return
        if (code == 10) {
            if(grants.isNotEmpty() && grants[0]==PackageManager.PERMISSION_GRANTED)
                startTracking()
            else showLocationPermissionHelp()
        }
        if (code==14) {
            if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)
                locateOnce()
            else if(guideActive)lookAround()
            else showLocationPermissionHelp()
            updateGuide()
        }
        if (code == 13)status.text=if(backgroundGpsGranted())
            "BACKGROUND GPS / PERMISSION GRANTED" else "BACKGROUND GPS / PERMISSION LIMITED"
        if(code==11) {
            val permitted=grants.isNotEmpty() && grants[0]==PackageManager.PERMISSION_GRANTED
            if(permitted) {
                if(snapVoicePermissionPending)startVoice(null,forSnap=true)
                else voicePoint?.let{startVoice(it)}
            } else {status.text="MICROPHONE PERMISSION REQUIRED";objectiveMediaTarget=null}
            snapVoicePermissionPending=false
        }
        if(code==12) {
            val id=objectivePhotoPermissionId
            objectivePhotoPermissionId=null
            if(grants.isNotEmpty() && grants[0]==PackageManager.PERMISSION_GRANTED && id!=null) {
                allObjectives().firstOrNull{it.id==id}
                    ?.let {requestObjectiveProofPhoto(it)}
            } else status.text=terms.single+" / LOCATION PERMISSION REQUIRED"
        }
    }
    override fun onStart() {
        super.onStart()
        vectorBasemap?.view?.onStart()
    }

    override fun onStop() {
        vectorBasemap?.view?.onStop()
        super.onStop()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        vectorBasemap?.view?.onLowMemory()
    }

    override fun onResume() {
        super.onResume()
        mapResumed=true
        if(!::map.isInitialized)return
        // Resume from cached event data; the existing TTL determines network refresh.
        handler.removeCallbacks(eventClock)
        handler.post(eventClock)
        map.onResume()
        vectorBasemap?.view?.onResume()
        vectorBasemap?.retryStyle()
        MapMarkerPolicy.moving=false
        lastHeadingRotationAt=0L
        lastHeadingSampleAt=0L
        filteredHeading=null
        lastVerifiedGpsElapsed=android.os.SystemClock.elapsedRealtime()
        handler.removeCallbacks(gpsStatusTick)
        handler.postDelayed(gpsStatusTick,15000L)
        handler.removeCallbacks(solarTick)
        updateSolarDial()
        loadDubaiTemperature()
        scheduleGlobalObjectiveRefresh(180L)
        scheduleEventRefresh(0L)
        syncCloudCatalog()
        handler.postDelayed(solarTick,60000L)
        tracking=TrackingService.running
        val interrupted=!tracking &&
            getSharedPreferences("terra_tracking_state",Context.MODE_PRIVATE)
                .getBoolean("requested",false)
        expeditionBottom?.trackingActive=tracking
        val hasCachedFix=restoreLastKnownFix()
        val fixAge=if(hasCachedFix)
            (System.currentTimeMillis()-lastKnownFixTime).coerceAtLeast(0L)
            else Long.MAX_VALUE
        expeditionBottom?.gpsSearching=tracking && fixAge>25000L
        status.text=when {
            interrupted -> "TRACK INTERRUPTED / TAP TRACK TO RESUME"
            tracking && TrackingService.resting -> "GPS REST / BATTERY SAVER / AUTO WAKE"
            !hasCachedFix && tracking -> "GPS SEARCHING / AWAITING FIRST FIX"
            hasCachedFix && tracking && fixAge<=25000L ->
                "GPS RECENT / ${fixAge/1000L}s AGO / ±${fogOverlay.positionAccuracy.toInt()}m"
            hasCachedFix && tracking -> lastKnownLabel()+" / AWAITING FRESH GPS"
            hasCachedFix -> lastKnownLabel()+" / TRACK STOPPED"
            else -> "TRACK STOPPED"
        }
        if(::trackButton.isInitialized)trackButton.text=if(tracking)"STOP GPS" else "TRACK"
        if(::store.isInitialized) {
            records.clear();records.addAll(store.load())
            segments.clear();segments.addAll(pathStore.load())
            notes.clear();notes.addAll(fieldNotes.load())
            refresh()
            // Stopped from the notification while the map was closed. A walk that is only starting is left alone.
            if(!tracking && !interrupted && System.currentTimeMillis()-getSharedPreferences("terra_tracking_state",
                    Context.MODE_PRIVATE).getLong(WALK_START,Long.MAX_VALUE)>60_000L)finishWalk()
        }
        val filter=IntentFilter(TrackingService.ACTION_FIX).apply {
            addAction(TrackingService.ACTION_RESET_COMPLETE)
            addAction(TrackingService.ACTION_MODE)
            addAction(TrackingService.ACTION_STATE)
        }
        if(android.os.Build.VERSION.SDK_INT>=33) registerReceiver(trackingReceiver,filter,Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(trackingReceiver,filter)
        receiverRegistered=true
        if(!tracking && fixAge>25000L &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)
            locateOnce(recenter=false)
        sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            sensors.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME)
        }
        val updatePrefs=getSharedPreferences("terra_updates",Context.MODE_PRIVATE)
        val now=System.currentTimeMillis()
        if(!BuildConfig.PLAY_DISTRIBUTION && !BuildConfig.CLOUD_DEVELOPMENT && !offline && now-updatePrefs.getLong("last_check",0L)>24L*60L*60L*1000L) {
            updatePrefs.edit().putLong("last_check",now).apply()
            handler.postDelayed({if(!isFinishing && !isDestroyed && mapResumed && !offline)checkForUpdates(silent=true)},4000L)
        }
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if(recoveryMode) {super.onBackPressed();return}
        if(mode=="MOVE") {cancelPinMove(true);return}
        if(expeditionCard!=null) {closeExpeditionCard();return}
        if(walkCard!=null) {closeWalkCard();return}
        if(measure)toggleRuler(false)
        else if(hologramCard!=null)closeHologramCard(false)
        else if(mapControlsHidden) {
            mapControlsHidden=false
            updateMapChrome()
        } else super.onBackPressed()
    }

    override fun onPause() {
        mapResumed=false
        if(recoveryMode) {super.onPause();return}
        cancelLocate()
        // Land first: the saved view must not be a random point of the flight.
        cameraFlight?.end()
        saveMapPitch()
        northAnimation?.cancel()
        lastHeadingRotationAt=0L
        if(::map.isInitialized && mapRotationMode==MapRotationMode.FREE)
            getSharedPreferences("terra_map_orientation_v1",Context.MODE_PRIVATE)
                .edit().putFloat("free_angle",map.mapOrientation).apply()
        handler.removeCallbacks(gpsStatusTick)
        if(::map.isInitialized) {
            val loc=map.mapCenter
            if(loc.latitude.isFinite() && loc.longitude.isFinite()) {
                getSharedPreferences("terra_map_view_v1",Context.MODE_PRIVATE).edit()
                    .putString("lat",loc.latitude.toString())
                    .putString("lon",loc.longitude.toString())
                    .putFloat("zoom",map.zoomLevelDouble.toFloat()).apply()
            }
        }
        handler.removeCallbacks(globalRefreshTask)
        handler.removeCallbacks(eventClock)
        handler.removeCallbacks(eventRefreshTask)
        eventRefreshQueued=false
        handler.removeCallbacks(solarTick)
        super.onPause()
        if(::sensors.isInitialized)sensors.unregisterListener(this)
        if(::map.isInitialized)map.onPause()
        vectorBasemap?.view?.onPause()
        if(receiverRegistered) {unregisterReceiver(trackingReceiver);receiverRegistered=false}
    }
    override fun onDestroy() {
        placeCard?.dismiss()
        if(recoveryMode) {
            RestoreRecovery.detach(recoveryListener)
            recoveryDialog?.dismiss()
            recoveryDialog=null
            super.onDestroy()
            return
        }
        stationPopup?.dismiss()
        snapPhotoFixToken?.cancel();snapPhotoFixToken=null
        restoreProgressDialog?.dismiss()
        restoreProgressDialog=null
        handler.removeCallbacks(gpsStatusTick)
        if(::fogOverlay.isInitialized)fogOverlay.release()
        activeVoiceMeterTick?.let{handler.removeCallbacks(it)}
        activeVoiceMeterTick=null
        runCatching{recorder?.stop()}
        runCatching{recorder?.release()}
        recorder=null
        buildingLookup.shutdownNow()
        searchWorker.shutdownNow()
        audioFile?.delete()
        audioFile=null
        audioPlayback?.let{runCatching{it.stop()};it.release()}
        audioPlayback=null
        vectorBasemap?.destroy()
        super.onDestroy()
        handler.removeCallbacks(simulationStep)
        handler.removeCallbacks(globalRefreshTask)
        globalObjectiveWorker.shutdown()
        cloudWorker.shutdownNow()
        activityWorker.shutdownNow()
        objectivePhotoWorker.shutdownNow()
        handler.removeCallbacks(eventRefreshTask)
        eventWorker.shutdown()
        handler.removeCallbacks(solarTick)
        solarPopup?.dismiss()
        overlayFiltersPopup?.dismiss()
        layersPopup?.dismiss()
        poiPopup?.dismiss()
        radialMenu?.dismiss()
        objectivesPopup?.dismiss()
        paintPopup?.dismiss()
    }
}
