package com.riba2534.abyssalgarden.garden

import kotlin.math.sqrt

/**
 * Pure-Kotlin 6DoF dual-controller tracker handling:
 * - SDK sleep/untracked sentinel filtering (`null`, `Vector3.ZERO`, `NaN`, degenerate quaternion)
 * - Low-latency smoothing & fingertip velocity estimation
 * - Comfortable +12° wrist pitch compensation for left-hand swim steering
 * - Smooth fade-in/out on connect/disconnect and near-eye fade so hands never blind the wearer
 * - Exact Stage -> Abyssal Garden projection for underwater lighting, fish phototaxis & sonar origin
 */
class HandTracker {
    class HandState(val side: ControllerSide) {
        var trackingActive: Boolean = false
        var visibilityAlpha: Float = 0f
        var nearEyeAlpha: Float = 1f
        var stagePos: Vec3 = Vec3.ZERO
        var stageRot: Quat = Quat.IDENTITY
        var stageTipPos: Vec3 = Vec3.ZERO
        var stageForward: Vec3 = Vec3.FORWARD
        var stageVelocity: Vec3 = Vec3.ZERO
        var gardenTipPos: Vec3 = Vec3.ZERO
        var gardenForward: Vec3 = Vec3.FORWARD
        var gardenSteerForward: Vec3 = Vec3.FORWARD
        var gardenSteerRight: Vec3 = Vec3.RIGHT
        var pointingAtHud: Boolean = false

        private var hasInitialized = false
        fun reproject(xf: WorldStageTransform) {
            gardenTipPos = xf.stageToGardenPos(stageTipPos)
            gardenForward = xf.stageToGardenDir(stageForward).normalized()
        }

        private var lastValidAgeSec = Float.POSITIVE_INFINITY
        private var prevTipPos: Vec3 = Vec3.ZERO

        fun reset() {
            trackingActive = false
            visibilityAlpha = 0f
            nearEyeAlpha = 1f
            stagePos = Vec3.ZERO
            stageRot = Quat.IDENTITY
            stageTipPos = Vec3.ZERO
            stageForward = Vec3.FORWARD
            stageVelocity = Vec3.ZERO
            gardenTipPos = Vec3.ZERO
            gardenForward = Vec3.FORWARD
            gardenSteerForward = Vec3.FORWARD
            gardenSteerRight = Vec3.RIGHT
            pointingAtHud = false
            hasInitialized = false
            lastValidAgeSec = Float.POSITIVE_INFINITY
            prevTipPos = Vec3.ZERO
        }

