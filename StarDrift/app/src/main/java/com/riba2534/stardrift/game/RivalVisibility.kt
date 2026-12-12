package com.riba2534.stardrift.game

import kotlin.math.sqrt

/** Render only. A pursuing kart can pass through the chase eye well behind the player. */
object RivalVisibility {
    // The body extends 1.52 m fore/aft and 0.89 m sideways. Allow for banking, both eyes
    // and seated head movement. Finish the transition before the shortest (5.4 m) chase arm.
    private const val HIDDEN = 2.85f
    private const val CLEAR = 4.8f

    fun opacity(camera: ChaseCamera, kart: Vec3): Float {
        if (camera.mode != ViewMode.CHASE) return 1f
        // One stable horizontal footprint for both eyes, independent of pitch and road height.
        val x = kart.x - camera.position.x
        val z = kart.z - camera.position.z
        val distance2 = x * x + z * z
        if (distance2 >= CLEAR * CLEAR) return 1f
        if (distance2 <= HIDDEN * HIDDEN) return 0f
        val t = (sqrt(distance2) - HIDDEN) / (CLEAR - HIDDEN)
        return t * t * (3f - 2f * t)
    }
}
