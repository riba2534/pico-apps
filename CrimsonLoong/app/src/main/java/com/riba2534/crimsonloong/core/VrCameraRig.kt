package com.riba2534.crimsonloong.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Five VR comfort viewpoints designed for 6DoF full-immersion awe:
 * every viewpoint keeps the horizon strictly level (yaw-only rotation)
 * so the wearer never experiences VR pitch/roll nausea.
 */
enum class VrViewpoint(
    val id: String,
    val label: String,
    val description: String,
) {
    VALLEY_PANORAMA("valley", "山谷全景", "凌空俯瞰赤龍圣谷、飞瀑楼阁、红枫与盘柱神龙"),
    DRAGON_CLOSEUP("closeup", "近观龙首", "十二米贴面凝视赤金龙鳞、龙角、龙须与双眸"),
    DUEL_ARENA("duel", "云巅观战", "高空观战台，直击白龍破云、双龙缠斗与冰火对波"),
    LAKESIDE_PAVILION("pavilion", "临水仰望", "置身水榭红枫畔，抬头仰望百米孤峰与神龙压顶"),
    CINEMATIC_GLIDE("cinema", "导演巡航", "跟随原片九十秒史诗机位在山谷中优雅巡航");

    fun next(): VrViewpoint = entries[(ordinal + 1) % entries.size]
}

data class WorldStageTransform(
    val worldPos: Vec3,
    val worldQuat: Quat,
    val skyPos: Vec3,
    val skyQuat: Quat,
    val viewerWorldPos: Vec3,
    val viewerYawRad: Float,
    val viewerWorldForward: Vec3 = Vec3(0f, 0f, -1f),
    val viewerWorldRight: Vec3 = Vec3.RIGHT,
)

/**
 * Computes world-root & sky-root transforms placing the HMD wearer comfortably inside the
 * 1:1 Zhangjiajie valley while supporting:
 * - Real-time HMD gaze-aligned 6DoF flight with smooth acceleration/braking damping
 * - Live HMD eye-pivot comfort Snap (30 deg) & Smooth turning (no room-walk arc swing)
 * - Soft valley wind-wall (R <= 165m), emerald lake floor (Y >= 2.2m), cloud ceiling (Y <= 175m)
 * - Main karst spire anti-clipping repulsion & altitude sink-hole elimination
 * - Closeup vertical-dive singularity guard & Duel Arena seamless focus continuity
 */
class VrCameraRig {
    var viewpoint: VrViewpoint = VrViewpoint.VALLEY_PANORAMA
        private set

    private var hmdAnchor = Vec3(0f, 1.5f, 0f)
    private var roomAnchorYaw = 0f
    private var curCamPos = Vec3(-5.8f, 12.2f, 83.5f)
    private var curYawRad = 0.08f
    private var initialized = false

    // User 6DoF free-explore offset (in world space) + extra yaw
    private var freeOffset = Vec3.ZERO
    private var freeYawRad = 0f

    // Smoothed world flight velocity (m/s)
    private var flightStep = Vec3.ZERO
    private var velX = 0f
    private var velY = 0f
    private var velZ = 0f

    // Stable horizontal forward cache preventing 180-deg flip during vertical dragon dives
    private var lastStableCloseupFwd = Vec3(0f, 0f, 1f)

    // Latest viewer horizontal world basis (updated every frame for audio panning & miracles)
    var lastViewerForward: Vec3 = Vec3(0f, 0f, -1f)
        private set
    var lastViewerRight: Vec3 = Vec3.RIGHT
        private set
    var lastFlightSpeedMps: Float = 0f
        private set

    fun setHmdAnchor(pos: Vec3) {
        if (pos.isFinite()) hmdAnchor = pos
    }

    fun setRoomAnchor(pos: Vec3, yawRad: Float) {
        if (pos.isFinite()) hmdAnchor = pos
        if (yawRad.isFinite()) roomAnchorYaw = wrapAngle(yawRad)
    }

    fun selectViewpoint(vp: VrViewpoint, snap: Boolean = false) {
        viewpoint = vp
        freeOffset = Vec3.ZERO
        freeYawRad = 0f
        haltFlight()
        if (snap) initialized = false
    }

    fun haltFlight() {
        flightStep = Vec3.ZERO
        velX = 0f
        velY = 0f
        velZ = 0f
        lastFlightSpeedMps = 0f
    }

