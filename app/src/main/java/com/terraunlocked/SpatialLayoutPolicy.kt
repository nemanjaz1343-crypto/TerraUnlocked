package com.terraunlocked

/** Layout in density-independent pixels: the expanded sheet never occupies
 * the dedicated bottom utility strip. Short landscape windows scroll the sheet. */
internal object SpatialLayoutPolicy {
    const val BOTTOM_RESERVE_DP=64
    const val FOOTER_RESERVE_DP=172
    val toolbarOrder=listOf(0,1,4,2,5,3,6)
    fun scrollWholeSheet(mapHeightDp:Float)=mapHeightDp<320
    const val COMPACT_MAX_DP=218
    fun compactWidthDp(mapWidthDp:Float) = minOf(COMPACT_MAX_DP,(mapWidthDp-16).toInt()).coerceAtLeast(1)
    // About 1 cm margins at standard Android dp density; reduce only on narrow displays.
    fun detailWidthDp(mapWidthDp:Float):Int {
        val margin=minOf(38f,((mapWidthDp-224f)/2f).coerceAtLeast(12f))
        return (mapWidthDp-2*margin).toInt().coerceIn(1,380)
    }
    fun detailHeightDp(mapHeightDp:Float):Int =
        minOf((mapHeightDp*0.66f).toInt(),mapHeightDp.toInt()-BOTTOM_RESERVE_DP-8,490).coerceAtLeast(1)
    fun informationHeightDp(mapHeightDp:Float):Int =
        (detailHeightDp(mapHeightDp)-FOOTER_RESERVE_DP).coerceAtLeast(1)
    fun selectionId(explicit:String?,pending:String?,route:String?,dismissed:String?):String? =
        explicit ?: pending ?: route?.takeUnless{it==dismissed}
}
