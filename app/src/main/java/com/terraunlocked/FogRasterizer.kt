package com.terraunlocked

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

/**
 * Immutable map projection snapshot created on the UI thread *after* map
 * gestures settle. No MapView/Projection reference reaches the worker.
 * Rasterization and two-pass smoothing run on a dedicated background thread.
 */
internal data class FogProjectedPoint(
    val x:Float,val y:Float,val joinPrevious:Boolean
)
internal data class FogProjectedLine(
    val x1:Float,val y1:Float,val x2:Float,val y2:Float
)
/** Immutable, north-up Web Mercator ground grid. Map and Canvas never reach the worker. */
internal class FogGroundProjection(private val lat:Double,private val lon:Double,
    private val originX:Float,private val originY:Float,private val world:Double) {
    private fun mercator(latitude:Double):Double {
        val sine=kotlin.math.sin(Math.toRadians(latitude.coerceIn(-85.05112878,85.05112878)))
        return -kotlin.math.ln((1.0+sine)/(1.0-sine))/(4.0*Math.PI)
    }
    private val centerY=mercator(lat)
    /** Where a pixel of this grid lies in the whole world, in pixels. */
    fun worldX(x:Double)=(lon+180.0)/360.0*world+x-originX
    fun worldY(y:Double)=(centerY+.5)*world+y-originY
    fun project(latitude:Double,longitude:Double):FogProjectedPoint {
        val wrapped=((longitude-lon+540.0)%360.0)-180.0
        return FogProjectedPoint((originX+wrapped*world/360.0).toFloat(),
            (originY+(mercator(latitude)-centerY)*world).toFloat(),false)
    }
}

internal data class FogRasterInput(
    val width:Int,val height:Int,val pad:Int,
    val radiusPx:Float,
    val points:List<FogProjectedPoint>,
    val manualLines:List<FogProjectedLine>,
    val atmospheric:Boolean=false,
    val tones:FogTones=FogTones(0,0),
    /** Raster origin and map size in pixels of the whole world, so that the clouds stay in place on the ground. */
    val worldX:Double=0.0,val worldY:Double=0.0,val world:Double=1.0,
    /** Above 1 for a quick mask during a gesture. */
    val coarseness:Float=1f
)
internal data class FogTones(val fog:Int,val mist:Int) {
    /** Darkest to brightest cloud. */
    val scale by lazy {IntArray(256) {i->
        val t=(i-76).coerceIn(0,120)/120f
        val f=t*t*(3-2*t)*.62f
        fun channel(shift:Int)=((fog shr shift and 255)*(1-f)+(mist shr shift and 255)*f).toInt()
        (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }}
    val plain get()=scale[EVEN] or 0xff000000.toInt()
    companion object {const val EVEN=128}
}

/** Long, soft banks of mist fixed to the ground. New detail fades in while zooming. */
internal object FogClouds {
    private const val WIDTH=460.0
    private const val HEIGHT=170.0

    private fun lattice(x:Int,y:Int,octave:Int):Float {
        var h=x*374761393+y*668265263+octave*1274126177
        h=(h xor (h ushr 13))*1274126177
        return ((h xor (h ushr 16)) and 0xffff)/65535f
    }
    private fun noise(x:Double,y:Double,octave:Int):Float {
        val ix=floor(x).toInt();val iy=floor(y).toInt()
        val fx=(x-ix).toFloat();val fy=(y-iy).toFloat()
        val sx=fx*fx*(3-2*fx);val sy=fy*fy*(3-2*fy)
        val top=lattice(ix,iy,octave)*(1-sx)+lattice(ix+1,iy,octave)*sx
        val low=lattice(ix,iy+1,octave)*(1-sx)+lattice(ix+1,iy+1,octave)*sx
        return top*(1-sy)+low*sy
    }

    /** 0..1 at a point given in world pixels. */
    fun at(x:Double,y:Double,world:Double):Float {
        val level=kotlin.math.ln(world.coerceAtLeast(1.0))/kotlin.math.ln(2.0)
        val whole=floor(level).toInt()
        val part=(level-whole).toFloat()
        var sum=0f;var weights=0f
        for(j in 0..4) {
            val step=j-part
            val weight=when {step<0->1+step;step<=2->1/(1+step);else->(4-step).coerceIn(0f,1f)/3}
            if(weight<=0f)continue
            val scale=Math.pow(2.0,(whole+j).toDouble())/world
            sum+=weight*noise(x*scale/WIDTH,y*scale/HEIGHT,whole+j)
            weights+=weight
        }
        return sum/weights
    }
}
internal data class FogRasterOutput(val mask:Bitmap,val route:Bitmap?)

/** No Android UI thread operations are allowed inside render(). */
internal object FogRasterizer {
    private const val ROUTE_DIV=3f