    fun recenter() {
        freeOffset = Vec3.ZERO
        freeYawRad = 0f
        haltFlight()
    }

    /**
     * Legacy compatibility entry point for simple stick input without live HMD pose.
     * [strafe] right +, [forward] forward +, [vertical] up +, [turnYaw] right +.
     */
    fun applyUserInput(strafe: Float, forward: Float, vertical: Float, turnYaw: Float, dt: Float) {
        applyFlightInput(
            strafe = strafe,
            forward = forward,
            vertical = vertical,
            boostFactor = 0f,
            smoothTurn = turnYaw,
            snapTurnDeltaRad = 0f,
            liveHmdPose = null,
            dt = dt,
            instantResponse = true,
        )
    }

    /**
     * Full 6DoF comfort flight & turn update:
     * - Aligns horizontal strafe/forward to live HMD gaze projected onto world XZ plane
     * - Pivots Snap/Smooth turns cleanly around the wearer's real-time HMD eye position
     * - Smoothly damps flight acceleration/braking and enforces valley & spire safety bounds
     */
    fun applyFlightInput(
        strafe: Float,
        forward: Float,
        vertical: Float,
        boostFactor: Float,
        smoothTurn: Float,
        snapTurnDeltaRad: Float,
        liveHmdPose: StagePose?,
        dt: Float,
        instantResponse: Boolean = false,
    ) {
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f
        if (safeDt <= 0f) return

        val s = if (strafe.isFinite()) clamp(strafe, -1f, 1f) else 0f
        val f = if (forward.isFinite()) clamp(forward, -1f, 1f) else 0f
        val v = if (vertical.isFinite()) clamp(vertical, -1f, 1f) else 0f
        val boost = if (boostFactor.isFinite()) clamp(boostFactor, 0f, 1f) else 0f
        val turn = if (smoothTurn.isFinite()) clamp(smoothTurn, -1f, 1f) else 0f
        val snapDelta = if (snapTurnDeltaRad.isFinite()) snapTurnDeltaRad else 0f

        // 1) Compute delta yaw (either Snap impulse or Smooth continuous yaw)
        val deltaYaw = snapDelta + turn * SMOOTH_TURN_RAD_PER_SEC * safeDt
        if (kotlin.math.abs(deltaYaw) > 1e-6f) {
            val oldWorldQ = Quat.fromYaw(roomAnchorYaw + curYawRad + freeYawRad)
            freeYawRad = wrapAngle(freeYawRad + deltaYaw)
            val newWorldQ = Quat.fromYaw(roomAnchorYaw + curYawRad + freeYawRad)

            // Pivot around wearer's live HMD room position so walking away from anchor never swings world in an arc
            if (liveHmdPose != null && liveHmdPose.isTrackedPose()) {
                val roomDelta = (liveHmdPose.position - hmdAnchor).projectXZ()
                if (roomDelta.lengthSq() > 1e-6f) {
                    val eyeWorldDeltaOld = oldWorldQ.conjugate().rotate(roomDelta)
                    val eyeWorldDeltaNew = newWorldQ.conjugate().rotate(roomDelta)
                    val comp = (eyeWorldDeltaOld - eyeWorldDeltaNew).projectXZ()
                    freeOffset = Vec3(freeOffset.x + comp.x, freeOffset.y, freeOffset.z + comp.z)
                }
            }
        }

        // 2) Determine live horizontal flight basis in world space
        val totalWorldQ = Quat.fromYaw(roomAnchorYaw + curYawRad + freeYawRad)
        val worldFwd = if (liveHmdPose != null && liveHmdPose.isTrackedPose()) {
            val hmdStageFwd = WorldSpaceMapper.horizontalForwardStage(liveHmdPose.rotation)
            totalWorldQ.conjugate().rotate(hmdStageFwd).projectXZ().normalized(fallbackForward())
        } else {
            fallbackForward()
        }
        val worldRight = Vec3(-worldFwd.z, 0f, worldFwd.x)
        lastViewerForward = worldFwd
        lastViewerRight = worldRight

        // 3) Smooth velocity damping with left-grip wind boost
        val baseHorizSpeed = if (viewpoint == VrViewpoint.DRAGON_CLOSEUP) 10.0f else 22.0f
        val baseVertSpeed = if (viewpoint == VrViewpoint.DRAGON_CLOSEUP) 7.5f else 15.5f
        val boostMult = lerp(1.0f, MAX_BOOST_MULT, boost)
        val targetVx = (worldRight.x * s + worldFwd.x * f) * baseHorizSpeed * boostMult
        val targetVz = (worldRight.z * s + worldFwd.z * f) * baseHorizSpeed * boostMult
        val targetVy = v * baseVertSpeed * boostMult

        if (instantResponse) {
            velX = targetVx
            velY = targetVy
            velZ = targetVz
        } else {
            val hasInput = (s * s + f * f + v * v) > 1e-4f
            val rate = if (hasInput) ACCEL_DAMP_RATE else BRAKE_DAMP_RATE
            val alpha = 1f - exp(-rate * safeDt)
            velX = lerp(velX, targetVx, alpha)
            velY = lerp(velY, targetVy, alpha)
            velZ = lerp(velZ, targetVz, alpha)
            if (!hasInput && (velX * velX + velY * velY + velZ * velZ) < 0.01f) {
                velX = 0f; velY = 0f; velZ = 0f
            }
        }

        // 4) Soft valley wind-wall attenuation near outer rim (R = 150..165m around valley center)
        val curWorldX = curCamPos.x + freeOffset.x
        val curWorldZ = curCamPos.z + freeOffset.z
        val rx = curWorldX - VALLEY_CENTER_X
        val rz = curWorldZ - VALLEY_CENTER_Z
        val rNow = hypot(rx, rz)
        var stepVx = velX
        var stepVz = velZ
        if (rNow > VALLEY_SOFT_RADIUS && rNow > 1e-4f) {
            val nx = rx / rNow
            val nz = rz / rNow
            val outDot = stepVx * nx + stepVz * nz
            if (outDot > 0f) {
                val damp = 1f - sm(VALLEY_SOFT_RADIUS, VALLEY_MAX_RADIUS, rNow)
                val remove = outDot * (1f - damp)
                stepVx -= nx * remove
                stepVz -= nz * remove
            }
        }

        // 5) Integrate & enforce absolute world safety bounds (eliminates altitude sink-hole!)
        val nextWorld = clampWorldPosition(
            Vec3(
                curWorldX + stepVx * safeDt,
                curCamPos.y + freeOffset.y + velY * safeDt,
                curWorldZ + stepVz * safeDt,
            ),
        )
        flightStep = nextWorld - (curCamPos + freeOffset)
        freeOffset = nextWorld - curCamPos
        lastFlightSpeedMps = hypot(hypot(stepVx, stepVz), velY)
    }

