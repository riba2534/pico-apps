package com.riba2534.crimsonloong.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** Pure Kotlin 6DoF Stage-space pose snapshot decoupled from Spatial SDK types. */
data class StagePose(
    val position: Vec3,
    val rotation: Quat,
) {
    fun isFinitePose(): Boolean = position.isFinite() && rotation.isFinite()

    /** Filters uninitialized (0,0,0) + identity startup poses reported before tracking locks. */
    fun isTrackedPose(): Boolean {
        if (!isFinitePose()) return false
        val zeroPos = position.lengthSq() < 1e-7f
        val identRot = abs(rotation.x) < 1e-4f && abs(rotation.y) < 1e-4f &&
            abs(rotation.z) < 1e-4f && abs(abs(rotation.w) - 1f) < 1e-4f
        return !(zeroPos && identRot)
    }

    fun sanitized(): StagePose = StagePose(position.safe(), rotation.normalized())
}

/** Physical bounding rectangle of a Spatial AttachmentPanel in Stage space for UI ray isolation. */
data class PanelBounds(
    val center: Vec3 = Vec3.ZERO,
    val rotation: Quat = Quat.IDENTITY,
    val widthMeters: Float = 0f,
    val heightMeters: Float = 0f,
    val enabled: Boolean = false,
)

/**
 * Exact bidirectional rigid transforms between PICO Stage space (right-handed Y-up, OpenXR -Z forward)
 * and CrimsonLoong 1:1 valley world space, plus stereo pan calculation.
 *
 * Forward mapping applied to `worldRoot`:
 *   P_stage = worldQuat.rotate(P_world) + worldPos
 *   Q_stage = worldQuat * Q_world
 * Inverse mapping:
 *   P_world = worldQuat.conjugate().rotate(P_stage - worldPos)
 *   Q_world = worldQuat.conjugate() * Q_stage
 */
object WorldSpaceMapper {
    val STAGE_FORWARD = Vec3(0f, 0f, -1f)

    fun stagePointToWorld(stagePos: Vec3, worldPos: Vec3, worldQuat: Quat): Vec3 {
        if (!stagePos.isFinite() || !worldPos.isFinite() || !worldQuat.isFinite()) return Vec3.ZERO
        return worldQuat.normalized().conjugate().rotate(stagePos - worldPos).safe()
    }

    fun worldPointToStage(worldPoint: Vec3, worldPos: Vec3, worldQuat: Quat): Vec3 {
        if (!worldPoint.isFinite() || !worldPos.isFinite() || !worldQuat.isFinite()) return Vec3.ZERO
        return (worldQuat.normalized().rotate(worldPoint) + worldPos).safe()
    }

    fun stageQuatToWorld(stageRot: Quat, worldQuat: Quat): Quat {
        if (!stageRot.isFinite() || !worldQuat.isFinite()) return Quat.IDENTITY
        return (worldQuat.normalized().conjugate() * stageRot.normalized()).normalized()
    }

    fun stageDirToWorld(stageDir: Vec3, worldQuat: Quat): Vec3 {
        if (!stageDir.isFinite() || !worldQuat.isFinite()) return STAGE_FORWARD
        return worldQuat.normalized().conjugate().rotate(stageDir).normalized(STAGE_FORWARD)
    }

    /** Controller/HMD aim ray in Stage space (OpenXR local -Z). */
    fun aimDirectionStage(stageRot: Quat): Vec3 =
        stageRot.normalized().rotate(STAGE_FORWARD).normalized(STAGE_FORWARD)

    /** Extract unit horizontal forward vector on XZ plane from an OpenXR Stage orientation. */
    fun horizontalForwardStage(stageRot: Quat, fallback: Vec3 = STAGE_FORWARD): Vec3 {
        val fwd = aimDirectionStage(stageRot)
        val xzSq = fwd.x * fwd.x + fwd.z * fwd.z
        if (!xzSq.isFinite() || xzSq < 1e-5f) return fallback
        val inv = 1f / sqrt(xzSq)
        return Vec3(fwd.x * inv, 0f, fwd.z * inv)
    }

