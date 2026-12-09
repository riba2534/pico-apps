package com.riba2534.abyssalgarden.garden

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun div(s: Float) = Vec3(x / s, y / s, z / s)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )
    fun lengthSq() = x * x + y * y + z * z
    fun length() = sqrt(lengthSq())
    fun normalized(): Vec3 {
        val l = length()
        return if (l > 1e-6f && l.isFinite()) Vec3(x / l, y / l, z / l) else Vec3(0f, 1f, 0f)
    }
    fun isFinite() = x.isFinite() && y.isFinite() && z.isFinite()
    fun safeOr(fallback: Vec3 = ZERO): Vec3 = if (isFinite()) this else fallback

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
        val RIGHT = Vec3(1f, 0f, 0f)
    }
}

data class Quat(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f, val w: Float = 1f) {
    fun isValidFinite(): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || !w.isFinite()) return false
        val lenSq = x * x + y * y + z * z + w * w
        return lenSq.isFinite() && lenSq > 1e-6f
    }

    fun normalized(): Quat {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || !w.isFinite()) return IDENTITY
        val l = sqrt(x * x + y * y + z * z + w * w)
        return if (l > 1e-6f && l.isFinite()) Quat(x / l, y / l, z / l, w / l) else IDENTITY
    }

    operator fun times(o: Quat): Quat = Quat(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z,
    ).normalized()

    fun rotate(v: Vec3): Vec3 {
        val qx = x; val qy = y; val qz = z; val qw = w
        val tx = 2f * (qy * v.z - qz * v.y)
        val ty = 2f * (qz * v.x - qx * v.z)
        val tz = 2f * (qx * v.y - qy * v.x)
        return Vec3(
            v.x + qw * tx + (qy * tz - qz * ty),
            v.y + qw * ty + (qz * tx - qx * tz),
            v.z + qw * tz + (qx * ty - qy * tx),
        )
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun axisAngle(axis: Vec3, radians: Float): Quat {
            val safeRad = safeFinite(radians)
            val a = axis.normalized()
            val half = safeRad * 0.5f
            val s = sin(half)
            val c = cos(half)
            return Quat(a.x * s, a.y * s, a.z * s, c).normalized()
        }

        fun yawY(radians: Float): Quat {
            val safeRad = safeFinite(radians)
            val half = safeRad * 0.5f
            return Quat(0f, sin(half), 0f, cos(half)).normalized()
        }

        fun nlerp(a: Quat, b: Quat, t: Float): Quat {
            val alpha = clamp(t, 0f, 1f)
            val dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
            val sign = if (dot < 0f) -1f else 1f
            return Quat(
                a.x + (b.x * sign - a.x) * alpha,
                a.y + (b.y * sign - a.y) * alpha,
                a.z + (b.z * sign - a.z) * alpha,
                a.w + (b.w * sign - a.w) * alpha,
            ).normalized()
        }
    }
}

/** Exact Stage <-> Abyssal Garden coordinate conversion (horizon always level in VR). */
data class WorldStageTransform(
    val rootPos: Vec3,
    val worldYaw: Float,
    val cosYaw: Float,
    val sinYaw: Float,
    val rotation: Quat,
) {
    /** Transforms a point from Stage world space back to Abyssal Garden world space. */
    fun stageToGardenPos(pStage: Vec3): Vec3 {
        val dx = pStage.x - rootPos.x
        val dy = pStage.y - rootPos.y
        val dz = pStage.z - rootPos.z
        return Vec3(dx * cosYaw - dz * sinYaw, dy, dx * sinYaw + dz * cosYaw)
    }

    /** Transforms a direction from Stage world space back to Abyssal Garden world space. */
    fun stageToGardenDir(dStage: Vec3): Vec3 =
        Vec3(dStage.x * cosYaw - dStage.z * sinYaw, dStage.y, dStage.x * sinYaw + dStage.z * cosYaw)

    /** Transforms a point from Abyssal Garden world space to Stage world space. */
    fun gardenToStagePos(pGarden: Vec3): Vec3 = Vec3(
        rootPos.x + pGarden.x * cosYaw + pGarden.z * sinYaw,
        rootPos.y + pGarden.y,
        rootPos.z - pGarden.x * sinYaw + pGarden.z * cosYaw,
    )

    companion object {
        /**
         * Places `camGarden` at `anchor` in Stage space and aligns Abyssal Garden `gardenYaw`
         * (forward = (sin(w0), 0, -cos(w0))) with Stage `anchorYaw` (forward = (-sin(a), 0, -cos(a))).
         */
        fun fromCamera(camGarden: Vec3, gardenYaw: Float, anchor: Vec3, anchorYaw: Float): WorldStageTransform {
            val safeCam = camGarden.safeOr(Vec3(10f, -41.9f, 7f))
            val safeAnchor = anchor.safeOr(Vec3(0f, 1.45f, 0f))
            val worldYaw = wrapAngle(safeFinite(gardenYaw) + safeFinite(anchorYaw))
            val c = cos(worldYaw)
            val s = sin(worldYaw)
            val rotCamX = safeCam.x * c + safeCam.z * s
            val rotCamZ = -safeCam.x * s + safeCam.z * c
            val rootPos = Vec3(safeAnchor.x - rotCamX, safeAnchor.y - safeCam.y, safeAnchor.z - rotCamZ)
            return WorldStageTransform(rootPos, worldYaw, c, s, Quat.yawY(worldYaw))
        }
    }
}

fun safeFinite(v: Float, fallback: Float = 0f): Float = if (v.isFinite()) v else fallback

/** NaN-safe clamp: non-finite values fall back to [lo] instead of propagating NaN. */
fun clamp(v: Float, lo: Float, hi: Float): Float =
    if (!v.isFinite() || v < lo) lo else if (v > hi) hi else v

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * clamp(t, 0f, 1f)

fun smoothstep(a: Float, b: Float, x: Float): Float {
    val span = b - a
    if (!span.isFinite() || abs(span) < 1e-6f) return 0f
    val t = clamp((x - a) / span, 0f, 1f)
    return t * t * (3f - 2f * t)
}

fun damp(rate: Float, dt: Float): Float = 1f - exp(-safeFinite(rate) * clamp(dt, 0f, 1f))

fun wrapAngle(rad: Float): Float {
    if (!rad.isFinite()) return 0f
    val twoPi = (2.0 * PI).toFloat()
    val shifted = (rad + PI.toFloat()) / twoPi
    val wrapped = (shifted - floor(shifted)) * twoPi - PI.toFloat()
    return if (wrapped.isFinite()) wrapped else 0f
}

/** Exact Abyssal Garden purple-zone factor around c0 = (6, 84). */
fun violetZoneFactor(x: Float, z: Float): Float {
    if (!x.isFinite() || !z.isFinite()) return 0f
    val dx = x - 6f
    val dz = z - 84f
    return smoothstep(44f, 26f, sqrt(dx * dx + dz * dz))
}

/** Exact horizontal yaw from look-from to look-at matching Abyssal Garden's atan2(dx, -dz). */
fun gardenYawLookAt(from: Vec3, to: Vec3): Float {
    val dx = safeFinite(to.x - from.x)
    val dz = safeFinite(to.z - from.z)
    return if (abs(dx) < 1e-6f && abs(dz) < 1e-6f) 0f else atan2(dx, -dz)
}
