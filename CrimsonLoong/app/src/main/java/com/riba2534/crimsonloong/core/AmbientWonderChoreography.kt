package com.riba2534.crimsonloong.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Single crane kinematic pose evaluated in pure Kotlin (18 cranes total, 1 batched RawMesh). */
data class CraneSample(
    var pos: Vec3 = Vec3.ZERO,
    var forward: Vec3 = Vec3.FORWARD,
    var right: Vec3 = Vec3.RIGHT,
    var up: Vec3 = Vec3.UP,
    var wingAngleRad: Float = 0f,
    var scale: Float = 1.6f,
    var visible: Boolean = true,
)

/** Single 3D camera-wrapped rain streak segment. */
data class RainStreakSample(
    var top: Vec3 = Vec3.ZERO,
    var bottom: Vec3 = Vec3.ZERO,
    var width: Float = 0.02f,
    var alpha: Float = 0.5f,
)

/** Single 3D camera-wrapped near-field tumbling maple leaf. */
data class NearLeafSample(
    var pos: Vec3 = Vec3.ZERO,
    var right: Vec3 = Vec3.RIGHT,
    var up: Vec3 = Vec3.UP,
    var halfSize: Float = 0.14f,
)

/** Single 3D camera-wrapped glowing ember / dusk firefly mote or dragon aura spark. */
data class GlowMoteSample(
    var pos: Vec3 = Vec3.ZERO,
    var halfSize: Float = 0.07f,
    var r: Float = 1f,
    var g: Float = 0.8f,
    var b: Float = 0.3f,
    var alpha: Float = 1f,
)

/** Single segment of a jagged multi-branch forked lightning bolt. */
data class BoltSegmentSample(
    var start: Vec3 = Vec3.ZERO,
    var end: Vec3 = Vec3.ZERO,
    var coreRadius: Float = 0.14f,
    var glowRadius: Float = 0.58f,
    var active: Boolean = false,
)

/**
 * Deterministic, zero-GC pure-Kotlin kinematics for CrimsonLoong's living 360° eastern-fantasy wonders:
 * 1. Flock of 18 soaring oriental White Cranes (`丹顶鹤`) circling the Zhangjiajie karst spires & canyon
 * 2. 160 camera-wrapped 3D slanted storm rain streaks (1.2m–9.5m stereo parallax, chapter-gated)
 * 3. 32 near-field tumbling crimson maple leaves & 48 floating golden dust / ember motes
 * 4. 48 dual-dragon ambient aura sparks (28 Red embers + 20 White frost crystals)
 * 5. Multi-branch jagged forked lightning generator (main trunk + 4 branches + clash side-arcs)
 */
object AmbientWonderChoreography {
    const val CRANE_COUNT = 18
    const val RAIN_STREAK_COUNT = 160
    const val NEAR_LEAF_COUNT = 32
    const val NEAR_MOTE_COUNT = 48
    const val DRAGON_AURA_RED_COUNT = 28
    const val DRAGON_AURA_WHITE_COUNT = 20
    const val DRAGON_AURA_TOTAL = DRAGON_AURA_RED_COUNT + DRAGON_AURA_WHITE_COUNT

    // 10 main trunk + 4 branches * 4 segs + 2 clash side-arcs * 6 segs = 38 total pre-allocated segments
    const val BOLT_MAX_SEGMENTS = 38

    /** Evaluates storm rain intensity: active during storm & duel, cleanly blown away on BLAST. */
    fun rainIntensityAt(timeSec: Float, stormMix: Float): Float {
        val stormDrive = sm(0.28f, 0.78f, stormMix)
        val postBlastClear = 1f - sm(FilmBeats.BLAST, FilmBeats.BLAST + 0.85f, timeSec)
        return clamp(stormDrive * postBlastClear, 0f, 1f)
    }

    /** Evaluates crane flock visibility: serene in dusk & finale, retreating gracefully during peak storm. */
    fun craneVisibilityAt(stormMix: Float): Float = clamp(1f - sm(0.42f, 0.74f, stormMix), 0f, 1f)

