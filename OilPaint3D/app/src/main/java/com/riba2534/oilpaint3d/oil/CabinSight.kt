package com.riba2534.oilpaint3d.oil

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Conservative view through the three windows and open door, independent of
 * head rotation. A 20 cm border covers eye separation and motion between ticks. */
class CabinSight private constructor(val eye: Vec3, val skyOffset: Vec3, private val local: Vec3) {
    companion object {
        fun inside(cabin: Vec3, eye: Vec3, skyCenter: Vec3): CabinSight? {
            val p = eye - cabin
            if (abs(p.x) > 2.65f || abs(p.z) > 2.05f || p.y !in .35f..2.15f) return null
            return CabinSight(eye, skyCenter - eye, p)
        }
    }

    /** Test a swept brush against the projection of an opening. Use a range of
     * axial depths so even a very long slanted brush can straddle a pane edge. */
    private fun opening(distance: Float, depth: Float, side: Float, low: Float, high: Float,
                        radius: Float, bottom: Float, top: Float, door: Boolean = false): Boolean {
        // Also vary the eye-to-wall distance. At grazing angles a shift along
        // the normal matters more than expanding the frame in the wall plane.
        val far = (depth + radius) / (distance - .15f)
        if (far < 1f) return false
        val near = max(1f, (depth - radius) / (distance + .15f))
        if (side + radius < min(low * near, low * far) ||
            side - radius > max(high * near, high * far)) return false
        val sill = (if (door) -.20f else .79f) - local.y
        val lintel = (if (door) 2.21f else 2.11f) - local.y
        return top >= min(sill * near, sill * far) && bottom <= max(lintel * near, lintel * far)
    }

    private fun visible(dx: Float, dz: Float, radius: Float, bottom: Float, top: Float): Boolean =
        opening(2.4f + local.z, -dz, dx, -1.05f - local.x, .55f - local.x, radius, bottom, top) ||
        opening(2.4f - local.z, dz, dx, -1.91f - local.x, -.40f - local.x, radius, bottom, top) ||
        opening(2.4f - local.z, dz, dx, 1.04f - local.x, 2.46f - local.x, radius, bottom, top, true) ||
        opening(3f - local.x, dx, dz, -.11f - local.z, 1.51f - local.z, radius, bottom, top)

    fun seesSnow(p: Vec3, radius: Float) = visible(p.x - eye.x, p.z - eye.z, radius,
        p.y - eye.y - radius, p.y - eye.y + radius)

    fun seesRay(foot: Vec3, kind: Int, pressure: Float, maxLength: Float) =
        seesRay(foot.x, foot.y, foot.z, kind, pressure, maxLength)

    internal fun seesRay(x: Float, y: Float, z: Float, kind: Int, pressure: Float, maxLength: Float): Boolean {
        // Footprint includes half the maximum width, negative start offset,
        // downward rose tips and the longest possible pressure-driven lean.
        val span = when (kind) { 0 -> 1.66f; 1 -> .68f; 2 -> .26f; else -> .22f } * maxLength
        val r = 22f * (1f + .7f * pressure)
        val bottom = y + skyOffset.y - r - .015f * maxLength - (if (kind == 3) span else 0f)
        return visible(x + skyOffset.x, z + skyOffset.z,
            r + .24f * pressure * span, bottom, Float.POSITIVE_INFINITY)
    }
}
