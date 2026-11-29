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
    private val ink = Color.rgb(157, 235, 246)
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
        val camera = cameraProvider() ?: run {card?.visibility=INVISIBLE;return}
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
                paint.color=ink
                paint.style=Paint.Style.FILL
                paint.alpha=(32*alpha*phase.roof).toInt()
                canvas.drawPath(corners,paint)
            }
            outline.moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { outline.lineTo(it.x, it.y) }
            outline.close()
        }
        stroke(dp(4f), alpha * phase.roof * 0.12f)
        canvas.drawPath(outline, paint)
        stroke(dp(1f), alpha * phase.roof * 0.76f)
        canvas.drawPath(outline, paint)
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
        paint.color = Color.rgb(5, 19, 29)
        paint.alpha = (92 * labelAlpha).toInt()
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
        text.setShadowLayer(dp(4f), 0f, 0f, Color.argb((150 * labelAlpha).toInt(), 93, 220, 255))
        canvas.drawText(label, labelX, labelY - (text.ascent() + text.descent()) / 2f, text)
        if (interactive) labelHit = RectF(rect).apply { inset(-dp(6f), -dp(6f)) }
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
