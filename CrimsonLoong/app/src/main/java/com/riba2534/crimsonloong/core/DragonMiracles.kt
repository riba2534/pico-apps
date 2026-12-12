package com.riba2534.crimsonloong.core

import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Zero-GC pre-allocated overlay applied additively onto [DragonTrack.sample] without
 * mutating the frozen 90-second story keyframes.
 */
class DragonInteractionOverlay {
    var roarCharge: Float = 0f
    var roarBurst: Float = 0f
    var gazeYawRad: Float = 0f
    var gazePitchRad: Float = 0f
    var gazeLockWeight: Float = 0f
    var wallTimeSec: Float = 0f

    fun clear() {
        roarCharge = 0f
        roarBurst = 0f
        gazeYawRad = 0f
        gazePitchRad = 0f
        gazeLockWeight = 0f
    }
}

/**
 * Interactive Roar & Flame Breath enhancement state machine (Right Trigger).
 * Supports analog charge buildup (throat furnace pre-heat + ember sparks) and crisp
 * 2.5-3s burst decay (fixing the legacy 12s stuck-roar decay bug).
 */
class RoarMiracleState {
    var charge: Float = 0f
        private set
    var redBurst: Float = 0f
        private set
    var whiteBurst: Float = 0f
        private set
    var shockRingAge: Float = -1f
        private set
    var shockRingOrigin: Vec3 = Vec3.ZERO
        private set

    fun trigger(
        power: Float,
        whiteVisible: Boolean,
        redMouthPos: Vec3,
        pearlResonance: Boolean,
    ) {
        val p = if (power.isFinite()) clamp(power, 0.70f, 1.35f) else 0.90f
        redBurst = maxOf(redBurst, p)
        if (whiteVisible) {
            whiteBurst = maxOf(whiteBurst, p * 0.45f)
        }
        charge = 0f
        if (p >= 0.98f || pearlResonance) {
            shockRingAge = 0f
            shockRingOrigin = redMouthPos.safe()
        }
    }

    fun update(dt: Float, liveCharge: Float) {
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f
        charge = if (liveCharge.isFinite()) clamp(liveCharge, 0f, 1f) else 0f

        if (redBurst > 0.001f) {
            redBurst *= exp(-BURST_DECAY_RATE * safeDt)
            if (redBurst < 0.008f) redBurst = 0f
        }
        if (whiteBurst > 0.001f) {
            whiteBurst *= exp(-WHITE_DECAY_RATE * safeDt)
            if (whiteBurst < 0.008f) whiteBurst = 0f
        }
        if (shockRingAge >= 0f) {
            shockRingAge += safeDt / SHOCK_RING_DUR_SEC
            if (shockRingAge >= 1f) shockRingAge = -1f
        }
    }

    fun reset() {
        charge = 0f
        redBurst = 0f
        whiteBurst = 0f
        shockRingAge = -1f
        shockRingOrigin = Vec3.ZERO
    }

    companion object {
        private const val BURST_DECAY_RATE = 1.35f
        private const val WHITE_DECAY_RATE = 1.65f
        private const val SHOCK_RING_DUR_SEC = 0.65f
    }
}

/**
 * Interactive Heavenly Thunder & Frost-Fire Resonance state machine (Left Trigger).
 * Automatically adapts between dusk solo-dragon sky thunder and dual-dragon storm resonance,
 * and yields endpoint control to canonical FilmBeats.BOLT / BEAM beats.
 */
class LightningMiracleState {
    var activeAge: Float = -1f
        private set
    var envelope: Float = 0f
        private set
    var isDualResonance: Boolean = false
        private set
    var startPos: Vec3 = Vec3.ZERO
        private set
    var endPos: Vec3 = Vec3.ZERO
        private set
    var flashOrigin: Vec3 = Vec3.ZERO
        private set

    val isActive: Boolean get() = activeAge >= 0f && envelope > 0.03f