    /**
     * Updates 18 white cranes in-place (zero allocations).
     * - Cranes 0..9: soaring & gliding in elliptical thermals around the hero karst spires `(2, 58..82, -52)`.
     * - Cranes 10..17: majestic V-skein sweeping across the upper canyon & over the 「赤龍」 gate.
     */
    fun sampleCranes(
        wallTime: Float,
        stormMix: Float,
        out: Array<CraneSample>,
    ): Float {
        val vis = craneVisibilityAt(stormMix)
        val stormScatter = sm(0.28f, 0.74f, stormMix)
        val count = minOf(out.size, CRANE_COUNT)
        for (i in 0 until count) {
            val s = out[i]
            if (vis <= 0.01f) {
                s.visible = false
                continue
            }
            s.visible = true
            val fi = i.toFloat()
            val pos: Vec3
            val vel: Vec3
            val bankTarget: Float
            if (i < 10) {
                // Inner spire circling flock around main Zhangjiajie karst pillars
                val period = 24f + (i % 4) * 3.4f
                val omega = TAU / period
                val dir = if (i % 2 == 0) 1f else -1f
                val ang = wallTime * omega * dir + fi * 0.63f
                val rx = (34f + (i % 5) * 6.5f) * (1f + stormScatter * 0.45f)
                val rz = (22f + (i % 3) * 5.5f) * (1f + stormScatter * 0.45f)
                val cx = 4f + sin(fi * 1.9f) * 8f
                val cz = -52f + cos(fi * 1.3f) * 10f
                val baseY = 50f + (i % 5) * 7.8f + stormScatter * 28f
                val bobY = sin(wallTime * 0.55f + fi * 1.1f) * 2.8f
                val px = cx + cos(ang) * rx
                val pz = cz + sin(ang) * rz
                val vx = -sin(ang) * rx * omega * dir
                val vz = cos(ang) * rz * omega * dir
                val vy = cos(wallTime * 0.55f + fi * 1.1f) * 2.8f * 0.55f
                pos = Vec3(px, baseY + bobY, pz)
                vel = Vec3(vx, vy, vz)
                bankTarget = -dir * 0.28f
                s.scale = (1.55f + (i % 3) * 0.24f) * (0.4f + 0.6f * vis)
            } else {
                // High canyon V-formation gliding over the valley & gate toward distant spires
                val idx = i - 10
                val side = if (idx % 2 == 0) 1f else -1f
                val rank = (idx + 1) / 2
                val loopT = wrap01(wallTime * 0.028f + 0.12f)
                val leaderAng = loopT * TAU
                val lx = cos(leaderAng) * 76f
                val lz = -24f + sin(leaderAng) * 56f
                val lvx = -sin(leaderAng) * 76f * TAU * 0.028f
                val lvz = cos(leaderAng) * 56f * TAU * 0.028f
                val lFwd = Vec3(lvx, 0f, lvz).normalized(Vec3.FORWARD)
                val lRight = Vec3.UP.cross(lFwd).normalized(Vec3.RIGHT)
                val ly = 40f + sin(leaderAng * 2f) * 8f + rank * 0.9f + stormScatter * 32f
                pos = Vec3(lx, ly, lz) - lFwd * (rank * 3.8f) + lRight * (side * rank * 3.2f)
                vel = Vec3(lvx, cos(leaderAng * 2f) * 8f * 2f * TAU * 0.028f, lvz)
                bankTarget = -0.22f
                s.scale = (1.85f + (idx % 3) * 0.20f) * (0.4f + 0.6f * vis)
            }

            val fwd = vel.normalized(Vec3.FORWARD)
            val flatRight = fwd.cross(Vec3.UP).normalized(Vec3.RIGHT)
            val flatUp = flatRight.cross(fwd).normalized(Vec3.UP)
            val cb = cos(bankTarget); val sb = sin(bankTarget)
            val bankedRight = (flatRight * cb + flatUp * sb).normalized(flatRight)
            val bankedUp = bankedRight.cross(fwd).normalized(flatUp)

            // Natural crane rhythm: 3.5s active wingbeats alternating with graceful 2.5s thermal glide!
            val cyclePhase = wrap01(wallTime * 0.16f + fi * 0.19f)
            val flapEnvelope = sm(0.0f, 0.12f, cyclePhase) * (1f - sm(0.52f, 0.68f, cyclePhase))
            val wingWave = sin(wallTime * (6.2f + (i % 3) * 0.55f) + fi * 1.4f)
            s.pos = pos
            s.forward = fwd
            s.right = bankedRight
            s.up = bankedUp
            s.wingAngleRad = wingWave * 0.58f * flapEnvelope + 0.08f * (1f - flapEnvelope)
        }
        return vis
    }