    /** Extract Stage yaw angle matching Quat.fromYaw(yaw).rotate(0,0,-1) == (-sin(yaw), 0, -cos(yaw)). */
    fun horizontalYawStage(stageRot: Quat): Float? {
        val fwd = aimDirectionStage(stageRot)
        val flat = sqrt(fwd.x * fwd.x + fwd.z * fwd.z)
        if (!flat.isFinite() || flat < 1e-3f) return null
        return atan2(-fwd.x / flat, -fwd.z / flat)
    }

    /** Compute stereo pan in [-1 (left), +1 (right)] from a world sound source relative to viewer right axis. */
    fun computeStereoPan(sourceWorldPos: Vec3, viewerWorldPos: Vec3, viewerWorldRight: Vec3): Float {
        if (!sourceWorldPos.isFinite() || !viewerWorldPos.isFinite() || !viewerWorldRight.isFinite()) return 0f
        val toSrc = (sourceWorldPos - viewerWorldPos).projectXZ()
        if (toSrc.lengthSq() < 1e-4f) return 0f
        val dir = toSrc.normalized(Vec3.ZERO)
        val right = viewerWorldRight.projectXZ().normalized(Vec3.RIGHT)
        return clamp(dir.dot(right), -1f, 1f)
    }

    /** Convert stereo pan [-1..+1] into natural VR left/right volume pair preserving ear presence. */
    fun panToVolumes(pan: Float, gain: Float = 0.95f): Pair<Float, Float> {
        val p = clamp(if (pan.isFinite()) pan else 0f, -1f, 1f)
        val g = clamp(if (gain.isFinite()) gain else 0f, 0f, 1f)
        val left = g * clamp(1f - p * 0.45f, 0.30f, 1.0f)
        val right = g * clamp(1f + p * 0.45f, 0.30f, 1.0f)
        return left to right
    }
}

/**
 * Zero-allocation analytic Ray-OBB guard preventing controller triggers from firing scene miracles
 * while the wearer's controller ray aims at an active Spatial AttachmentPanel.
 */
object PanelRayGuard {
    fun rayHitsPanel(
        rayOrigin: Vec3,
        rayDir: Vec3,
        panel: PanelBounds,
        marginScale: Float = 1.08f,
        maxDistance: Float = 6.5f,
    ): Boolean {
        if (!panel.enabled || panel.widthMeters <= 0f || panel.heightMeters <= 0f) return false
        if (!rayOrigin.isFinite() || !rayDir.isFinite() || !panel.center.isFinite() || !panel.rotation.isFinite()) {
            return false
        }
        val invQ = panel.rotation.normalized().conjugate()
        val localOrigin = invQ.rotate(rayOrigin - panel.center)
        val localDir = invQ.rotate(rayDir)
        if (abs(localDir.z) < 1e-5f) return false
        val t = -localOrigin.z / localDir.z
        if (!t.isFinite() || t < 0.05f || t > maxDistance) return false
        val hitX = localOrigin.x + localDir.x * t
        val hitY = localOrigin.y + localDir.y * t
        val halfW = panel.widthMeters * 0.5f * marginScale
        val halfH = panel.heightMeters * 0.5f * marginScale
        return abs(hitX) <= halfW && abs(hitY) <= halfH
    }

    fun isRayTargetingAnyUi(
        pose: StagePose?,
        controlPanel: PanelBounds,
        miniPanel: PanelBounds,
    ): Boolean {
        if (pose == null || !pose.isTrackedPose()) return false
        val dir = WorldSpaceMapper.aimDirectionStage(pose.rotation)
        return rayHitsPanel(pose.position, dir, controlPanel) ||
            rayHitsPanel(pose.position, dir, miniPanel)
    }
}