    fun trigger(
        redPose: DragonPose,
        whitePose: DragonPose,
        anchors: FilmAnchors,
        viewerWorldPos: Vec3,
        leftAimWorldDir: Vec3?,
    ) {
        activeAge = 0f
        envelope = 1.0f
        if (whitePose.isVisible && whitePose.headScale > 0.2f) {
            isDualResonance = true
            startPos = whitePose.mouthPos.safe(anchors.rift)
            val mid = if (redPose.isVisible) {
                redPose.headPos.lerpTo(whitePose.headPos, 0.5f) + Vec3(0f, 2.0f, 0f)
            } else {
                anchors.clash1
            }
            endPos = mid.safe(anchors.clash1)
            flashOrigin = endPos
        } else {
            isDualResonance = false
            val aimDir = leftAimWorldDir?.projectXZ()?.normalized(Vec3(0f, 0f, -1f))
            val skyStart = if (aimDir != null) {
                val base = viewerWorldPos.safe() + aimDir * 68f
                Vec3(clamp(base.x, -90f, 90f), 146f, clamp(base.z, -125f, 40f))
            } else {
                anchors.rift
            }
            val strikeTarget = if (redPose.isVisible && redPose.headScale > 0.2f) {
                Vec3(redPose.headPos.x - 14f, (redPose.headPos.y - 6f).coerceAtLeast(18f), redPose.headPos.z - 10f)
            } else {
                anchors.boltHit
            }
            startPos = skyStart.safe(anchors.rift)
            endPos = strikeTarget.safe(anchors.boltHit)
            flashOrigin = endPos
        }
    }

    fun update(dt: Float) {
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f
        if (activeAge < 0f) {
            envelope = 0f
            return
        }
        activeAge += safeDt
        if (activeAge >= TOTAL_DUR_SEC) {
            activeAge = -1f
            envelope = 0f
            return
        }
        // Physical double-restrike lightning brightness curve
        val primary = exp(-activeAge / 0.065f)
        val restrike = if (activeAge > 0.11f) 0.58f * exp(-(activeAge - 0.11f) / 0.055f) else 0f
        envelope = clamp(primary + restrike, 0f, 1.25f)
    }

    fun reset() {
        activeAge = -1f
        envelope = 0f
        isDualResonance = false
    }

    companion object {
        const val TOTAL_DUR_SEC = 0.48f
    }
}

/**
 * Pure Kotlin 6DoF Crimson Dragon Pearl controller & bounded Dragon Gaze solver (Right Grip).
 * - Projects right controller 6DoF pose into CrimsonLoong world space via [WorldSpaceMapper]
 * - Scales smoothly from a palm-held 14cm luminous orb to a 1.3m celestial pearl when thrust forward
 * - Computes bounded, neck-safe Crimson Loong head gaze tracking (+-26 deg yaw, +-18 deg pitch)
 * - Emits stardust resonance ripples when the dragon locks gaze onto the pearl
 */
class DragonPearlState {
    var held: Boolean = false
        private set
    var visible: Boolean = false
        private set
    var alpha: Float = 0f
        private set
    var worldPos: Vec3 = Vec3.ZERO
        private set
    var scale: Float = 0.22f
        private set
    var spinAngle: Float = 0f
        private set
    var rippleAge: Float = -1f
        private set
    var gazeYawRad: Float = 0f
        private set
    var gazePitchRad: Float = 0f
        private set
    var gazeLockWeight: Float = 0f
        private set
    // The smoothed weight may remain positive long after the return flight ends.
    internal val gazeActive: Boolean
        get() = visible || hasGazeWeight(gazeLockWeight)
    var rippleJustPulsed: Boolean = false
        private set

    private var posInitialized = false
    private var rippleCooldown = 0f
    private var spinBoost = 0f

    fun triggerResonanceBurst() {
        rippleAge = 0f
        rippleCooldown = RIPPLE_INTERVAL_SEC
        spinBoost = 6.0f
        rippleJustPulsed = true
    }

