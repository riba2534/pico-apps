package com.riba2534.abyssalgarden.garden

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal val SwimInput.takesOverGlide: Boolean
    get() = boost || abs(forward) + abs(strafe) + abs(vertical) > .10f

/**
 * Pure-Kotlin underwater 3D swimming physics, boundary clamping (with outward velocity projection),
 * SDF collision sliding, Viewpoint teleportation, Snap/Smooth turning, and automated scenic tour.
 */
class SwimPhysics(
    initialViewpoint: Viewpoint = Viewpoints.buildAll().first(),
    var collisionField: CollisionField = CollisionField.openFloor(),
) {
    var position: Vec3 = initialViewpoint.position.safeOr(Vec3(10f, -41.9f, 7f))
        private set
    var velocity: Vec3 = Vec3.ZERO
        private set
    var gardenYaw: Float = wrapAngle(initialViewpoint.yaw)
        private set
    var currentViewpointId: Int = initialViewpoint.id
        private set
    var tourActive: Boolean = false
        private set
    var tourTimeSec: Float = 0f
        private set

    /** Normalized [0..1] terrain/boundary bump impact recorded on the latest step(). */
    var lastCollisionStrength: Float = 0f
        private set

    /** True on the exact step when manual controller input overrode an active Auto Tour. */
    var tourCancelledByInputThisStep: Boolean = false
        private set

    var slowSwim = false
    var guidedYaw = false
    private var smoothTurnRate: Float = 0f
    private var wasGliding = false
    private var tourFirstFrame: Boolean = false
    private var tourPace = 1f
    val tourBlocked: Boolean get() = tourActive && tourPace == 0f

    val speed: Float get() = velocity.length()
    val verticalVelocity: Float get() = velocity.y
    val violetZone: Float get() = violetZoneFactor(position.x, position.z)

    companion object {
        const val BASE_SPEED = 7.0f
        const val BOOST_SPEED = 22.0f
        const val WATER_DRAG = 4.5f
        const val TURN_SPEED_RAD = 1.45f
        const val MAX_RADIUS = 150.0f
        const val MIN_DEPTH_Y = -52.0f
        const val MAX_DEPTH_Y = -1.2f
        const val PLAYER_RADIUS = 0.55f
    }

    fun jumpToViewpoint(vp: Viewpoint) {
        tourActive = false
        tourFirstFrame = false
        position = clampArenaPos(vp.position.safeOr(position))
        stopVelocity()
        gardenYaw = wrapAngle(vp.yaw)
        currentViewpointId = vp.id
        lastCollisionStrength = 0f
        tourCancelledByInputThisStep = false
    }

    fun stopVelocity() {
        wasGliding = false
        velocity = Vec3.ZERO
        smoothTurnRate = 0f
    }

    fun setTourEnabled(enabled: Boolean, startAt: Float = 0f) {
        tourActive = enabled
        tourPace = 1f
        stopVelocity()
        lastCollisionStrength = 0f
        if (enabled) {
            tourTimeSec = startAt.coerceIn(0f, TourSpline.DURATION_SEC)
            tourFirstFrame = true
        } else {
            tourFirstFrame = false
        }
    }

    fun toggleTour(): Boolean {
        setTourEnabled(!tourActive)
        return tourActive
    }

    /**
     * Advances simulation by [dtSec].
     *
     * @param input Stick/trigger/grip controls (forward/strafe/vertical/turnYaw/snapTurnDeltaRad/boost).
     * @param steerForwardGarden Unit forward vector in Abyssal Garden space (from HMD gaze or left hand).
     * @param spline Optional scenic tour spline when [tourActive] is true.
     * @param steerRightGarden Optional explicit right vector in Garden space (eliminates gimbal flip when looking straight up).
     * @param trackedOffset Real displacement from the room anchor, in Garden axes before the turn.
     */
    fun step(
        dtSec: Float,
        input: SwimInput,
        steerForwardGarden: Vec3 = forwardFromYaw(gardenYaw),
        spline: TourSpline? = null,
        steerRightGarden: Vec3? = null,
        assistedVelocity: Vec3? = null,
        trackedOffset: Vec3 = Vec3.ZERO,
    ) {
        val dt = clamp(dtSec, 0.001f, 0.08f)
        val yawBefore = gardenYaw
        lastCollisionStrength = 0f
        tourCancelledByInputThisStep = false

        val safeForward = clamp(input.forward, -1f, 1f)
        val safeStrafe = clamp(input.strafe, -1f, 1f)
        val safeVertical = clamp(input.vertical, -1f, 1f)
        val safeTurnYaw = clamp(input.turnYaw, -1f, 1f)
        val safeSnapRad = safeFinite(input.snapTurnDeltaRad)
        val safeBoost = if (input.boost) clamp(input.boostAmount, 0.1f, 1f) else clamp(input.boostAmount, 0f, 1f)

        // Manual swim or turn input cancels auto-tour immediately for responsive VR feel
        val hasManualMove = abs(safeForward) > 0.10f || abs(safeStrafe) > 0.10f ||
            abs(safeVertical) > 0.10f || abs(safeTurnYaw) > 0.12f || abs(safeSnapRad) > 1e-4f
        if (tourActive && hasManualMove) {
            tourActive = false
            tourFirstFrame = false
            velocity = Vec3.ZERO
            tourCancelledByInputThisStep = true
        }

        if (tourActive && spline != null) {
            advanceTour(dt, spline, trackedOffset)
            return
        }

        if (abs(safeSnapRad) > 1e-4f) {
            gardenYaw = wrapAngle(gardenYaw + safeSnapRad)
            smoothTurnRate = 0f
        } else {
            val turnAlpha = damp(14f, dt)
            smoothTurnRate += (safeTurnYaw * TURN_SPEED_RAD - smoothTurnRate) * turnAlpha
            gardenYaw = wrapAngle(gardenYaw + smoothTurnRate * dt)
        }

        // Manual rotation (including takeover in this frame) pivots about the
        // tracked eye. Apply only the change in offset, never the lean itself.
        val offset = rotatedOffset(trackedOffset, gardenYaw - yawBefore)
        if (gardenYaw != yawBefore) position += trackedOffset - offset

        // Build gaze/hand-aligned swim basis in Abyssal Garden space
        val fwd3d = if (steerForwardGarden.isFinite() && steerForwardGarden.lengthSq() > 1e-4f) {
            steerForwardGarden.normalized()
        } else {
            forwardFromYaw(gardenYaw)
        }
        val rightDir = resolveRightAxis(fwd3d, steerRightGarden, gardenYaw)

        val maxSpeed = if (slowSwim) lerp(1.25f, 4f, safeBoost) else lerp(BASE_SPEED, BOOST_SPEED, safeBoost)
        val wishDir = fwd3d * safeForward + rightDir * safeStrafe + Vec3.UP * safeVertical
        val wishMag = wishDir.length()
        // Brake the guide on the frame of a stick takeover. Otherwise a
        // slow swimmer can travel against the stick during the drag tail.
        if (wasGliding && assistedVelocity == null && input.takesOverGlide) velocity = Vec3.ZERO
        wasGliding = assistedVelocity != null
        val targetVel = assistedVelocity ?:
            if (wishMag > 1f) (wishDir / wishMag) * maxSpeed else wishDir * maxSpeed

        // Exponential underwater water drag (exact damp rate 4.5 matching original)
        val dragAlpha = damp(if (wishMag < 0.01f || slowSwim) 10f else WATER_DRAG, dt)
        velocity = (velocity + (targetVel - velocity) * dragAlpha).safeOr(Vec3.ZERO)

        // Sub-stepped integration + SDF collision push-out + outward boundary velocity projection
        // Collision constrains locomotion only. A crouch or lean with the
        // sticks at rest must not drag the entire garden along with the HMD.
        if (velocity.lengthSq() < 1e-8f) velocity = Vec3.ZERO else move(velocity * dt, offset)
    }

    // Commit the clock and the room centre together. Sliding the eye against
    // rock while the spline advances would turn the next bend into a shortcut.
    private fun advanceTour(dt: Float, spline: TourSpline, offset: Vec3) {
        val interval = if (slowSwim) dt * 0.15f else dt
        if (tourFirstFrame) {
            tourFirstFrame = false
            tourTimeSec += interval
            position = clampArenaPos(spline.sampleAtTime(tourTimeSec).position)
            velocity = Vec3.ZERO
            return
        }

        val eye = position + offset
        val pace = minOf(1f, tourPace + dt / 0.75f)
        // While stopped, require the next full local step to be free before
        // easing back in. Do not inch into the same contact on every retry.
        if (tourBlocked) {
            val ahead = spline.sampleAtTime(tourTimeSec + interval)
            val yaw = tourTurn(ahead, dt)
            if (!clearStep(eye, ahead.position + rotatedOffset(offset, yaw))) return
        }
        var nextTime = tourTimeSec + interval * pace
        var pose = spline.sampleAtTime(nextTime)
        val limit = (if (slowSwim) 1.6f else 10.5f) * dt * pace
        val length = (pose.position - position).length()
        if (length > limit) {
            nextTime = tourTimeSec + interval * pace * (limit / length) * 0.99f
            pose = spline.sampleAtTime(nextTime)
        }
        val turn = tourTurn(pose, dt * pace)
        val nextEye = pose.position + rotatedOffset(offset, turn)
        if (!clearStep(eye, nextEye)) {
            if (!tourBlocked) lastCollisionStrength = 0.25f
            tourPace = 0f
            velocity = Vec3.ZERO
            return
        }
        tourPace = pace
        tourTimeSec = nextTime
        velocity = (pose.position - position) / dt
        position = pose.position
        gardenYaw = wrapAngle(gardenYaw + turn)
    }

    private fun tourTurn(pose: TourPose, dt: Float): Float =
        if (guidedYaw) wrapAngle(pose.yaw - gardenYaw).coerceIn(-0.5f * dt, 0.5f * dt) else 0f

    private fun clearStep(from: Vec3, to: Vec3): Boolean {
        val delta = to - from
        val steps = maxOf(1, ceil(delta.length() / 0.1f).toInt())
        for (i in 1..steps) {
            val p = if (i == steps) to else from + delta * (i.toFloat() / steps)
            if (p.y !in MIN_DEPTH_Y..MAX_DEPTH_Y || p.x * p.x + p.z * p.z > MAX_RADIUS * MAX_RADIUS ||
                collisionField.sample(p) > -PLAYER_RADIUS || collisionField.obstacleClearance(p) < 0f
            ) return false
        }
        return true
    }

    private fun rotatedOffset(offset: Vec3, turn: Float): Vec3 {
        if (turn == 0f || offset == Vec3.ZERO) return offset
        val c = cos(turn)
        val s = sin(turn)
        return Vec3(offset.x * c - offset.z * s, offset.y, offset.x * s + offset.z * c)
    }

    private fun move(disp: Vec3, eyeOffset: Vec3) {
        val dispLen = disp.length()
        val steps = maxOf(1, ceil(dispLen / 0.25f).toInt().coerceAtMost(8))
        val subStep = disp / steps.toFloat()

        val centre = position.safeOr(Vec3(10f, -41.9f, 7f))
        var p = centre + eyeOffset
        var v = velocity
        var maxPushOut = 0f
        for (i in 0 until steps) {
            val before = p
            val stepped = p + subStep
            val preClamp = stepped
            val clamped = clampArenaWithVelocity(stepped, v, before)
            p = clamped.first
            v = clamped.second
            // A real crouch can already overlap the floor. Only resolve new
            // penetration due to swimming, allowing sideways motion and exit.
            val resolved = collisionField.resolveSphere(p, v, PLAYER_RADIUS, iterations = 2, from = before)
            val pushDist = (resolved.first - p).length()
            if (pushDist > maxPushOut) maxPushOut = pushDist
            val postClamp = clampArenaWithVelocity(resolved.first, resolved.second, before)
            val wallPush = (postClamp.first - preClamp).length()
            if (wallPush > maxPushOut) maxPushOut = wallPush
            p = postClamp.first
            v = postClamp.second
            if (collisionField.obstacleClearance(p) < 0f) {
                // Axis-separated slide; allow motion out of a contact after a teleport.
                val original = p
                var slide = before
                var obstacleLimit = minOf(0f, collisionField.obstacleClearance(slide))
                val terrainLimit = maxOf(-PLAYER_RADIUS, collisionField.sample(before))
                fun advance(q: Vec3): Boolean {
                    val next = collisionField.obstacleClearance(q)
                    if (next < obstacleLimit || collisionField.sample(q) > terrainLimit) return false
                    obstacleLimit = minOf(0f, next)
                    slide = q
                    return true
                }
                if (!advance(slide.copy(x = p.x))) v = v.copy(x = 0f)
                if (!advance(slide.copy(y = p.y))) v = v.copy(y = 0f)
                if (!advance(slide.copy(z = p.z))) v = v.copy(z = 0f)
                p = slide
                maxPushOut = maxOf(maxPushOut, (original - p).length())
            }
        }
        // Do not accumulate roundoff from adding/subtracting a moving head.
        position = if (maxPushOut == 0f) centre + disp else p - eyeOffset
        velocity = v
        lastCollisionStrength = clamp(maxPushOut / 0.35f, 0f, 1f)
    }

    private fun resolveRightAxis(fwd3d: Vec3, explicitRight: Vec3?, yaw: Float): Vec3 {
        if (explicitRight != null && explicitRight.isFinite()) {
            val flat = Vec3(explicitRight.x, 0f, explicitRight.z)
            if (flat.lengthSq() > 1e-4f) return flat.normalized()
        }
        val flatRight = Vec3(-fwd3d.z, 0f, fwd3d.x)
        return if (flatRight.lengthSq() > 1e-4f) {
            flatRight.normalized()
        } else {
            Vec3(cos(yaw), 0f, sin(yaw))
        }
    }

    private fun clampArenaPos(p: Vec3): Vec3 {
        val safe = p.safeOr(Vec3(10f, -41.9f, 7f))
        var x = safe.x
        var z = safe.z
        val r = sqrt(x * x + z * z)
        if (r > MAX_RADIUS) {
            val scale = MAX_RADIUS / r
            x *= scale
            z *= scale
        }
        val y = clamp(safe.y, MIN_DEPTH_Y, MAX_DEPTH_Y)
        return Vec3(x, y, z)
    }

    private fun clampArenaWithVelocity(p: Vec3, v: Vec3, before: Vec3): Pair<Vec3, Vec3> {
        val safeP = p.safeOr(Vec3(10f, -41.9f, 7f))
        var vx = safeFinite(v.x)
        var vy = safeFinite(v.y)
        var vz = safeFinite(v.z)

        var x = safeP.x
        var z = safeP.z
        val r = sqrt(x * x + z * z)
        val radius = if (r > MAX_RADIUS) {
            maxOf(MAX_RADIUS, sqrt(before.x * before.x + before.z * before.z))
        } else MAX_RADIUS
        if (r > radius) {
            val nx = x / r
            val nz = z / r
            x = nx * radius
            z = nz * radius
            val vOut = vx * nx + vz * nz
            if (vOut > 0f) {
                vx -= nx * vOut
                vz -= nz * vOut
            }
        }
        var y = safeP.y
        val bottom = minOf(MIN_DEPTH_Y, before.y)
        val surface = maxOf(MAX_DEPTH_Y, before.y)
        if (y < bottom) {
            y = bottom
            if (vy < 0f) vy = 0f
        } else if (y > surface) {
            y = surface
            if (vy > 0f) vy = 0f
        }
        return Vec3(x, y, z) to Vec3(vx, vy, vz)
    }

    private fun forwardFromYaw(yaw: Float): Vec3 = Vec3(sin(yaw), 0f, -cos(yaw))
}
