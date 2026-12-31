package com.terraunlocked

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.BitmapShader
import android.graphics.Matrix
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.cos
import kotlin.math.hypot

class DiscoveryFogOverlay(
    private val records: () -> List<DiscoveryPoint>,
    private val demo: () -> List<DiscoveryPoint>,
    private val segments: () -> List<ManualSegment>,
    var radiusMeters: Double = RevealedGround.RADIUS
) : Overlay() {
    private data class RevealPulse(val lat:Double,val lon:Double,val start:Long)
    private val pulses=ArrayDeque<RevealPulse>()
    fun pulseReveal(lat:Double,lon:Double) {
        val now=android.os.SystemClock.uptimeMillis()
        pulses.addLast(RevealPulse(lat,lon,now))
        while(pulses.size>6)pulses.removeFirst()
    }
    var fogVisible = true
    var atmosphericMist=false
        set(value) {
            if(field==value)return
            field=value
            invalidateData()
        }
    private val elevatedMistPaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    var opacity = MistPolicy.DEFAULT
    var showRoute = false
    var showCheckpoints = true
    var backtrack = false
    var currentPosition: GeoPoint? = null
    var positionAccuracy = 0f
    // Memory-only display estimate, never used by discovery/check-in logic.
    var previewPosition:GeoPoint?=null
    var previewAccuracy=0f
    var previewTime=0L
    fun livePreview():GeoPoint?=previewPosition?.takeIf {
        System.currentTimeMillis()-previewTime in 0L..GpsDisplayPolicy.PREVIEW_MAX_AGE
    }
    fun clearPreview(){previewPosition=null;previewAccuracy=0f;previewTime=0L}
    var northAzimuth = 0f
    private val pulsePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE}
    private val fogPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ExpeditionThemes.current.dark
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ExpeditionThemes.current.gold; strokeWidth = 2.5f; style = Paint.Style.STROKE
    }
    private fun toPoint(map: MapView, lat: Double, lon: Double): Point =
        map.projection.toPixels(GeoPoint(lat, lon), Point())
    private fun radiusPx(map: MapView, lat: Double, lon: Double): Float {
        val p = toPoint(map, lat, lon)
        val east = toPoint(map, lat, lon + radiusMeters / (111320.0 * cos(Math.toRadians(lat)).coerceAtLeast(.01)))
        return kotlin.math.abs(east.x - p.x).toFloat().coerceAtLeast(1f)
    }
    private fun segmentPath(a: Point, b: Point): Path =
        Path().apply { moveTo(a.x.toFloat(), a.y.toFloat()); lineTo(b.x.toFloat(), b.y.toFloat()) }
    private fun buffered(path: Path, radius: Float): Path {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = radius * 2
        }
        return Path().also { paint.getFillPath(path, it) }
    }

    // A mask and route raster are produced on a single background worker.
    // onDraw NEVER loops through old GPS positions or blurs CPU pixels.
    private val mainThread=android.os.Handler(android.os.Looper.getMainLooper())
    private val rasterWorker=java.util.concurrent.Executors.newSingleThreadExecutor{
        job->Thread(job,"terra-fog-raster").apply{isDaemon=true}
    }
    private var organicMask:android.graphics.Bitmap?=null
    private var fogShader:BitmapShader?=null
    private var elevatedShader:BitmapShader?=null
    private var cachedGeneration=-1
    private val shaderMatrix=Matrix()
    private var routeRaster:android.graphics.Bitmap?=null
    private var cachedOrigin:GeoPoint?=null
    private var cachedOriginPixel:Point?=null
    private var cachedShiftX=0f
    private var cachedShiftY=0f
    private var cachedZoom=Double.NaN
    private var cachedScale=1f
    private var cachedPad=320
    private var cachedWidth=0
    private var cachedHeight=0
    private var activeMap:MapView?=null
    /** The same ground seen from much further out. It is ready before the map is zoomed out, so walked ground never disappears. */
    private class WideMask(val mask:android.graphics.Bitmap,val origin:GeoPoint,val originPixel:Point,val zoom:Double,
        val width:Int,val height:Int,val pad:Int,val generation:Int,val builtAt:Long) {
        val shader=BitmapShader(mask,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
    }
    private var wide:WideMask?=null
    /** The mask on the screen was drawn coarsely during a gesture and waits for its final version. */
    private var cachedCoarse=false
    private val widePoint=Point()
    private val wideMatrix=Matrix()
    private val wideBounds=android.graphics.RectF()
    private val widePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val buildWide=Runnable {activeMap?.let(::prepareWide)}
    private var pendingBuild=false
    private var nextBuildAt=0L
    private var inFlightBuilds=0
    private var lastBuildStarted=0L
    private var generation=0
    private data class RasterSignature(val width:Int,val height:Int,val count:Int,
        val last:DiscoveryPoint?,val segments:Int,val end:ManualSegment?,val radius:Double,val here:Pair<Int,Int>?)
    private var lastSignature:RasterSignature?=null
    private companion object {
        /** Levels between the map and its wide mask. Further out than [WIDE_FROM] there is nothing left to prepare. */
        const val WIDE_STEP=4.0
        const val WIDE_FROM=9.0
    }
    private val fogBounds=android.graphics.RectF()
    private val boundProjection=Point()
    internal var benchmarkLegacyFogClip=false
    private var lastPanElapsed=0L
    private var lastZoomOutAt=0L
    private val fluidBrush=FluidRevealPreview()
    private var brushCamera:BrushCamera?=null
    private var released=false

    private data class BrushCamera(val lat:Double,val lon:Double,val zoom:Double,
        val angle:Float,val width:Int,val height:Int)
    private fun brushCamera(map:MapView):BrushCamera {
        val c=map.mapCenter
        return BrushCamera(c.latitude,c.longitude,map.zoomLevelDouble,map.mapOrientation,
            map.width,map.height)
    }

    /** Match raster worker/bitmap lifetime to the Activity, not the process. */
    fun release() {
        if(released)return
        released=true
        generation++
        mainThread.removeCallbacks(rebuild)
        mainThread.removeCallbacks(buildWide)
        rasterWorker.shutdownNow()
        organicMask?.recycle()
        routeRaster?.recycle()
        organicMask=null
        routeRaster=null
        wide=null
        fogShader=null
        elevatedShader=null
        activeMap=null
        fluidBrush.release()
    }

    /** Direct finger-to-map drawing. No history bitmap rebuild per move. */
    fun beginFluidReveal(map:MapView,x:Float,y:Float) {
        val loc=map.projection.fromPixels(x.toInt(),y.toInt())
        val r=radiusPx(map,loc.latitude,loc.longitude).coerceAtLeast(4f)
        val camera=brushCamera(map)
        val reuse=brushCamera==camera
        brushCamera=camera
        fluidBrush.begin(map.width,map.height,
            {base->drawCachedFog(base,map,false)},x,y,r,reuse)
        map.postInvalidateOnAnimation()
    }
    fun moveFluidReveal(map:MapView,x:Float,y:Float) {
        val loc=map.projection.fromPixels(x.toInt(),y.toInt())
        val r=radiusPx(map,loc.latitude,loc.longitude).coerceAtLeast(4f)
        fluidBrush.move(x,y,r)
        map.postInvalidateOnAnimation()
    }
    fun endFluidReveal(map:MapView) {
        fluidBrush.finish()
        map.postInvalidateOnAnimation()
    }
    fun cancelFluidReveal(map:MapView) {
        fluidBrush.cancel()
        brushCamera=null
        if(lastSignature==null || organicMask==null)scheduleRaster(30L)
        map.postInvalidateOnAnimation()
    }

    // The mask bitmap already carries the colors of the fog and its clouds.
    private val maskPaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var tones=FogTones(ExpeditionThemes.current.dark,ExpeditionThemes.current.dark)
    private var nightMist=false
    private var environment:MapEnvironment?=null
    private fun fogAlpha()=if(environment==null)MistPolicy.alpha(opacity) else environmentFog(opacity)
    internal fun setAtmosphere(night:Boolean,scene:MapEnvironment?=null) {
        nightMist=night
        environment=scene
        val color=if(scene!=null)scene.atmosphere.fog or 0xff000000.toInt() else if(night)0xff081827.toInt() else 0xff263e4c.toInt()
        bitmapRoutePaint.colorFilter=android.graphics.PorterDuffColorFilter(
            ExpeditionThemes.current.gold,android.graphics.PorterDuff.Mode.SRC_IN)
        val elevated=if(scene!=null)scene.atmosphere.mist or 0xff000000.toInt() else if(night)0xff36576d.toInt() else 0xff93aeba.toInt()
        val chosen=FogTones(color,elevated)
        if(chosen!=tones) {
            tones=chosen
            fogPaint.color=chosen.plain
            invalidateData()
        }
        elevatedMistPaint.colorFilter=android.graphics.PorterDuffColorFilter(elevated,android.graphics.PorterDuff.Mode.SRC_IN)
    }
    private val bitmapRoutePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{
        colorFilter=android.graphics.PorterDuffColorFilter(
            ExpeditionThemes.current.gold,android.graphics.PorterDuff.Mode.SRC_IN)
    }
    private val rebuild=Runnable{
        val map=activeMap
        if(map!=null)prepareSnapshot(map)
        else pendingBuild=false
    }
    /**
     * A cached geographical mask can be reprojected while the map moves.
     * Do not invalidate a worker on EVERY pan event: that left the cached
     * raster stranded and created visible seams at the overscan boundary.
     * Trigger a near-term rebuild when reaching the safe outer margin.
     */
    fun onMapPanned() {
        lastPanElapsed=android.os.SystemClock.uptimeMillis()
        val map=activeMap
        if(map!=null && brushCamera!=null && brushCamera!=brushCamera(map)) {
            fluidBrush.cancel()
            brushCamera=null
        }
        if(map!=null && needsSnapshot(map))scheduleRaster(35L)
    }

    fun onMapZoomed(zoom:Double,previousZoom:Double) {
        if(zoom<previousZoom) {
            lastZoomOutAt=android.os.SystemClock.uptimeMillis()
            pulses.clear()
        }
        onMapPanned()
    }

    /** History import, time-machine or brush committed: use the same debounce. */
    fun invalidateData() {
        generation++
        lastSignature=null
        wide=null
        scheduleRaster(110L)
    }

    private fun scheduleRaster(delayMs:Long) {
        if(released)return
        val target=android.os.SystemClock.uptimeMillis()+delayMs
        if(pendingBuild && nextBuildAt<=target)return
        pendingBuild=true
        nextBuildAt=target
        mainThread.removeCallbacks(rebuild)
        mainThread.postDelayed(rebuild,delayMs)
    }

    private fun moving()=android.os.SystemClock.uptimeMillis()-lastPanElapsed<140L
    private fun needsSnapshot(map:MapView):Boolean {
        if(organicMask==null || cachedGeneration!=generation ||
            cachedWidth!=map.width || cachedHeight!=map.height || cachedCoarse && !moving())return true
        cachedBounds(map)
        // Reproject a valid overscanned mask during small camera movements.
        // A subpixel center correction is not a reason to rasterize again.
        val scale=cachedScale
        val shiftX=cachedShiftX-(1f-scale)*cachedWidth*.5f
        val shiftY=cachedShiftY-(1f-scale)*cachedHeight*.5f
        return FogCachePolicy.needsCameraRaster(map.zoomLevelDouble-cachedZoom,
            shiftX,shiftY,cachedPad,scale)
    }

    private fun prepareSnapshot(map:MapView) {
        if(released)return
        // Never project the full history mid-drag or while brush samples are
        // coming in. The clamped shader can safely span any exposed edges
        // until movement settles. Preserve 60Hz gesture responsiveness.
        pendingBuild=false
        nextBuildAt=0L
        // At most ONE snapshot in flight. A newer data revision requests
        // another pass after completion; never queue a backlog of stale bitmaps.
        if(inFlightBuilds>0)return
        if(fluidBrush.isActive)return
        if(!fluidBrush.awaitingRaster && !needsSnapshot(map)) {
            if(cachedCoarse)scheduleRaster(150L)
            return
        }
        val now=android.os.SystemClock.uptimeMillis()
        // The worker can build a useful replacement even during motion.
        // Rate-limit camera-only rebuilds; never wait indefinitely for idle.
        if(organicMask!=null && cachedGeneration==generation && !fluidBrush.awaitingRaster &&
            now-lastBuildStarted<120L) {
            scheduleRaster(120L-(now-lastBuildStarted))
            return
        }
        lastBuildStarted=now
        // In the middle of a zoom a coarse mask now is better than a fine one too late.
        val coarse=moving() && organicMask!=null && !fluidBrush.awaitingRaster && kotlin.math.abs(map.zoomLevelDouble-cachedZoom)>.2
        // Capture only projection metadata and immutable list references here.
        // Geographic projection, rasterization and blur stay on the worker.
        val visible=records()
        val simulation=demo()
        val points=if(simulation.isEmpty())visible else visible+simulation
        val manual=segments()
        val w=map.width.coerceAtLeast(1)
        val h=map.height.coerceAtLeast(1)
        val pad=(maxOf(w,h)/2).coerceAtLeast(320)
        val center=map.mapCenter
        val origin=GeoPoint(center.latitude,center.longitude)
        val projectedOrigin=map.projection.toPixels(origin,Point())
        val zoom=map.zoomLevelDouble
        val radius=(map.projection.worldMapSize*radiusMeters/(40075016.68557849*cos(Math.toRadians(center.latitude)).coerceAtLeast(.01))).toFloat().coerceAtLeast(1f)
        // Only immutable geographic data crosses the worker boundary. The
        // map projection is an affine Web Mercator pixel grid in ground space.
        // Do not traverse or project months of history on the UI thread.
        val world=map.projection.worldMapSize
        // The place where the user stands is open while they are there. It is not recorded.
        val here=currentPosition?.let {DiscoveryPoint(it.latitude,it.longitude,true,0L)}
        val fixes=points+listOfNotNull(here)
        val fogTones=tones
        val manualSnapshot=manual.toList()
        val originX=projectedOrigin.x.toFloat()
        val originY=projectedOrigin.y.toFloat()
        val originLat=origin.latitude
        val originLon=origin.longitude
        val mist=atmosphericMist
        val request=generation
        inFlightBuilds++
        rasterWorker.execute {
            val raster=runCatching{
                rasterize(fixes,manualSnapshot,originLat,originLon,originX,originY,world,w,h,pad,radius,mist,fogTones,true,coarse)
            }.getOrNull()
            mainThread.post {
                inFlightBuilds=(inFlightBuilds-1).coerceAtLeast(0)
                val current=activeMap
                // A finished mask is worth showing as soon as it is closer to the map than the one on the screen.
                val outdatedZoom=current!=null && organicMask!=null && !fluidBrush.awaitingRaster &&
                    kotlin.math.abs(current.zoomLevelDouble-zoom)>kotlin.math.abs(current.zoomLevelDouble-cachedZoom)+.05
                if(released || request!=generation || outdatedZoom) {
                    raster?.mask?.recycle()
                    raster?.route?.recycle()
                    if(!released)scheduleRaster(20L)
                    return@post
                }
                if(raster==null) {
                    // Keep the previous bitmap; don't block the map if
                    // allocation fails or Android is low on memory.
                    scheduleRaster(750L)
                    return@post
                }
                organicMask=raster.mask
                fogShader=BitmapShader(raster.mask,
                    Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
                elevatedShader=BitmapShader(raster.mask,
                    Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
                cachedGeneration=request
                routeRaster=raster.route
                cachedCoarse=coarse
                // The hardware render thread may still hold the previous shader.
                // Let Android reclaim those bitmaps after their display lists retire.
                fluidBrush.rasterUpdated()
                cachedWidth=w;cachedHeight=h;cachedPad=pad
                cachedZoom=zoom;cachedScale=1f
                cachedOrigin=origin
                cachedOriginPixel=projectedOrigin
                cachedShiftX=0f;cachedShiftY=0f
                activeMap?.let { current ->
                    current.postInvalidateOnAnimation()
                    // A pan or zoom that occurred during this worker pass
                    // may need a replacement even when history is unchanged.
                    if(needsSnapshot(current))scheduleRaster(if(coarse)0L else 75L)
                    else if(coarse)scheduleRaster(150L)
                    else scheduleWide(450L)
                }
            }
        }
    }

    /** Runs on the worker: projection, drawing and smoothing of one mask. */
    private fun rasterize(fixes:List<DiscoveryPoint>,manualSnapshot:List<ManualSegment>,originLat:Double,originLon:Double,
        originX:Float,originY:Float,world:Double,w:Int,h:Int,pad:Int,radius:Float,mist:Boolean,fogTones:FogTones,
        withRoute:Boolean,coarse:Boolean=false):FogRasterOutput {
        val grid=FogGroundProjection(originLat,originLon,originX,originY,world)
        val projected=ArrayList<FogProjectedPoint>(minOf(fixes.size,2048))
        val margin=pad+radius*3f+24f
        var lastIndex=-2
        var prior:FogProjectedPoint?=null
        for(i in fixes.indices) {
            if(Thread.currentThread().isInterrupted)throw InterruptedException()
            val p=fixes[i]
            val xy=grid.project(p.latitude,p.longitude)
            val inside=xy.x>=-margin && xy.x<=w+margin && xy.y>=-margin && xy.y<=h+margin
            val old=prior
            val potentiallyCrosses=old!=null &&
                maxOf(old.x,xy.x)>=-margin && minOf(old.x,xy.x)<=w+margin &&
                maxOf(old.y,xy.y)>=-margin && minOf(old.y,xy.y)<=h+margin &&
                kotlin.math.abs(old.x-xy.x)<world*.5
            val join=i>0 && (inside || potentiallyCrosses) && joinsTrace(fixes,i)
            val crosses=join && potentiallyCrosses
            if(inside || crosses) {
                if(crosses && lastIndex!=i-1 && old!=null)projected.add(old.copy(joinPrevious=false))
                projected.add(xy.copy(joinPrevious=crosses || (join && lastIndex==i-1 && old!=null && kotlin.math.abs(old.x-xy.x)<world*.5)))
                lastIndex=i
            }
            prior=xy
        }
        val lines=manualSnapshot.mapNotNull {seg->
            val p=grid.project(seg.aLat,seg.aLon)
            val q=grid.project(seg.bLat,seg.bLon)
            if(maxOf(p.x,q.x)<-margin || minOf(p.x,q.x)>w+margin ||
                maxOf(p.y,q.y)<-margin || minOf(p.y,q.y)>h+margin ||
                kotlin.math.abs(p.x-q.x)>=world*.5)null
            else FogProjectedLine(p.x,p.y,q.x,q.y)
        }
        return FogRasterizer.render(FogRasterInput(w,h,pad,radius,projected,lines,mist,
            fogTones,grid.worldX(-pad.toDouble()),grid.worldY(-pad.toDouble()),world,if(coarse)2f else 1f),withRoute)
    }

    /** Built only while the map rests. New steps may wait a minute, they are always in the close mask. */
    private fun scheduleWide(delay:Long) {
        mainThread.removeCallbacks(buildWide)
        mainThread.postDelayed(buildWide,delay)
    }
    private fun prepareWide(map:MapView) {
        val now=android.os.SystemClock.uptimeMillis()
        if(released || !fogVisible || opacity<=0 || map.width==0 || map.zoomLevelDouble<WIDE_FROM)return
        if(inFlightBuilds>0 || pendingBuild || fluidBrush.isActive || now-lastPanElapsed<350L) {
            scheduleWide(400L)
            return
        }
        wide?.let {
            wideConfidence(map,it)
            val spare=minOf(wideBounds.width(),wideBounds.height())*.12f
            val near=map.zoomLevelDouble-it.zoom in 2.5..WIDE_STEP+1.0 && it.width==map.width && it.height==map.height &&
                kotlin.math.abs(wideBounds.centerX()-map.width*.5f)<spare && kotlin.math.abs(wideBounds.centerY()-map.height*.5f)<spare
            if(near && (it.generation==generation || now-it.builtAt<60_000L))return
        }
        val simulation=demo()
        val here=currentPosition?.let {DiscoveryPoint(it.latitude,it.longitude,true,0L)}
        val fixes=records()+simulation+listOfNotNull(here)
        val manual=segments().toList()
        val center=map.mapCenter
        val origin=GeoPoint(center.latitude,center.longitude)
        val pixel=map.projection.toPixels(origin,Point())
        val w=map.width;val h=map.height
        val pad=(maxOf(w,h)/2).coerceAtLeast(320)
        val shrink=Math.pow(2.0,-WIDE_STEP)
        val world=map.projection.worldMapSize*shrink
        val radius=(world*radiusMeters/(40075016.68557849*cos(Math.toRadians(origin.latitude)).coerceAtLeast(.01))).toFloat().coerceAtLeast(1f)
        val zoom=map.zoomLevelDouble-WIDE_STEP
        val request=generation
        val mist=atmosphericMist
        val fogTones=tones
        inFlightBuilds++
        rasterWorker.execute {
            val raster=runCatching {
                rasterize(fixes,manual,origin.latitude,origin.longitude,pixel.x.toFloat(),pixel.y.toFloat(),
                    world,w,h,pad,radius,mist,fogTones,false)
            }.getOrNull()
            mainThread.post {
                inFlightBuilds=(inFlightBuilds-1).coerceAtLeast(0)
                if(released || request!=generation || raster==null)raster?.mask?.recycle()
                else wide=WideMask(raster.mask,origin,pixel,zoom,w,h,pad,request,android.os.SystemClock.uptimeMillis())
                if(!released)activeMap?.let {if(needsSnapshot(it))scheduleRaster(0L)}
            }
        }
    }
    /** How much of the screen this mask covers; places it on the ground. */
    private fun wideConfidence(map:MapView,from:WideMask):Float {
        val now=map.projection.toPixels(from.origin,widePoint)
        val scale=Math.pow(2.0,map.zoomLevelDouble-from.zoom).toFloat()
        val left=now.x-(from.originPixel.x+from.pad)*scale
        val top=now.y-(from.originPixel.y+from.pad)*scale
        wideBounds.set(left,top,left+(from.width+2*from.pad)*scale,top+(from.height+2*from.pad)*scale)
        return FogCachePolicy.footprintConfidence(map.zoomLevelDouble-from.zoom,wideBounds.width(),wideBounds.height(),map.width,map.height)
    }
    private fun closeConfidence(map:MapView):Float {
        val bounds=cachedBounds(map)
        return FogCachePolicy.footprintConfidence(map.zoomLevelDouble-cachedZoom,bounds.width(),bounds.height(),map.width,map.height)
    }
    /** Share of the walked ground that is visible right now, 0..1. */
    internal fun groundCoverage(map:MapView):Float {
        val close=if(organicMask==null)0f else closeConfidence(map)
        return close+(1f-close)*(wide?.let {wideConfidence(map,it)} ?: 0f)
    }
    /** The even fog behind a shrinking mask, opened where the wide mask knows walked ground. */
    private fun drawFarFog(canvas:Canvas,map:MapView,alpha:Int) {
        val far=wide
        val sure=if(far==null)0f else wideConfidence(map,far)
        val full=fogPaint.alpha
        val even=MistPolicy.uniformAlpha(alpha,sure)
        if(even>0) {
            fogPaint.alpha=even
            canvas.drawPaint(fogPaint)
            fogPaint.alpha=full
        }
        if(far==null || sure<=0f)return
        wideMatrix.setScale(wideBounds.width()/far.mask.width,wideBounds.height()/far.mask.height)
        wideMatrix.postTranslate(wideBounds.left,wideBounds.top)
        far.shader.setLocalMatrix(wideMatrix)
        widePaint.shader=far.shader
        widePaint.alpha=MistPolicy.remainingAlpha(alpha,even)
        canvas.drawPaint(widePaint)
        widePaint.shader=null
    }

    private fun cachedBounds(map:MapView):android.graphics.RectF {
        val origin=cachedOrigin
        val initial=cachedOriginPixel
        if(origin!=null && initial!=null && cachedZoom.isFinite()) {
            val now=map.projection.toPixels(origin,boundProjection)
            val scale=if(map.zoomLevelDouble==cachedZoom)1f
                else Math.pow(2.0,map.zoomLevelDouble-cachedZoom).toFloat()
            cachedScale=scale
            cachedShiftX=now.x-initial.x*scale
            cachedShiftY=now.y-initial.y*scale
        }
        fogBounds.set(
            cachedShiftX-cachedPad*cachedScale,
            cachedShiftY-cachedPad*cachedScale,
            cachedShiftX+(cachedWidth+cachedPad)*cachedScale,
            cachedShiftY+(cachedHeight+cachedPad)*cachedScale)
        return fogBounds
    }

    private fun drawCachedFog(canvas:Canvas,mapView:MapView,inViewport:Boolean=true) {
        val viewport=if(inViewport)mapView as? FreeRotationMapView else null
        fogPaint.alpha=fogAlpha()
        maskPaint.alpha=fogPaint.alpha
        val fog=organicMask
        val shader=fogShader
        val bounds=cachedBounds(mapView)
        if(fog==null || shader==null || fog.isRecycled || !bounds.left.isFinite() ||
            !bounds.top.isFinite() || !bounds.right.isFinite() || !bounds.bottom.isFinite() ||
            bounds.width()<=0f || bounds.height()<=0f) {
            canvas.drawPaint(fogPaint)
            return
        }
        // Gradually attenuate a shrinking cached footprint instead of
        // abruptly switching the whole screen between fog and reveal.
        val fullAlpha=fogPaint.alpha
        val confidence=FogCachePolicy.footprintConfidence(mapView.zoomLevelDouble-cachedZoom,
            bounds.width(),bounds.height(),mapView.width,mapView.height)
        if(confidence<1f) {
            val uniform=MistPolicy.uniformAlpha(fullAlpha,confidence)
            drawFarFog(canvas,mapView,uniform)
            maskPaint.alpha=MistPolicy.remainingAlpha(fullAlpha,uniform)
            if(!pendingBuild && inFlightBuilds==0)scheduleRaster(45L)
            if(confidence<=0f)return
        }
        val effectiveAlpha=maskPaint.alpha
        // Coverage is in viewport pixels while the mask stays in ground coordinates.
        // No projected geometry edge can cut across the fog at the camera horizon.
        shaderMatrix.setScale(bounds.width()/fog.width,bounds.height()/fog.height)
        shaderMatrix.postTranslate(bounds.left,bounds.top)
        if(viewport!=null && !benchmarkLegacyFogClip) {
            // Reuse the exact same geography mask. A lighter, elevated copy
            // gives a low mist bank at tilted angles without volumetric ray
            // marching, per-building meshes, particles or a new renderer.
            val lift=MistPolicy.lift(viewport.actualPitch,mapView.zoomLevelDouble,viewport.height)
            if(atmosphericMist && lift>0f) {
                val upper=MistPolicy.upperAlpha(effectiveAlpha,viewport.actualPitch)
                maskPaint.alpha=MistPolicy.baseAlpha(effectiveAlpha,upper)
                shader.setLocalMatrix(shaderMatrix)
                maskPaint.shader=shader
                canvas.drawPaint(maskPaint)
                maskPaint.shader=null
                elevatedMistPaint.alpha=upper
                elevatedShader?.let {viewport.drawGroundPaint(canvas,elevatedMistPaint,it,shaderMatrix,-lift)}
                maskPaint.alpha=effectiveAlpha
            } else {
                shader.setLocalMatrix(shaderMatrix)
                maskPaint.shader=shader
                canvas.drawPaint(maskPaint)
                maskPaint.shader=null
            }
        } else {
            shader.setLocalMatrix(shaderMatrix)
            maskPaint.shader=shader
            canvas.drawPaint(maskPaint)
            maskPaint.shader=null
        }
    }

    override fun draw(canvas:Canvas,mapView:MapView,shadow:Boolean) {
        if(shadow || released)return
        activeMap=mapView
        val live=records()
        val simulated=demo()
        val existingSegments=segments()
        val signature=RasterSignature(mapView.width,mapView.height,live.size+simulated.size,
            simulated.lastOrNull() ?: live.lastOrNull(),existingSegments.size,existingSegments.lastOrNull(),radiusMeters,
            currentPosition?.let {(it.latitude*5000).toInt() to (it.longitude*5000).toInt()})
        // Screen-space brush is only valid for the camera that created it.
        if(brushCamera!=null && brushCamera!=brushCamera(mapView)) {
            fluidBrush.cancel()
            brushCamera=null
        }
        if(signature!=lastSignature) {
            // Less ground than before, or another radius: the wide mask must not show what is gone.
            lastSignature?.let {if(signature.count<it.count || signature.segments<it.segments || signature.radius!=it.radius)wide=null}
            lastSignature=signature
            generation++
            scheduleRaster(if(organicMask==null)0L else 40L)
        } else if(!pendingBuild && inFlightBuilds==0 && needsSnapshot(mapView)) {
            scheduleRaster(45L)
        }
        if(fogVisible && opacity>0) {
            // During a pen gesture the brush owns one cached fog bitmap and
            // updates only the small feathered circle under the finger.
            // This replaces full-screen per-frame saveLayer + all-point path
            // reprojection and removes the old hard white preview marker.
            if(!fluidBrush.draw(canvas,ExpeditionThemes.current.gold,mapView as? FreeRotationMapView))
                drawCachedFog(canvas,mapView)
            if(fluidBrush.hasPendingWork())mapView.postInvalidateOnAnimation()
        }
        // A single textured quad replaces thousands of per-frame GPS line
        // projections, TraceReconstruction checks and Canvas drawLine calls.
        if(showRoute && mapView.zoomLevelDouble>=cachedZoom-.25)
            routeRaster?.let{canvas.drawBitmap(it,null,cachedBounds(mapView),bitmapRoutePaint)}
        // Gentle expanding liquid edge, rendered above the revealed map.
        val now=android.os.SystemClock.uptimeMillis()
        while(pulses.isNotEmpty() && now-pulses.first().start>1100L)pulses.removeFirst()
        for(pulse in pulses) {
            val progress=((now-pulse.start)/1100f).coerceIn(0f,1f)
            val xy=toPoint(mapView,pulse.lat,pulse.lon)
            val base=radiusPx(mapView,pulse.lat,pulse.lon)
            pulsePaint.color=Color.argb(((1f-progress)*(1f-progress)*105f).toInt(),228,242,208)
            pulsePaint.strokeWidth=1.5f+3f*(1f-progress)
            canvas.drawCircle(xy.x.toFloat(),xy.y.toFloat(),base*(0.45f+0.62f*progress),pulsePaint)
        }
        if(pulses.isNotEmpty())mapView.postInvalidateDelayed(45L)
        if (backtrack && records().size > 1) {
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.rgb(120,210,246);strokeWidth=5f;style=Paint.Style.STROKE
            }
            val trail=records().filter { !it.manual }.takeLast(600)
            for(i in 1 until trail.size) if(joinsTrace(trail,i)) {
                val a=toPoint(mapView,trail[i-1].latitude,trail[i-1].longitude)
                val b=toPoint(mapView,trail[i].latitude,trail[i].longitude)
                canvas.drawLine(a.x.toFloat(),a.y.toFloat(),b.x.toFloat(),b.y.toFloat(),paint)
            }
        }
    }
    /** Called by the final map overlay so the user's marker always wins z-order. */
    fun drawCurrentPosition(canvas:Canvas,mapView:MapView) {
        val estimate=livePreview()
        if(estimate!=null) {
            val p=toPoint(mapView,estimate.latitude,estimate.longitude)
            val east=toPoint(mapView,estimate.latitude,estimate.longitude+
                previewAccuracy/(111320.0*cos(Math.toRadians(estimate.latitude)).coerceAtLeast(.01)))
            val r=kotlin.math.hypot((east.x-p.x).toDouble(),(east.y-p.y).toDouble()).toFloat()
            val x=p.x.toFloat();val y=p.y.toFloat()
            val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0x2846BDE7;style=Paint.Style.FILL}
            canvas.drawCircle(x,y,r,ink)
            ink.color=0xB946BDE7.toInt();ink.style=Paint.Style.STROKE;ink.strokeWidth=2f
            ink.pathEffect=android.graphics.DashPathEffect(floatArrayOf(6f,5f),0f)
            canvas.drawCircle(x,y,r,ink)
            ink.pathEffect=null;ink.style=Paint.Style.FILL
            canvas.drawCircle(x,y,7f,ink)
            return
        }
        currentPosition?.let { loc ->
            val pixel=toPoint(mapView,loc.latitude,loc.longitude)
            val x=pixel.x.toFloat();val y=pixel.y.toFloat()
            val userColor=if(MapMarkerPolicy.night)Color.rgb(255,147,110) else Color.rgb(172,49,41)
            // A warm user fix stays separate from teal objectives across the fog boundary.
            val halo=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=userColor;alpha=58;style=Paint.Style.FILL
            }
            canvas.drawCircle(x,y,19f,halo)
            val shadow=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.argb(210,22,25,24);style=Paint.Style.FILL
            }
            canvas.drawCircle(x,y,12.5f,shadow)
            val ring=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.WHITE;strokeWidth=2.0f;style=Paint.Style.STROKE
            }
            canvas.drawCircle(x,y,9.0f,ring)
            val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=userColor;style=Paint.Style.FILL}
            canvas.drawCircle(x,y,8f,fill)
            // The north-facing directional chevron is rotated with sensor heading.
            canvas.save()
            canvas.rotate(northAzimuth,x,y)
            val pointer=Path().apply {
                moveTo(x,y-21f)
                lineTo(x-5.6f,y-7f)
                lineTo(x,y-10f)
                lineTo(x+5.6f,y-7f)
                close()
            }
            val outline=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.argb(230,248,235,212);style=Paint.Style.STROKE
                strokeWidth=1.3f;strokeJoin=Paint.Join.ROUND
            }
            canvas.drawPath(pointer,fill)
            canvas.drawPath(pointer,outline)
            canvas.restore()
            canvas.drawCircle(x,y,2.4f,Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.WHITE;style=Paint.Style.FILL
            })
        }
    }
}
