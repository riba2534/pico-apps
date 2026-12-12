// Includes the smooth minimum from Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.oil

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

const val TAU = (PI * 2.0).toFloat()

fun sanitizeFinite(v: Float, fallback: Float = 0f): Float = if (v.isFinite()) v else fallback

fun clamp(v: Float, lo: Float, hi: Float): Float = when {
    v.isNaN() -> lo
    v < lo -> lo
    v > hi -> hi
    else -> v
}
fun clamp01(v: Float): Float = clamp(v, 0f, 1f)
fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = clamp01((x - e0) / (e1 - e0))
    return t * t * (3f - 2f * t)
}

/** Polynomial smooth minimum adapted from the night-scene terrain function. */
fun smin(a: Float, b: Float, k: Float): Float {
    val h = clamp01(0.5f + 0.5f * (b - a) / k)
    return b + (a - b) * h - k * h * (1f - h)
}

fun dampFactor(lambda: Float, dt: Float): Float = 1f - exp(-lambda * dt)
fun damp(current: Float, target: Float, lambda: Float, dt: Float): Float =
    target + (current - target) * exp(-lambda * dt)

fun fract(x: Float): Float = x - floor(x)

fun wrapAngle(a: Float): Float = if (a.isFinite()) atan2(sin(a), cos(a)) else 0f

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    fun dot(o: Vec2): Float = x * o.x + y * o.y
    fun length(): Float = sqrt(x * x + y * y)
    fun normalized(): Vec2 {
        val l = length()
        return if (l > 1e-6f) Vec2(x / l, y / l) else Vec2(1f, 0f)
    }
}

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun div(s: Float) = Vec3(x / s, y / s, z / s)
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun lengthSq(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSq())
    fun distanceTo(o: Vec3): Float = (this - o).length()
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
    fun sanitized(fallback: Vec3 = ZERO): Vec3 = if (isFinite()) this else fallback
    fun normalized(): Vec3 {
        val l = length()
        return if (l > 1e-6f && l.isFinite()) Vec3(x / l, y / l, z / l) else UP
    }
    fun lerpTo(o: Vec3, t: Float) = Vec3(lerp(x, o.x, t), lerp(y, o.y, t), lerp(z, o.z, t))

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
    }
}

data class Vec4(val x: Float, val y: Float, val z: Float, val w: Float)

data class Rgb(val r: Float, val g: Float, val b: Float) {
    operator fun plus(o: Rgb) = Rgb(r + o.r, g + o.g, b + o.b)
    operator fun minus(o: Rgb) = Rgb(r - o.r, g - o.g, b - o.b)
    operator fun times(s: Float) = Rgb(r * s, g * s, b * s)
    operator fun times(o: Rgb) = Rgb(r * o.r, g * o.g, b * o.b)
    fun mix(o: Rgb, t: Float): Rgb {
        val k = clamp01(t)
        return Rgb(r + (o.r - r) * k, g + (o.g - g) * k, b + (o.b - b) * k)
    }
    fun maxZero() = Rgb(max(0f, r), max(0f, g), max(0f, b))
    fun clamp01Rgb() = Rgb(clamp01(r), clamp01(g), clamp01(b))
    fun toArgb(alpha: Float = 1f): Int {
        val a = (clamp01(alpha) * 255f + 0.5f).toInt()
        val rr = (clamp01(r) * 255f + 0.5f).toInt()
        val gg = (clamp01(g) * 255f + 0.5f).toInt()
        val bb = (clamp01(b) * 255f + 0.5f).toInt()
        return (a shl 24) or (rr shl 16) or (gg shl 8) or bb
    }
}

/** Unit quaternion matching PICO Spatial SDK's Quat(x, y, z, w) layout. */
data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite() && w.isFinite()

    fun normalized(): Quat {
        val len = sqrt(x * x + y * y + z * z + w * w)
        if (!len.isFinite() || len < 1e-6f) return IDENTITY
        val inv = 1f / len
        val nx = x * inv
        val ny = y * inv
        val nz = z * inv
        val nw = w * inv
        if (!nx.isFinite() || !ny.isFinite() || !nz.isFinite() || !nw.isFinite()) return IDENTITY
        return Quat(nx, ny, nz, nw)
    }

    operator fun times(o: Quat): Quat = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z,
    ).normalized()

    fun conjugate(): Quat = Quat(-x, -y, -z, w)

    fun rotate(v: Vec3): Vec3 {
        val qv = Vec3(x, y, z)
        val t = (qv cross v) * 2f
        return v + t * w + (qv cross t)
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun axisAngle(axis: Vec3, radians: Float): Quat {
            val n = axis.normalized()
            val half = radians * 0.5f
            val s = sin(half)
            return Quat(n.x * s, n.y * s, n.z * s, cos(half)).normalized()
        }

        fun fromYaw(yaw: Float): Quat = axisAngle(Vec3.UP, yaw)

        fun lookRotation(forward: Vec3, upHint: Vec3 = Vec3.UP): Quat {
            val f = forward.normalized()
            val u0 = if (abs(f.dot(upHint)) > 0.995f) Vec3(1f, 0f, 0f) else upHint
            val r = (f cross u0).normalized()
            val u = (r cross f).normalized()
            // Columns of rotation matrix mapping -Z -> f, +X -> r, +Y -> u
            val m00 = r.x; val m01 = u.x; val m02 = -f.x
            val m10 = r.y; val m11 = u.y; val m12 = -f.y
            val m20 = r.z; val m21 = u.z; val m22 = -f.z
            val trace = m00 + m11 + m22
            return when {
                trace > 0f -> {
                    val s = sqrt(trace + 1f) * 2f
                    Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
                }
                m00 > m11 && m00 > m22 -> {
                    val s = sqrt(1f + m00 - m11 - m22) * 2f
                    Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
                }
                m11 > m22 -> {
                    val s = sqrt(1f + m11 - m00 - m22) * 2f
                    Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
                }
                else -> {
                    val s = sqrt(1f + m22 - m00 - m11) * 2f
                    Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
                }
            }.normalized()
        }
    }
}
