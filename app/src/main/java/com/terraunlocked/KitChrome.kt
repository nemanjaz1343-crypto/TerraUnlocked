package com.terraunlocked

import android.graphics.drawable.GradientDrawable

internal object KitChrome {
    fun capsule(theme:ExpeditionThemes.Palette,selected:Boolean,radius:Float)=GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        if(selected)intArrayOf(theme.raised,theme.surface) else intArrayOf(0xF00B1924.toInt(),0xEA112333.toInt())
    ).apply {
        cornerRadius=radius
        setStroke(1,if(selected)theme.accent else 0xB0304A58.toInt())
    }
}
