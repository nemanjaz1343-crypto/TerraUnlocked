package com.terraunlocked

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.PointF
import android.view.MotionEvent
import org.osmdroid.views.MapView
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.abs

/** Observe raw screen coordinates before osmdroid transforms them into map
 * coordinates. Keep the normal pinch/pan recognizer alive; never consume
 * touches just for rotation. Pointer IDs prevent a jump on finger changes. */
internal class FreeRotationMapView(context:Context,
    private val canRotate:()->Boolean,
    private val onRotate:()->Unit):MapView(context) {
    private val pitchMatrix = Matrix()
    private val inversePitch = Matrix()
    private var pitch = 0.0
    val hasPitch get() = pitch != 0.0
    private var pitchWidth = 0
    private var pitchHeight = 0
    private var first=-1
    private var second=-1
    private var previous:Float?=null
    private var pending=0f
    private var lastRender=0L
    private var twisting=false
    private val minSpan=24f*resources.displayMetrics.density

    private fun reset() {
        first=-1;second=-1;previous=null;pending=0f;lastRender=0L;twisting=false
    }

    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        var turn=0f
        if(!canRotate())reset()
        else when(event.actionMasked) {
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_CANCEL -> reset()
            MotionEvent.ACTION_POINTER_DOWN -> {
                if(event.pointerCount==2) {
                    reset()
                    first=event.getPointerId(0)
                    second=event.getPointerId(1)
                    previous=angle(event)
                } else reset()
            }
            MotionEvent.ACTION_MOVE -> {
                val next=angle(event)
                val before=previous
                previous=next
                if(next==null)pending=0f
                if(next!=null && before!=null) {
                    pending+=MapHeadingPolicy.shortestTurn(before,next)
                    if(!twisting && abs(pending)>=3f) {
                        twisting=true
                        onRotate()
                    }
                    if(twisting && event.eventTime-lastRender>=16L && abs(pending)>=.35f) {
                        turn=pending;pending=0f;lastRender=event.eventTime
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_UP -> {
                if(twisting)turn=pending
                reset()
            }
        }
        // Base dispatch still receives the full sequence (pinch, pan, taps).
        val handled=if(pitch==0.0) super.dispatchTouchEvent(event) else {
            val unprojected=MotionEvent.obtain(event)
            unprojected.transform(inversePitch)
            try {super.dispatchTouchEvent(unprojected)} finally {unprojected.recycle()}
        }
        if(turn!=0f && canRotate()) {
            setMapOrientation(MapHeadingPolicy.normalize(mapOrientation+turn),false)
            postInvalidateOnAnimation()
        }
        return handled
    }

    fun setPitchProjection(value:Double) {
        if(pitch==value && pitchWidth==width && pitchHeight==height)return
        pitch=if(height>0)value else 0.0
        pitchWidth=width
        pitchHeight=height
        if(pitch==0.0) {
            pitchMatrix.reset()
            inversePitch.reset()
        } else {
            pitchMatrix.setValues(HologramCamera(width,height,pitch,0.0,0.0,0.0,512.0).groundMatrix())
            pitchMatrix.invert(inversePitch)
        }
        invalidate()
    }

    fun toMapScreen(point:Point):PointF {
        val rotated=projection.rotateAndScalePoint(point.x,point.y,null)
        val xy=floatArrayOf(rotated.x.toFloat(),rotated.y.toFloat())
        pitchMatrix.mapPoints(xy)
        return PointF(xy[0],xy[1])
    }

    override fun dispatchDraw(canvas:Canvas) {
        val save=canvas.save()
        if(pitch!=0.0)canvas.concat(pitchMatrix)
        try {super.dispatchDraw(canvas)} finally {canvas.restoreToCount(save)}
    }

    private fun angle(event:MotionEvent):Float? {
        if(event.pointerCount!=2 || first<0 || second<0)return null
        val a=event.findPointerIndex(first)
        val b=event.findPointerIndex(second)
        if(a<0 || b<0)return null
        val x=event.getX(b)-event.getX(a)
        val y=event.getY(b)-event.getY(a)
        if(hypot(x.toDouble(),y.toDouble())<minSpan)return null
        return Math.toDegrees(atan2(y.toDouble(),x.toDouble())).toFloat()
    }
}
