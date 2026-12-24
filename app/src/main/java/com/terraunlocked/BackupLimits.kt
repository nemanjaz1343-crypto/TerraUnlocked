package com.terraunlocked

/**
 * One set of limits for export verification, preview and import, so anything
 * exported can be restored. They only bound hostile or nonsensical archives.
 * The app's own rollback snapshot is trusted and read without them.
 */
internal object BackupLimits {
    private const val KB=1024L
    private const val MB=1024L*KB
    private const val GB=1024L*MB
    const val MAX_ENTRIES=100_000
    const val MIN_FREE_BYTES=100*MB
    val GPS_FILES=listOf("terra_gps_raw.csv","terra_gps_trace.csv","terra_gps_diagnostics.csv")

    /** Decompressed byte limit of one entry. */
    fun maxBytes(name:String):Long = when {
        name=="discoveries.json" || name in GPS_FILES -> GB
        name in listOf("notes.json","paths.json","places.json","global_objectives.json") -> 64*MB
        name=="anchors.json" || name=="objective_state.json" -> 16*MB
        name=="journey.json" -> MB
        name=="night_lighting.json" -> 64*KB
        name.startsWith("media/") -> 4*GB
        else -> 40_000_000L
    }

    /** Media lands directly in filesDir, where the terra_ prefix is the app's own. */
    fun safeMediaName(name:String)=name.isNotBlank() && !name.contains("/") &&
        !name.contains("\\") && !name.startsWith(".") && !name.startsWith("terra_")

    fun hasSpace(usable:Long,incoming:Long)=usable-incoming>=MIN_FREE_BYTES
}