    fun update(
        t: Float,
        dt: Float,
        redPose: DragonPose,
        whitePose: DragonPose,
        anchors: FilmAnchors,
        liveHmdPose: StagePose? = null,
    ): WorldStageTransform {
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f
        val (targetPos, targetLook) = computeTarget(t, redPose, whitePose, anchors)
        val dx = targetLook.x - targetPos.x
        val dz = targetLook.z - targetPos.z
        val targetYaw = if (dx * dx + dz * dz > 1e-4f) atan2(dx, -dz) else 0f

        if (!initialized || safeDt <= 0f) {
            curCamPos = targetPos
            curYawRad = targetYaw
            initialized = true
        } else {
            val posRate = when (viewpoint) {
                VrViewpoint.DRAGON_CLOSEUP -> 3.4f
                VrViewpoint.CINEMATIC_GLIDE -> 3.6f
                else -> 4.5f
            }
            val alpha = 1f - exp(-posRate * safeDt)
            curCamPos = curCamPos.lerpTo(targetPos, alpha)
            curYawRad = lerpAngle(curYawRad, targetYaw, alpha)
        }

        val viewerYaw = wrapAngle(curYawRad + freeYawRad)
        val finalWorldQuat = Quat.fromYaw(roomAnchorYaw + viewerYaw)
        val stageEye = liveHmdPose?.takeIf { it.isTrackedPose() }?.position ?: hmdAnchor
        val roomStep = finalWorldQuat.conjugate().rotate(stageEye - hmdAnchor)
        var finalPos = clampWorldPosition(curCamPos + freeOffset)
        // Only constrain intentional flight. Never cancel natural lean/crouch or push the
        // camera along with a moving dragon. Permit backing out of an existing overlap.
        if (flightStep.lengthSq() > 1e-8f) {
            val previous = finalPos - flightStep + roomStep
            val proposed = finalPos + roomStep
            val bounded = clampWorldPosition(proposed)
            val previousError = previous.distanceSqTo(clampWorldPosition(previous))
            if (proposed.distanceSqTo(bounded) > previousError) {
                finalPos = if (previousError < 1e-5f) bounded - roomStep else previous - roomStep
            }
            if (approachingHead(previous, finalPos + roomStep, redPose) ||
                approachingHead(previous, finalPos + roomStep, whitePose)
            ) finalPos = previous - roomStep
        }
        flightStep = Vec3.ZERO
        freeOffset = finalPos - curCamPos
        val worldPos = hmdAnchor - finalWorldQuat.rotate(finalPos)

        val fwd = if (liveHmdPose != null && liveHmdPose.isTrackedPose()) {
            val hmdFwd = WorldSpaceMapper.horizontalForwardStage(liveHmdPose.rotation)
            finalWorldQuat.conjugate().rotate(hmdFwd).projectXZ().normalized(fallbackForward())
        } else {
            Vec3(sin(viewerYaw), 0f, -cos(viewerYaw))
        }
        val right = Vec3(-fwd.z, 0f, fwd.x)
        lastViewerForward = fwd
        lastViewerRight = right

        return WorldStageTransform(
            worldPos = worldPos,
            worldQuat = finalWorldQuat,
            skyPos = stageEye,
            skyQuat = finalWorldQuat,
            viewerWorldPos = finalPos + roomStep,
            viewerYawRad = viewerYaw,
            viewerWorldForward = fwd,
            viewerWorldRight = right,
        )
    }

