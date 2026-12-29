package com.terraunlocked

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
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

/**
 * A place is a quiet light in the fog. Its small sign appears only once the place is close or selected,
 * so the map reads as a city with lanterns and not as a board of icons. Nothing here is animated.
 */
internal class KitObjectiveArtwork(@Suppress("UNUSED_PARAMETER") context:Context) {
    private val glow=Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val shaders=HashMap<Int,RadialGradient>()
    private val signs=HashMap<String,Path>()

    private fun tint(category:String,visited:Boolean):Int=when {
        visited->Color.rgb(143,226,190)
        category=="beach" || category=="water"->Color.rgb(134,208,226)
        category=="park" || category=="camp"->Color.rgb(176,216,150)
        category=="food"->Color.rgb(255,176,120)
        category=="event"->Color.rgb(232,156,222)
        else->Color.rgb(255,205,128)
    }

    private fun shader(tint:Int)=shaders.getOrPut(tint) {
        RadialGradient(0f,0f,1f,intArrayOf(KitChrome.alpha(tint,235),KitChrome.alpha(tint,120),KitChrome.alpha(tint,38),KitChrome.alpha(tint,0)),
            floatArrayOf(0f,.22f,.55f,1f),Shader.TileMode.CLAMP)
    }

    /** Thin line drawings within -1..1. */
    private fun sign(category:String)=signs.getOrPut(category) {
        Path().apply {
            when(category) {
                "beach","water"->for(y in floatArrayOf(-.35f,.25f)) {
                    moveTo(-.8f,y);quadTo(-.4f,y-.45f,0f,y);quadTo(.4f,y+.45f,.8f,y)
                }
                "park"->{moveTo(0f,.85f);lineTo(0f,-.1f);moveTo(0f,.3f);quadTo(-.85f,.2f,-.55f,-.45f);quadTo(-.35f,-.95f,0f,-.85f)
                    quadTo(.35f,-.95f,.55f,-.45f);quadTo(.85f,.2f,0f,.3f)}
                "camp"->{moveTo(-.8f,.65f);lineTo(0f,-.7f);lineTo(.8f,.65f);close();moveTo(-.22f,.65f);lineTo(0f,.1f);lineTo(.22f,.65f)}
                "food"->{moveTo(-.65f,-.35f);lineTo(.4f,-.35f);quadTo(.4f,.6f,-.12f,.6f);quadTo(-.65f,.6f,-.65f,-.35f)
                    moveTo(.4f,-.2f);quadTo(.9f,-.15f,.3f,.3f);moveTo(-.3f,-.6f);lineTo(-.3f,-.85f);moveTo(.05f,-.6f);lineTo(.05f,-.85f)}
                "tower"->{moveTo(-.4f,.8f);lineTo(-.25f,-.35f);lineTo(0f,-.9f);lineTo(.25f,-.35f);lineTo(.4f,.8f);close()
                    moveTo(-.25f,-.35f);lineTo(.25f,-.35f)}
                "viewpoint"->{moveTo(-.85f,0f);quadTo(0f,-.85f,.85f,0f);quadTo(0f,.85f,-.85f,0f);addCircle(0f,0f,.2f,Path.Direction.CW)}
                "landmark"->{moveTo(-.6f,.8f);lineTo(-.6f,-.1f);quadTo(-.6f,-.8f,0f,-.8f);quadTo(.6f,-.8f,.6f,-.1f);lineTo(.6f,.8f)
                    moveTo(-.25f,.8f);lineTo(-.25f,.05f);quadTo(0f,-.35f,.25f,.05f);lineTo(.25f,.8f)}
                else->{moveTo(0f,-.85f);quadTo(.08f,-.08f,.85f,0f);quadTo(.08f,.08f,0f,.85f);quadTo(-.08f,.08f,-.85f,0f);quadTo(-.08f,-.08f,0f,-.85f)}
            }
        }
    }