    /**
     * Updates 160 camera-wrapped 3D slanted storm rain streaks in-place.
     * Enforces >= 1.15m nose clearance from `viewerWorldPos` so stereo rain feels exhilarating without eye strain.
     */
    fun sampleRainStreaks(
        wallTime: Float,
        viewerWorldPos: Vec3,
        gust: Float,
        rainIntensity: Float,
        out: Array<RainStreakSample>,
    ) {
        val boxXZ = 18.0f
        val boxY = 14.0f
        val halfXZ = boxXZ * 0.5f
        val halfY = boxY * 0.5f
        val wind = 1.0f + clamp(gust, 0f, 1.8f) * 0.55f
        val vx = -5.6f * wind
        val vy = -19.8f
        val vz = 3.8f * wind
        val count = minOf(out.size, RAIN_STREAK_COUNT)
        for (i in 0 until count) {
            val s = out[i]
            val sx = hash1(i, 11) * boxXZ
            val sy = hash1(i, 23) * boxY
            val sz = hash1(i, 37) * boxXZ
            val speedVar = 0.84f + 0.34f * hash1(i, 47)

            var rx = wrapSigned(sx + vx * speedVar * wallTime - viewerWorldPos.x, boxXZ)
            var ry = wrapSigned(sy + vy * speedVar * wallTime - viewerWorldPos.y, boxY)
            var rz = wrapSigned(sz + vz * speedVar * wallTime - viewerWorldPos.z, boxXZ)

            // Push streaks inside nose clearance smoothly outward along XZ
            val distSq = rx * rx + ry * ry + rz * rz
            if (distSq < 1.35f * 1.35f) {
                val pushSign = if (i % 2 == 0) 1f else -1f
                rx += pushSign * 2.2f
                rz -= pushSign * 1.8f
            }
            val wx = viewerWorldPos.x + rx
            val wy = max(0.35f, viewerWorldPos.y + ry)
            val wz = viewerWorldPos.z + rz

            val streakTime = (0.042f + 0.022f * hash1(i, 61)) * speedVar
            val dist = sqrt(rx * rx + ry * ry + rz * rz)
            val distFade = sm(1.15f, 2.2f, dist) * (1f - sm(halfXZ * 0.72f, halfXZ * 1.05f, dist))
            s.top = Vec3(wx - vx * streakTime * 0.5f, wy - vy * streakTime * 0.5f, wz - vz * streakTime * 0.5f)
            s.bottom = Vec3(wx + vx * streakTime * 0.5f, wy + vy * streakTime * 0.5f, wz + vz * streakTime * 0.5f)
            s.width = 0.015f + 0.010f * hash1(i, 73)
            s.alpha = clamp(distFade * rainIntensity * (0.48f + 0.42f * hash1(i, 89)), 0f, 1f)
        }
    }

    /** Updates 32 near-field tumbling crimson autumn maple leaves wrapping in a 360° shell around the viewer. */
    fun sampleNearLeaves(
        wallTime: Float,
        viewerWorldPos: Vec3,
        gust: Float,
        out: Array<NearLeafSample>,
    ) {
        val boxXZ = 15.0f
        val boxY = 9.0f
        val wind = 1.0f + clamp(gust, 0f, 1.8f) * 0.95f
        val count = minOf(out.size, NEAR_LEAF_COUNT)
        for (i in 0 until count) {
            val s = out[i]
            val seedX = hash1(i, 131) * boxXZ
            val seedY = hash1(i, 149) * boxY
            val seedZ = hash1(i, 163) * boxXZ
            val ph = hash1(i, 179) * TAU

            val driftX = (-1.15f * wind) * wallTime + sin(wallTime * 0.95f + ph) * 0.85f
            val driftY = (-0.52f) * wallTime + cos(wallTime * 1.15f + ph * 1.3f) * 0.38f
            val driftZ = (0.72f * wind) * wallTime + sin(wallTime * 0.78f + ph * 0.7f) * 0.70f

            var rx = wrapSigned(seedX + driftX - viewerWorldPos.x, boxXZ)
            val ry = wrapSigned(seedY + driftY - viewerWorldPos.y, boxY)
            var rz = wrapSigned(seedZ + driftZ - viewerWorldPos.z, boxXZ)
            if (rx * rx + ry * ry + rz * rz < 1.40f * 1.40f) {
                rx += if (i % 2 == 0) 2.4f else -2.4f
                rz += if (i % 3 == 0) 2.0f else -2.0f
            }

            // Organic 3D fluttering tumble
            val yaw = wallTime * (1.2f + hash1(i, 191) * 1.1f) + ph
            val pitch = sin(wallTime * (2.1f + hash1(i, 197)) + ph) * 1.15f
            val roll = cos(wallTime * (1.7f + hash1(i, 211)) + ph * 1.4f) * 1.05f
            val q = (Quat.fromYaw(yaw) * Quat.fromAxisAngle(Vec3.RIGHT, pitch) * Quat.fromAxisAngle(Vec3.FORWARD, roll)).normalized()
            s.pos = Vec3(viewerWorldPos.x + rx, max(0.35f, viewerWorldPos.y + ry), viewerWorldPos.z + rz)
            s.right = q.rotate(Vec3.RIGHT)
            s.up = q.rotate(Vec3.UP)
            s.halfSize = 0.085f + 0.065f * hash1(i, 223)
        }
    }

