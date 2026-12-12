package com.riba2534.stardrift.game

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A pose for the root entity that holds the whole race world. */
data class RootPose(val position: Vec3, val rotation: Quat, val scale: Float)

enum class ViewMode { CHASE, COCKPIT, OVERVIEW }

/** Still garage views. Set a fixed observation point at recenter and leave head tracking untouched. */
enum class Garage(val eye: Vec3, val target: Vec3) {
    BODY(Vec3(2.95f, 1.82f, 3.48f), Vec3(0f, 0.8f, 0f)),
    DASH(Vec3(0f, 1.1f, 0.25f), Vec3(0f, 0.845f, -0.56f));

    fun pose(s: TrackSample, origin: Vec3, anchor: Vec3, headAtRecenter: Quat): RootPose {
        val car = Quat.lookRotation(s.forward, s.up)
        val look = car * Quat.lookRotation(target - eye, Vec3.UP)
        val rotation = headAtRecenter * look.conjugate()
        return RootPose(anchor - rotation.rotate(origin + car.rotate(eye)), rotation, 1f)
    }
}

/**
 * Computes where the whole world must sit so that a virtual chase camera coincides with the
 * player's head. The horizon is kept level (yaw only) for comfort; height follows smoothly.
 */
class ChaseCamera {
    var mode = ViewMode.CHASE
    var distance = 8.9f
        set(value) { field = value.coerceIn(5.4f, 10f) }
    var yaw = 0f
        private set
    var position = Vec3.ZERO
        private set
    private var initialized = false

    fun snap() { initialized = false }

    /** The camera follows motion, ignoring the bank and the animated shell. No horizontal spring
     * behind the car: that used to add another three metres of lag at speed. */
    fun update(k: Kart, smp: TrackSample, dt: Float) {
        val trackYaw = atan2(-smp.forward.x, -smp.forward.z)
        val cockpit = mode == ViewMode.COCKPIT
        val lookAhead = (smp.curvature * k.v * 0.13f).coerceIn(-0.18f, 0.18f)
        val target = trackYaw + k.phi + wrapAngle(k.psi - k.phi) * 0.20f + lookAhead
        yaw = if (!initialized) target else yaw + wrapAngle(target - yaw) * damp(if (cockpit) 10f else 7f, dt)
        val kartPos = smp.pos + smp.right * k.d
        val fwd = Vec3(-sin(yaw), 0f, -cos(yaw))
        val back = if (cockpit) 0.13f else distance
        val height = if (cockpit) 1.17f else 0.98f + distance * 0.076f
        val desired = kartPos - fwd * back + Vec3.UP * height
        position = if (!initialized) desired else desired.copy(y = position.y +
            (desired.y - position.y) * damp(if (cockpit) 26f else 12f, dt))
        initialized = true
    }

    /** Anchor is fixed at recenter. The headset's own tracking remains relative to it. */
    fun rootPose(race: Race, anchor: Vec3, anchorYaw: Float): RootPose = when (mode) {
        ViewMode.CHASE, ViewMode.COCKPIT -> {
            val s = 1f
            // rotate world so the camera's yaw maps to the anchor's yaw
            val r = Quat.axisAngle(Vec3.UP, anchorYaw - yaw)
            val pos = anchor - r.rotate(position)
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
