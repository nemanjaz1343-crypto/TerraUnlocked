package com.terraunlocked

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import org.osmdroid.util.GeoPoint
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.hypot

/** Draws in viewport coordinates so the name stays square to the camera. */
internal class BuildingHologramView(
    context: Context,
    private val cameraProvider: () -> HologramCamera?
) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density
    private val night get() = MapMarkerPolicy.night
    private val grading get()=VectorBasemapPalette.base(night)
    private val ink get() = if(night)grading.selection else Color.rgb(0,92,111)
    private val fillInk get()=grading.selection
    private val kitArt=KitObjectiveArtwork(context)
    var isVisited:(String)->Boolean={false}
    private fun markerAlpha(scale:Float)=
        (255f*MapMarkerPolicy.iconOpacity/100f*scale).toInt().coerceIn(0,255)
    private val areaOutline = Path()
    private val areaPart = Path()
    private data class MarkerHit(val marker:FloatingObjective,val point:HologramPoint)
    private var markers:List<FloatingObjective> = emptyList()
    private var markerHits:List<MarkerHit> = emptyList()
    private var markerLayoutDirty=true
    private var eventLayoutDirty=true
    private var layoutCamera:HologramCamera?=null
    private var layoutScale=-1

    private data class EventHit(val ground:GeoPoint,val point:HologramPoint,val events:MutableList<TerraEvent>)
    private var events:List<TerraEvent> = emptyList()
    private var eventHits:List<EventHit> = emptyList()
    fun updateEvents(value:List<TerraEvent>) {
        if(events==value)return
        events=value
        eventHits=emptyList()
        eventLayoutDirty=true
        invalidate()
    }

    fun nearDiscovery(x:Float,y:Float,gap:Float):Boolean {
        fun near(p:HologramPoint)=(p.x-x)*(p.x-x)+(p.y-y)*(p.y-y)<gap*gap
        return markerHits.any{near(it.point)} || eventHits.any{near(it.point)}
    }
    fun hitEvent(x:Float,y:Float):Pair<GeoPoint,List<TerraEvent>>? =
        eventHits.minByOrNull {hypot(x-it.point.x,y-it.point.y)}
            ?.takeIf {hypot(x-it.point.x,y-it.point.y)<=dp(24f)}
            ?.let {it.ground to it.events}

    internal var benchmarkDrawFloating=true
    internal var benchmarkDrawSelection=true
    private var publishedCamera:HologramCamera?=null
    private var publishedNight=false
    private var publishedOpacity=-1
    private var publishedScale=-1

    fun updatePresentation(camera:HologramCamera?) {
        val opacity=MapMarkerPolicy.iconOpacity
        val scale=MapMarkerPolicy.iconScale
        if(publishedCamera===camera && publishedNight==night &&
            publishedOpacity==opacity && publishedScale==scale)return
        publishedCamera=camera
        publishedNight=night
        publishedOpacity=opacity
        publishedScale=scale
        if(current!=null || previous!=null || markers.isNotEmpty() || events.isNotEmpty() || userPosition!=null)invalidate()
    }

    fun updateMarkers(value:List<FloatingObjective>) {
        if(markers==value)return
        markerHits=emptyList()
        markerLayoutDirty=true
        markers=value
        invalidate()
    }

    fun hitMarker(x:Float,y:Float):ReconObjective? =
        markerHits.minByOrNull {hypot(x-it.point.x,y-it.point.y)}
            ?.takeIf {hypot(x-it.point.x,y-it.point.y)<=dp(24f)}?.marker?.objective
    private var userPosition:GeoPoint?=null
    private var approximateUserAccuracy=0f
    private val userBeamPaint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val userBeamShape=Path()
    private val userBeamShader=LinearGradient(0f,0f,0f,1f,
        intArrayOf(0x00FF6649,0x76FF6649,0xDFFF9374.toInt()),
        floatArrayOf(0f,.46f,1f),Shader.TileMode.CLAMP)
    private val userBeamMatrix=android.graphics.Matrix()

    fun updateUserPosition(position:GeoPoint?,approximateAccuracy:Float=0f) {
        if(userPosition==position && approximateUserAccuracy==approximateAccuracy)return
        approximateUserAccuracy=approximateAccuracy
        userPosition=position?.let {GeoPoint(it.latitude,it.longitude)}
        invalidate()
    }

    private fun drawUserBeam(canvas:Canvas,camera:HologramCamera) {
        val position=userPosition ?: return
        if(camera.pitch<8.0)return
        val ground=camera.project(position.latitude,position.longitude,0.0) ?: return
        if(!inViewport(ground,dp(28f)))return
        if(approximateUserAccuracy>0f) {
            val ring=Path()
            var started=false
            for(i in 0..48) {
                val angle=2.0*Math.PI*i/48
                val lat=position.latitude+approximateUserAccuracy*kotlin.math.sin(angle)/111320.0
                val lon=position.longitude+approximateUserAccuracy*kotlin.math.cos(angle)/
                    (111320.0*kotlin.math.cos(Math.toRadians(position.latitude)).coerceAtLeast(.01))
                val p=camera.project(lat,lon,0.0) ?: continue
                if(!started){ring.moveTo(p.x,p.y);started=true}else ring.lineTo(p.x,p.y)
            }
            if(started) {
                ring.close()
                val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0x2846BDE7;style=Paint.Style.FILL}
                canvas.drawPath(ring,ink)
                ink.color=0xB946BDE7.toInt();ink.style=Paint.Style.STROKE;ink.strokeWidth=dp(1.5f)
                ink.pathEffect=android.graphics.DashPathEffect(floatArrayOf(dp(4f),dp(3f)),0f)
                canvas.drawPath(ring,ink)
                ink.pathEffect=null;ink.style=Paint.Style.FILL
                canvas.drawCircle(ground.x,ground.y,dp(4.5f),ink)
            }
            return
        }
        val nominalHeight=75.0*camera.extrusionScale
        val tip=camera.project(position.latitude,position.longitude,nominalHeight)
            ?: camera.project(position.latitude,position.longitude,nominalHeight*.25) ?: ground
        val rise=ground.y-tip.y
        if(rise>=dp(5f)) {
            val top=tip.y.coerceAtLeast(-dp(24f))
            val x=ground.x+(tip.x-ground.x)*(ground.y-top)/rise
            userBeamMatrix.setScale(1f,ground.y-top)
            userBeamMatrix.postTranslate(0f,top)
            userBeamShader.setLocalMatrix(userBeamMatrix)
            userBeamPaint.shader=userBeamShader
            userBeamShape.rewind()
            userBeamShape.moveTo(x-dp(3f),top)
            userBeamShape.lineTo(x+dp(3f),top)
            userBeamShape.lineTo(ground.x+dp(6f),ground.y)
            userBeamShape.lineTo(ground.x-dp(6f),ground.y)
            userBeamShape.close()
            canvas.drawPath(userBeamShape,userBeamPaint)
            userBeamPaint.shader=null
        }
        userBeamPaint.color=0x64FF694E
        canvas.drawOval(ground.x-dp(10f),ground.y-dp(5f),ground.x+dp(10f),ground.y+dp(5f),userBeamPaint)
        userBeamPaint.color=0xFFFF775E.toInt()
        canvas.drawCircle(ground.x,ground.y,dp(4.5f),userBeamPaint)
        userBeamPaint.color=0xFFFFD1C0.toInt()
        canvas.drawCircle(ground.x,ground.y,dp(1.7f),userBeamPaint)
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = dp(16f)
        textAlign = Paint.Align.CENTER
    }
    private val outline = Path()
    private val corners = Path()
    private var current: BuildingHologram? = null
    private var previous: BuildingHologram? = null
    private var selectedAt = 0L
    private var dismissedAt = 0L
    private var previousPhase = HologramPhase.at(0)
    private var labelHit: RectF? = null
    private var roofHit: HologramPoint? = null
    private var selectedMarkerHit: HologramPoint? = null
    private var card: View? = null
    private var centeredCard=false

    fun attachCard(view:View?,centered:Boolean=false) {
        card=view
        centeredCard=centered
        invalidate()
    }

    fun hitLabel(x:Float,y:Float):ReconObjective? =
        current?.objective?.takeIf {labelHit?.contains(x,y)==true}

    init {
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun update(building: BuildingHologram?) {
        if(current==building)return
        markerLayoutDirty=true
        eventLayoutDirty=true
        if (current?.objective?.id != building?.objective?.id) {
            val now = SystemClock.uptimeMillis()
            current?.let {
                previous = it
                previousPhase=HologramPhase.at(now-selectedAt)
                dismissedAt = now
            }
            current = building
            selectedAt = if(previous?.objective?.id==building?.objective?.id)selectedAt else now
            labelHit = null
            roofHit = null
        } else if (building != null) {
            current = building
        }
        if (current != null || previous != null) invalidate()
    }

    fun clearSelection() {
        current=null;previous=null;labelHit=null;roofHit=null;selectedMarkerHit=null
        markerLayoutDirty=true;eventLayoutDirty=true
        invalidate()
    }

    fun hit(x: Float, y: Float): ReconObjective? {
        val roof = roofHit
        return current?.objective?.takeIf {
            labelHit?.contains(x, y) == true ||
                selectedMarkerHit?.let {hypot(x-it.x,y-it.y)<=dp(24f)}==true ||
                roof != null && current?.building==null && hypot(x - roof.x, y - roof.y) < dp(12f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        labelHit = null
        roofHit = null
        selectedMarkerHit = null
        val now = SystemClock.uptimeMillis()
        val animate=android.animation.ValueAnimator.areAnimatorsEnabled()
        val fade = (1f - (now - dismissedAt) / HologramPhase.FADE_OUT.toFloat()).coerceIn(0f, 1f)
        if (fade <= 0f) previous = null
        val camera = cameraProvider() ?: run {
            card?.visibility=INVISIBLE
            markerHits=emptyList()
            eventHits=emptyList()
            layoutCamera=null
            return
        }
        if(layoutCamera!==camera || layoutScale!=MapMarkerPolicy.iconScale) {
            layoutCamera=camera
            layoutScale=MapMarkerPolicy.iconScale
            markerLayoutDirty=true
            eventLayoutDirty=true
        }
        if(benchmarkDrawFloating) {
            drawFloatingMarkers(canvas,camera)
            drawEvents(canvas,camera)
        } else {
            markerHits=emptyList()
            eventHits=emptyList()
            markerLayoutDirty=true
            eventLayoutDirty=true
        }
        drawUserBeam(canvas,camera)
        if(current==null || !benchmarkDrawSelection)card?.visibility=INVISIBLE
        if(!benchmarkDrawSelection)return
        if(!animate)previous=null
        previous?.let { drawBuilding(canvas, camera, it, previousPhase, fade, false) }
        current?.let { drawBuilding(canvas, camera, it, HologramPhase.at(if(animate)now-selectedAt else HologramPhase.DURATION), 1f, true) }
        if (animate && (previous != null || current != null && now - selectedAt < HologramPhase.DURATION)) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawBuilding(
        canvas: Canvas, camera: HologramCamera, scene: BuildingHologram,
        phase: HologramPhase, alpha: Float, interactive: Boolean
    ) {
        val o = scene.objective
        val metres = (scene.building?.height ?: 0.0) * camera.extrusionScale
        val projected = camera.project(scene.building?.anchor?.latitude() ?: o.latitude, scene.building?.anchor?.longitude() ?: o.longitude, metres)
        if (projected==null || !inViewport(projected,dp(36f))) {
            if(interactive)card?.visibility=INVISIBLE
            return
        }
        val roof=HologramPoint(projected.x.coerceIn(0f,width.toFloat()),
            projected.y.coerceIn(0f,height.toFloat()))
        if (interactive) roofHit = roof

        outline.rewind()
        for ((ringIndex,ring) in scene.building?.rings.orEmpty().withIndex()) {
            if (ring.size < 4) continue
            val points = ring.mapNotNull { camera.project(it.latitude(), it.longitude(), metres) }
            if (points.size != ring.size) continue
            // Color only the camera-facing walls. Keep the native roof mesh static.
            val winding=points.zipWithNext().sumOf { (a,b)->(a.x*b.y-b.x*a.y).toDouble() }
            if(ringIndex==0)for(i in 0 until ring.lastIndex) {
                val a=points[i];val b=points[i+1]
                val ga=camera.project(ring[i].latitude(),ring[i].longitude(),0.0) ?: continue
                val gb=camera.project(ring[i+1].latitude(),ring[i+1].longitude(),0.0) ?: continue
                if(((b.x-a.x)*(ga.y-a.y)-(b.y-a.y)*(ga.x-a.x))*winding>=0)continue
                corners.rewind()
                corners.moveTo(a.x,a.y);corners.lineTo(b.x,b.y)
                corners.lineTo(gb.x,gb.y);corners.lineTo(ga.x,ga.y);corners.close()
                paint.color=fillInk
                paint.style=Paint.Style.FILL
                paint.alpha=(82*alpha*phase.roof).toInt()
                canvas.drawPath(corners,paint)
            }
            outline.moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { outline.lineTo(it.x, it.y) }
            outline.close()
        }
        if(!outline.isEmpty) {
            outline.fillType=Path.FillType.EVEN_ODD
            paint.style=Paint.Style.FILL
            paint.color=fillInk
            paint.alpha=((if(night)72 else 70)*alpha*phase.roof).toInt()
            canvas.drawPath(outline,paint)
        }
        // The selection is a surface tint, not an extra geometric HUD.
        // Keep mapped area boundaries only for non-building destinations.
        val buildingSelected=scene.building!=null
        if(!buildingSelected) {
            scene.area?.let {drawArea(canvas,camera,it,alpha*phase.roof)}
            val rise=if(camera.pitch<5.0)dp(28f) else dp(40f)
            val selectedTip=projectedTip(camera,scene,roof,(roof.y-rise).coerceAtLeast(dp(12f)))
            if(interactive)selectedMarkerHit=selectedTip
            kitArt.draw(canvas,KitObjectiveCategory.of(o),selectedTip.x,selectedTip.y,
                dp(46f)*(0.93f+.07f*phase.roof),markerAlpha(alpha),isVisited(o.id),near=true)
        }
        if(centeredCard)return
        val panel = if(interactive)card?.takeIf {it.width>0 && it.height>0} else null
        if(panel!=null) {
            val bottomLimit=(height-panel.height-dp(16f)).coerceAtLeast(dp(8f))
            val gap=if(camera.pitch<5.0)dp(18f) else dp(27f)
            val topLimit=dp(52f).coerceAtMost(bottomLimit)
            val preferred=roof.y-gap-panel.height
            val below=preferred<topLimit && roof.y<topLimit+panel.height &&
                roof.y+dp(24f)<bottomLimit
            val top=(if(below)roof.y+dp(24f) else preferred).coerceIn(topLimit,bottomLimit)
            val attachment=if(below)top else top+panel.height
            val tip=projectedTip(camera,scene,roof,attachment)
            val x=(tip.x-panel.width/2f).coerceIn(dp(8f),(width-panel.width-dp(8f)).coerceAtLeast(dp(8f)))
            panel.translationX=x
            panel.translationY=top
            panel.visibility=VISIBLE
            // Single quiet hairline from the actual roof/site to the attached compact card.
            val end=HologramPoint((x+panel.width/2f),attachment)
            stroke(dp(1.05f),alpha*.62f)
            canvas.drawLine(roof.x,roof.y,end.x,end.y,paint)
            return
        }
        if (buildingSelected || phase.beam <= 0f) return

        val label = TextUtils.ellipsize(o.name.uppercase(java.util.Locale.ROOT), text,
            (width - dp(44f)).coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()
        val half = (text.measureText(label) / 2f + dp(11f)).coerceAtMost(width / 2f - dp(8f))
        if (half <= 0f || height < dp(100f)) return
        val labelRise=if(camera.pitch<5.0)dp(47f) else dp(62f)
        val labelMinY = dp(56f).coerceAtMost(height-dp(45f))
        val labelMaxY = height - dp(45f)
        val desiredY = if (roof.y - labelRise >= labelMinY) roof.y - labelRise
            else if (roof.y < dp(56f)) roof.y + dp(42f) else labelMinY
        val labelY = desiredY.coerceIn(labelMinY, labelMaxY)
        val top = if (labelY < roof.y) labelY + dp(17f) else labelY - dp(17f)
        val tip = projectedTip(camera, scene, roof, top)
        val labelX = tip.x.coerceIn(half + dp(8f), width - half - dp(8f))
        val end = HologramPoint(labelX, top)
        drawBeam(canvas, roof, tip, end, phase.beam, alpha)

        if (phase.label <= 0f) return
        val rect = RectF(labelX - half, labelY - dp(13f), labelX + half, labelY + dp(13f))
        val labelAlpha = alpha * phase.label
        paint.style = Paint.Style.FILL
        paint.color = if(night)Color.rgb(5, 19, 29) else Color.rgb(220,235,240)
        paint.alpha = ((if(night)124 else 213) * labelAlpha).toInt()
        canvas.drawRoundRect(rect, dp(4f), dp(4f), paint)
        corners.rewind()
        corners.moveTo(rect.left, rect.top + dp(7f))
        corners.lineTo(rect.left, rect.top)
        corners.lineTo(rect.left + dp(8f), rect.top)
        corners.moveTo(rect.right - dp(8f), rect.bottom)
        corners.lineTo(rect.right, rect.bottom)
        corners.lineTo(rect.right, rect.bottom - dp(7f))
        stroke(dp(1f), labelAlpha * 0.87f)
        canvas.drawPath(corners, paint)
        text.color = ink
        text.alpha = (255 * labelAlpha).toInt()
        if(night)text.setShadowLayer(dp(4f),0f,0f,Color.argb((115*labelAlpha).toInt(),93,220,255))
        else text.clearShadowLayer()
        canvas.drawText(label, labelX, labelY - (text.ascent() + text.descent()) / 2f, text)
        if (interactive) labelHit = RectF(rect).apply { inset(-dp(6f), -dp(6f)) }
    }

    private fun drawFloatingMarkers(canvas:Canvas,camera:HologramCamera) {
        if(markerLayoutDirty) {
            markerHits=layoutMarkers(camera)
            markerLayoutDirty=false
        }
        val alpha=markerAlpha(if(current!=null).88f else 1f)
        for(hit in markerHits) {
            val marker=hit.marker
            val size=dp(if(marker.important)34f else 31f)*layoutScale/100f
            kitArt.draw(canvas,KitObjectiveCategory.of(marker.objective),hit.point.x,hit.point.y,size,alpha,isVisited(marker.objective.id),
                near=userPosition?.let {
                    GlobalObjectivePolicy.distanceMetres(it.latitude,it.longitude,marker.objective.latitude,marker.objective.longitude)<=KitObjectiveArtwork.NEAR_METRES
                }==true)
        }
    }

    private fun layoutMarkers(camera:HologramCamera):List<MarkerHit> {
        val rendered=ArrayList<MarkerHit>()
        val selected=current
        val selectedPoint=selected?.let {
            camera.project(it.building?.anchor?.latitude() ?: it.objective.latitude,it.building?.anchor?.longitude() ?: it.objective.longitude,(it.building?.height ?: 0.0)*camera.extrusionScale)
        }
        val separation=dp(MapMarkerPolicy.spacing(MapMarkerPolicy.mapZoom,false).toFloat())*maxOf(1f,layoutScale/100f)
        val selectionGap=dp(26f)
        fun closeTo(a:HologramPoint,b:HologramPoint,threshold:Float):Boolean {
            val x=a.x-b.x
            val y=a.y-b.y
            return x*x+y*y<threshold*threshold
        }
        for(marker in markers) {
            val o=marker.objective
            if(o.id==selected?.objective?.id)continue
            val ground=camera.project(marker.anchor?.latitude() ?: o.latitude,marker.anchor?.longitude() ?: o.longitude,marker.elevation) ?: continue
            val size=dp(if(marker.important)34f else 31f)*layoutScale/100f
            val point=HologramPoint(ground.x,ground.y-size*.43f)
            if(!inViewport(point,size*.5f))continue
            if(selectedPoint!=null && closeTo(point,selectedPoint,selectionGap))continue
            if(rendered.any {closeTo(point,it.point,separation)})continue
            rendered.add(MarkerHit(marker,point))
        }
        return rendered
    }

    private fun inViewport(point:HologramPoint,margin:Float):Boolean =
        point.x in -margin..(width+margin) && point.y in -margin..(height+margin)

    private val signalPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
    private val pulseFrame=Runnable{if(isShown)invalidate()}
    private fun drawEvents(canvas:Canvas,camera:HologramCamera) {
        val size=dp(34f)*layoutScale/100f
        if(eventLayoutDirty) {
            val groups=ArrayList<EventHit>()
            for(event in events) {
                val ground=camera.project(event.lat,event.lon,0.0) ?: continue
                val point=HologramPoint(ground.x,ground.y-size*.43f)
                if(!inViewport(point,size*.5f))continue
                val group=groups.firstOrNull {hypot(point.x-it.point.x,point.y-it.point.y)<dp(if(MapMarkerPolicy.mapZoom<13.0)66f else 46f)*maxOf(1f,layoutScale/100f)}
                if(group!=null)group.events.add(event)
                else groups.add(EventHit(GeoPoint(event.lat,event.lon),point,mutableListOf(event)))
            }
            eventHits=groups.filterNot {group->group.events.any {"event_"+it.id==current?.objective?.id}}
            eventLayoutDirty=false
        }
        val alpha=markerAlpha(1f)
        removeCallbacks(pulseFrame)
        if(eventHits.isEmpty() || alpha==0)return
        val now=System.currentTimeMillis()
        val animate=android.animation.ValueAnimator.areAnimatorsEnabled() && !MapMarkerPolicy.moving
        val phase=if(animate)(SystemClock.uptimeMillis()%2200L)/2200f else .36f
        var pulsing=false
        for(group in eventHits) {
            val state=group.events.minOf{EventPolicy.signal(it,now).ordinal}
            if(state==EventPolicy.Signal.EXPIRED.ordinal)continue
            val x=group.point.x;val y=group.point.y
            if(group.events.any{EventPolicy.upcoming(it,now)} && MapMarkerPolicy.pulseEnabled) {
                pulsing=true
                val live=state==EventPolicy.Signal.LIVE.ordinal
                signalPaint.color=when {live->Color.rgb(54,246,205);state==EventPolicy.Signal.TOMORROW.ordinal->Color.rgb(255,193,76);else->Color.rgb(153,127,255)}
                signalPaint.alpha=(alpha*if(state<=EventPolicy.Signal.TOMORROW.ordinal).9f else .58f).toInt()
                signalPaint.strokeWidth=dp(1.6f)
                canvas.drawCircle(x,y,size*.52f,signalPaint)
                signalPaint.alpha=(alpha*(1f-phase)*if(state<=EventPolicy.Signal.TOMORROW.ordinal).65f else .38f).toInt()
                signalPaint.strokeWidth=dp(2.4f)
                canvas.drawCircle(x,y,size*(.55f+phase*.29f),signalPaint)
            }
            kitArt.draw(canvas,"event",x,y,size,alpha)
        }
        if(animate && pulsing && isShown)postDelayed(pulseFrame,100L)
    }

    private fun drawArea(canvas:Canvas,camera:HologramCamera,area:DestinationArea,alpha:Float) {
        areaOutline.rewind()
        for(polygon in area.polygons) {
            areaPart.rewind()
            areaPart.fillType=Path.FillType.EVEN_ODD
            for(ring in polygon) {
                val vertices=ring.mapNotNull {camera.project(it.latitude(),it.longitude(),0.0)}
                if(vertices.size<4 || vertices.size!=ring.size)continue
                areaPart.moveTo(vertices[0].x,vertices[0].y)
                for(i in 1 until vertices.size)areaPart.lineTo(vertices[i].x,vertices[i].y)
                areaPart.close()
            }
            if(areaOutline.isEmpty)areaOutline.set(areaPart) else areaOutline.op(areaPart,Path.Op.UNION)
        }
        paint.style=Paint.Style.FILL
        paint.color=fillInk
        paint.alpha=(46*alpha).toInt()
        canvas.drawPath(areaOutline,paint)
        stroke(dp(if(night)3.6f else 3f),alpha*.23f)
        canvas.drawPath(areaOutline,paint)
        stroke(dp(1.45f),alpha*.97f)
        canvas.drawPath(areaOutline,paint)
    }

    private fun projectedTip(
        camera: HologramCamera, scene: BuildingHologram, roof: HologramPoint, endY: Float
    ): HologramPoint {
        // Search a point above the same geographic roof anchor, then adapt the short
        // screen-space lead only when the viewport or near-vertical view needs it.
        if (camera.pitch < 5.0 || endY >= roof.y) return HologramPoint(roof.x, endY)
        val lat = scene.building?.anchor?.latitude() ?: scene.objective.latitude
        val lon = scene.building?.anchor?.longitude() ?: scene.objective.longitude
        val base = (scene.building?.height ?: 0.0) * camera.extrusionScale
        var low = base
        var high = base + 1800.0
        var tip = roof
        repeat(12) {
            val mid = (low + high) / 2
            val p = camera.project(lat, lon, mid)
            if (p == null || p.y < endY || p.x !in dp(6f)..(width - dp(6f))) high = mid
            else { low = mid; tip = p }
        }
        return tip
    }

    private fun drawBeam(
        canvas: Canvas, roof: HologramPoint, tip: HologramPoint, end: HologramPoint,
        progress: Float, alpha: Float
    ) {
        val first = hypot(tip.x - roof.x, tip.y - roof.y)
        val second = hypot(end.x - tip.x, end.y - tip.y)
        var left = (first + second) * progress
        var from = roof
        var light = roof
        for ((p, length) in listOf(tip to first, end to second)) {
            if (length <= 0f) continue
            val fraction = (left / length).coerceIn(0f, 1f)
            light = HologramPoint(from.x + (p.x - from.x) * fraction, from.y + (p.y - from.y) * fraction)
            stroke(dp(3.5f), alpha * 0.12f)
            canvas.drawLine(from.x, from.y, light.x, light.y, paint)
            stroke(dp(1f), alpha * 0.67f)
            canvas.drawLine(from.x, from.y, light.x, light.y, paint)
            left -= length
            if (left <= 0f) break
            from = p
        }
        paint.style = Paint.Style.FILL
        paint.color = ink
        paint.alpha = ((if (progress < 1f) 250 else 155) * alpha).toInt()
        canvas.drawCircle(light.x, light.y, dp(if (progress < 1f) 2f else 1.3f), paint)
    }

    private fun stroke(width: Float, opacity: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = ink
        paint.alpha = (255 * opacity).toInt().coerceIn(0, 255)
    }
}
