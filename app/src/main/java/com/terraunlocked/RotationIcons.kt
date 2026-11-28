package com.terraunlocked

/** The original 64×64 rotation icon artwork is shared by both map controls. */
internal fun rotationIconResource(mode:MapRotationMode):Int = when(mode) {
    MapRotationMode.NORTH -> R.drawable.rotation_north
    MapRotationMode.COMPASS -> R.drawable.rotation_compass
    MapRotationMode.FREE -> R.drawable.rotation_free
}
