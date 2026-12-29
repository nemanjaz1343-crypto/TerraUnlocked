package com.terraunlocked

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** What a mark on the map says. [icon] is the text kept in notes and backups, so their format is unchanged. */
internal enum class FieldMark(val icon:String,val title:String,val line:String) {
    WORTH("★","Worth it","Some corners earn a second look."),
    AGAIN("↻","Return","Not finished here yet."),
    TABLE("♨","Table","Come hungry. Leave slowly."),
    LOOKOUT("☀","Lookout","The city shows more than it means to."),
    HIDDEN("◐","Hidden","Easy to miss. That is the point."),
    NOTE("✎","Note","Write it down before it fades."),
    PLACE("◆","Marked place",""),
    VISITED("⚑","Visited",""),
    PHOTO("▣","Photo",""),
    VOICE("●","Voice memo",""),
    VIDEO("▶","Video","");

    companion object {
        /** The ones offered when a new mark is left. */
        val choices=listOf(WORTH,AGAIN,TABLE,LOOKOUT,HIDDEN,NOTE)

        /** A chosen sign wins; otherwise the kind of the entry decides. Signs of earlier versions keep a meaning. */
        fun of(icon:String,kind:String):FieldMark=choices.find {it.icon==icon} ?: when(kind) {
            "CHECKPOINT"->VISITED
            "MEMORY"->NOTE
            "PHOTO"->PHOTO
            "VOICE"->VOICE
            "VIDEO"->VIDEO
            else->PLACE
        }

        fun of(note:FieldNote)=of(note.icon,note.kind)
    }
}

/** A fine instrument standing on the map: a needle on the exact spot, a graduated ring around it, the sign above. */
internal class FieldMarkArt(context:Context) {
    private val density=context.resources.displayMetrics.density
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val box=RectF()
    private val ring=DashPathEffect(floatArrayOf(22f,6f),0f)
    private val ticks=DashPathEffect(floatArrayOf(.9f,5.3f),0f)

    private fun fill(color:Int,alpha:Int) {ink.style=Paint.Style.FILL;ink.pathEffect=null;ink.color=color;ink.alpha=alpha}
    private fun line(color:Int,width:Float,alpha:Int) {
        ink.style=Paint.Style.STROKE;ink.pathEffect=null;ink.strokeWidth=width;ink.strokeCap=Paint.Cap.BUTT;ink.color=color;ink.alpha=alpha
    }

    /** The point ([x],[y]) is the place itself. [small] leaves out the ring while the map is seen from afar. */
    fun draw(canvas:Canvas,x:Float,y:Float,mark:FieldMark,scale:Float=1f,alpha:Int=255,small:Boolean=false,night:Boolean=MapMarkerPolicy.night) {
        val light=if(night)LIGHT else DARK
        val metal=if(night)BRASS else DARK
        canvas.save()
        canvas.translate(x,y)
        canvas.scale(density*scale,density*scale)
        if(!small) {
            box.set(-19f,-6.5f,19f,6.5f)
            fill(if(night)BRASS else PAPER,alpha*(if(night)34 else 120)/255);canvas.drawOval(box,ink)
            line(metal,1.1f,alpha);ink.pathEffect=ring;canvas.drawOval(box,ink)
            box.set(-25f,-8.6f,25f,8.6f)
            line(metal,2.4f,alpha*200/255);ink.pathEffect=ticks;canvas.drawOval(box,ink)
        }
        line(light,1.2f,alpha);canvas.drawLine(0f,0f,0f,-HEAD+RADIUS,ink)
        path.rewind();path.moveTo(0f,2f);path.lineTo(-2.2f,-4f);path.lineTo(2.2f,-4f);path.close()
        fill(light,alpha);canvas.drawPath(path,ink)
        fill(if(night)NIGHT else PAPER,alpha*238/255);canvas.drawCircle(0f,-HEAD,RADIUS,ink)
        box.set(-RADIUS,-HEAD-RADIUS,RADIUS,-HEAD+RADIUS)
        line(metal,1.3f,alpha)
        // Three arcs with gaps, like the frame of a lens.
        canvas.drawArc(box,225f,90f,false,ink);canvas.drawArc(box,12f,66f,false,ink);canvas.drawArc(box,102f,66f,false,ink)
        canvas.translate(0f,-HEAD);canvas.scale(.82f,.82f)
        sign(canvas,mark,light,alpha)
        canvas.restore()
    }

    /** A mark that has no room for its sign yet. */
    fun dot(canvas:Canvas,x:Float,y:Float,night:Boolean=MapMarkerPolicy.night) {
        fill(if(night)NIGHT else PAPER,235);canvas.drawCircle(x,y,4.6f*density,ink)
        fill(if(night)BRASS else DARK,255);canvas.drawCircle(x,y,2.8f*density,ink)
    }

