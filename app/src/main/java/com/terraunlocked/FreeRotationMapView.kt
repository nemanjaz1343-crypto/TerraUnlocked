package com.terraunlocked

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Point
import android.graphics.PointF
import android.view.MotionEvent
import org.osmdroid.views.MapView
import kotlin.math.atan2
import kotlin.math.hypot

/** Classifies a two-finger gesture in screen coordinates before sending a pinch to osmdroid. */
internal class FreeRotationMapView(context:Context,
    private val canRotate:()->Boolean,
    private val canTilt:()->Boolean,
    private val onRotate:()->Unit,
    private val onTilt:(Float)->Unit,
    private val onTouch:()->Unit={},
    private val onMove:()->Unit={}):MapView(context) {
    private val pitchMatrix = Matrix()
    private val inversePitch = Matrix()
    private var pitch = 0.0
    val actualPitch get()=pitch
    private val framePitch=Matrix()
    private val groundToViewport=Matrix()
    private val viewportToGround=Matrix()
    private val viewportShader=Matrix()
    private var pitchWidth = 0
    private var pitchHeight = 0
    private data class Fingers(val span:Float,val angle:Float,val x:Float,val y:Float)
    private var first=-1
    private var second=-1
    private var start:Fingers?=null
    private var previous:Fingers?=null
    private var initialMulti:MotionEvent?=null
    private var gesture=TwoFingerGesture.WAIT
    private var swallowUntilUp=false
    private var screenDownTime=-1L
    private val screenDown=PointF()
    private var moved=false
    private val slop=9f*resources.displayMetrics.density

    private fun reset() {
        initialMulti?.recycle()
        initialMulti=null
        first=-1;second=-1;start=null;previous=null
        gesture=TwoFingerGesture.WAIT
        swallowUntilUp=false
    }

    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        val action=event.actionMasked
        if(action==MotionEvent.ACTION_DOWN) {
            reset()
            screenDownTime=event.downTime
            screenDown.set(event.x,event.y)
            moved=false
            onTouch()
        } else if(!moved && (action==MotionEvent.ACTION_POINTER_DOWN || action==MotionEvent.ACTION_MOVE &&
                hypot(event.x-screenDown.x,event.y-screenDown.y)>slop)) {
            moved=true
            onMove()
        }
        if(swallowUntilUp) {
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)reset()
            return true
        }
        if(!canRotate() && start==null)return forward(event)
        when(action) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if(event.pointerCount==2) {
                    first=event.getPointerId(0);second=event.getPointerId(1)
                    start=fingers(event);previous=start
                    if(start!=null) {
                        initialMulti=MotionEvent.obtain(event)
                        return true
                    }
                } else if(gesture!=TwoFingerGesture.ZOOM && start!=null) {
                    cancelBase(event)
                    swallowUntilUp=true
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val from=start
                val next=fingers(event)
                if(from!=null && next!=null) {
                    if(gesture==TwoFingerGesture.WAIT) {
                        val twist=MapHeadingPolicy.shortestTurn(from.angle,next.angle)
                        gesture=FreeCameraGesture.classify(next.span-from.span,
                            Math.toRadians(twist.toDouble()).toFloat()*from.span*.5f,
                            next.x-from.x,if(canTilt())next.y-from.y else 0f,slop)
                        if(gesture==TwoFingerGesture.WAIT)return true
                        if(gesture==TwoFingerGesture.ZOOM)initialMulti?.let(::forward)
                        else {cancelBase(event);onRotate()}
                        initialMulti?.recycle()
                        initialMulti=null
                    }
                    val before=previous ?: from
                    previous=next
                    when(gesture) {
                        TwoFingerGesture.ZOOM -> return forward(event)
                        TwoFingerGesture.ROTATE -> {
                            val turn=MapHeadingPolicy.shortestTurn(before.angle,next.angle)
                            setMapOrientation(MapHeadingPolicy.normalize(mapOrientation+turn),false)
                            postInvalidateOnAnimation()
                        }
                        TwoFingerGesture.TILT -> onTilt(next.y-before.y)
                        else -> Unit
                    }
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if(start!=null) {
                if(gesture==TwoFingerGesture.ZOOM) {
                    reset()
                    return forward(event)
                }
                if(gesture==TwoFingerGesture.WAIT)cancelBase(event)
                swallowUntilUp=true
                return true
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                reset()
                return forward(event)
            }
        }
        return forward(event)
    }

    private fun cancelBase(event:MotionEvent) {
        val cancel=MotionEvent.obtain(event)
        cancel.action=MotionEvent.ACTION_CANCEL
        try {forward(cancel)} finally {cancel.recycle()}
    }

    private fun forward(event:MotionEvent):Boolean {
        if(pitch==0.0)return super.dispatchTouchEvent(event)
        val unprojected=MotionEvent.obtain(event)
        unprojected.transform(inversePitch)
        return try {super.dispatchTouchEvent(unprojected)} finally {unprojected.recycle()}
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

    fun screenTouch(event:MotionEvent):PointF =
        if(event.downTime==screenDownTime)PointF(screenDown.x,screenDown.y)
        else toMapScreen(event.x,event.y)

    fun toMapScreen(point:Point):PointF = toMapScreen(point.x.toFloat(),point.y.toFloat())

    fun toMapScreen(x:Float,y:Float):PointF {
        val xy=floatArrayOf(x,y)
        if(mapOrientation!=0f)projection.scaleRotateCanvasMatrix.mapPoints(xy)
        pitchMatrix.mapPoints(xy)
        return PointF(xy[0],xy[1])
    }

    fun drawInViewport(canvas:Canvas,draw:()->Unit) {
        groundToViewport.set(framePitch)
        if(mapOrientation!=0f)groundToViewport.preConcat(projection.scaleRotateCanvasMatrix)
        if(!groundToViewport.invert(viewportToGround))return
        val save=canvas.save()
        try {
            canvas.concat(viewportToGround)
            draw()
        } finally {
            canvas.restoreToCount(save)
        }
    }

    fun drawGroundPaint(canvas:Canvas,paint:Paint,shader:Shader?=null,local:Matrix?=null,screenOffsetY:Float=0f) {
        drawInViewport(canvas) {
            try {
                if(shader!=null && local!=null) {
                    viewportShader.setConcat(groundToViewport,local)
                    if(screenOffsetY!=0f)viewportShader.postTranslate(0f,screenOffsetY)
                    shader.setLocalMatrix(viewportShader)
                    paint.shader=shader
                }
                // drawPaint covers the entire current clip regardless of the
                // camera's perspective transform. A projected rect can flash
                // as a diamond when the raster is replaced during rotation.
                canvas.drawPaint(paint)
            } finally {
                paint.shader=null
            }
        }
    }

    override fun dispatchDraw(canvas:Canvas) {
        val save=canvas.save()
        framePitch.set(pitchMatrix)
        if(!framePitch.isIdentity)canvas.concat(framePitch)
        try {super.dispatchDraw(canvas)} finally {canvas.restoreToCount(save)}
    }

    private fun fingers(event:MotionEvent):Fingers? {
        if(event.pointerCount!=2 || first<0 || second<0)return null
        val a=event.findPointerIndex(first)
        val b=event.findPointerIndex(second)
        if(a<0 || b<0)return null
        val ax=event.getX(a);val ay=event.getY(a)
        val bx=event.getX(b);val by=event.getY(b)
        val span=hypot(bx-ax,by-ay)
        if(span<slop)return null
        return Fingers(span,Math.toDegrees(atan2((by-ay).toDouble(),(bx-ax).toDouble())).toFloat(),
            (ax+bx)*.5f,(ay+by)*.5f)
    }
}
