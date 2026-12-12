package com.riba2534.neonharbor

import kotlin.math.*

/** Hold the tracking-space sample until locomotion, including floor changes, is final. */
internal class Finger {
    private var needsBaseline = true
    private var px = 0f
    private var py = 0f
    private var pz = 0f
    var valid = false
        private set
    var x = 0f
        private set
    var y = 0f
        private set
    var z = 0f
        private set
    var contact = -1
    val probe = TouchProbe()

    fun sample(ax: Float, ay: Float, az: Float) {
        valid = ax.isFinite() && ay.isFinite() && az.isFinite() &&
            abs(ax) + abs(ay) + abs(az) > .0001f
        if (!valid) {
            // Keep the last physical latch across a tracking gap, just like the bell probe.
            // A live pose outside the prop, not a missing sample, re-arms it.
            needsBaseline = true
            probe.interrupt()
            return
        }
        px = ax
        py = ay
        pz = az
    }

    fun project(head: HeadMotion, walk: Walk, height: Float, c: Float, s: Float) {
        if (!valid) return
        val dx = px - head.x
        val dz = pz - head.z
        x = walk.x + c * dx + s * dz
        z = walk.z - s * dx + c * dz
        y = height + py - head.y
    }

    /** Snap/blink endpoints can overlap a prop without a physical press. Latch them
     * silently until the fingertip exits. Never sweep the jump between old and new poses. */
    fun settle(game: Shift, continuous: Boolean) {
        if (!valid || (continuous && !needsBaseline)) return
        // Returning at a known point supplies no direction of motion. Latch
        // the actual overlap here, independently of the other hand's edges.
        needsBaseline = false
        probe.settle(game, x, y, z)
        contact = when {
            game.onDial(x,y,z) -> -3
            atBowl() -> -2
            else -> -1
        }
    }

    fun atBowl() = Cap.rim(x, y, z)
}

internal class HandFrame {
    val left = Finger()
    val right = Finger()
    var eye = 0f
        private set
    var continuous = false
        private set

    fun advance(game: Shift, head: HeadMotion, enabled: Boolean, live: Boolean,
                dt: Float, side: Float, forward: Float, turn: Float, blink: Boolean) {
        val w = game.walk
        val yaw = w.yaw
        var jumped = false
        if (enabled && live) {
            // The projection of the gaze flips when passing through the zenith.
            // Stop stick motion in the same vertical cone used by teleportation.
            if (head.vertical) w.brake()
            else w.step(dt, if (left.valid) side else 0f, if (left.valid) forward else 0f, if (right.valid) turn else 0f)
            if (blink && right.valid) {
                jumped = head.blink(game)
            }
        }
        eye = head.height(w)
        val c = cos(w.yaw - head.yaw)
        val s = sin(w.yaw - head.yaw)
        left.project(head, w, eye, c, s)
        right.project(head, w, eye, c, s)
        continuous = enabled && !jumped && w.yaw == yaw
        left.settle(game, continuous)
        right.settle(game, continuous)
    }
}