        internal fun update(
            dt: Float,
            pose: HandPoseInput,
            hmdPosStage: Vec3,
            xf: WorldStageTransform,
            hudBounds: PanelRayBounds,
        ) {
            val rawPos = Vec3(pose.posX, pose.posY, pose.posZ)
            val rawQuat = Quat(pose.qx, pose.qy, pose.qz, pose.qw)
            // SDK 6.3.4 may emit Vector3.ZERO when a controller is asleep/untracked
            val poseUsable = pose.valid &&
                rawPos.isFinite() &&
                rawPos.lengthSq() > ZERO_POS_EPS_SQ &&
                rawQuat.isValidFinite()

            if (poseUsable) {
                val normQ = rawQuat.normalized()
                if (!hasInitialized || lastValidAgeSec > 0.35f) {
                    stagePos = rawPos
                    stageRot = normQ
                    hasInitialized = true
                    stageVelocity = Vec3.ZERO
                } else {
                    val posAlpha = damp(POS_SMOOTH_RATE, dt)
                    val rotAlpha = damp(ROT_SMOOTH_RATE, dt)
                    stagePos = Vec3(
                        stagePos.x + (rawPos.x - stagePos.x) * posAlpha,
                        stagePos.y + (rawPos.y - stagePos.y) * posAlpha,
                        stagePos.z + (rawPos.z - stagePos.z) * posAlpha,
                    )
                    stageRot = Quat.nlerp(stageRot, normQ, rotAlpha)
                }
                lastValidAgeSec = 0f
                trackingActive = true
                visibilityAlpha = clamp(visibilityAlpha + dt / FADE_IN_SEC, 0f, 1f)
            } else {
                lastValidAgeSec += dt
                if (lastValidAgeSec >= UNTRACK_HOLD_SEC) {
                    trackingActive = false
                    visibilityAlpha = clamp(visibilityAlpha - dt / FADE_OUT_SEC, 0f, 1f)
                    if (visibilityAlpha <= 0f) {
                        hasInitialized = false
                        stageVelocity = Vec3.ZERO
                    }
                }
            }

            if (visibilityAlpha > 0f && hasInitialized) {
                // Local tip sits 5.5 cm ahead of controller grip along -Z and 1 cm lower
                val tipOffset = stageRot.rotate(TIP_LOCAL_OFFSET)
                val newTip = stagePos + tipOffset
                if (dt > 1e-4f && prevTipPos.lengthSq() > ZERO_POS_EPS_SQ && trackingActive) {
                    val instVel = (newTip - prevTipPos) / dt
                    val clampedSpeed = instVel.length().coerceAtMost(6f)
                    val targetVel = if (instVel.lengthSq() > 1e-5f) instVel.normalized() * clampedSpeed else Vec3.ZERO
                    val vAlpha = damp(10f, dt)
                    stageVelocity = stageVelocity + (targetVel - stageVelocity) * vAlpha
                } else {
                    stageVelocity = Vec3.ZERO
                }
                prevTipPos = newTip
                stageTipPos = newTip

                // PICO controller local forward is -Z
                stageForward = stageRot.rotate(Vec3.FORWARD).normalized()

                // Near-eye safety fade (fade out smoothly when controller is < 0.22..0.34 m from HMD)
                val eyeDist = (stageTipPos - hmdPosStage).length()
                nearEyeAlpha = smoothstep(0.22f, 0.34f, eyeDist)

                // Project to Abyssal Garden space
                gardenTipPos = xf.stageToGardenPos(stageTipPos)
                gardenForward = xf.stageToGardenDir(stageForward).normalized()

                // Comfortable +12° wrist pitch bias so neutral hand posture swims horizontally
                val steerStage = stageRot.rotate(WRIST_COMPENSATED_FORWARD).normalized()
                gardenSteerForward = xf.stageToGardenDir(steerStage).normalized()
                val rightStage = stageRot.rotate(Vec3.RIGHT)
                val rightGarden = xf.stageToGardenDir(rightStage)
                val flatLen = sqrt(rightGarden.x * rightGarden.x + rightGarden.z * rightGarden.z)
                gardenSteerRight = if (flatLen > 1e-4f) {
                    Vec3(rightGarden.x / flatLen, 0f, rightGarden.z / flatLen)
                } else {
                    Vec3.RIGHT
                }

                pointingAtHud = trackingActive && hudBounds.rayHits(stagePos, stageForward)
            } else {
                pointingAtHud = false
                nearEyeAlpha = 0f
            }
        }
    }

    val left = HandState(ControllerSide.LEFT)
    val right = HandState(ControllerSide.RIGHT)

    /** Primary torch hand: right hand when tracked, seamlessly falling back to left hand. */
    val primaryTorchHand: HandState?
        get() = when {
            right.trackingActive && right.visibilityAlpha > 0.05f -> right
            left.trackingActive && left.visibilityAlpha > 0.05f -> left
            else -> null
        }

    fun update(dtSec: Float, frame: ControllerFrameInput, xf: WorldStageTransform) {
        val dt = clamp(dtSec, 0.001f, 0.08f)
        val safeHmd = frame.hmdPosStage.safeOr(Vec3(0f, 1.45f, 0f))
        left.update(dt, frame.leftPose, safeHmd, xf, frame.hudBounds)
        right.update(dt, frame.rightPose, safeHmd, xf, frame.hudBounds)
        frame.leftPointingAtHud = left.pointingAtHud
        frame.rightPointingAtHud = right.pointingAtHud
    }

    fun reset() {
        left.reset()
        right.reset()
    }

    companion object {
        private const val ZERO_POS_EPS_SQ = 1e-6f
        private const val POS_SMOOTH_RATE = 38f
        private const val ROT_SMOOTH_RATE = 34f
        private const val FADE_IN_SEC = 0.28f
        private const val FADE_OUT_SEC = 0.24f
        private const val UNTRACK_HOLD_SEC = 0.08f
        private val TIP_LOCAL_OFFSET = Vec3(0f, -0.01f, -0.055f)
        // Rotate -Z upward by +12° around +X: (0, sin(12°), -cos(12°))
        private val WRIST_COMPENSATED_FORWARD = Vec3(0f, 0.2079117f, -0.9781476f)
    }
}