    /**
     * Updates 48 near-field floating golden dusk firefly motes / drifting storm embers around the viewer.
     * Smoothly shifts palette from warm sunlit gold/firefly in dusk to blazing embers during roar/storm!
     */
    fun sampleNearMotes(
        wallTime: Float,
        viewerWorldPos: Vec3,
        stormMix: Float,
        fireHeat: Float,
        out: Array<GlowMoteSample>,
    ) {
        val boxXZ = 16.0f
        val boxY = 10.0f
        val emberShift = clamp(max(fireHeat * 0.9f, stormMix * 0.45f), 0f, 1f)
        val count = minOf(out.size, NEAR_MOTE_COUNT)
        for (i in 0 until count) {
            val s = out[i]
            val sx = hash1(i, 241) * boxXZ
            val sy = hash1(i, 251) * boxY
            val sz = hash1(i, 263) * boxXZ
            val ph = hash1(i, 271) * TAU

            val riseSpeed = lerp(0.28f, 1.15f, emberShift) * (0.7f + 0.6f * hash1(i, 281))
            val swayX = sin(wallTime * (0.65f + 0.35f * hash1(i, 293)) + ph) * 0.95f
            val swayZ = cos(wallTime * (0.58f + 0.30f * hash1(i, 307)) + ph * 1.2f) * 0.95f
            var rx = wrapSigned(sx + swayX - wallTime * 0.35f - viewerWorldPos.x, boxXZ)
            val ry = wrapSigned(sy + wallTime * riseSpeed - viewerWorldPos.y, boxY)
            var rz = wrapSigned(sz + swayZ + wallTime * 0.25f - viewerWorldPos.z, boxXZ)
            if (rx * rx + ry * ry + rz * rz < 1.35f * 1.35f) {
                rx += if (i % 2 == 0) 2.2f else -2.2f
            }
            val dist = sqrt(rx * rx + ry * ry + rz * rz)
            val distFade = sm(1.25f, 2.5f, dist) * (1f - sm(6.2f, 8.8f, dist))
            val twinkle = 0.42f + 0.58f * (0.5f + 0.5f * sin(wallTime * (2.2f + 2.4f * hash1(i, 313)) + ph))
            s.pos = Vec3(viewerWorldPos.x + rx, max(0.30f, viewerWorldPos.y + ry), viewerWorldPos.z + rz)
            s.halfSize = lerp(0.055f, 0.085f, emberShift) * (0.65f + 0.70f * hash1(i, 331))
            // Dusk warm gold-amber <-> crimson-orange fiery embers
            s.r = lerp(1.00f, 1.00f, emberShift)
            s.g = lerp(0.84f, 0.42f, emberShift)
            s.b = lerp(0.34f, 0.10f, emberShift)
            s.alpha = clamp(distFade * twinkle * lerp(0.68f, 0.92f, emberShift), 0f, 1f)
        }
    }

