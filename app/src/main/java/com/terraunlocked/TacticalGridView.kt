package com.terraunlocked

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/** Screen-relative reference grid. Never captures touch or modifies map coordinates. */
internal class TacticalGridView(context:Context):View(context) {
    private val density=resources.displayMetrics.density
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    init {
        isClickable=false
        isFocusable=false
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val w=width.toFloat();val h=height.toFloat()
        if(w<=0f || h<=0f)return
        val stepX=w/8f;val stepY=h/6f
        val color=ExpeditionThemes.current.light
        ink.style=Paint.Style.STROKE
        ink.color=(color and 0xffffff) or (38 shl 24)
        ink.strokeWidth=(density*.55f).coerceAtLeast(1f)
        for(i in 1..7)canvas.drawLine(i*stepX,0f,i*stepX,h,ink)
        for(i in 1..5)canvas.drawLine(0f,i*stepY,w,i*stepY,ink)
        ink.style=Paint.Style.FILL
        ink.textSize=9f*density
        ink.typeface=Typeface.MONOSPACE
        ink.textAlign=Paint.Align.CENTER
        ink.color=(color and 0xffffff) or (156 shl 24)
        ink.setShadowLayer(density,0f,0f,Color.argb(150,0,0,0))
        for(i in 0..7) {
            val text=('A'+i).toString()
            val x=(i+.5f)*stepX
            canvas.drawText(text,x,11f*density,ink)
            canvas.drawText(text,x,h-4f*density,ink)
        }
        for(i in 0..5) {
            val text=(i+1).toString()
            val y=(i+.5f)*stepY+3f*density
            canvas.drawText(text,8f*density,y,ink)
            canvas.drawText(text,w-8f*density,y,ink)
        }
        ink.clearShadowLayer()
    }
}
