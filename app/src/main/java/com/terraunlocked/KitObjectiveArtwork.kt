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

    private val diamond=Path().apply {
        moveTo(0f,-1f);lineTo(1f,0f);lineTo(0f,1f);lineTo(-1f,0f);close()
    }
    private val check=Path().apply {
        moveTo(-.48f,.02f);lineTo(-.12f,.38f);lineTo(.52f,-.38f)
    }
    private val objectiveKinds=setOf("landmark","tower","attraction")
    private fun diamondMarker(canvas:Canvas,x:Float,y:Float,r:Float,alpha:Int,visited:Boolean) {
        canvas.save()
        canvas.translate(x,y)
        canvas.scale(r,r)
        paint.style=Paint.Style.FILL
        paint.color=if(visited)Color.rgb(13,55,43) else Color.rgb(22,32,43)
        paint.alpha=alpha
        canvas.drawPath(diamond,paint)
        paint.color=if(visited)Color.rgb(80,237,157) else ExpeditionThemes.current.gold
        paint.alpha=alpha
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=.15f
        paint.strokeJoin=Paint.Join.ROUND
        paint.strokeCap=Paint.Cap.ROUND
        canvas.drawPath(diamond,paint)
        if(visited) {
            paint.strokeWidth=.19f
            canvas.drawPath(check,paint)
        }
        paint.style=Paint.Style.FILL
        canvas.restore()
    }

    fun draw(canvas:Canvas,category:String,x:Float,y:Float,size:Float,alpha:Int=255,visited:Boolean=false) {
        val key=category.takeIf {it in KitObjectiveCategory.names} ?: "attraction"
        val opacity=alpha.coerceIn(0,255)
        if(key in objectiveKinds) {
            diamondMarker(canvas,x,y,size*.31f,opacity,visited)
            return
        }
        val bitmap=sprites.getOrPut(key) {
            assets.open("design-kit/$key-native.png").use {
                checkNotNull(BitmapFactory.decodeStream(it)) {"Invalid Design Kit sprite: $key"}
            }
        }
        val half=size*.5f
        bounds.set(x-half,y-half,x+half,y+half)
        paint.alpha=opacity
        canvas.drawBitmap(bitmap,null,bounds,paint)
        // Preserve category-specific beach/park/activity artwork and add a small completion mark.
        if(visited)diamondMarker(canvas,x+size*.24f,y+size*.24f,size*.19f,opacity,true)
    }
}
