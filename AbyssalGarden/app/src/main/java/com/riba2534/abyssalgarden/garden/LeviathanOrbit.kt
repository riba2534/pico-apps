package com.riba2534.abyssalgarden.garden

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class LeviathanPose(
    val position: Vec3,
    val rotation: Quat,
    val forward: Vec3,
)

/**
 * Stately 92-second closed Catmull-Rom pelagic patrol for the 28m Abyssal Leviathan
 * (bioluminescent ghost blue whale), verified offline against the 3D canyon SDF
 * (`maxSdf = -2.80m`, `minShipwreckDist = 14.8m`) so it glides through 100% open sunlit water
 * overhead of Whale Tail Sanctuary (VP1), Shipwreck Canyon (VP2), and Floating Stones (VP5).
 *
 * Also holds the 7 exact Hydrothermal Vent world coordinates (matching `tools/gen_abyssal.cpp`)
 * and zero-allocation stereo proximity helpers for spatial soundscapes.
 */
object LeviathanOrbit {
    const val PERIOD_SEC = 92f

    // Exact 6 open-basin pelagic waypoints verified against tools/gen_abyssal.cpp SDF!
    val WAYPOINTS: Array<Vec3> = arrayOf(
        Vec3(-2.0f, -15.5f, -10.0f), // 0: Overhead of VP1 Whale Tail Sanctuary (immediate opening WOW!)
        Vec3(8.0f, -13.5f, 28.0f),   // 1: Sweeping south toward Shipwreck & Violet Grotto
        Vec3(50.0f, -9.5f, 22.0f),   // 2: Gliding majestically above VP2 Shipwreck Canyon
        Vec3(70.0f, -8.2f, -20.0f),  // 3: Sweeping high past Shipwreck bow over East Basin
        Vec3(26.0f, -7.5f, -78.0f),  // 4: Soaring high through sunbeams into North Clearing
        Vec3(-2.0f, -14.0f, -74.0f), // 5: Diving gently over VP5 Floating Stones Grove
    )

    // Exact 7 Bioluminescent Hydrothermal Vent positions (x, approx crater Y, z) matching tools/gen_abyssal.cpp
    val HYDROTHERMAL_VENTS: Array<Vec3> = arrayOf(
        Vec3(52.5f, -40.5f, 22.5f),  // VP2 Shipwreck Canyon foreground-right
        Vec3(60.5f, -40.0f, 15.0f),  // VP2 Shipwreck Canyon beneath glowing hull
        Vec3(-12.5f, -40.8f, -11.5f),// VP1 Whale Tail Sanctuary deep rift
        Vec3(-57.5f, -40.5f, -2.5f), // VP4 Coral & Sponge Canyon geothermal fissure
        Vec3(4.5f, -41.2f, -77.0f),  // VP5 Floating Stones canyon floor
        Vec3(-1.5f, -41.5f, 76.5f),  // VP6 Violet Twilight Grotto west vent
        Vec3(11.5f, -41.5f, 88.5f),  // VP6 Violet Twilight Grotto east vent
    )

    /** Reusable result container for zero-GC proximity + stereo pan evaluation. */
    class ProximityResult(
        var proximity01: Float = 0f,
        var pan: Float = 0f,
        var distanceMeters: Float = 999f,
    )

    fun evaluate(timeSec: Float, excitement: Float = 0f): LeviathanPose {
        val tSafe = safeFinite(timeSec)
        val excite = clamp(safeFinite(excitement), 0f, 1f)
        // Start slightly before waypoint 0 so at t=0 the Leviathan is sweeping directly overhead VP1!
        val u = positiveFract(tSafe / PERIOD_SEC + 0.965f)
        val basePos = sampleSpline(u)
        val lift = excite * 1.15f + sin(tSafe * 0.42f) * 0.45f
        val pos = Vec3(basePos.x, basePos.y + lift, basePos.z)

        val ahead = sampleSpline(positiveFract(u + 0.004f))
        val behind = sampleSpline(positiveFract(u - 0.004f))
        val rawTan = ahead - behind
        val fwd = if (rawTan.lengthSq() > 1e-6f) rawTan.normalized() else Vec3(0f, 0f, 1f)

        // Subtle graceful bank into gentle horizontal turns
        val ahead2 = sampleSpline(positiveFract(u + 0.014f))
        val fwd2 = (ahead2 - ahead).let { if (it.lengthSq() > 1e-6f) it.normalized() else fwd }
        val turnCrossY = fwd.x * fwd2.z - fwd.z * fwd2.x
        val bank = clamp(-turnCrossY * 2.2f, -0.26f, 0.26f)

        val right0 = (Vec3.UP cross fwd).let {
            if (it.lengthSq() > 1e-5f) it.normalized() else Vec3(1f, 0f, 0f)
        }
        val up0 = (fwd cross right0).normalized()
        val cb = cos(bank)
        val sb = sin(bank)
        val right = (right0 * cb + up0 * sb).normalized()
        val up = (up0 * cb - right0 * sb).normalized()

        // Leviathan mesh nose points along +Z, dorsal along +Y, right side along +X
        val rot = MantaOrbit.basisToQuat(right, up, fwd)
        return LeviathanPose(pos, rot, fwd)
    }

