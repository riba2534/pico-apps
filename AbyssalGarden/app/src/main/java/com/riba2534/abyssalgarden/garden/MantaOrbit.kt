package com.riba2534.abyssalgarden.garden

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class MantaSpec(
    val center: Vec3,
    val radius: Float,
    val phase0: Float,
    val omega: Float,
    val scale: Float,
    val seed: Float,
)

data class MantaPose(
    val position: Vec3,
    val rotation: Quat,
    val scale: Float,
    val seed: Float,
)

/**
 * Exact 6-manta elliptical gliding orbits (`Cr` in app.pretty.js) with graceful pitch,
 * heading alignment, natural banking into turns (`bank = -0.28 * sign(omega)`), and subtle
 * sonar resonance excitement (gentle upward arc + expressive banking).
 */
object MantaOrbit {
    val SPECS: List<MantaSpec> = listOf(
        MantaSpec(Vec3(1f, -28f, 3.5f), 14f, 3.012f, 0.085f, 3.6f, 0.10f),
        MantaSpec(Vec3(49f, -31f, 24.5f), 5f, 0.029f, -0.080f, 3.7f, 0.40f),
        MantaSpec(Vec3(0f, -14f, -80f), 34f, 0.300f, 0.060f, 5.2f, 0.70f),
        MantaSpec(Vec3(-50f, -18f, 20f), 26f, 5.000f, -0.075f, 3.8f, 0.55f),
        MantaSpec(Vec3(10f, -16f, 86f), 26f, 2.200f, 0.070f, 4.4f, 0.85f),
        MantaSpec(Vec3(20f, -11f, -20f), 46f, 4.200f, -0.045f, 5.6f, 0.25f),
    )

    fun evaluate(spec: MantaSpec, timeSec: Float, excitement: Float = 0f): MantaPose {
        val excite = clamp(excitement, 0f, 1f)
        val a = safeFinite(timeSec) * spec.omega + spec.phase0
        val lift = excite * 0.85f
        val pos = Vec3(
            spec.center.x + spec.radius * cos(a),
            spec.center.y + 1.5f * sin(2f * a + spec.seed * 10f) + lift,
            spec.center.z + spec.radius * 0.72f * sin(a),
        )
        val dirSign = if (spec.omega >= 0f) 1f else -1f
        val fwd = Vec3(
            -spec.radius * sin(a),
            3.0f * cos(2f * a + spec.seed * 10f) + excite * 0.55f,
            spec.radius * 0.72f * cos(a),
        ).normalized() * dirSign

        val worldUp = Vec3.UP
        val right0 = (worldUp cross fwd).let {
            if (it.lengthSq() > 1e-5f) it.normalized() else Vec3(1f, 0f, 0f)
        }
        val up0 = (fwd cross right0).normalized()

        // Graceful banking into turn (deepens gently when responding to sonar)
        val bank = -(0.28f + 0.14f * excite) * dirSign
        val cb = cos(bank)
        val sb = sin(bank)
        val right = (right0 * cb + up0 * sb).normalized()
        val up = (up0 * cb - right0 * sb).normalized()

        // Manta mesh nose points along +Z, wings along +X, dorsal back along +Y -> basis (right, up, fwd)
        val quat = basisToQuat(right, up, fwd)
        return MantaPose(pos, quat, spec.scale, spec.seed)
    }

    /** Converts orthonormal right-handed basis columns (xAxis, yAxis, zAxis) to a unit quaternion. */
    fun basisToQuat(xAxis: Vec3, yAxis: Vec3, zAxis: Vec3): Quat {
        val m00 = xAxis.x; val m01 = yAxis.x; val m02 = zAxis.x
        val m10 = xAxis.y; val m11 = yAxis.y; val m12 = zAxis.y
        val m20 = xAxis.z; val m21 = yAxis.z; val m22 = zAxis.z
        val trace = m00 + m11 + m22
        val q = if (trace > 0f) {
            val s = sqrt(trace + 1f) * 2f
            Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt(maxOf(1e-6f, 1f + m00 - m11 - m22)) * 2f
            Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
        } else if (m11 > m22) {
            val s = sqrt(maxOf(1e-6f, 1f + m11 - m00 - m22)) * 2f
            Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
        } else {
            val s = sqrt(maxOf(1e-6f, 1f + m22 - m00 - m11)) * 2f
            Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
        }
        return q.normalized()
    }
}