    /** The sign alone, within -10..10, on a canvas that is already scaled. */
    fun sign(canvas:Canvas,mark:FieldMark,color:Int,alpha:Int=255) {
        path.rewind()
        when(mark) {
            FieldMark.WORTH->{
                path.moveTo(0f,-10f);path.lineTo(1.7f,-1.7f);path.lineTo(10f,0f);path.lineTo(1.7f,1.7f);path.lineTo(0f,10f)
                path.lineTo(-1.7f,1.7f);path.lineTo(-10f,0f);path.lineTo(-1.7f,-1.7f);path.close()
                fill(color,alpha);canvas.drawPath(path,ink)
            }
            FieldMark.AGAIN->{
                box.set(-8f,-8f,8f,8f)
                line(color,1.6f,alpha);canvas.drawArc(box,10f,300f,false,ink)
                path.moveTo(8.4f,-10f);path.lineTo(8.4f,-3f);path.lineTo(1.6f,-3f);path.close()
                fill(color,alpha);canvas.drawPath(path,ink)
            }
            FieldMark.TABLE->{
                path.moveTo(-7f,0f);path.lineTo(7f,0f);path.lineTo(3f,6.5f);path.lineTo(-3f,6.5f);path.close()
                fill(color,alpha);canvas.drawPath(path,ink)
                line(color,1.4f,alpha);canvas.drawLine(-10f,0f,10f,0f,ink);canvas.drawLine(-4.5f,8.6f,4.5f,8.6f,ink)
                path.rewind();path.moveTo(0f,-2.8f);path.cubicTo(-3.6f,-5.4f,3.6f,-7.4f,0f,-10f);canvas.drawPath(path,ink)
            }
            FieldMark.LOOKOUT->{
                line(color,1.5f,alpha);canvas.drawLine(-10f,5f,10f,5f,ink)
                canvas.drawLine(0f,-4f,0f,-9.5f,ink);canvas.drawLine(-6f,-1.5f,-9.8f,-5.3f,ink);canvas.drawLine(6f,-1.5f,9.8f,-5.3f,ink)
                box.set(-5.5f,-.5f,5.5f,10.5f)
                fill(color,alpha);canvas.drawArc(box,180f,180f,true,ink)
            }
            FieldMark.HIDDEN->{
                line(color,1.5f,alpha);canvas.drawCircle(0f,0f,8.5f,ink)
                box.set(-8.5f,-8.5f,8.5f,8.5f);path.arcTo(box,90f,180f,true)
                path.quadTo(-7f,0f,0f,8.5f);path.close()
                fill(color,alpha);canvas.drawPath(path,ink)
            }
            FieldMark.NOTE->{
                line(color,1.7f,alpha)
                canvas.drawLine(-8f,-6f,8f,-6f,ink);canvas.drawLine(-8f,0f,8f,0f,ink);canvas.drawLine(-8f,6f,2f,6f,ink)
            }
            FieldMark.PLACE->{fill(color,alpha);canvas.drawCircle(0f,0f,3.4f,ink);line(color,1.2f,alpha*170/255);canvas.drawCircle(0f,0f,7.5f,ink)}
            FieldMark.VISITED->{
                path.moveTo(-8f,0f);path.lineTo(-2.5f,6f);path.lineTo(8.5f,-6.5f)
                line(color,2f,alpha);canvas.drawPath(path,ink)
            }
            FieldMark.PHOTO->{
                box.set(-9.5f,-7f,9.5f,7f);line(color,1.4f,alpha);canvas.drawRect(box,ink)
                path.moveTo(-9.5f,7f);path.lineTo(-2f,-1f);path.lineTo(3f,4f);path.lineTo(5.5f,1.5f);path.lineTo(9.5f,7f);path.close()
                fill(color,alpha);canvas.drawPath(path,ink)
            }
            FieldMark.VOICE->{
                line(color,1.8f,alpha)
                floatArrayOf(3f,8f,5f,9f,3.5f).forEachIndexed {i,h->canvas.drawLine(-8f+i*4f,-h,-8f+i*4f,h,ink)}
            }
            FieldMark.VIDEO->{path.moveTo(-5f,-8f);path.lineTo(9f,0f);path.lineTo(-5f,8f);path.close();fill(color,alpha);canvas.drawPath(path,ink)}
        }
    }

    companion object {
        /** Height of the sign above the place, and its radius, in dp. */
        const val HEAD=34f
        const val RADIUS=14.5f
        const val LIGHT=0xFFF4E6C8.toInt()
        const val BRASS=0xFFD3A55F.toInt()
        const val NIGHT=0xFF0C1424.toInt()
        const val DARK=0xFF121A28.toInt()
        const val PAPER=0xFFFFF6E2.toInt()
    }
}

/** One of the signs to choose from. */
internal class FieldMarkButton(context:Context,private val mark:FieldMark):View(context) {
    private val art=FieldMarkArt(context)
    private val density=resources.displayMetrics.density
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)

    init {contentDescription=mark.title;isClickable=true;isFocusable=true}

    override fun setSelected(selected:Boolean) {super.setSelected(selected);invalidate()}

    override fun onDraw(canvas:Canvas) {
        val radius=8*density
        ink.style=if(isSelected)Paint.Style.FILL else Paint.Style.STROKE
        ink.strokeWidth=density
        ink.color=if(isSelected)FieldMarkArt.LIGHT else Color.argb(90,211,165,95)
        canvas.drawRoundRect(density,density,width-density,height-density,radius,radius,ink)
        canvas.save();canvas.translate(width/2f,height/2f);canvas.scale(density*1.05f,density*1.05f)
        art.sign(canvas,mark,if(isSelected)FieldMarkArt.DARK else FieldMarkArt.LIGHT)
        canvas.restore()
    }
}