    /**
     * Updates 48 ambient dragon aura sparks (28 warm Red embers + 20 cold White frost crystals)
     * peeling gently off each dragon's head & upper spine so close-ups feel alive with elemental heat/frost!
     */
    fun sampleDragonAura(
        wallTime: Float,
        redPose: DragonPose,
        whitePose: DragonPose,
        out: Array<GlowMoteSample>,
    ) {
        val total = minOf(out.size, DRAGON_AURA_TOTAL)
        val redBoost = clamp(0.45f + redPose.charge * 0.65f + redPose.breath * 0.75f, 0.45f, 1.4f)
        val whiteBoost = clamp(0.45f + whitePose.charge * 0.65f + whitePose.breath * 0.75f, 0.45f, 1.4f)

        for (i in 0 until total) {
            val s = out[i]
            val isRed = i < DRAGON_AURA_RED_COUNT
            val pose = if (isRed) redPose else whitePose
            if (!pose.isVisible || pose.headScale < 0.05f) {
                s.alpha = 0f
                continue
            }
            val localIdx = if (isRed) i else (i - DRAGON_AURA_RED_COUNT)
            val count = if (isRed) DRAGON_AURA_RED_COUNT else DRAGON_AURA_WHITE_COUNT
            val life = wrap01(wallTime * (0.38f + 0.22f * hash1(i, 401)) + localIdx.toFloat() / count)
            // Anchor along head & upper neck knots (0..11 of 48 baked knots)
            val knotIdx = (localIdx * 11 / count).coerceIn(0, 11)
            val anchor = if (knotIdx == 0) {
                pose.headPos
            } else {
                val base = knotIdx * 3
                if (base + 2 < pose.knotC.size) {
                    Vec3(pose.knotC[base], pose.knotC[base + 1], pose.knotC[base + 2])
                } else {
                    pose.headPos
                }
            }
            val ang = hash1(i, 419) * TAU + wallTime * (if (isRed) 0.9f else -0.75f)
            val rad = (2.8f + 3.4f * hash1(i, 431)) * (0.65f + 0.75f * life)
            val rise = if (isRed) life * (5.5f + 4.0f * hash1(i, 443)) else -life * (2.6f + 2.2f * hash1(i, 443))
            val env = sm(0.0f, 0.18f, life) * (1f - sm(0.62f, 1.0f, life))
            s.pos = Vec3(anchor.x + cos(ang) * rad, anchor.y + rise, anchor.z + sin(ang) * rad)
            s.halfSize = (0.30f + 0.42f * hash1(i, 457)) * (0.6f + 0.6f * (1f - life))
            if (isRed) {
                s.r = 1.00f
                s.g = lerp(0.76f, 0.28f, life)
                s.b = lerp(0.24f, 0.05f, life)
                s.alpha = clamp(env * redBoost * 0.85f, 0f, 1f)
            } else {
                s.r = lerp(0.86f, 0.34f, life)
                s.g = lerp(0.96f, 0.82f, life)
                s.b = 1.00f
                s.alpha = clamp(env * whiteBoost * 0.82f, 0f, 1f)
            }
        }
    }

