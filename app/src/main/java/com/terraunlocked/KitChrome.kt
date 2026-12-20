package com.terraunlocked

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/** Spatial Minimalism: native drawables, one surface pass, no framebuffer blur. */
internal object KitChrome {
    const val PANEL_RADIUS_DP=28
    const val ACTION_RADIUS_DP=16
    const val READY_COLOR=0xffa8eac6.toInt()
    internal fun alpha(color:Int,value:Int)=(color and 0x00ffffff) or (value shl 24)
    internal fun mix(a:Int,b:Int,f:Float)=Color.rgb(
        (Color.red(a)*(1-f)+Color.red(b)*f).toInt(),
        (Color.green(a)*(1-f)+Color.green(b)*f).toInt(),
        (Color.blue(a)*(1-f)+Color.blue(b)*f).toInt())

    fun panel(theme:ExpeditionThemes.Palette,radius:Float,transparency:Int=0)=
        surface(theme,radius,false,transparency)

    fun capsule(theme:ExpeditionThemes.Palette,selected:Boolean,radius:Float)=
        surface(theme,radius,selected,0)

    private fun surface(theme:ExpeditionThemes.Palette,radius:Float,selected:Boolean,transparency:Int):GradientDrawable {
        // Transparency affects only the background, not text, and is capped
        // for legibility even above the brightest part of the basemap.
        val opacity=(218-transparency.coerceIn(0,75)*.40f).toInt()
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(
            alpha(mix(theme.raised,theme.accent,if(selected).19f else .08f),opacity),
            alpha(theme.surface,(opacity+14).coerceAtMost(255)),
            alpha(theme.dark,(opacity+24).coerceAtMost(255))
        )).apply {
            cornerRadius=radius
            setStroke(1,alpha(if(selected)theme.accent else theme.muted,if(selected)160 else 90))
        }
    }

    fun checkIn(theme:ExpeditionThemes.Palette,radius:Float,ready:Boolean):GradientDrawable {
        if(!ready)return capsule(theme,false,radius)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(
            0xe9387658.toInt(),0xf31c4739.toInt()
        )).apply {
            cornerRadius=radius
            setStroke(1,0xff79c8a3.toInt())
        }
    }
}