    fun render(data:FogRasterInput,withRoute:Boolean=true):FogRasterOutput {
        val pad=data.pad
        val divisor=FogCachePolicy.rasterDivisor(data.radiusPx,data.width,data.height,pad)*data.coarseness
        val mw=((data.width+2*pad)/divisor).toInt().coerceAtLeast(1)
        val mh=((data.height+2*pad)/divisor).toInt().coerceAtLeast(1)
        val rw=((data.width+2*pad)/ROUTE_DIV).toInt().coerceAtLeast(1)
        val rh=((data.height+2*pad)/ROUTE_DIV).toInt().coerceAtLeast(1)
        val bmp=Bitmap.createBitmap(mw,mh,Bitmap.Config.ARGB_8888)
        val route=if(withRoute)Bitmap.createBitmap(rw,rh,Bitmap.Config.ARGB_8888) else null
        val c=Canvas(bmp)
        val routes=route?.let {Canvas(it)}
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
            color=Color.WHITE
            strokeJoin=Paint.Join.ROUND
            strokeCap=Paint.Cap.ROUND
        }
        val routeInk=Paint(Paint.ANTI_ALIAS_FLAG).apply{
            color=Color.WHITE
            style=Paint.Style.STROKE
            strokeWidth=(2.5f/ROUTE_DIV).coerceAtLeast(.85f)
            strokeCap=Paint.Cap.ROUND
        }
        val r=(data.radiusPx/divisor).coerceAtLeast(.24f)
        // Steps smaller than a fraction of the brush change no pixel; from afar a whole street is one step.
        val step=maxOf(.35f,r*.12f)*divisor
        var kept=-1
        for(i in data.points.indices) {
            val p=data.points[i]
            val from=kept
            if(p.joinPrevious && from>=0 && i<data.points.lastIndex && data.points[i+1].joinPrevious &&
                hypot(p.x-data.points[from].x,p.y-data.points[from].y)<step)continue
            kept=i
            val x=(p.x+pad)/divisor
            val y=(p.y+pad)/divisor
            paint.style=Paint.Style.FILL
            c.drawCircle(x,y,r,paint)
            if(from>=0 && p.joinPrevious) {
                val prior=data.points[from]
                paint.style=Paint.Style.STROKE
                paint.strokeWidth=r*2f
                c.drawLine((prior.x+pad)/divisor,
                    (prior.y+pad)/divisor,x,y,paint)
                routes?.drawLine((prior.x+pad)/ROUTE_DIV,
                    (prior.y+pad)/ROUTE_DIV,
                    (p.x+pad)/ROUTE_DIV,(p.y+pad)/ROUTE_DIV,routeInk)
            }
        }
        // Organic short-range bridges only; they change fog silhouette, not
        // GPS visit history or route lines. Spatial bucket avoids O(n²).
        val cell=(r*2.7f).coerceAtLeast(4f)
        val buckets=HashMap<Long,MutableList<Int>>()
        val sampled=HashSet<Long>()
        fun key(x:Int,y:Int)=(x.toLong() shl 32) xor (y.toLong() and 0xffffffffL)
        val bridge=Paint(Paint.ANTI_ALIAS_FLAG).apply{
            color=Color.WHITE
            style=Paint.Style.STROKE
            strokeWidth=r*1.85f
            strokeCap=Paint.Cap.ROUND
            strokeJoin=Paint.Join.ROUND
        }
        for(i in data.points.indices) {
            val p=data.points[i]
            val px=(p.x+pad)/divisor
            val py=(p.y+pad)/divisor
            // Repeated fixes in the same small raster cell have the same visual footprint.
            val spacing=(r*.22f).coerceAtLeast(1f)
            if(!sampled.add(key(floor(px/spacing).toInt(),floor(py/spacing).toInt())))continue
            val cx=floor(px/cell).toInt()
            val cy=floor(py/cell).toInt()
            val minDistance=4f*r*r
            val maxDistance=7.84f*r*r
            for(gx in cx-2..cx+2)for(gy in cy-2..cy+2) {
                // Dense repeated brush strokes can place thousands of
                // identical points in a cell; bridges only need local samples.
                for(index in buckets[key(gx,gy)].orEmpty()) {
                    val previous=data.points[index]
                    val qx=(previous.x+pad)/divisor
                    val qy=(previous.y+pad)/divisor
                    val dx=px-qx;val dy=py-qy
                    val distance=dx*dx+dy*dy
                    if(distance>minDistance && distance<=maxDistance)
                        c.drawLine(px,py,qx,qy,bridge)
                }
            }
            val bucket=buckets.getOrPut(key(cx,cy)){ArrayList()}
            if(bucket.size<8)bucket.add(i)
            else bucket[i%8]=i
        }
        for(line in data.manualLines) {
            val x=(line.x1+pad)/divisor
            val y=(line.y1+pad)/divisor
            val xx=(line.x2+pad)/divisor
            val yy=(line.y2+pad)/divisor
            paint.style=Paint.Style.STROKE
            paint.strokeWidth=r*2f
            c.drawLine(x,y,xx,yy,paint)
            paint.style=Paint.Style.FILL
            c.drawCircle(x,y,r,paint)
            c.drawCircle(xx,yy,r,paint)
            routes?.drawLine((line.x1+pad)/ROUTE_DIV,
                (line.y1+pad)/ROUTE_DIV,
                (line.x2+pad)/ROUTE_DIV,
                (line.y2+pad)/ROUTE_DIV,routeInk)
        }
        // Two bounded linear box-blur passes. This is intentionally outside
        // onDraw: the old implementation paused pan/pinch to do pixel loops.
        val pixels=IntArray(mw*mh)
        bmp.getPixels(pixels,0,mw,0,0,mw,mh)
        val intermediate=IntArray(mw*mh)
        // A minimum blur of 3 erased tiny reveals completely at wide zoom.
        val blur=FogCachePolicy.blurRadius(data.radiusPx,data.atmospheric,divisor)
        for(y in 0 until mh) {
            val offset=y*mw
            var sum=0
            for(x in 0..min(blur,mw-1))sum+=pixels[offset+x] ushr 24
            for(x in 0 until mw) {
                val count=min(mw-1,x+blur)-
                    (x-blur).coerceAtLeast(0)+1
                intermediate[offset+x]=sum/count
                val leave=x-blur
                val enter=x+blur+1
                if(leave>=0)sum-=pixels[offset+leave] ushr 24
                if(enter<mw)sum+=pixels[offset+enter] ushr 24
            }
        }
        // Vertical running sums in row-major order: sequential memory access,
        // no strided cache misses for every pixel.
        val sums=IntArray(mw)
        for(y in 0..min(blur,mh-1))for(x in 0 until mw)sums[x]+=intermediate[y*mw+x]
        // Clouds are soft: a coarse grid, interpolated, costs next to nothing.
        val coarse=8
        val gw=mw/coarse+2;val gh=mh/coarse+2
        val clouds=FloatArray(gw*gh) {i->
            FogClouds.at(data.worldX+(i%gw)*coarse*divisor,data.worldY+(i/gw)*coarse*divisor,data.world)*255
        }
        val tones=data.tones.scale
        for(y in 0 until mh) {
            val gy=y/coarse;val ty=(y%coarse)/coarse.toFloat()
            val count=min(mh-1,y+blur)-(y-blur).coerceAtLeast(0)+1
            val leave=y-blur
            val enter=y+blur+1
            val offset=y*mw
            for(x in 0 until mw) {
                val alpha=FogCachePolicy.revealAlpha(sums[x].toFloat()/count,data.radiusPx,data.atmospheric)
                // A wider, rounded fade hides the old raster's rectangular
                // footprint during large zoom changes and rotated views.
                val edge=minOf(x,y,mw-1-x,mh-1-y)
                val fogAlpha=FogCachePolicy.edgeFogAlpha(255-alpha,edge,(108f/divisor).toInt())
                val at=gy*gw+x/coarse;val tx=(x%coarse)/coarse.toFloat()
                // Everything beyond the raster repeats its border. Clouds dissolve before it, or they would be drawn out into rays.
                val cloud=FogCachePolicy.edgeCloud((clouds[at]*(1-tx)+clouds[at+1]*tx)*(1-ty)+(clouds[at+gw]*(1-tx)+clouds[at+gw+1]*tx)*ty,edge,(300f/divisor).toInt())
                pixels[offset+x]=(fogAlpha shl 24) or tones[cloud.toInt().coerceIn(0,255)]
                if(leave>=0)sums[x]-=intermediate[leave*mw+x]
                if(enter<mh)sums[x]+=intermediate[enter*mw+x]
            }
        }
        bmp.setPixels(pixels,0,mw,0,0,mw,mh)
        return FogRasterOutput(bmp,route)
    }
}

