package com.terraunlocked

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View

/** Four guardians, one for each kind of place. Places of another kind have no card. */
internal enum class PlaceGuardian(val title:String,val art:String,val bright:Int,val deep:Int,val paper:Int) {
    LAMPLIGHTER("The Lamplighter","tower",0xfff6d79c.toInt(),0xffa9793c.toInt(),0xff0c1424.toInt()),
    TIDE_KEEPER("The Tide Keeper","beach",0xffa7e4ef.toInt(),0xff3f8496.toInt(),0xff0a1626.toInt()),
    QUIET_STAG("The Quiet Stag","park",0xffcdeaa9.toInt(),0xff5c8a5a.toInt(),0xff0a1820.toInt()),
    POT_SPIRIT("The Pot Spirit","food",0xffffc59a.toInt(),0xffa8553a.toInt(),0xff180f1c.toInt());

    companion object {
        fun of(o:ReconObjective):PlaceGuardian?=when(KitObjectiveCategory.of(o)) {
            "tower"->LAMPLIGHTER
            "beach"->TIDE_KEEPER
            "park"->QUIET_STAG
            "food"->POT_SPIRIT
            else->if(LandmarkPolicy.tower(o))LAMPLIGHTER else null
        }
    }
}

/**
 * The card of a place. Until the place is visited only a light in the fog can be seen;
 * [clear] moves from the fog (0) to the guardian (1). A small card shows the picture only.
 */
internal class PlaceCardView(context:Context,private val guardian:PlaceGuardian,private val place:String,
    private val line:String,private val small:Boolean=false):View(context) {
    var clear=0f
        set(value) {field=value.coerceIn(0f,1f);describe();invalidate()}
    private val pictures=HashMap<String,Bitmap?>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text=TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val area=RectF()
    private val clip=Path()

    init {describe()}

    private fun describe() {
        contentDescription=if(clear>=1f)"Card of $place, ${guardian.title}" else "Card of $place, still in the fog"
    }

    override fun onMeasure(widthSpec:Int,heightSpec:Int) {
        val ratio=if(small)ART_WIDTH/ART_HEIGHT else WIDTH/HEIGHT
        var w=MeasureSpec.getSize(widthSpec)
        val h=MeasureSpec.getSize(heightSpec)
        if(MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED && w/ratio>h)w=(h*ratio).toInt()
        setMeasuredDimension(w,(w/ratio).toInt())
    }

    private fun picture(name:String)=pictures.getOrPut(name) {
        runCatching {
            context.assets.open("place-cards/$name.webp").use {
                BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply {inSampleSize=if(small)4 else 1})
            }
        }.getOrNull()
    }

    private fun drawPicture(canvas:Canvas,radius:Float) {
        canvas.save()
        clip.rewind();clip.addRoundRect(area,radius,radius,Path.Direction.CW)
        canvas.clipPath(clip)
        paint.shader=null;paint.style=Paint.Style.FILL
        for((name,strength) in listOf(guardian.art to clear,"fog" to 1f-clear)) {
            if(strength<=0f)continue
            paint.alpha=if(name=="fog")(strength*255).toInt() else 255
            picture(name)?.let {canvas.drawBitmap(it,null,area,paint)}
        }
        paint.alpha=255
        canvas.restore()
    }

    private fun frame(canvas:Canvas,radius:Float,stroke:Float) {
        paint.style=Paint.Style.STROKE;paint.strokeWidth=stroke
        paint.shader=LinearGradient(area.left,area.top,area.right,area.bottom,intArrayOf(
            KitChrome.mix(FOG_EDGE,guardian.bright,clear),KitChrome.mix(FOG_EDGE,guardian.deep,clear),
            KitChrome.mix(FOG_EDGE,guardian.bright,clear)),floatArrayOf(0f,.5f,1f),Shader.TileMode.CLAMP)
        canvas.drawRoundRect(area,radius,radius,paint)
        paint.shader=null
    }

    private fun write(canvas:Canvas,words:String,top:Float,size:Float,color:Int,lines:Int,style:Int=Typeface.NORMAL):Float {
        text.textSize=size;text.color=color;text.typeface=Typeface.create(Typeface.SERIF,style)
        val layout=StaticLayout.Builder.obtain(words,0,words.length,text,(WIDTH-44).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).setIncludePad(false).build()
        canvas.save();canvas.translate(22f,top);layout.draw(canvas);canvas.restore()
        return top+layout.height
    }

    override fun onDraw(canvas:Canvas) {
        if(small) {
            area.set(0f,0f,width.toFloat(),height.toFloat())
            val radius=width*.12f
            drawPicture(canvas,radius)
            val stroke=resources.displayMetrics.density*1.5f
            area.inset(stroke/2,stroke/2)
            frame(canvas,radius,stroke)
            return
        }
        val scale=width/WIDTH
        canvas.scale(scale,scale)
        area.set(0f,0f,WIDTH,HEIGHT)
        paint.shader=null;paint.style=Paint.Style.FILL
        paint.color=KitChrome.mix(FOG_PAPER,guardian.paper,clear)
        canvas.drawRoundRect(area,20f,20f,paint)
        area.inset(2f,2f)
        frame(canvas,18f,2.5f)
        area.set(16f,16f,16f+ART_WIDTH,16f+ART_HEIGHT)
        drawPicture(canvas,12f)
        frame(canvas,12f,1.2f)
        val met=clear>=.5f
        var y=write(canvas,place,404f,22f,KitChrome.mix(Color.rgb(198,209,228),Color.rgb(248,240,226),clear),2)
        y=write(canvas,if(met)guardian.title else "Its guardian is still in the fog",y+4f,14f,
            KitChrome.mix(Color.rgb(132,150,180),guardian.bright,clear),1)
        write(canvas,line,y+12f,15f,Color.rgb(213,221,235),3,Typeface.ITALIC)
    }

    companion object {
        private const val WIDTH=304f
        private const val HEIGHT=560f
        private const val ART_WIDTH=272f
        private const val ART_HEIGHT=372f
        private val FOG_EDGE=Color.rgb(74,98,140)
        private val FOG_PAPER=Color.rgb(12,20,36)
    }
}
