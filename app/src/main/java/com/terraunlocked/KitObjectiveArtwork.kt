package com.terraunlocked

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Color
import android.graphics.Path

internal object KitObjectiveCategory {
    val names=listOf("landmark","beach","park","food","event","viewpoint","camp","tower","attraction","water")

    fun of(o:ReconObjective):String {
        val tag=o.brief.removePrefix("OpenStreetMap • ").trim().lowercase()
        return when {
            FoodPricePolicy.isFood(o.category) -> "food"
            o.category.startsWith("EVENT_") -> "event"
            o.id.startsWith("hotel_beach_") || tag in setOf("beach","coastline") || o.id=="marinabeach" -> "beach"
            tag=="camp_site" || tag=="caravan_site" -> "camp"
            tag=="viewpoint" -> "viewpoint"
            tag in setOf("water","lake","reservoir","spring","waterfall") -> "water"
            tag=="tower" || o.id in setOf("almas","frame","burj","burjkhalifa") -> "tower"
            tag in setOf("peak","monument","memorial") || o.category=="HERITAGE" -> "landmark"
            tag in setOf("park","garden","nature_reserve","recreation_ground","village_green","grass") || o.id=="jltpark" -> "park"
            else -> "attraction"
        }
    }
}

/** Uses the original transparent, reference-derived 78 px exports. */
internal class KitObjectiveArtwork(context:Context) {
    private val assets=context.assets
    private val sprites=HashMap<String,Bitmap>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds=RectF()

    private val star=Path().apply {
        for(i in 0 until 10) {
            val a=i*Math.PI/5-Math.PI/2
            val r=if(i%2==0)1f else .46f
            val x=(kotlin.math.cos(a)*r).toFloat();val y=(kotlin.math.sin(a)*r).toFloat()
            if(i==0)moveTo(x,y) else lineTo(x,y)
        }
        close()
    }

    fun draw(canvas:Canvas,category:String,x:Float,y:Float,size:Float,alpha:Int=255,visited:Boolean=false) {
        val key=category.takeIf {it in KitObjectiveCategory.names} ?: "attraction"
        val bitmap=sprites.getOrPut(key) {
            assets.open("design-kit/$key-native.png").use {
                checkNotNull(BitmapFactory.decodeStream(it)) {"Invalid Design Kit sprite: $key"}
            }
        }
        val half=size*.5f
        bounds.set(x-half,y-half,x+half,y+half)
        paint.alpha=alpha.coerceIn(0,255)
        canvas.drawBitmap(bitmap,null,bounds,paint)
        if(visited) {
            // Native green completion star, legible in every map palette.
            canvas.save()
            canvas.translate(x,y)
            val r=size*.29f
            canvas.scale(r,r)
            paint.color=Color.rgb(13,55,43);paint.alpha=alpha;paint.style=Paint.Style.FILL
            canvas.drawCircle(0f,0f,1.12f,paint)
            paint.color=Color.rgb(80,237,157);paint.alpha=alpha
            canvas.drawPath(star,paint)
            canvas.restore()
        }
    }
}
