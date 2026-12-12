package com.riba2534.abyssalgarden.garden

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class TourPose(
    val position: Vec3,
    val lookAt: Vec3,
    val yaw: Float,
)

/**
 * Adapted 25-control-point Catmull-Rom scenic tour spline (`jt` in app.pretty.js)
 * with arc-length reparameterization (`y0`) and 60-second loop cadence (`Ds = 60`).
 */
class TourSpline {
    companion object {
        const val DURATION_SEC = 60f
        private const val ARC_SAMPLES = 4096
        private const val LUT_SIZE = 1024

        // 25 keyframes x 6 floats: (posX, posY, posZ, lookX, lookY, lookZ)
        private val KEYFRAMES = floatArrayOf(
            // Match VP1 in world_meta.bin and keep crouching clearance on return.
            10f, -41.681446f, 7f, -9f, -31f, -10f,
            7.5f, -41.5f, 5.5f, -10f, -31f, -12f,
            9f, -40.5f, 18f, 17f, -37f, 42f,
            22f, -39.2f, 40f, 48f, -36f, 45f,
            38f, -39.2f, 46f, 57f, -27f, 18f,
            50f, -36.4f, 35f, 58f, -24f, 8f,
            55f, -39f, 20f, 60f, -18f, -10f,
            58f, -34f, -12f, 40f, -26f, -60f,
            50f, -30f, -44f, 10f, -26f, -80f,
            30f, -30f, -70f, 4f, -28f, -90f,
            12f, -38.5f, -62f, 6f, -27f, -90f,
            -4f, -36.5f, -70f, 0f, -14f, -100f,
            -16f, -37f, -84f, 0f, -22f, -108f,
            -29f, -38f, -90f, -44f, -34f, -60f,
            -41f, -38f, -70f, -56f, -34f, -40f,
            -53f, -38f, -50f, -60f, -34f, -20f,
            -58f, -38f, -28f, -60f, -32f, 0f,
            // Leave room for a seated lean above the return leg's outcrop.
            -57f, -37.4f, -10f, -60f, -30f, 16f,
            -60f, -38f, 10f, -50f, -36f, 40f,
            -52f, -37f, 36f, -20f, -35f, 44f,
            -22f, -38f, 43f, 4f, -38f, 52f,
            -6f, -39.2f, 44.5f, 4f, -37f, 70f,
            3f, -40.6f, 53f, 3f, -35f, 84f,
            3f, -41.5f, 62f, 1f, -30f, 100f,
            4f, -39f, 76f, 3f, -22f, 100f,
        )

        private val COUNT = KEYFRAMES.size / 6
    }

    private val arcLut = FloatArray(LUT_SIZE + 1)
    private val heading = FloatArray(LUT_SIZE + 1)

    init {
        val cumLen = FloatArray(ARC_SAMPLES + 1)
        var prev = evalRaw(0f).position
        for (i in 1..ARC_SAMPLES) {
            val u = i.toFloat() / ARC_SAMPLES * (COUNT - 1)
            val cur = evalRaw(u).position
            cumLen[i] = cumLen[i - 1] + (cur - prev).length()
            prev = cur
        }
        val totalLen = max(cumLen[ARC_SAMPLES], 1e-6f)
        var s = 0
        for (i in 0..LUT_SIZE) {
            val target = i.toFloat() / LUT_SIZE * totalLen
            while (s < ARC_SAMPLES - 1 && cumLen[s + 1] < target) s++
            val denom = max(cumLen[s + 1] - cumLen[s], 1e-6f)
            val frac = (target - cumLen[s]) / denom
            arcLut[i] = ((s + frac) / ARC_SAMPLES) * (COUNT - 1)
            val desired = evalRaw(arcLut[i]).yaw
            val prevYaw = heading[max(0, i-1)]
            val limit = 0.46f * DURATION_SEC / LUT_SIZE
            heading[i] = if (i == 0) desired else prevYaw + wrapAngle(desired-prevYaw).coerceIn(-limit, limit)
        }
    }

    private fun evalRaw(uRaw: Float): TourPose {
        val u = clamp(uRaw, 0f, (COUNT - 1).toFloat())
        val seg = min(floor(u).toInt(), COUNT - 2)
        val c = u - seg
        val c2 = c * c
        val c3 = c2 * c
        val i0 = max(seg - 1, 0) * 6
        val i1 = seg * 6
        val i2 = (seg + 1) * 6
        val i3 = min(seg + 2, COUNT - 1) * 6

        val out = FloatArray(6)
        for (n in 0 until 6) {
            val p0 = KEYFRAMES[i0 + n]
            val p1 = KEYFRAMES[i1 + n]
            val p2 = KEYFRAMES[i2 + n]
            val p3 = KEYFRAMES[i3 + n]
            out[n] = 0.5f * (
                2f * p1 +
                    (p2 - p0) * c +
                    (2f * p0 - 5f * p1 + 4f * p2 - p3) * c2 +
                    (3f * p1 - p0 - 3f * p2 + p3) * c3
                )
        }
        val pos = Vec3(out[0], out[1], out[2])
        val look = Vec3(out[3], out[4], out[5])
        return TourPose(pos, look, gardenYawLookAt(pos, look))
    }

    /** Samples the tour continuously, ping-ponging gently across the 60s scenic route. */
    fun sampleAtTime(elapsedSec: Float): TourPose {
        val period = DURATION_SEC * 2f
        val mod = ((elapsedSec % period) + period) % period
        val norm = if (mod <= DURATION_SEC) mod / DURATION_SEC else (period - mod) / DURATION_SEC
        // Constant arc speed between three-second acceleration and braking ramps.
        val r = 3f / DURATION_SEC
        val eased = when {
            norm < r -> norm * norm / (2*r)
            norm > 1-r -> 1-r - (1-norm)*(1-norm)/(2*r)
            else -> norm - r/2
        } / (1-r)
        val scaled = eased * LUT_SIZE
        val idx = min(floor(scaled).toInt(), LUT_SIZE - 1)
        val frac = scaled - idx
        val u = arcLut[idx] + (arcLut[idx + 1] - arcLut[idx]) * frac
        return evalRaw(u).copy(yaw = wrapAngle(lerp(heading[idx], heading[idx+1], frac)))
    }
}
