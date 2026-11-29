package com.terraunlocked

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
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
    private val ink get() = if(night)Color.rgb(111,238,244) else Color.rgb(0,83,103)
    private val fillInk get() = if(night)Color.rgb(45,220,230) else Color.rgb(0,128,150)
    private val areaOutline = Path()
    private val areaPart = Path()
    private val markerPath = Path()
    private data class MarkerHit(val marker:FloatingObjective,val point:HologramPoint)
    private var markers:List<FloatingObjective> = emptyList()
    private var markerHits:List<MarkerHit> = emptyList()

    fun updateMarkers(value:List<FloatingObjective>) {
        if(value.isEmpty() && markers.isEmpty())return
        markers=value
        if(value.isEmpty())markerHits=emptyList()
        invalidate()
    }

    fun hitMarker(x:Float,y:Float):ReconObjective? =
        markerHits.minByOrNull {hypot(x-it.point.x,y-it.point.y)}
            ?.takeIf {hypot(x-it.point.x,y-it.point.y)<=dp(23f)}?.marker?.objective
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
    private var card: View? = null

    fun attachCard(view: View?) {
        card=view
        invalidate()
    }

    fun hitLabel(x:Float,y:Float):ReconObjective? =
        current?.objective?.takeIf {labelHit?.contains(x,y)==true}

    init {
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun update(building: BuildingHologram?) {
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

    fun hit(x: Float, y: Float): ReconObjective? {
        val roof = roofHit
        return current?.objective?.takeIf {
            labelHit?.contains(x, y) == true ||
                roof != null && hypot(x - roof.x, y - roof.y) < dp(20f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        labelHit = null
        roofHit = null
        val now = SystemClock.uptimeMillis()
        val fade = (1f - (now - dismissedAt) / HologramPhase.FADE_OUT.toFloat()).coerceIn(0f, 1f)
        if (fade <= 0f) previous = null
        val camera = cameraProvider() ?: run {card?.visibility=INVISIBLE;markerHits=emptyList();return}
        drawFloatingMarkers(canvas,camera)
        if(current==null)card?.visibility=INVISIBLE
        previous?.let { drawBuilding(canvas, camera, it, previousPhase, fade, false) }
        current?.let { drawBuilding(canvas, camera, it, HologramPhase.at(now - selectedAt), 1f, true) }
        if (previous != null || current != null && now - selectedAt < HologramPhase.DURATION) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawBuilding(
        canvas: Canvas, camera: HologramCamera, scene: BuildingHologram,
        phase: HologramPhase, alpha: Float, interactive: Boolean
    ) {
        val o = scene.objective
        val metres = (scene.building?.height ?: 0.0) * camera.extrusionScale
        val roof = camera.project(o.latitude, o.longitude, metres)
        if (roof==null || roof.x !in 0f..width.toFloat() || roof.y !in 0f..height.toFloat()) {
            if(interactive)card?.visibility=INVISIBLE
            return
        }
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
                paint.alpha=((if(night)74 else 100)*alpha*phase.roof).toInt()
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
            paint.alpha=((if(night)34 else 47)*alpha*phase.roof).toInt()
            canvas.drawPath(outline,paint)
        }
        stroke(dp(if(night)5f else 3f), alpha * phase.roof * if(night).24f else .10f)
        canvas.drawPath(outline, paint)
        stroke(dp(if(night)1.45f else 1.8f), alpha * phase.roof * .94f)
        canvas.drawPath(outline, paint)
        scene.area?.let {drawArea(canvas,camera,it,alpha*phase.roof)}
        val panel = if(interactive)card?.takeIf {it.width>0 && it.height>0} else null
        if(panel!=null) {
            val bottomLimit=(height-panel.height-dp(16f)).coerceAtLeast(dp(8f))
            val gap=if(camera.pitch<5.0)dp(24f) else (height*.21f).coerceIn(dp(44f),dp(140f))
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
            drawBeam(canvas,roof,tip,HologramPoint(x+panel.width/2f,attachment),1f,alpha)
            return
        }
        if (phase.beam <= 0f) return

        val label = TextUtils.ellipsize(o.name.uppercase(java.util.Locale.ROOT), text,
            (width - dp(44f)).coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()
        val half = (text.measureText(label) / 2f + dp(11f)).coerceAtMost(width / 2f - dp(8f))
        if (half <= 0f || height < dp(100f)) return
        val rise = if (camera.pitch < 5.0) dp(42f) else (height * 0.26f).coerceIn(dp(72f), dp(178f))
        val labelMinY = dp(56f).coerceAtMost(height-dp(45f))
        val labelMaxY = height - dp(45f)
        val desiredY = if (roof.y - rise >= labelMinY) roof.y - rise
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
        val rendered=ArrayList<MarkerHit>()
        val selected=current
        val selectedPoint=selected?.let {
            camera.project(it.objective.latitude,it.objective.longitude,(it.building?.height ?: 0.0)*camera.extrusionScale)
        }
        for(marker in markers) {
            val o=marker.objective
            val selectedPin=o.id==selected?.objective?.id
            if(selectedPin && (selected?.building!=null || selected?.area!=null))continue
            val ground=camera.project(o.latitude,o.longitude,marker.elevation) ?: continue
            val lift=if(marker.important)dp(7f) else dp(6f)
            val point=HologramPoint(ground.x,ground.y-lift)
            if(point.x !in dp(10f)..(width-dp(10f)) || point.y !in dp(10f)..(height-dp(10f)))continue
            if(!selectedPin && selectedPoint!=null && hypot(point.x-selectedPoint.x,point.y-selectedPoint.y)<dp(26f))continue
            if(rendered.any {hypot(point.x-it.point.x,point.y-it.point.y)<dp(34f)})continue
            val radius=dp(if(selectedPin)6.2f else if(marker.important)5.4f else 4.4f)
            val park=o.category=="NATURE"
            val color=if(selectedPin)ink else if(park) {
                if(night)Color.rgb(159,215,182) else Color.rgb(46,96,72)
            } else if(night)Color.rgb(146,217,227) else Color.rgb(28,82,102)
            paint.color=if(night)Color.rgb(6,24,35) else Color.rgb(234,245,245)
            paint.alpha=195
            paint.style=Paint.Style.FILL
            canvas.drawOval(point.x-radius*.88f,ground.y-radius*.24f,
                point.x+radius*.88f,ground.y+radius*.24f,paint)
            markerPath.rewind()
            markerPath.moveTo(point.x,point.y-radius)
            markerPath.lineTo(point.x+radius,point.y)
            markerPath.lineTo(point.x,point.y+radius)
            markerPath.lineTo(point.x-radius,point.y)
            markerPath.close()
            paint.color=color
            paint.alpha=if(marker.important)239 else 204
            canvas.drawPath(markerPath,paint)
            markerPath.rewind()
            markerPath.moveTo(point.x-radius,point.y)
            markerPath.lineTo(point.x+radius,point.y)
            markerPath.lineTo(point.x,point.y+radius)
            markerPath.close()
            paint.color=if(night)Color.rgb(45,93,111) else Color.rgb(14,53,68)
            paint.alpha=220
            canvas.drawPath(markerPath,paint)
            if(park) {
                paint.color=if(night)Color.rgb(235,255,240) else Color.rgb(214,241,226)
                canvas.drawCircle(point.x,point.y-dp(.8f),dp(1.15f),paint)
            }
            rendered.add(MarkerHit(marker,point))
        }
        markerHits=rendered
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
        paint.alpha=((if(night)57 else 76)*alpha).toInt()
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
        val lat = scene.objective.latitude
        val lon = scene.objective.longitude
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