    fun update(
        dt: Float,
        isHeld: Boolean,
        rightPoseStage: StagePose?,
        hmdPoseStage: StagePose?,
        worldPosRoot: Vec3,
        worldQuatRoot: Quat,
        viewerWorldPos: Vec3,
        viewerWorldForward: Vec3,
        viewpoint: VrViewpoint,
        redPose: DragonPose,
    ) {
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f
        held = isHeld
        rippleJustPulsed = false
        if (rippleCooldown > 0f) rippleCooldown = (rippleCooldown - safeDt).coerceAtLeast(0f)
        if (spinBoost > 0f) spinBoost = (spinBoost - safeDt * 7.5f).coerceAtLeast(0f)

        if (isHeld) {
            alpha = clamp(alpha + safeDt / FADE_IN_SEC, 0f, 1f)
            visible = true
            val target = computeTargetWorldPos(
                rightPoseStage = rightPoseStage,
                hmdPoseStage = hmdPoseStage,
                worldPosRoot = worldPosRoot,
                worldQuatRoot = worldQuatRoot,
                viewerWorldPos = viewerWorldPos,
                viewerWorldForward = viewerWorldForward,
                viewpoint = viewpoint,
            )
            if (!posInitialized) {
                worldPos = target
                posInitialized = true
            } else {
                val followAlpha = 1f - exp(-FOLLOW_SMOOTH_RATE * safeDt)
                worldPos = worldPos.lerpTo(target, followAlpha)
            }
        } else if (visible) {
            alpha = clamp(alpha - safeDt / FADE_OUT_SEC, 0f, 1f)
            if (redPose.isVisible && redPose.headPos.isFinite()) {
                val glide = 1f - exp(-3.5f * safeDt)
                worldPos = worldPos.lerpTo(redPose.headPos, glide)
            }
            if (alpha <= 0.005f) {
                alpha = 0f
                visible = false
                posInitialized = false
            }
        }

        // Apply the guard after smoothing and during the return flight, so an interpolation
        // between two safe endpoints cannot carry the pearl through either eye.
        val offset = worldPos - viewerWorldPos
        if (visible && offset.lengthSq() < EYE_CLEARANCE * EYE_CLEARANCE) {
            val direction = offset.normalized(viewerWorldForward.normalized(WorldSpaceMapper.STAGE_FORWARD))
            worldPos = viewerWorldPos + direction * EYE_CLEARANCE
        }

        // Apparent-angular-size adaptive scale (14cm palm pearl -> up to 1.35m distant celestial pearl)
        val distToEye = worldPos.distanceTo(viewerWorldPos.safe())
        val baseScale = minOf(0.14f + 0.055f * distToEye, distToEye * 0.13f, 1.35f)
        scale = baseScale * (0.35f + 0.65f * alpha)
        spinAngle = (spinAngle + safeDt * (2.4f + spinBoost)) % TAU

        // Bounded Crimson Loong head gaze solver
        var targetYaw = 0f
        var targetPitch = 0f
        var targetLock = 0f
        if (visible && alpha > 0.10f && redPose.isVisible && redPose.headScale > 0.2f && redPose.headPos.isFinite()) {
            val toPearl = worldPos - redPose.headPos
            val dist = toPearl.length()
            if (dist in MIN_GAZE_DIST..MAX_GAZE_DIST) {
                val local = redPose.headQuat.normalized().conjugate().rotate(toPearl)
                val localDir = local.normalized(Vec3.FORWARD)
                // Neck-safe cone fade: zero gaze smoothly when pearl is behind the dragon's skull
                val frontGate = sm(-0.25f, 0.28f, localDir.z)
                val distGate = 1f - sm(115f, MAX_GAZE_DIST, dist)
                val weight = frontGate * distGate * alpha
                if (hasGazeWeight(weight)) {
                    val horiz = hypot(localDir.x, localDir.z).coerceAtLeast(1e-4f)
                    val rawYaw = atan2(localDir.x, localDir.z)
                    val rawPitch = -atan2(localDir.y, horiz)
                    targetYaw = clamp(rawYaw, -MAX_GAZE_YAW_RAD, MAX_GAZE_YAW_RAD) * weight
                    targetPitch = clamp(rawPitch, -MAX_GAZE_PITCH_RAD, MAX_GAZE_PITCH_RAD) * weight
                    targetLock = weight
                }
            }
        }

        val gazeAlpha = 1f - exp(-GAZE_SMOOTH_RATE * safeDt)
        gazeYawRad = lerp(gazeYawRad, targetYaw, gazeAlpha)
        gazePitchRad = lerp(gazePitchRad, targetPitch, gazeAlpha)
        gazeLockWeight = lerp(gazeLockWeight, targetLock, gazeAlpha)

        // Periodic stardust resonance ripple when dragon locks gaze onto user's held pearl
        if (held && gazeLockWeight > 0.45f && rippleCooldown <= 0f) {
            rippleAge = 0f
            rippleCooldown = RIPPLE_INTERVAL_SEC
            rippleJustPulsed = true
        }
        if (rippleAge >= 0f) {
            rippleAge += safeDt / RIPPLE_DUR_SEC
            if (rippleAge >= 1f) rippleAge = -1f
        }
    }