    /** [near] adds the sign of the place; a found place keeps a calm ring around its light. */
    fun draw(canvas:Canvas,category:String,x:Float,y:Float,size:Float,alpha:Int=255,visited:Boolean=false,near:Boolean=false) {
        val key=category.takeIf {it in KitObjectiveCategory.names} ?: "attraction"
        val opacity=alpha.coerceIn(0,255)
        if(!MapMarkerPolicy.night) {
            // Light cannot be seen in sunlight, so by day a place is a small printed sign.
            val far=MapMarkerPolicy.dayDistance.coerceIn(0f,1f)
            if(far>0f)daySign(canvas,key,x,y,size,(opacity*far).toInt(),visited,true,near)
            if(far<1f)daySign(canvas,key,x,y,size,(opacity*(1f-far)).toInt(),visited,false,near)
            return
        }
        val light=tint(key,visited)
        canvas.save()
        canvas.translate(x,y)
        canvas.scale(size,size)
        glow.shader=shader(light)
        glow.alpha=opacity
        canvas.scale(.62f,.62f)
        canvas.drawCircle(0f,0f,1f,glow)
        canvas.scale(1f/.62f,1f/.62f)
        if(near) {
            ink.style=Paint.Style.FILL
            ink.color=Color.rgb(15,24,38);ink.alpha=opacity*205/255
            canvas.drawCircle(0f,0f,.34f,ink)
            canvas.scale(.2f,.2f)
            ink.style=Paint.Style.STROKE;ink.strokeWidth=.19f
            ink.color=KitChrome.mix(light,Color.WHITE,.35f);ink.alpha=opacity
            canvas.drawPath(sign(key),ink)
            canvas.scale(5f,5f)
        } else {
            ink.style=Paint.Style.FILL
            ink.color=KitChrome.mix(light,Color.WHITE,.72f);ink.alpha=opacity
            canvas.drawCircle(0f,0f,.075f,ink)
        }
        if(visited) {
            ink.style=Paint.Style.STROKE;ink.strokeWidth=.03f
            ink.color=light;ink.alpha=opacity*200/255
            canvas.drawCircle(0f,0f,if(near).39f else .2f,ink)
        }
        canvas.restore()
    }

    private fun deep(category:String,visited:Boolean):Int=when {
        visited->Color.rgb(28,112,84)
        category=="beach" || category=="water"->Color.rgb(16,94,128)
        category=="park" || category=="camp"->Color.rgb(48,104,52)
        category=="food"->Color.rgb(176,74,30)
        category=="event"->Color.rgb(140,46,126)
        else->Color.rgb(150,88,18)
    }

    /** From afar a pale disc with a dark rim and its drawing; from close by a dark dot with a pale rim. */
    private fun daySign(canvas:Canvas,key:String,x:Float,y:Float,size:Float,opacity:Int,visited:Boolean,far:Boolean,near:Boolean) {
        val dark=Color.rgb(28,34,46)
        val cream=Color.rgb(255,246,226)
        val radius=if(near).36f else if(far).3f else .23f
        val rim=if(visited).07f else .045f
        canvas.save();canvas.translate(x,y);canvas.scale(size,size)
        ink.style=Paint.Style.FILL
        ink.color=Color.BLACK;ink.alpha=opacity*50/255;canvas.drawCircle(0f,.05f,radius*1.12f,ink)
        ink.color=if(visited)deep(key,true) else if(far)dark else cream;ink.alpha=opacity;canvas.drawCircle(0f,0f,radius,ink)
        ink.color=if(far)cream else dark;ink.alpha=opacity;canvas.drawCircle(0f,0f,radius-rim,ink)
        if(far || near) {
            canvas.scale(radius*.55f,radius*.55f)
            ink.style=Paint.Style.STROKE;ink.strokeWidth=.2f
            ink.color=if(far)deep(key,visited) else cream;ink.alpha=opacity
            canvas.drawPath(sign(key),ink)
        } else {ink.color=tint(key,visited);ink.alpha=opacity;canvas.drawCircle(0f,0f,.085f,ink)}
        canvas.restore()
    }

    companion object {
        /** From this distance the sign of a place can be read. */
        const val NEAR_METRES=150.0
    }
}
