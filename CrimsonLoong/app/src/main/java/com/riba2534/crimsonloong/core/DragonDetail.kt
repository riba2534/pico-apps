package com.riba2534.crimsonloong.core

import kotlin.math.*

object DragonDetail {
    fun mantle(distance: Float): Float =
        1f + 0.048f * (1f - sm(0f, 6f, distance)) + 0.08f * sm(5f, 16f, distance) * (1f - sm(19f, 29f, distance))
}

/** Head-local round whisker. Parallel transport prevents a flip when the tangent passes vertical.
 * No camera-dependent extrusion: the two eyes see one tube and a stationary root. */
class Whisker(private val side: Float) {
    private val path = FloatArray((SEGMENTS + 1) * 3)
    val vertices = FloatArray((SEGMENTS + 1) * SIDES * 6)
    private val cosines = FloatArray(SIDES) { cos(TAU * it / SIDES) }
    private val sines = FloatArray(SIDES) { sin(TAU * it / SIDES) }

    fun bend(time: Float) {
        for (i in 0..SEGMENTS) {
            val t = i.toFloat() / SEGMENTS
            val p = i * 3
            path[p] = side * (1.75f + 4.38f * sin(2.24f * t) + 0.62f * t * cos(2.1f * time - 5f * t))
            path[p + 1] = 0.19f - 1.75f * sin(PI.toFloat() * t) +
                (1.05f * sin(2.6f * time - 6f * t + side) + 0.83f) * t
            path[p + 2] = 6.56f - t * t * 8.4f + sin(PI.toFloat() * t) * 2.03f
        }
        var ax = 0f
        var ay = 1f
        var az = 0f
        var k = 0
        for (i in 0..SEGMENTS) {
            val p = i * 3
            val prev = max(0, p - 3)
            val next = min(SEGMENTS * 3, p + 3)
            val dx = path[next] - path[prev]
            val dy = path[next + 1] - path[prev + 1]
            val dz = path[next + 2] - path[prev + 2]
            val inv = 1f / sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
            val tx = dx * inv
            val ty = dy * inv
            val tz = dz * inv
            val dot = ax * tx + ay * ty + az * tz
            ax -= tx * dot
            ay -= ty * dot
            az -= tz * dot
            val norm = 1f / sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-6f)
            ax *= norm
            ay *= norm
            az *= norm
            val bx = ty * az - tz * ay
            val by = tz * ax - tx * az
            val bz = tx * ay - ty * ax
            val radius = 0.009f + 0.142f * (1f - i.toFloat() / SEGMENTS).pow(1.18f)
            for (j in 0 until SIDES) {
                val c = cosines[j]
                val s = sines[j]
                val nx = ax * c + bx * s
                val ny = ay * c + by * s
                val nz = az * c + bz * s
                vertices[k++] = path[p] + nx * radius
                vertices[k++] = path[p + 1] + ny * radius
                vertices[k++] = path[p + 2] + nz * radius
                vertices[k++] = nx
                vertices[k++] = ny
                vertices[k++] = nz
            }
        }
    }

    companion object {
        const val SEGMENTS = 28
        const val SIDES = 7
    }
}

/** Check the full curve against its last *uploaded* state, including radius and dorsal roll.
 * A quiet head alone says nothing about a fast lateral sweep of the tail. */
class SpineHistory {
    private var points = FloatArray(0)
    private var normals = FloatArray(0)
    private var radii = FloatArray(0)

    fun record(pose: DragonPose) {
        if (radii.size != pose.nKnots) {
            points = FloatArray(pose.nKnots * 3)
            normals = FloatArray(points.size)
            radii = FloatArray(pose.nKnots)
        }
        pose.knotC.copyInto(points)
        pose.knotN.copyInto(normals)
        pose.knotR.copyInto(radii)
    }

    fun canHold(pose: DragonPose, eye: Vec3, elapsed: Float): Boolean {
        if (radii.size != pose.nKnots || elapsed !in 0f..0.045f || !eye.isFinite()) return false
        for (i in 0 until pose.nKnots) {
            val j = i * 3
            var distanceSq = 0f
            var motionSq = 0f
            var rollSq = 0f
            for (axis in 0..2) {
                val k = j + axis
                val d = pose.knotC[k] - when (axis) { 0 -> eye.x; 1 -> eye.y; else -> eye.z }
                val delta = pose.knotC[k] - points[k]
                val rotation = pose.knotN[k] - normals[k]
                distanceSq += d * d
                motionSq += delta * delta
                rollSq += rotation * rotation
            }
            val dr = pose.knotR[i] - radii[i]
            val errorSq = motionSq + dr * dr + rollSq * radii[i] * radii[i]
            if (distanceSq < 55f * 55f || errorSq > distanceSq * .0012f * .0012f) return false
        }
        return true
    }
}
