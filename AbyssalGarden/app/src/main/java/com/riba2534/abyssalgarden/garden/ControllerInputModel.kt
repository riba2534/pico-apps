package com.riba2534.abyssalgarden.garden

import com.riba2534.abyssalgarden.DEBUG_DIAGNOSTICS

/**
 * Pure-Kotlin, zero-allocation controller input data models plus thread-safe action latch
 * that preserves fast inter-frame button presses and automatically zeros stale inputs on
 * controller sleep or disconnect.
 */
class HandPoseInput {
    var valid: Boolean = false
    var posX: Float = 0f
    var posY: Float = 0f
    var posZ: Float = 0f
    var qx: Float = 0f
    var qy: Float = 0f
    var qz: Float = 0f
    var qw: Float = 1f

    fun set(
        valid: Boolean,
        px: Float,
        py: Float,
        pz: Float,
        qx: Float,
        qy: Float,
        qz: Float,
        qw: Float,
    ) {
        this.valid = valid
        this.posX = px
        this.posY = py
        this.posZ = pz
        this.qx = qx
        this.qy = qy
        this.qz = qz
        this.qw = qw
    }

    fun clear() {
        valid = false
        posX = 0f; posY = 0f; posZ = 0f
        qx = 0f; qy = 0f; qz = 0f; qw = 1f
    }
}

class HandButtonsInput {
    var stickX: Float = 0f
    var stickY: Float = 0f
    var triggerValue: Float = 0f
    var triggerPressed: Boolean = false
    var gripValue: Float = 0f
    var gripPressed: Boolean = false
    var primaryPressed: Boolean = false // A on right, X on left
    var secondaryPressed: Boolean = false // B on right, Y on left
    var stickPressed: Boolean = false

    // Latched rising edges captured between simulation frames (prevents fast-click loss)
    var primaryEdgeLatched: Boolean = false
    var secondaryEdgeLatched: Boolean = false
    var stickEdgeLatched: Boolean = false
    var triggerEdgeLatched: Boolean = false

    fun clear() {
        stickX = 0f
        stickY = 0f
        triggerValue = 0f
        triggerPressed = false
        gripValue = 0f
        gripPressed = false
        primaryPressed = false
        secondaryPressed = false
        stickPressed = false
        clearLatches()
    }

    fun clearLatches() {
        primaryEdgeLatched = false
        secondaryEdgeLatched = false
        stickEdgeLatched = false
        triggerEdgeLatched = false
    }

    fun copyFrom(src: HandButtonsInput) {
        stickX = src.stickX
        stickY = src.stickY
        triggerValue = src.triggerValue
        triggerPressed = src.triggerPressed
        gripValue = src.gripValue
        gripPressed = src.gripPressed
        primaryPressed = src.primaryPressed
        secondaryPressed = src.secondaryPressed
        stickPressed = src.stickPressed
        primaryEdgeLatched = src.primaryEdgeLatched
        secondaryEdgeLatched = src.secondaryEdgeLatched
        stickEdgeLatched = src.stickEdgeLatched
        triggerEdgeLatched = src.triggerEdgeLatched
    }
}

/** Spatial bounds of a 2D UI panel in Stage space for pure-math ray conflict guarding. */
class PanelRayBounds {
    var active: Boolean = false
    var center: Vec3 = Vec3.ZERO
    var right: Vec3 = Vec3.RIGHT
    var up: Vec3 = Vec3.UP
    var normal: Vec3 = Vec3(0f, 0f, 1f)
    var halfWidth: Float = 0.65f
    var halfHeight: Float = 0.22f

    fun clear() {
        active = false
    }

    fun setFromTransform(
        center: Vec3,
        rotation: Quat,
        halfWidth: Float,
        halfHeight: Float,
        active: Boolean,
    ) {
        this.active = active
        this.center = center
        val q = rotation.normalized()
        this.right = q.rotate(Vec3.RIGHT)
        this.up = q.rotate(Vec3.UP)
        // Panel faces +Z in its local frame (toward user when placed along -Z)
        this.normal = q.rotate(Vec3(0f, 0f, 1f))
        this.halfWidth = halfWidth
        this.halfHeight = halfHeight
    }

    /** Returns true if a ray from [origin] along [dir] intersects the panel rectangle within [maxDist]. */
    fun rayHits(origin: Vec3, dir: Vec3, maxDist: Float = 4.5f, margin: Float = 0.08f): Boolean {
        if (!active || !origin.isFinite() || !dir.isFinite()) return false
        val denom = dir dot normal
        if (kotlin.math.abs(denom) < 1e-4f) return false
        val t = ((center - origin) dot normal) / denom
        if (t <= 0.05f || t > maxDist) return false
        val hit = origin + dir * t
        val rel = hit - center
        val u = rel dot right
        val v = rel dot up
        return kotlin.math.abs(u) <= halfWidth + margin && kotlin.math.abs(v) <= halfHeight + margin
    }
}

/** Pre-allocated frame snapshot consumed once per ECS tick. */
class ControllerFrameInput {
    val leftPose = HandPoseInput()
    val rightPose = HandPoseInput()
    val leftButtons = HandButtonsInput()
    val rightButtons = HandButtonsInput()
    val hudBounds = PanelRayBounds()
    var hmdPosStage: Vec3 = Vec3(0f, 1.45f, 0f)
    var actionsFresh: Boolean = false
    var actionAgeSec: Float = Float.POSITIVE_INFINITY
    var leftPointingAtHud: Boolean = false
    var rightPointingAtHud: Boolean = false
    var callbackCount: Long = 0L
}

