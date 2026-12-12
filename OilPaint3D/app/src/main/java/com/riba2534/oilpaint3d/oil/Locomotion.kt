package com.riba2534.oilpaint3d.oil

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

data class MoveInput(
    val moveX: Float = 0f,
    val moveY: Float = 0f,
    val turnX: Float = 0f,
    val stepBackDelta: Float = 0f,
    val sprint: Boolean = false,
    val jumpPressed: Boolean = false,
)

enum class LocomotionEvent {
    STEP,
    JUMP,
    LAND,
}

/**
 * Pure-Kotlin 6DoF VR wanderer locomotion, inertia-damped walking, gravity/jump arc,
 * snap/smooth turning, indoor camera safety clamp, and `wheel to step back`
 * (First-Person inside painting <-> Third-Person admiring the cloaked wanderer in the painting).
 *
 * Coordinate convention: right-handed Y-up, yaw = 0 faces -Z (North, toward the aurora/trail).
 */
class WandererLocomotion(
    private var terrain: TerrainField,
    spawnPos: Vec3,
    spawnYaw: Float = 0f,
    initialStepBack: Float = DEFAULT_STEP_BACK,
) {
    var feetPos: Vec3 = spawnPos.sanitized()
        private set
    var wandererYaw: Float = wrapAngle(spawnYaw)
        private set
    var cameraYaw: Float = wrapAngle(spawnYaw)
        private set
    var velX: Float = 0f
        private set
    var velZ: Float = 0f
        private set
    var velY: Float = 0f
        private set
    var speed: Float = 0f
        private set
    var grounded: Boolean = true
        private set

    /** Target distance behind the wanderer: 0 = inside painting (1st person), 3..11.5m = stepped back. */
    var wantStepBack: Float = clamp(initialStepBack, 0f, MAX_STEP_BACK)
        set(value) {
            field = clamp(value, 0f, MAX_STEP_BACK)
        }
    var stepBackDistance: Float = wantStepBack
        private set

    var walkCycle: Float = 0f
        private set
    private var stepAccum: Float = 0f
    private var smoothedEyeY: Float = Float.NaN
    private var viewingHeight: Float? = null

    /** Seated viewpoint by the brook. This changes the virtual base only.
     * Real head translation, crouching and stereo separation are unchanged. */
    fun sitByStream(aboveWater: Float) {
        val wood = terrain as? AutumnTerrain ?: return
        viewingHeight = wood.streamWaterHeightAt(feetPos.x, feetPos.z) + clamp(aboveWater, .42f, 1f)
        smoothedEyeY = Float.NaN
    }

    fun sitByWindow() {
        val snow = terrain as? AuroraTerrain ?: return
        viewingHeight = snow.easel.northWindow.y - .105f
        smoothedEyeY = Float.NaN
    }

    val isFirstPerson: Boolean get() = stepBackDistance < 0.75f
    val showWanderer: Boolean get() = stepBackDistance >= 0.85f
    val isIndoors: Boolean get() = terrain.isIndoors(feetPos.x, feetPos.z)

    val events = ArrayList<LocomotionEvent>(4)

    fun setTerrain(newTerrain: TerrainField, pos: Vec3, yaw: Float, stepBack: Float = wantStepBack) {
        terrain = newTerrain
        teleport(pos.x, pos.z, yaw, stepBack)
    }

    fun teleport(x: Float, z: Float, yaw: Float, stepBack: Float = wantStepBack) {
        val sx = sanitizeFinite(x, 0f)
        val sz = sanitizeFinite(z, 0f)
        val resolved = terrain.resolveCollisions(sx, sz, PLAYER_RADIUS)
        val y = terrain.heightAt(resolved.x, resolved.y)
        feetPos = Vec3(resolved.x, y, resolved.y)
        wandererYaw = wrapAngle(yaw)
        cameraYaw = wrapAngle(yaw)
        velX = 0f
        velZ = 0f
        velY = 0f
        speed = 0f
        grounded = true
        wantStepBack = clamp(stepBack, 0f, MAX_STEP_BACK)
        stepBackDistance = wantStepBack
        stepAccum = 0f
        smoothedEyeY = Float.NaN
        viewingHeight = null
    }

    fun toggleStepBack() {
        wantStepBack = if (wantStepBack < 1.2f) DEFAULT_STEP_BACK else 0f
    }

    /** Applies an instant comfort snap-turn delta (radians, positive = left/CCW, negative = right/CW). */
    fun applySnapTurn(deltaRad: Float) {
        val d = sanitizeFinite(deltaRad, 0f)
        if (abs(d) > 1e-5f) {
            cameraYaw = wrapAngle(cameraYaw + d)
        }
    }

    fun step(dtRaw: Float, input: MoveInput, hmdYawOffset: Float = 0f) {
        events.clear()
        val dt = clamp(dtRaw, 0f, 0.05f)
        if (dt <= 0f) return

        val mx = clamp(sanitizeFinite(input.moveX), -1f, 1f)
        val my = clamp(sanitizeFinite(input.moveY), -1f, 1f)
        val turnX = clamp(sanitizeFinite(input.turnX), -1f, 1f)
        val zoomDelta = clamp(sanitizeFinite(input.stepBackDelta), -1f, 1f)
        val headOffset = wrapAngle(sanitizeFinite(hmdYawOffset))

        // Optional smooth continuous yaw turn (when user selects Smooth Turn mode in HUD)
        if (abs(turnX) > 0.01f) {
            cameraYaw = wrapAngle(cameraYaw - turnX * TURN_SPEED * dt)
        }

        // `wheel to step back` continuous zoom from right stick Y
        if (abs(zoomDelta) > 0.01f) {
            wantStepBack = clamp(wantStepBack - zoomDelta * ZOOM_SPEED * dt, 0f, MAX_STEP_BACK)
        }
        // Snap lightly to 0 when very close so first-person engages cleanly
        val effectiveTarget = if (wantStepBack < 0.45f) 0f else wantStepBack
        stepBackDistance = damp(stepBackDistance, effectiveTarget, 8.5f, dt)

        // Move relative to combined (cameraYaw + HMD head yaw) with true unit-circle normalization
        val moveYaw = cameraYaw + headOffset
        val fwdX = -sin(moveYaw)
        val fwdZ = -cos(moveYaw)
        val rightX = cos(moveYaw)
        val rightZ = -sin(moveYaw)

        val rawMag = hypot(mx, my)
        val targetVx: Float
        val targetVz: Float
        if (rawMag >= 0.04f) {
            val clampedMag = minOf(1f, rawMag)
            val ux = mx / rawMag
            val uy = my / rawMag
            val dirX = fwdX * uy + rightX * ux
            val dirZ = fwdZ * uy + rightZ * ux
            val maxSpd = if (isIndoors) (if (input.sprint) 2.3f else 1.25f) else if (input.sprint) SPRINT_SPEED else WALK_SPEED
            val spd = maxSpd * clampedMag
            targetVx = dirX * spd
            targetVz = dirZ * spd
        } else {
            targetVx = 0f
            targetVz = 0f
        }

        val accelerating = hypot(targetVx, targetVz) > hypot(velX, velZ)
        val lambda = if (accelerating) ACCEL_LAMBDA else DECEL_LAMBDA
        velX = damp(velX, targetVx, lambda, dt)
        velZ = damp(velZ, targetVz, lambda, dt)
        if (hypot(velX, velZ) < 0.015f && rawMag < 0.04f) {
            velX = 0f
            velZ = 0f
        }

        // Sub-step horizontal movement to prevent sprint wall tunneling (cabin wall thickness = 0.28m)
        val dxTotal = velX * dt
        val dzTotal = velZ * dt
        val distTotal = hypot(dxTotal, dzTotal)
        var nx = feetPos.x
        var nz = feetPos.z
        if (distTotal > 1e-5f) {
            val steps = max(1, ceil(distTotal / MAX_COLLISION_SUBSTEP).toInt()).coerceAtMost(6)
            val stepDx = dxTotal / steps
            val stepDz = dzTotal / steps
            for (s in 0 until steps) {
                val res = terrain.resolveCollisions(nx + stepDx, nz + stepDz, PLAYER_RADIUS)
                nx = res.x
                nz = res.y
            }
        } else {
            val res = terrain.resolveCollisions(nx, nz, PLAYER_RADIUS)
            nx = res.x
            nz = res.y
        }

        val actualDx = nx - feetPos.x
        val actualDz = nz - feetPos.z
        val movedHoriz = hypot(actualDx, actualDz)
        // Bleed blocked wall velocity smoothly while preserving slide along wall
        if (distTotal > 1e-4f && movedHoriz < distTotal * 0.92f) {
            velX = actualDx / dt
            velZ = actualDz / dt
        }
        speed = hypot(velX, velZ)

        if (speed > 0.08f) {
            val desiredYaw = atan2(-velX, -velZ)
            val delta = wrapAngle(desiredYaw - wandererYaw)
            wandererYaw = wrapAngle(wandererYaw + delta * dampFactor(9.5f, dt))
        }

        // Jump & vertical gravity (soft painterly arc: jumpHeight=0.85m, g=19, fallG=25)
        if (input.jumpPressed && grounded) {
            velY = sqrt(2f * GRAVITY * JUMP_HEIGHT)
            grounded = false
            events.add(LocomotionEvent.JUMP)
        }
        val groundY = terrain.heightAt(nx, nz)
        var ny = feetPos.y
        if (!grounded) {
            val g = if (velY < 0f) FALL_GRAVITY else GRAVITY
            velY = max(-35f, velY - g * dt)
            ny += velY * dt
            if (ny <= groundY) {
                ny = groundY
                velY = 0f
                grounded = true
                events.add(LocomotionEvent.LAND)
            }
        } else {
            ny = damp(ny, groundY, 20f, dt)
        }

        feetPos = Vec3(nx, ny, nz)

        // Smooth camera Y floor-follow to prevent jarring vertical jerks over steep ridges
        if (speed > .10f || !grounded || wantStepBack > .45f) viewingHeight = null
        val targetEyeY = computeRawEyeY(feetPos, stepBackDistance, cameraYaw)
        smoothedEyeY = if (!smoothedEyeY.isFinite() || !grounded) {
            targetEyeY
        } else {
            damp(smoothedEyeY, targetEyeY, 16f, dt)
        }

        if (grounded && movedHoriz > 0.001f) {
            walkCycle += movedHoriz * 2.4f
            stepAccum += movedHoriz
            val stride = if (input.sprint) 1.55f else 1.05f
            if (stepAccum >= stride) {
                stepAccum -= stride
                events.add(LocomotionEvent.STEP)
            }
        }
    }

    private fun computeRawEyeY(feet: Vec3, stepBack: Float, camYaw: Float): Float {
        val f = clamp01(stepBack / DEFAULT_STEP_BACK)
        val backX = sin(camYaw)
        val backZ = cos(camYaw)
        val rightX = cos(camYaw)
        val rightZ = -sin(camYaw)
        val sideOffset = 0.20f * f
        val liftOffset = lerp(1.62f, 1.38f, f)
        val ex = feet.x + backX * stepBack + rightX * sideOffset
        val ez = feet.z + backZ * stepBack + rightZ * sideOffset
        val minGround = terrain.heightAt(ex, ez) + 0.65f
        return max(viewingHeight ?: (feet.y + liftOffset), minGround)
    }

    /**
     * Computes the world eye position (where the VR user's head anchor sits in world space).
     * Applies [TerrainField.clampCameraEye] so Step-Back indoors never clips outside the cabin walls!
     */
    fun worldEyePosition(): Vec3 {
        val f = clamp01(stepBackDistance / DEFAULT_STEP_BACK)
        val backX = sin(cameraYaw)
        val backZ = cos(cameraYaw)
        val rightX = cos(cameraYaw)
        val rightZ = -sin(cameraYaw)

        val sideOffset = 0.20f * f
        val ex = feetPos.x + backX * stepBackDistance + rightX * sideOffset
        val ez = feetPos.z + backZ * stepBackDistance + rightZ * sideOffset
        val rawY = computeRawEyeY(feetPos, stepBackDistance, cameraYaw)
        val ey = if (smoothedEyeY.isFinite()) smoothedEyeY else rawY
        return terrain.clampCameraEye(feetPos, Vec3(ex, ey, ez))
    }

    /**
     * World root transform to place the entire 3D world around the VR user's physical [anchor] & [anchorYaw]
     * so that the user stands at [worldEyePosition] facing [cameraYaw].
     */
    fun trackedEye(anchor: Vec3, anchorYaw: Float, head: Vec3): Vec3 =
        worldEyePosition() + Quat.fromYaw(cameraYaw - anchorYaw).rotate(head - anchor)

    fun worldRootTransform(anchor: Vec3, anchorYaw: Float): Pair<Vec3, Quat> {
        val eye = worldEyePosition()
        val rot = Quat.fromYaw(anchorYaw - cameraYaw)
        val pos = anchor - rot.rotate(eye)
        return pos to rot
    }

    companion object {
        const val WALK_SPEED = 4.6f
        const val SPRINT_SPEED = 8.4f
        const val TURN_SPEED = 1.65f
        const val ZOOM_SPEED = 6.2f
        const val DEFAULT_STEP_BACK = 5.3f
        const val MAX_STEP_BACK = 11.5f
        const val PLAYER_RADIUS = 0.32f
        const val JUMP_HEIGHT = 0.85f
        const val GRAVITY = 19f
        const val FALL_GRAVITY = 25f
        const val ACCEL_LAMBDA = 10.5f
        const val DECEL_LAMBDA = 11.5f
        private const val MAX_COLLISION_SUBSTEP = 0.20f

        /**
         * Adjusts Stage [anchor] horizontally when [cameraYaw] changes from [oldCamYaw] to [newCamYaw]
         * so turning pivots around the user's live physical HMD XZ position rather than the stale spawn anchor,
         * preventing lateral orbital motion sickness when standing off-center!
         */
        fun pivotAnchorForTurn(anchor: Vec3, liveHeadPos: Vec3, oldCamYaw: Float, newCamYaw: Float): Vec3 {
            val deltaYaw = wrapAngle(oldCamYaw - newCamYaw)
            if (!liveHeadPos.isFinite() || abs(deltaYaw) < 1e-6f) return anchor
            val offsetX = liveHeadPos.x - anchor.x
            val offsetZ = liveHeadPos.z - anchor.z
            val c = cos(deltaYaw)
            val s = sin(deltaYaw)
            // Quat.fromYaw(deltaYaw) rotates (x, 0, z) -> (x*c + z*s, 0, -x*s + z*c)
            val rotX = offsetX * c + offsetZ * s
            val rotZ = -offsetX * s + offsetZ * c
            return Vec3(liveHeadPos.x - rotX, anchor.y, liveHeadPos.z - rotZ)
        }
    }
}
