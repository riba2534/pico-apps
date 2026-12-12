package com.riba2534.neonharbor

import kotlin.math.*

/** A single rigid rotation around the tracking-space eye and its horizontal right
 * axis. Only establishing a review point changes the basis. Subsequent poses remain live. */
internal class ReviewTilt(
    val px: Float, val py: Float, val pz: Float, yaw: Float, val angle: Float
) {
    val qx = cos(yaw) * sin(angle/2)
    val qz = -sin(yaw) * sin(angle/2)
    val qw = cos(angle/2)
    var x = 0f
    var y = 0f
    var z = 0f

    // Reuse the output registers on the scene thread, even for both hands.
    fun rotate(a: Float, b: Float, c: Float, inverse: Boolean) {
        val w = if (inverse) -qw else qw
        val tx = -2f*qz*b
        val ty = 2f*(qz*a - qx*c)
        val tz = 2f*qx*b
        x = a + w*tx - qz*ty
        y = b + w*ty + qz*tx - qx*tz
        z = c + w*tz + qx*ty
    }

    fun local(a: Float, b: Float, c: Float) {
        rotate(a-px,b-py,c-pz,true)
        x += px
        y += py
        z += pz
    }

    fun stage(a: Float, b: Float, c: Float) {
        rotate(a-px,b-py,c-pz,false)
        x += px
        y += py
        z += pz
    }
}