/**
 * Thread-safe bridge between SDK's high-frequency background ControllerActionListener and the
 * main ECS tick loop.
 *
 * - Latches rising button edges so fast clicks between frames are never missed.
 * - Tracks monotonic timestamp so controller sleep/disconnect auto-zeros stuck sticks/triggers.
 */
class ControllerActionLatch(
    private val staleTimeoutNanos: Long = 450_000_000L, // 450 ms
) {
    private val lock = Any()
    private val liveLeft = HandButtonsInput()
    private val liveRight = HandButtonsInput()
    private var prevLPrimary = false
    private var prevLSecondary = false
    private var prevLStick = false
    private var prevLTrigger = false
    private var prevRPrimary = false
    private var prevRSecondary = false
    private var prevRStick = false
    private var prevRTrigger = false
    private var lastUpdateNanos: Long = Long.MIN_VALUE
    private var totalCallbacks: Long = 0L

    fun onRawAction(
        nowNanos: Long,
        lx: Float,
        ly: Float,
        lTriggerVal: Float,
        lTriggerPressed: Boolean,
        lGripVal: Float,
        lGripPressed: Boolean,
        xPressed: Boolean,
        yPressed: Boolean,
        lStickPressed: Boolean,
        rx: Float,
        ry: Float,
        rTriggerVal: Float,
        rTriggerPressed: Boolean,
        rGripVal: Float,
        rGripPressed: Boolean,
        aPressed: Boolean,
        bPressed: Boolean,
        rStickPressed: Boolean,
    ) {
        synchronized(lock) {
            if (DEBUG_DIAGNOSTICS) totalCallbacks++
            lastUpdateNanos = nowNanos

            val safeLTrig = clamp(lTriggerVal, 0f, 1f)
            val safeRTrig = clamp(rTriggerVal, 0f, 1f)
            val lTrigActive = lTriggerPressed || safeLTrig >= 0.42f
            val rTrigActive = rTriggerPressed || safeRTrig >= 0.42f

            liveLeft.stickX = clamp(lx, -1f, 1f)
            liveLeft.stickY = clamp(ly, -1f, 1f)
            liveLeft.triggerValue = safeLTrig
            liveLeft.triggerPressed = lTriggerPressed
            liveLeft.gripValue = clamp(lGripVal, 0f, 1f)
            liveLeft.gripPressed = lGripPressed
            liveLeft.primaryPressed = xPressed
            liveLeft.secondaryPressed = yPressed
            liveLeft.stickPressed = lStickPressed
            if (xPressed && !prevLPrimary) liveLeft.primaryEdgeLatched = true
            if (yPressed && !prevLSecondary) liveLeft.secondaryEdgeLatched = true
            if (lStickPressed && !prevLStick) liveLeft.stickEdgeLatched = true
            if (lTrigActive && !prevLTrigger) liveLeft.triggerEdgeLatched = true

            liveRight.stickX = clamp(rx, -1f, 1f)
            liveRight.stickY = clamp(ry, -1f, 1f)
            liveRight.triggerValue = safeRTrig
            liveRight.triggerPressed = rTriggerPressed
            liveRight.gripValue = clamp(rGripVal, 0f, 1f)
            liveRight.gripPressed = rGripPressed
            liveRight.primaryPressed = aPressed
            liveRight.secondaryPressed = bPressed
            liveRight.stickPressed = rStickPressed
            if (aPressed && !prevRPrimary) liveRight.primaryEdgeLatched = true
            if (bPressed && !prevRSecondary) liveRight.secondaryEdgeLatched = true
            if (rStickPressed && !prevRStick) liveRight.stickEdgeLatched = true
            if (rTrigActive && !prevRTrigger) liveRight.triggerEdgeLatched = true

            prevLPrimary = xPressed
            prevLSecondary = yPressed
            prevLStick = lStickPressed
            prevLTrigger = if (lTrigActive) true else (prevLTrigger && safeLTrig >= 0.22f)

            prevRPrimary = aPressed
            prevRSecondary = bPressed
            prevRStick = rStickPressed
            prevRTrigger = if (rTrigActive) true else (prevRTrigger && safeRTrig >= 0.22f)
        }
    }

    /** Copies the latest input snapshot into [out] and drains all latched edges. */
    fun drainInto(nowNanos: Long, out: ControllerFrameInput) {
        synchronized(lock) {
            if (DEBUG_DIAGNOSTICS) out.callbackCount = totalCallbacks
            val hasData = lastUpdateNanos != Long.MIN_VALUE
            val ageNanos = if (hasData) (nowNanos - lastUpdateNanos).coerceAtLeast(0L) else Long.MAX_VALUE
            if (DEBUG_DIAGNOSTICS) {
                out.actionAgeSec = if (hasData) ageNanos * 1e-9f else Float.POSITIVE_INFINITY
            }
            val fresh = hasData && ageNanos <= staleTimeoutNanos
            out.actionsFresh = fresh

            if (fresh) {
                out.leftButtons.copyFrom(liveLeft)
                out.rightButtons.copyFrom(liveRight)
            } else {
                out.leftButtons.clear()
                out.rightButtons.clear()
            }
            liveLeft.clearLatches()
            liveRight.clearLatches()
        }
    }

    /** Resets all latched state and marks inputs stale (call on ON_PAUSE / dispose). */
    fun reset() {
        synchronized(lock) {
            liveLeft.clear()
            liveRight.clear()
            prevLPrimary = false
            prevLSecondary = false
            prevLStick = false
            prevLTrigger = false
            prevRPrimary = false
            prevRSecondary = false
            prevRStick = false
            prevRTrigger = false
            lastUpdateNanos = Long.MIN_VALUE
        }
    }
}
