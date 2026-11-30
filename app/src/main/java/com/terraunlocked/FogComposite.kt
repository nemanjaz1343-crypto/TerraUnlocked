package com.terraunlocked

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/** Paint the non-overlapping complement of the mask inside the viewport. */
internal object FogComposite {
    fun drawOutside(canvas:Canvas,viewport:RectF,mask:RectF,paint:Paint) {
        if(mask.top>viewport.top)
            canvas.drawRect(viewport.left,viewport.top,viewport.right,mask.top,paint)
        if(mask.bottom<viewport.bottom)
            canvas.drawRect(viewport.left,mask.bottom,viewport.right,viewport.bottom,paint)
        if(mask.left>viewport.left)
            canvas.drawRect(viewport.left,mask.top,mask.left,mask.bottom,paint)
        if(mask.right<viewport.right)
            canvas.drawRect(mask.right,mask.top,viewport.right,mask.bottom,paint)
    }
}
