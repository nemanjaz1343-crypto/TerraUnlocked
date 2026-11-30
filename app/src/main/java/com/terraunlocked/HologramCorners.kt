package com.terraunlocked

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

internal class HologramCorners(private val density:Float,color:Int):Drawable() {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color=color
        style=Paint.Style.STROKE
        strokeWidth=density
    }

    override fun draw(canvas:Canvas) {
        val pad=density*1.5f
        val size=density*8f
        val left=bounds.left+pad
        val right=bounds.right-pad
        val top=bounds.top+pad
        val bottom=bounds.bottom-pad
        if(right-left<size*2 || bottom-top<size*2)return
        val saved=canvas.save()
        canvas.clipRect(bounds)
        canvas.drawLines(floatArrayOf(
            left,top+size,left,top, left,top,left+size,top,
            right-size,top,right,top, right,top,right,top+size,
            left,bottom-size,left,bottom, left,bottom,left+size,bottom,
            right-size,bottom,right,bottom, right,bottom,right,bottom-size
        ),paint)
        canvas.restoreToCount(saved)
    }

    override fun setAlpha(alpha:Int) {paint.alpha=alpha;invalidateSelf()}
    override fun setColorFilter(colorFilter:ColorFilter?) {paint.colorFilter=colorFilter;invalidateSelf()}
    @Deprecated("Deprecated Android API")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
}
