package com.riba2534.crimsonloong.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

const val TAU: Float = (2.0 * PI).toFloat()
const val DEG2RAD: Float = (PI / 180.0).toFloat()

fun clamp(x: Float, lo: Float = 0f, hi: Float = 1f): Float =
    if (x < lo) lo else if (x > hi) hi else x

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** Wrap angle in radians cleanly into [-PI, PI]; non-finite inputs collapse to 0. */
fun wrapAngle(rad: Float): Float {
    if (!rad.isFinite()) return 0f
    var a = rad % TAU
    if (a > PI) a -= TAU
    if (a < -PI) a += TAU
    return a
}

fun sm(a: Float, b: Float, x: Float): Float {
    if (abs(b - a) < 1e-7f) return if (x >= b) 1f else 0f
    val t = clamp((x - a) / (b - a), 0f, 1f)
    return t * t * (3f - 2f * t)
}

fun pulse(t: Float, t0: Float, attack: Float, release: Float): Float {
    if (t < t0) return 0f
    return if (t < t0 + attack) {
        sm(t0, t0 + attack, t)
    } else {
        exp(-(t - t0 - attack) / release.coerceAtLeast(1e-4f))
    }
}

fun win(t: Float, a: Float, b: Float, up: Float = 0.3f, down: Float = 0.4f): Float =
    sm(a, a + up, t) * (1f - sm(b - down, b, t))

fun keyed(keys: FloatArray, t: Float): Float {
    val n = keys.size / 2
    if (n <= 0) return 0f
    if (t <= keys[0]) return keys[1]
    val lastIdx = (n - 1) * 2
    if (t >= keys[lastIdx]) return keys[lastIdx + 1]
    var i = 0
    while (i < n - 1 && t > keys[(i + 1) * 2]) i++
    val t0 = keys[i * 2]
    val v0 = keys[i * 2 + 1]
    val t1 = keys[(i + 1) * 2]
    val v1 = keys[(i + 1) * 2 + 1]
    return lerp(v0, v1, sm(t0, t1, t))
}

data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float): Vec3 = Vec3(x * s, y * s, z * s)
    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )

    fun lengthSq(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSq())
    fun distanceSqTo(o: Vec3): Float = (this - o).lengthSq()
    fun distanceTo(o: Vec3): Float = (this - o).length()
    fun projectXZ(): Vec3 = Vec3(x, 0f, z)
    fun safe(fallback: Vec3 = ZERO): Vec3 = if (isFinite()) this else fallback

    fun normalized(fallback: Vec3 = UP): Vec3 {
        val len = length()
        return if (len.isFinite() && len > 1e-6f) {
            Vec3(x / len, y / len, z / len)
        } else {
            fallback
        }
    }

    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    fun lerpTo(o: Vec3, t: Float): Vec3 = Vec3(
        lerp(x, o.x, t),
        lerp(y, o.y, t),
        lerp(z, o.z, t),
    )

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
        val FORWARD = Vec3(0f, 0f, 1f)
    }
}

data class Quat(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f, val w: Float = 1f) {
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite() && w.isFinite()

    /** Inverse rotation for a unit quaternion. */
    fun conjugate(): Quat = Quat(-x, -y, -z, w)

    fun normalized(): Quat {
        val len = sqrt(x * x + y * y + z * z + w * w)
        return if (len.isFinite() && len > 1e-6f) {
            Quat(x / len, y / len, z / len, w / len)
        } else {
            IDENTITY
        }
    }

    operator fun times(o: Quat): Quat = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z,
    ).normalized()

    fun rotate(v: Vec3): Vec3 {
        val tx = 2f * (y * v.z - z * v.y)
        val ty = 2f * (z * v.x - x * v.z)
        val tz = 2f * (x * v.y - y * v.x)
        return Vec3(
            v.x + w * tx + (y * tz - z * ty),
            v.y + w * ty + (z * tx - x * tz),
            v.z + w * tz + (x * ty - y * tx),
        )
    }

    fun slerpTo(o: Quat, t: Float): Quat {
        var bx = o.x
        var by = o.y
        var bz = o.z
        var bw = o.w
        var dot = x * bx + y * by + z * bz + w * bw
        if (dot < 0f) {
            dot = -dot
            bx = -bx; by = -by; bz = -bz; bw = -bw
        }
        if (dot > 0.9995f) {
            return Quat(
                lerp(x, bx, t),
                lerp(y, by, t),
                lerp(z, bz, t),
                lerp(w, bw, t),
            ).normalized()
        }
        val theta = acos(clamp(dot, -1f, 1f))
        val sinTheta = sin(theta)
        val wa = sin((1f - t) * theta) / sinTheta
        val wb = sin(t * theta) / sinTheta
        return Quat(
            x * wa + bx * wb,
            y * wa + by * wb,
            z * wa + bz * wb,
            w * wa + bw * wb,
        ).normalized()
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun fromAxisAngle(axis: Vec3, radians: Float): Quat {
            val n = axis.normalized(Vec3.UP)
            val half = radians * 0.5f
            val s = sin(half)
            return Quat(n.x * s, n.y * s, n.z * s, cos(half)).normalized()
        }

        fun fromYaw(radians: Float): Quat {
            val half = radians * 0.5f
            return Quat(0f, sin(half), 0f, cos(half)).normalized()
        }

        /** Build quaternion from orthonormal basis columns (right X, up Y, forward Z). */
        fun fromBasis(xAxis: Vec3, yAxis: Vec3, zAxis: Vec3): Quat {
            val m00 = xAxis.x; val m01 = yAxis.x; val m02 = zAxis.x
            val m10 = xAxis.y; val m11 = yAxis.y; val m12 = zAxis.y
            val m20 = xAxis.z; val m21 = yAxis.z; val m22 = zAxis.z
            val trace = m00 + m11 + m22
            val q = when {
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
            }
            return q.normalized()
        }

        /** Rotation whose local +Z points along [forward] and local +Y aligns near [upHint]. */
        fun lookRotation(forward: Vec3, upHint: Vec3 = Vec3.UP): Quat {
            val z = forward.normalized(Vec3.FORWARD)
            val xRaw = upHint.cross(z)
            val x = if (xRaw.lengthSq() > 1e-6f) xRaw.normalized() else Vec3.RIGHT
            val y = z.cross(x).normalized()
            return fromBasis(x, y, z)
        }
    }
}

fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
    val t2 = t * t
    val t3 = t2 * t
    return 0.5f * (
        (2f * p1) +
            (-p0 + p2) * t +
            (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
            (-p0 + 3f * p1 - 3f * p2 + p3) * t3
        )
}