    private fun approachingHead(previous: Vec3, proposed: Vec3, pose: DragonPose): Boolean {
        if (!pose.isVisible || pose.headScale < 0.1f) return false
        val axis = pose.mouthPos - pose.headPos
        fun distance(p: Vec3): Float {
            val t = clamp((p - pose.headPos).dot(axis) / axis.lengthSq().coerceAtLeast(0.001f))
            return p.distanceTo(pose.headPos + axis * t) - (3.4f - t) * pose.headScale * pose.scaleK
        }
        val clearance = distance(proposed)
        return clearance < 0.8f && clearance < distance(previous)
    }

    private fun fallbackForward(): Vec3 {
        val totalYaw = curYawRad + freeYawRad
        return Vec3(sin(totalYaw), 0f, -cos(totalYaw))
    }

    private fun clampWorldPosition(raw: Vec3): Vec3 {
        var x = if (raw.x.isFinite()) raw.x else 0f
        var y = if (raw.y.isFinite()) clamp(raw.y, MIN_WORLD_Y, MAX_WORLD_Y) else MIN_WORLD_Y
        var z = if (raw.z.isFinite()) raw.z else 60f

        // 1) Valley outer cylinder clamp (R <= 165m around valley center)
        val vx = x - VALLEY_CENTER_X
        val vz = z - VALLEY_CENTER_Z
        val vr = hypot(vx, vz)
        if (vr > VALLEY_MAX_RADIUS && vr > 1e-4f) {
            val scale = VALLEY_MAX_RADIUS / vr
            x = VALLEY_CENTER_X + vx * scale
            z = VALLEY_CENTER_Z + vz * scale
        }

        // 2) Main Zhangjiajie karst spire (rockMain at (10, -66), top 102m) soft radial anti-clip
        if (y < SPIRE_TOP_Y) {
            val sx = x - SPIRE_CENTER_X
            val sz = z - SPIRE_CENTER_Z
            val sr = hypot(sx, sz)
            val rMin = lerp(SPIRE_BASE_RADIUS, SPIRE_TOP_RADIUS, clamp(y / 102f, 0f, 1f))
            if (sr < rMin) {
                if (sr > 1e-4f) {
                    x = SPIRE_CENTER_X + (sx / sr) * rMin
                    z = SPIRE_CENTER_Z + (sz / sr) * rMin
                } else {
                    z = SPIRE_CENTER_Z + rMin
                }
            }
        }
        return Vec3(x, y, z)
    }

