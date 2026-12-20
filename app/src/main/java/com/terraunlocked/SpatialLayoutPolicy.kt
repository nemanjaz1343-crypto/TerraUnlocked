package com.terraunlocked

/** Layout in density-independent pixels: the expanded sheet never occupies
 * the dedicated bottom utility strip. Short landscape windows scroll the sheet. */
internal object SpatialLayoutPolicy {
    const val BOTTOM_RESERVE_DP=64
    const val FOOTER_RESERVE_DP=172
    val toolbarOrder=listOf(0,1,4,2,5,3,6)
    fun scrollWholeSheet(mapHeightDp:Float)=mapHeightDp<320
    fun informationHeightDp(mapHeightDp:Float):Int =
        (minOf(mapHeightDp.toInt()-BOTTOM_RESERVE_DP-12,490)-FOOTER_RESERVE_DP).coerceAtLeast(1)
}