/** Pure geometry gates for deciding when a cached mask can be reused. */
internal object FogCachePolicy {
    /** Cloud tone 0..255 that settles into the even tone of the fog at the border of the raster. */
    fun edgeCloud(cloud:Float,edgeDistance:Int,feather:Int):Float {
        val t=(edgeDistance.toFloat()/feather.coerceAtLeast(1)).coerceIn(0f,1f)
        return FogTones.EVEN+(cloud-FogTones.EVEN)*t*t*(3f-2f*t)
    }
    fun edgeFogAlpha(alpha:Int,edgeDistance:Int,feather:Int=2):Int {
        val span=feather.coerceAtLeast(1)
        if(edgeDistance<=0)return 255
        if(edgeDistance>=span)return alpha
        // Fade to the uniform fog at the mask boundary instead of exposing
        // a straight rectangular edge when an old raster shrinks on zoom-out.
        val t=edgeDistance.toFloat()/span
        val blend=t*t*(3f-2f*t)
        return (255f+(alpha-255f)*blend).toInt().coerceIn(0,255)
    }
    fun staleFootprint(zoomDelta:Double,width:Float,height:Float,
        viewportWidth:Int,viewportHeight:Int):Boolean =
        zoomDelta < -.65 && (width<viewportWidth*1.15f || height<viewportHeight*1.15f)

