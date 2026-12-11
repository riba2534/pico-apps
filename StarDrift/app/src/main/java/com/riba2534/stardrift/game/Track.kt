package com.riba2534.stardrift.game

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One arc-length sample of the track centerline with its local frame. */
data class TrackSample(
    val s: Float,
    val pos: Vec3,
    val forward: Vec3,
    val right: Vec3,
    val up: Vec3,
    /** Signed curvature in the horizontal plane (1/m), positive = turning left. */
    val curvature: Float,
    val bank: Float,
)

data class BoostPad(val s: Float, val d: Float, val length: Float = 6f, val halfWidth: Float = 2.2f)

/**
 * Closed race track built from a centripetal Catmull-Rom spline through original control points,
 * resampled at a fixed arc-length step so every system can index it by distance `s`.
 */
class Track(
    controlPoints: List<Vec3> = DEFAULT_LAYOUT,
    val halfWidth: Float = 7f,
    val step: Float = 1f,
) {
    val samples: List<TrackSample>
    val length: Float
    val boostPads: List<BoostPad>
    val gateDistances: List<Float>
    val railOffset get() = halfWidth + 0.3f
    val leftEdge: List<Vec3>
    val rightEdge: List<Vec3>
    val minBound: Vec3
    val maxBound: Vec3

    init {
        val dense = sampleSpline(controlPoints, 40)
        // cumulative arc length of the dense polyline
        val cum = FloatArray(dense.size + 1)
        for (i in dense.indices) {
            val a = dense[i]
            val b = dense[(i + 1) % dense.size]
            cum[i + 1] = cum[i] + (b - a).length()
        }
        length = cum[dense.size]
        val count = (length / step).toInt()
        val positions = ArrayList<Vec3>(count)
        var j = 0
        for (k in 0 until count) {
            val target = k * length / count
            while (cum[j + 1] < target) j++
            val segLen = cum[j + 1] - cum[j]
            val t = if (segLen > 0) (target - cum[j]) / segLen else 0f
            positions += Vec3.lerp(dense[j], dense[(j + 1) % dense.size], t)
        }
        val realStep = length / count
        val n = positions.size
        val fwd = List(n) { i -> (positions[(i + 1) % n] - positions[(i - 1 + n) % n]).normalized() }
        // signed horizontal curvature from heading change
        val heading = FloatArray(n) { i -> atan2(-fwd[i].x, -fwd[i].z) }
        val rawCurv = FloatArray(n) { i ->
            wrapAngle(heading[(i + 1) % n] - heading[(i - 1 + n) % n]) / (2 * realStep)
        }
        // smooth curvature so banking does not jitter
        val curv = FloatArray(n) { i ->
            var acc = 0f
            for (o in -6..6) acc += rawCurv[(i + o + n) % n]
            acc / 13f
        }
        samples = List(n) { i ->
            val f = fwd[i]
            // Smooth the physical banking separately from steering curvature. A sharp transition
            // twists the full road width and can otherwise put one axle through the chassis.
            var bank = 0f
            for (o in -12..12) bank += (curv[(i + o + n) % n] * 9f).coerceIn(-0.22f, 0.22f)
            bank /= 25f
            val flatRight = (f cross Vec3.UP).normalized()
            val flatUp = (flatRight cross f).normalized()
            // bank: rotate the frame around forward so the surface tilts into the curve
            val rot = Quat.axisAngle(f, -bank)
            val up = rot.rotate(flatUp).normalized()
            val right = rot.rotate(flatRight).normalized()
            TrackSample(i * realStep, positions[i], f, right, up, curv[i], bank)
        }
        leftEdge = samples.map { it.pos - it.right * halfWidth }
        rightEdge = samples.map { it.pos + it.right * halfWidth }
        boostPads = listOf(
            BoostPad(length * 0.06f, 0f),
            BoostPad(length * 0.31f, -3.2f),
            BoostPad(length * 0.55f, 3.2f),
            BoostPad(length * 0.83f, 0f),
        )
        gateDistances = (1 until 12).map { it * length / 12f }
        var mn = Vec3(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        var mx = Vec3(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (p in positions) {
            mn = Vec3(min(mn.x, p.x), min(mn.y, p.y), min(mn.z, p.z))
            mx = Vec3(max(mx.x, p.x), max(mx.y, p.y), max(mx.z, p.z))
        }
        minBound = mn
        maxBound = mx
    }

    fun wrap(s: Float): Float {
        val r = s % length
        return if (r < 0) r + length else r
    }

    /** Same interpolation as sampleAt, without constructing a pose in physics or AI loops. */
    fun curvatureAt(s: Float): Float {
        val f = wrap(s) / samples[1].s
        val index = f.toInt()
        val a = samples[index % samples.size].curvature
        return a + (samples[(index + 1) % samples.size].curvature - a) * (f - index)
    }

    /** Intersect the suspension axis with the actual triangulated road, including its bank. */
    fun suspensionHeight(s: Float, p: Vec3, axis: Vec3): Float {
        val n = samples.size
        val mid = (s / samples[1].s).toInt()
        for (offset in 0..12) {
            val i = (mid + (if (offset % 2 == 0) offset / 2 else -(offset + 1) / 2) + n) % n
            val j = (i + 1) % n
            val h = triangleHeight(p, axis, leftEdge[i], leftEdge[j], rightEdge[j])
            if (h.isFinite()) return h
            val other = triangleHeight(p, axis, leftEdge[i], rightEdge[j], rightEdge[i])
            if (other.isFinite()) return other
        }
        return 0f
    }

    private fun triangleHeight(p: Vec3, axis: Vec3, a: Vec3, b: Vec3, c: Vec3): Float {
        val ux = b.x - a.x
        val uy = b.y - a.y
        val uz = b.z - a.z
        val vx = c.x - a.x
        val vy = c.y - a.y
        val vz = c.z - a.z
        val hx = axis.y * vz - axis.z * vy
        val hy = axis.z * vx - axis.x * vz
        val hz = axis.x * vy - axis.y * vx
        val det = ux * hx + uy * hy + uz * hz
        val dx = p.x - a.x
        val dy = p.y - a.y
        val dz = p.z - a.z
        val u = (dx * hx + dy * hy + dz * hz) / det
        if (u < -0.00001f || u > 1.00001f) return Float.NaN
        val qx = dy * uz - dz * uy
        val qy = dz * ux - dx * uz
        val qz = dx * uy - dy * ux
        val v = (axis.x * qx + axis.y * qy + axis.z * qz) / det
        if (v < -0.00001f || u + v > 1.00001f) return Float.NaN
        return (vx * qx + vy * qy + vz * qz) / det
    }

    /** Interpolated frame at distance [s] (wrapped). */
    fun sampleAt(s: Float): TrackSample {
        val w = wrap(s)
        val f = w / samples[1].s
        val i0 = floor(f).toInt() % samples.size
        val i1 = (i0 + 1) % samples.size
        val t = f - floor(f)
        val a = samples[i0]
        val b = samples[i1]
        return TrackSample(
            w,
            Vec3.lerp(a.pos, b.pos, t),
            Vec3.lerp(a.forward, b.forward, t).normalized(),
            Vec3.lerp(a.right, b.right, t).normalized(),
            Vec3.lerp(a.up, b.up, t).normalized(),
            a.curvature + (b.curvature - a.curvature) * t,
            a.bank + (b.bank - a.bank) * t,
        )
    }

    /** World position of a point at distance [s], lateral offset [d] (meters, + = right), height [h] above surface. */
    fun pointAt(s: Float, d: Float, h: Float = 0f): Vec3 {
        val smp = sampleAt(s)
        return smp.pos + smp.right * d + smp.up * h
    }

    /** Signed forward distance from a to b along the loop in (-L/2, L/2]. */
    fun delta(a: Float, b: Float): Float {
        var d = wrap(b) - wrap(a)
        if (d > length / 2) d -= length
        if (d <= -length / 2) d += length
        return d
    }

    /** Max curvature magnitude in a window ahead of [s], used by AI braking. */
    fun upcomingCurvature(s: Float, lookahead: Float): Float {
        var m = 0f
        var x = 0f
        while (x <= lookahead) {
            m = max(m, abs(curvatureAt(s + x)))
            x += 4f
        }
        return m
    }

    companion object {
        const val ROUTE = "orbit-2"
        const val RAIL_RADIUS = 0.11f

        /** Original layout (meters): start straight, climbing sweeper, S-bends, hairpin, fast descent. */
        val DEFAULT_LAYOUT = listOf(
            Vec3(0f, 0f, -27f),
            Vec3(0f, 0f, -70f),
            Vec3(8f, 1.5f, -125f),
            Vec3(45f, 5f, -160f),
            Vec3(100f, 9f, -158f),
            Vec3(140f, 12f, -120f),
            Vec3(135f, 13f, -75f),
            Vec3(100f, 10f, -55f),
            Vec3(80f, 6f, -20f),
            Vec3(105f, 4f, 15f),
            Vec3(125f, 5f, 55f),
            Vec3(100f, 8f, 95f),
            Vec3(55f, 11f, 100f),
            Vec3(35f, 9f, 70f),
            Vec3(48f, 6f, 40f),
            Vec3(42f, 4.5f, 25f),
            Vec3(29f, 3f, 21f),
            Vec3(17f, 2f, 28f),
            Vec3(11f, 1.5f, 40f),
            Vec3(0f, 1f, 49f),
            Vec3(-13f, 0.6f, 45f),
            Vec3(-16f, 0.4f, 33f),
            Vec3(-8f, 0.2f, 22f),
            Vec3(0f, 0.1f, 13f),
        )

        /** Centripetal Catmull-Rom through a closed list of points. */
        fun sampleSpline(points: List<Vec3>, perSegment: Int): List<Vec3> {
            val n = points.size
            val out = ArrayList<Vec3>(n * perSegment)
            for (i in 0 until n) {
                val p0 = points[(i - 1 + n) % n]
                val p1 = points[i]
                val p2 = points[(i + 1) % n]
                val p3 = points[(i + 2) % n]
                val t0 = 0f
                val t1 = t0 + sqrt((p1 - p0).length())
                val t2 = t1 + sqrt((p2 - p1).length())
                val t3 = t2 + sqrt((p3 - p2).length())
                for (k in 0 until perSegment) {
                    val t = t1 + (t2 - t1) * k / perSegment
                    val a1 = p0 * ((t1 - t) / (t1 - t0)) + p1 * ((t - t0) / (t1 - t0))
                    val a2 = p1 * ((t2 - t) / (t2 - t1)) + p2 * ((t - t1) / (t2 - t1))
                    val a3 = p2 * ((t3 - t) / (t3 - t2)) + p3 * ((t - t2) / (t3 - t2))
                    val b1 = a1 * ((t2 - t) / (t2 - t0)) + a2 * ((t - t0) / (t2 - t0))
                    val b2 = a2 * ((t3 - t) / (t3 - t1)) + a3 * ((t - t1) / (t3 - t1))
                    out += b1 * ((t2 - t) / (t2 - t1)) + b2 * ((t - t1) / (t2 - t1))
                }
            }
            return out
        }
    }
}
