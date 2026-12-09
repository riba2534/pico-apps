package com.riba2534.stardrift.game

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A pose for the root entity that holds the whole race world. */
data class RootPose(val position: Vec3, val rotation: Quat, val scale: Float)

enum class ViewMode { CHASE, OVERVIEW }

/**
 * Computes where the whole world must sit so that a virtual chase camera coincides with the
 * player's head. The horizon is kept level (yaw only) for comfort; height follows smoothly.
 */
class ChaseCamera {
    var mode = ViewMode.CHASE
    /** World scale in chase view; adjustable with the right thumbstick. */
    var chaseScale = 0.5f
    private var camYaw = 0f
    private var camPos = Vec3.ZERO
    private var initialized = false

    fun snap(race: Race) {
        initialized = false
        update(race, 1f / 60f)
    }

    /** Chase camera pose in track space. */
    fun update(race: Race, dt: Float) {
        val k = race.player
        val smp = race.track.sampleAt(k.s)
        val kartPos = race.track.pointAt(k.s, k.d)
        // heading of the kart's motion in world yaw (0 = facing -Z)
        val trackYaw = atan2(-smp.forward.x, -smp.forward.z)
        val targetYaw = trackYaw + k.phi * 0.85f + k.psi * 0.15f
        val back = 6.5f
        val height = 2.6f
        if (!initialized) {
            camYaw = targetYaw
        } else {
            camYaw += wrapAngle(targetYaw - camYaw) * damp(4.5f, dt)
        }
        val fwd = Vec3(-sin(camYaw), 0f, -cos(camYaw))
        val desired = kartPos - fwd * back + Vec3(0f, height, 0f)
        camPos = if (!initialized) desired else Vec3.lerp(camPos, desired, damp(9f, dt))
        initialized = true
    }

    /**
     * Root pose in stage space. [anchor] is the user's head position at recenter, [anchorYaw] its yaw.
     */
    fun rootPose(race: Race, anchor: Vec3, anchorYaw: Float): RootPose = when (mode) {
        ViewMode.CHASE -> {
            val s = chaseScale
            // rotate world so the camera's yaw maps to the anchor's yaw
            val r = Quat.axisAngle(Vec3.UP, anchorYaw - camYaw)
            val pos = anchor - r.rotate(camPos * s)
            RootPose(pos, r, s)
        }
        ViewMode.OVERVIEW -> {
            val t = race.track
            val center = (t.minBound + t.maxBound) * 0.5f
            val extent = maxOf(t.maxBound.x - t.minBound.x, t.maxBound.z - t.minBound.z)
            val s = 2.6f / extent
            val r = Quat.axisAngle(Vec3.UP, anchorYaw)
            val fwd = r.rotate(Vec3(0f, 0f, -1f))
            val tableCenter = Vec3(anchor.x, anchor.y - 0.55f, anchor.z) + fwd * 1.7f
            RootPose(tableCenter - r.rotate(center * s), r, s)
        }
    }
}