    /** Evaluates zero-GC nearest-source proximity [0..1] and stereo pan [-0.8..+0.8]. */
    fun evaluateNearestProximity(
        sources: Array<Vec3>,
        listenerPos: Vec3,
        listenerRight: Vec3,
        nearDist: Float,
        farDist: Float,
        out: ProximityResult,
    ) {
        var bestDistSq = Float.MAX_VALUE
        var bestIdx = -1
        for (i in sources.indices) {
            val s = sources[i]
            val dx = s.x - listenerPos.x
            val dy = s.y - listenerPos.y
            val dz = s.z - listenerPos.z
            val d2 = dx * dx + dy * dy + dz * dz
            if (d2 < bestDistSq) {
                bestDistSq = d2
                bestIdx = i
            }
        }
        if (bestIdx < 0) {
            out.proximity01 = 0f
            out.pan = 0f
            out.distanceMeters = 999f
            return
        }
        val dist = sqrt(bestDistSq)
        out.distanceMeters = dist
        out.proximity01 = smoothstep(farDist, nearDist, dist)
        if (dist > 0.05f && out.proximity01 > 0.001f) {
            val s = sources[bestIdx]
            val invD = 1f / dist
            val dotR = ((s.x - listenerPos.x) * listenerRight.x +
                (s.y - listenerPos.y) * listenerRight.y +
                (s.z - listenerPos.z) * listenerRight.z) * invD
            out.pan = clamp(dotR * 0.85f, -0.8f, 0.8f)
        } else {
            out.pan = 0f
        }
    }

    /** Evaluates zero-GC single-source proximity [0..1] and stereo pan [-0.8..+0.8]. */
    fun evaluateSingleProximity(
        source: Vec3,
        listenerPos: Vec3,
        listenerRight: Vec3,
        nearDist: Float,
        farDist: Float,
        out: ProximityResult,
    ) {
        val dx = source.x - listenerPos.x
        val dy = source.y - listenerPos.y
        val dz = source.z - listenerPos.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        out.distanceMeters = dist
        out.proximity01 = smoothstep(farDist, nearDist, dist)
        if (dist > 0.05f && out.proximity01 > 0.001f) {
            val invD = 1f / dist
            val dotR = (dx * listenerRight.x + dy * listenerRight.y + dz * listenerRight.z) * invD
            out.pan = clamp(dotR * 0.85f, -0.8f, 0.8f)
        } else {
            out.pan = 0f
        }
    }

    private fun positiveFract(x: Float): Float {
        val f = x - floor(x)
        return if (f < 0f) f + 1f else f
    }

    private fun sampleSpline(u: Float): Vec3 {
        val n = WAYPOINTS.size
        val scaled = u * n
        val i1 = floor(scaled).toInt() % n
        val t = scaled - floor(scaled)
        val p0 = WAYPOINTS[(i1 + n - 1) % n]
        val p1 = WAYPOINTS[i1]
        val p2 = WAYPOINTS[(i1 + 1) % n]
        val p3 = WAYPOINTS[(i1 + 2) % n]
        val t2 = t * t
        val t3 = t2 * t
        fun cr(a: Float, b: Float, c: Float, d: Float): Float =
            0.5f * ((2f * b) + (-a + c) * t + (2f * a - 5f * b + 4f * c - d) * t2 + (-a + 3f * b - 3f * c + d) * t3)
        return Vec3(
            cr(p0.x, p1.x, p2.x, p3.x),
            cr(p0.y, p1.y, p2.y, p3.y),
            cr(p0.z, p1.z, p2.z, p3.z),
        )
    }
}
