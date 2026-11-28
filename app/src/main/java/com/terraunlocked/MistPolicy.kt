package com.terraunlocked

/** Stable default and display choices; never exceed Android alpha 255. */
internal object MistPolicy {
    const val DEFAULT=160
    private val levels=listOf(90,125,DEFAULT,195,230)
    fun restore(saved:Int):Int=if(saved in levels)saved else DEFAULT
    fun next(current:Int):Int=levels[(levels.indexOf(restore(current))+1)%levels.size]
}