    private fun computeTargetWorldPos(
        rightPoseStage: StagePose?,
        hmdPoseStage: StagePose?,
        worldPosRoot: Vec3,
        worldQuatRoot: Quat,
        viewerWorldPos: Vec3,
        viewerWorldForward: Vec3,
        viewpoint: VrViewpoint,
    ): Vec3 {
        if (rightPoseStage == null || !rightPoseStage.isTrackedPose()) {
            val fallback = viewerWorldPos.safe() + viewerWorldForward.safe(Vec3(0f, 0f, -1f)) * 1.4f + Vec3(0f, -0.05f, 0f)
            return Vec3(fallback.x, fallback.y.coerceAtLeast(MIN_PEARL_Y), fallback.z)
        }
        val handWorld = WorldSpaceMapper.stagePointToWorld(rightPoseStage.position, worldPosRoot, worldQuatRoot)
        val aimStage = WorldSpaceMapper.aimDirectionStage(rightPoseStage.rotation)
        val aimWorld = WorldSpaceMapper.stageDirToWorld(aimStage, worldQuatRoot)

        // Thrust arm forward to project pearl out toward the dragon (palm 0.22m -> distant 8..18m)
        var push = 0f
        if (hmdPoseStage != null && hmdPoseStage.isTrackedPose()) {
            val hmdFwd = WorldSpaceMapper.horizontalForwardStage(hmdPoseStage.rotation)
            val armReach = (rightPoseStage.position - hmdPoseStage.position).dot(hmdFwd)
            push = sm(0.36f, 0.62f, armReach)
        }
        val maxReach = if (viewpoint == VrViewpoint.DRAGON_CLOSEUP) 8.0f else 18.0f
        val tetherDist = 0.22f + maxReach * push * push
        val raw = handWorld + aimWorld * tetherDist + Vec3(0f, 0.06f, 0f)
        return Vec3(raw.x, raw.y.coerceAtLeast(MIN_PEARL_Y), raw.z)
    }

    fun reset() {
        held = false
        visible = false
        alpha = 0f
        worldPos = Vec3.ZERO
        scale = 0.22f
        rippleAge = -1f
        gazeYawRad = 0f
        gazePitchRad = 0f
        gazeLockWeight = 0f
        rippleJustPulsed = false
        posInitialized = false
        rippleCooldown = 0f
        spinBoost = 0f
    }

    companion object {
        internal fun hasGazeWeight(weight: Float) = weight > 0.01f

        const val EYE_CLEARANCE = 0.62f
        const val MIN_PEARL_Y = 1.2f
        const val MIN_GAZE_DIST = 1.5f
        const val MAX_GAZE_DIST = 160.0f
        val MAX_GAZE_YAW_RAD: Float = 26f * DEG2RAD
        val MAX_GAZE_PITCH_RAD: Float = 18f * DEG2RAD

        private const val FADE_IN_SEC = 0.20f
        private const val FADE_OUT_SEC = 0.55f
        private const val FOLLOW_SMOOTH_RATE = 18.0f
        private const val GAZE_SMOOTH_RATE = 5.5f
        private const val RIPPLE_INTERVAL_SEC = 0.85f
        private const val RIPPLE_DUR_SEC = 0.62f
    }
}