    fun footprintConfidence(zoomDelta:Double,width:Float,height:Float,
        viewportWidth:Int,viewportHeight:Int):Float {
        if(zoomDelta>=-.20 || viewportWidth<=0 || viewportHeight<=0)return 1f
        val ratio=minOf(width/viewportWidth,height/viewportHeight)
        val t=((ratio-.85f)/.65f).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    // More samples at city/world scale, where the old 6px grid became visibly jagged.
    // Bound the worker allocation to about 1.1 million mask pixels.
    fun rasterDivisor(radiusPx:Float,width:Int,height:Int,pad:Int):Float {
        val target=if(radiusPx<18f)2.8f else 4f
        val total=(width+2.0*pad)*(height+2.0*pad)
        return maxOf(target,kotlin.math.sqrt(total/1_100_000.0).toFloat())
    }
    fun blurRadius(radiusPx:Float,atmospheric:Boolean=false,divisor:Float=6f):Int =
        if(atmospheric && radiusPx>=18f)(radiusPx*.95f/divisor).toInt().coerceIn(2,36)
        else (radiusPx*.65f/divisor).toInt().coerceIn(0,16)

    // Broad smoothstep instead of the previous steep threshold. Preserve
    // tiny marks at city/world scale and the existing classic mode.
    fun revealAlpha(coverage:Float,radiusPx:Float,atmospheric:Boolean):Int {
        if(!atmospheric || radiusPx<18f) {
            if(radiusPx<4f)return (coverage*1.15f).toInt().coerceIn(0,255)
            val t=((coverage-8f)/178f).coerceIn(0f,1f)
            return (255f*t*t*(3f-2f*t)).toInt().coerceIn(0,255)
        }
        val t=((coverage-8f)/170f).coerceIn(0f,1f)
        return (255f*t*t*(3f-2f*t)).toInt().coerceIn(0,255)
    }

    fun needsCameraRaster(zoomDelta:Double,shiftX:Float,shiftY:Float,pad:Int,scale:Float):Boolean =
        !zoomDelta.isFinite() || !scale.isFinite() || abs(zoomDelta)>.20 ||
            abs(shiftX)>pad*scale*.32f || abs(shiftY)>pad*scale*.32f

    fun needsFreshRaster(dataChanged:Boolean,zoomDelta:Double,
        shiftX:Float,shiftY:Float,pad:Int):Boolean =
        dataChanged || abs(zoomDelta)>.035 ||
            abs(shiftX)>pad*.30f || abs(shiftY)>pad*.30f
}