    /**
     * Generates a cinema-grade jagged multi-branch forked lightning network into pre-allocated [out] segments:
     * - 10 main trunk segments from [start] to [end] with snapped multi-harmonic jagged displacement
     * - 4 secondary forked branches (4 segments each = 16 segs) splitting organically at 30°–52°
     * - Optional 2 additional arcing side-bolts (6 segments each = 12 segs) during beam clash (`extraArcCount = 2`)
     * Returns number of active segments written.
     */
    fun generateForkedBolt(
        start: Vec3,
        end: Vec3,
        wallTime: Float,
        activeEnv: Float,
        thickBoost: Float,
        extraArcCount: Int,
        out: Array<BoltSegmentSample>,
    ): Int {
        for (seg in out) seg.active = false
        if (activeEnv <= 0.03f || out.isEmpty()) return 0

        // Quantized high-speed strobe seed (~22 Hz lightning snap so forks visibly crackle!)
        val snapStep = floor(wallTime * 22f).toInt()
        val mainDir = (end - start).normalized(Vec3(0f, -1f, 0f))
        val perpA = (if (abs(mainDir.y) < 0.92f) mainDir.cross(Vec3.UP) else mainDir.cross(Vec3.RIGHT)).normalized(Vec3.RIGHT)
        val perpB = mainDir.cross(perpA).normalized(Vec3.FORWARD)
        val totalLen = start.distanceTo(end).coerceAtLeast(4f)
        val coreBase = (0.13f + 0.14f * activeEnv) * thickBoost
        val glowBase = coreBase * 3.85f

        var cursor = 0
        val mainSegs = 10
        val knots = Array(mainSegs + 1) { Vec3.ZERO }
        knots[0] = start
        knots[mainSegs] = end
        val jitterAmp = clamp(totalLen * 0.075f, 1.8f, 5.2f)
        for (i in 1 until mainSegs) {
            val f = i.toFloat() / mainSegs
            val env = sin(f * PI.toFloat())
            val jA = (hash1(i + snapStep * 13, 521) * 2f - 1f) * jitterAmp * env
            val jB = (hash1(i + snapStep * 17, 541) * 2f - 1f) * jitterAmp * env
            knots[i] = start.lerpTo(end, f) + perpA * jA + perpB * jB
        }

        // Write 10 main trunk segments (with slight 6% endpoint overlap for tight miter joints)
        for (i in 0 until mainSegs) {
            if (cursor >= out.size) break
            val segVec = knots[i + 1] - knots[i]
            val seg = out[cursor++]
            seg.start = if (i > 0) knots[i] - segVec * 0.04f else knots[i]
            seg.end = if (i < mainSegs - 1) knots[i + 1] + segVec * 0.04f else knots[i + 1]
            val taper = lerp(1.08f, 0.76f, i.toFloat() / mainSegs)
            seg.coreRadius = coreBase * taper
            seg.glowRadius = glowBase * taper
            seg.active = true
        }

        // Write 4 jagged forked branches splitting off main trunk knots 2, 4, 6, 8
        val forkKnots = intArrayOf(2, 4, 6, 8)
        for (fi in forkKnots.indices) {
            val kIdx = forkKnots[fi]
            val origin = knots[kIdx]
            val sideAng = (hash1(fi + snapStep * 23, 601) * TAU)
            val forkSpread = 0.58f + 0.34f * hash1(fi + snapStep * 29, 617)
            val forkDir = (mainDir + (perpA * cos(sideAng) + perpB * sin(sideAng)) * forkSpread).normalized(mainDir)
            val forkLen = totalLen * (0.24f + 0.18f * hash1(fi + snapStep * 31, 631))
            val fSegs = 4
            var prev = origin
            for (j in 1..fSegs) {
                if (cursor >= out.size) break
                val frac = j.toFloat() / fSegs
                val fJit = forkLen * 0.14f * sin(frac * PI.toFloat())
                val next = origin + forkDir * (forkLen * frac) +
                    perpA * ((hash1(fi * 11 + j + snapStep * 37, 647) * 2f - 1f) * fJit) +
                    perpB * ((hash1(fi * 13 + j + snapStep * 41, 661) * 2f - 1f) * fJit)
                val seg = out[cursor++]
                val tScale = lerp(0.62f, 0.18f, frac)
                seg.start = prev
                seg.end = next
                seg.coreRadius = coreBase * tScale
                seg.glowRadius = glowBase * tScale * 1.15f
                seg.active = true
                prev = next
            }
        }

        // Optional extra clash side-arcs erupting radially from start (`beamMid`) during Ice-vs-Fire Duel!
        val arcs = extraArcCount.coerceIn(0, 2)
        for (ai in 0 until arcs) {
            val az = (if (ai == 0) 0.7f else -2.2f) + (hash1(ai + snapStep * 43, 701) - 0.5f) * 1.4f
            val elev = (hash1(ai + snapStep * 47, 719) - 0.35f) * 0.9f
            val arcDir = Vec3(cos(az) * cos(elev), sin(elev), sin(az) * cos(elev)).normalized(Vec3.UP)
            val arcLen = 18f + 16f * hash1(ai + snapStep * 53, 733)
            val aSegs = 6
            var prev = start
            for (j in 1..aSegs) {
                if (cursor >= out.size) break
                val frac = j.toFloat() / aSegs
                val aJit = 2.8f * sin(frac * PI.toFloat())
                val next = start + arcDir * (arcLen * frac) +
                    perpA * ((hash1(ai * 17 + j + snapStep * 59, 743) * 2f - 1f) * aJit) +
                    perpB * ((hash1(ai * 19 + j + snapStep * 61, 757) * 2f - 1f) * aJit)
                val seg = out[cursor++]
                val tScale = lerp(0.75f, 0.20f, frac)
                seg.start = prev
                seg.end = next
                seg.coreRadius = coreBase * tScale
                seg.glowRadius = glowBase * tScale * 1.25f
                seg.active = true
                prev = next
            }
        }
        return cursor
    }

    private fun hash1(i: Int, seed: Int): Float {
        var h = i * 374761393 + seed * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
    }

    private fun wrap01(v: Float): Float {
        val m = v % 1f
        return if (m < 0f) m + 1f else m
    }

    private fun wrapSigned(v: Float, period: Float): Float {
        val m = ((v % period) + period) % period
        return m - period * 0.5f
    }
}
