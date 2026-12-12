package com.riba2534.neonharbor

import kotlin.math.*

/** Synthetic route from view 5, using bounded movement and the live collision world.
 * A failure stops immediately. No pose placement or bypass of the two stair transitions. */
internal fun circuit(w: Walk, section: String): Boolean {
    fun leg(x: Float, z: Float): Boolean {
        val dx = x - w.x
        val dz = z - w.z
        val count = max(1, ceil(hypot(dx,dz) / .41f).toInt())
        repeat(count) {
            if (!w.move(dx / count, dz / count, blink = true)) return false
        }
        return true
    }
    fun at(x: Float, z: Float) = hypot(w.x-x, w.z-z) < .08f
    return when (section) {
        "under" -> !w.upper && at(.06f,-8.79f) && leg(.04f,-18.04f) && !w.upper
        "climb" -> !w.upper && at(.04f,-18.04f) && leg(.04f,-8.042f) &&
            leg(-6.5f,-8.042f) && leg(-6.5f,-16.04f) && w.upper
        "cross" -> w.upper && at(-6.5f,-16.04f) && leg(9.8f,-16.04f) && w.upper
        "descend" -> w.upper && at(9.8f,-16.04f) && leg(9.8f,3.12f) && !w.upper &&
            leg(-.21f,3.12f) && leg(-.21f,3.86f)
        else -> false
    }
}