    private fun computeTarget(
        t: Float,
        redPose: DragonPose,
        whitePose: DragonPose,
        anchors: FilmAnchors,
    ): Pair<Vec3, Vec3> {
        return when (viewpoint) {
            VrViewpoint.VALLEY_PANORAMA -> {
                Vec3(-5.8f, 12.2f, 83.5f) to Vec3(3.5f, 36.0f, -44.0f)
            }
            VrViewpoint.DRAGON_CLOSEUP -> {
                val activePose = if (redPose.isVisible && redPose.headScale > 0.2f) redPose else whitePose
                val hp = activePose.headPos
                val fwd = activePose.headForward()
                val horizLen = hypot(fwd.x, fwd.z)
                // Guard vertical-dive singularity: retain last stable horizontal forward when pitch approaches +-90 deg
                val flatFwd = if (horizLen > 0.15f) {
                    Vec3(fwd.x / horizLen, 0f, fwd.z / horizLen).also { lastStableCloseupFwd = it }
                } else {
                    lastStableCloseupFwd
                }
                val flatRight = Vec3(-flatFwd.z, 0f, flatFwd.x)
                val roarPull = sm(0.15f, 0.75f, activePose.breath)
                val distFwd = lerp(11.5f, 12.5f, roarPull)
                val distSide = lerp(10.7f, 16.5f, roarPull)
                val cam = Vec3(
                    hp.x + flatFwd.x * distFwd + flatRight.x * distSide,
                    (hp.y + lerp(-2.05f, 2.2f, roarPull)).coerceAtLeast(3.2f),
                    hp.z + flatFwd.z * distFwd + flatRight.z * distSide,
                )
                val look = Vec3(
                    hp.x + flatFwd.x * lerp(1.4f, 7.0f, roarPull),
                    hp.y + lerp(0.2f, 3.0f, roarPull),
                    hp.z + flatFwd.z * lerp(1.4f, 7.0f, roarPull),
                )
                cam to look
            }
            VrViewpoint.DUEL_ARENA -> {
                val focus = when {
                    t in FilmBeats.BEAM..FilmBeats.BLAST && redPose.isVisible && whitePose.isVisible -> {
                        FilmTimeline.beamMidAt(t, redPose.headPos, whitePose.headPos)
                    }
                    // Smooth bridge across BLAST..FINALE (eliminates 1.5s focus snap-back)
                    t in FilmBeats.BLAST..FilmBeats.FINALE -> {
                        val bridge = sm(FilmBeats.BLAST, FilmBeats.FINALE, t)
                        val startMid = if (redPose.isVisible && whitePose.isVisible) {
                            FilmTimeline.beamMidAt(FilmBeats.BLAST, redPose.headPos, whitePose.headPos)
                        } else {
                            Vec3(5.0f, 56.0f, -12.0f)
                        }
                        startMid.lerpTo(anchors.pearlAt(FilmBeats.FINALE), bridge)
                    }
                    t >= FilmBeats.FINALE && t < FilmBeats.GONG -> {
                        anchors.pearlAt(t)
                    }
                    else -> {
                        Vec3(5.0f, 56.0f, -12.0f)
                    }
                }
                Vec3(3.0f, 48.0f, 66.0f) to focus
            }
            VrViewpoint.LAKESIDE_PAVILION -> {
                Vec3(-11.0f, 5.5f, 54.0f) to Vec3(3.5f, 40.0f, -38.0f)
            }
            VrViewpoint.CINEMATIC_GLIDE -> {
                anchors.camAt(t) to anchors.lookAt(t)
            }
        }
    }

    companion object {
        const val MIN_WORLD_Y = 2.2f
        const val MAX_WORLD_Y = 175.0f
        const val VALLEY_CENTER_X = 0f
        const val VALLEY_CENTER_Z = -15f
        const val VALLEY_SOFT_RADIUS = 150.0f
        const val VALLEY_MAX_RADIUS = 165.0f
        const val SPIRE_CENTER_X = 10.0f
        const val SPIRE_CENTER_Z = -66.0f
        const val SPIRE_TOP_Y = 103.0f
        const val SPIRE_BASE_RADIUS = 14.5f
        const val SPIRE_TOP_RADIUS = 7.8f

        const val SMOOTH_TURN_RAD_PER_SEC = 1.48f
        const val MAX_BOOST_MULT = 2.35f
        const val ACCEL_DAMP_RATE = 11.5f
        const val BRAKE_DAMP_RATE = 15.5f

        fun lerpAngle(a: Float, b: Float, t: Float): Float {
            var diff = (b - a) % TAU
            if (diff > Math.PI) diff -= TAU
            if (diff < -Math.PI) diff += TAU
            return a + diff * t
        }
    }
}
