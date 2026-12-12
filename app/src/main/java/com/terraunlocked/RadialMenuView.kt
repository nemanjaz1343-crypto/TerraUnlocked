package com.terraunlocked

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.view.Gravity
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils

internal class RadialMenuView(
    context: Context,
    private val anchor: PointF,
    onDismiss: () -> Unit,
    onChoice: (Int) -> Unit
) : FrameLayout(context) {
    private val theme = ExpeditionThemes.current
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Path()
    private val panel: ScrollView
    private var phase = 0f
    private val animation = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 260L
        interpolator = DecelerateInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            panelProgress()
        }
    }

    init {
        setWillNotDraw(false)
        setOnClickListener { onDismiss() }
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(6), dp(7), dp(6))
        }
        val options = listOf("Mark as visited", "Photo", "Search", "Drop a pin", ExpeditionWording.measure, "Write a note", "Add objective")
        options.chunked(2).forEachIndexed { rowIndex, labels ->
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
            for ((column, label) in labels.withIndex()) {
                val button = Button(context).apply {
                    text = label
                    isAllCaps = false
                    textSize = 13f
                    setTextColor(theme.light)
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                    minWidth = 0
                    minimumWidth = 0
                    minimumHeight = dp(48)
                    background = KitChrome.capsule(theme, false, dp(9).toFloat())
                    setOnClickListener { onChoice(rowIndex * 2 + column) }
                }
                row.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            rows.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        panel = ScrollView(context).apply {
            isClickable = true
            background = KitChrome.capsule(theme, false, dp(13).toFloat())
            foreground = HologramCorners(resources.displayMetrics.density, theme.accent)
            addView(rows)
        }
        addView(panel, LayoutParams(-2, -2))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        panel.measure(MeasureSpec.makeMeasureSpec(minOf(dp(248), (w - dp(16)).coerceAtLeast(1)), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((h - dp(16)).coerceAtLeast(1), MeasureSpec.AT_MOST))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val inset = dp(8)
        val gap = dp(58)
        val w = panel.measuredWidth
        val h = panel.measuredHeight
        val above = anchor.y >= h + gap + inset
        val left = (anchor.x.toInt() - w / 2).coerceIn(inset, (width - w - inset).coerceAtLeast(inset))
        val top = (if (above) anchor.y.toInt() - h - gap else anchor.y.toInt() + gap)
            .coerceIn(inset, (height - h - inset).coerceAtLeast(inset))
        panel.layout(left, top, left + w, top + h)
        panel.pivotX = (anchor.x - left).coerceIn(0f, w.toFloat())
        panel.pivotY = if (top <= anchor.y) h.toFloat() else 0f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (ValueAnimator.areAnimatorsEnabled()) {
            phase = 0f
            panelProgress()
            animation.start()
        } else {
            phase = 1f
            panelProgress()
        }
    }

    override fun onDetachedFromWindow() {
        animation.cancel()
        super.onDetachedFromWindow()
    }

    private fun panelProgress() {
        val open = ((phase - .37f) / .63f).coerceIn(0f, 1f)
        panel.visibility = if (open > 0f) VISIBLE else INVISIBLE
        panel.alpha = open
        panel.scaleX = .93f + .07f * open
        panel.scaleY = .93f + .07f * open
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val x = anchor.x
        val y = anchor.y
        val lift = (phase / .37f).coerceIn(0f, 1f)
        val tip = y - dp(17) * lift
        val size = dp(9) * lift
        val endX = x.coerceIn(panel.left.toFloat(), panel.right.toFloat())
        val endY = if (panel.top <= y) panel.bottom.toFloat() else panel.top.toFloat()
        val beam = ((phase - .16f) / .42f).coerceIn(0f, 1f)
        val bx = x + (endX - x) * beam
        val by = tip + (endY - tip) * beam
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = ColorUtils.setAlphaComponent(theme.accent, 46)
        paint.strokeWidth = dp(5).toFloat()
        canvas.drawLine(x, tip, bx, by, paint)
        paint.color = ColorUtils.setAlphaComponent(theme.accent, 205)
        paint.strokeWidth = dp(1).coerceAtLeast(1).toFloat()
        canvas.drawLine(x, tip, bx, by, paint)
        paint.style = Paint.Style.STROKE
        canvas.drawOval(x - size, y - size / 3, x + size, y + size / 3, paint)
        paint.style = Paint.Style.FILL
        facet(canvas, theme.accent, x, tip, x - size, tip - size / 2, x, tip - size * 1.6f)
        facet(canvas, ColorUtils.blendARGB(theme.accent, theme.raised, .48f),
            x, tip, x + size, tip - size / 2, x, tip - size * 1.6f)
        facet(canvas, ColorUtils.blendARGB(theme.accent, Color.WHITE, .45f),
            x - size, tip - size / 2, x + size, tip - size / 2, x, tip - size * 1.6f)
    }

    private fun facet(canvas: Canvas, color: Int, ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float) {
        face.rewind()
        face.moveTo(ax, ay)
        face.lineTo(bx, by)
        face.lineTo(cx, cy)
        face.close()
        paint.color = color
        canvas.drawPath(face, paint)
    }
}
