package com.riba2534.stardrift.game

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Minimal immutable vector type so game logic stays independent of the rendering SDK. */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun div(s: Float) = Vec3(x / s, y / s, z / s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val l = length()
        return if (l < 1e-6f) ZERO else this / l
    }

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
        fun lerp(a: Vec3, b: Vec3, t: Float) = a + (b - a) * t
    }
}

/** Unit quaternion (x, y, z, w). */
data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(q: Quat) = Quat(
        w * q.x + x * q.w + y * q.z - z * q.y,
        w * q.y - x * q.z + y * q.w + z * q.x,
        w * q.z + x * q.y - y * q.x + z * q.w,
        w * q.w - x * q.x - y * q.y - z * q.z,
    )

    fun conjugate() = Quat(-x, -y, -z, w)

    fun rotate(v: Vec3): Vec3 {
        val u = Vec3(x, y, z)
        val t = (u cross v) * 2f
        return v + t * w + (u cross t)
    }

    fun normalized(): Quat {
        val l = sqrt(x * x + y * y + z * z + w * w)
        return if (l < 1e-6f) IDENTITY else Quat(x / l, y / l, z / l, w / l)
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun axisAngle(axis: Vec3, angle: Float): Quat {
            val a = axis.normalized()
            val s = sin(angle / 2)
            return Quat(a.x * s, a.y * s, a.z * s, cos(angle / 2))
        }

        /** Rotation whose local -Z points along [forward] and local +Y is as close as possible to [up]. */
        fun lookRotation(forward: Vec3, up: Vec3): Quat {
            val f = forward.normalized()
            var r = (f cross up).normalized()
            if (r.length() < 1e-4f) r = (f cross Vec3(1f, 0f, 0f)).normalized()
            val u = (r cross f).normalized()
            // Basis columns: X = r, Y = u, Z = -f
            val m00 = r.x; val m01 = u.x; val m02 = -f.x
            val m10 = r.y; val m11 = u.y; val m12 = -f.y
            val m20 = r.z; val m21 = u.z; val m22 = -f.z
            val trace = m00 + m11 + m22
            return if (trace > 0) {
                val s = sqrt(trace + 1f) * 2f
                Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
            } else if (m00 > m11 && m00 > m22) {
                val s = sqrt(1f + m00 - m11 - m22) * 2f
                Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
            } else if (m11 > m22) {
                val s = sqrt(1f + m11 - m00 - m22) * 2f
                Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
            } else {
                val s = sqrt(1f + m22 - m00 - m11) * 2f
                Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
            }.normalized()
        }

        fun slerp(a: Quat, b0: Quat, t: Float): Quat {
            var b = b0
            var d = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
            if (d < 0) {
                b = Quat(-b.x, -b.y, -b.z, -b.w); d = -d
            }
            if (d > 0.9995f) {
                return Quat(
                    a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t,
                    a.z + (b.z - a.z) * t, a.w + (b.w - a.w) * t,
                ).normalized()
            }
            val th = acos(d.coerceIn(-1f, 1f))
            val s = sin(th)
            val wa = sin((1 - t) * th) / s
            val wb = sin(t * th) / s
            return Quat(a.x * wa + b.x * wb, a.y * wa + b.y * wb, a.z * wa + b.z * wb, a.w * wa + b.w * wb)
        }
    }
}

fun wrapAngle(a: Float): Float {
    var r = a
    val twoPi = (Math.PI * 2).toFloat()
    while (r > Math.PI) r -= twoPi
    while (r < -Math.PI) r += twoPi
    return r
}

fun approach(current: Float, target: Float, maxDelta: Float): Float =
    if (abs(target - current) <= maxDelta) target else current + Math.signum(target - current) * maxDelta

/** Frame-rate independent exponential smoothing factor. */
fun damp(rate: Float, dt: Float): Float = 1f - kotlin.math.exp(-rate * dt)
