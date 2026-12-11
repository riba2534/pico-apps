package com.riba2534.abyssalgarden.garden

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

/** High-level discrete actions emitted by [ControllerActionMapper] without per-frame allocation. */
sealed interface ControllerCommand {
    data object DiveIn : ControllerCommand
    data object ToggleMenu : ControllerCommand
    data object ToggleHud : ControllerCommand
    data object CycleViewpointOrCloseUp : ControllerCommand
    data object ToggleTour : ControllerCommand
    data object ToggleMute : ControllerCommand
    data object Recenter : ControllerCommand
    data object ToggleSteerMode : ControllerCommand
    data object ToggleTurnMode : ControllerCommand
    data class FireSonar(val side: ControllerSide) : ControllerCommand
    data class SnapTurnTick(val direction: Int) : ControllerCommand
}

/**
 * Pure-Kotlin dual-controller input mapper featuring:
 * - 2D radial deadzone + ergonomic power curve (t^1.65) for fine reef close-up positioning
 * - Correct clockwise right-turn sign (+rx -> positive gardenYaw)
 * - Anti-motion-sickness Snap 30° turn (with hysteresis & held repeat) OR Smooth turn
 * - Right-stick main-axis crosstalk suppression (horizontal turn won't accidentally drift vertically)
 * - Short-press vs long-press (0.45s) discrimination for X / Y / L3 / R3
 * - Trigger sonar + hold-to-focus dive torch with HUD ray-hit suppression
 * - 120ms deduplicated OS Back fallback when firmware intercepts B/Y
 */
class ControllerActionMapper {

    private class ShortLongState {
        var held: Boolean = false
        var holdSec: Float = 0f
        var longFired: Boolean = false

        fun reset() {
            held = false
            holdSec = 0f
            longFired = false
        }

        /**
         * Updates state and returns:
         * 0 = nothing, 1 = short press confirmed, 2 = long press triggered.
         */
        fun update(dt: Float, pressedNow: Boolean, edgeLatched: Boolean): Int {
            if (edgeLatched && !pressedNow && !held) {
                // Ultra-fast tap pressed and released between two frames
                return 1
            }
            if (pressedNow) {
                if (!held) {
                    held = true
                    holdSec = 0f
                    longFired = false
                } else {
                    holdSec += dt
                    if (!longFired && holdSec >= LONG_PRESS_SEC) {
                        longFired = true
                        return 2
                    }
                }
            } else if (held) {
                val result = if (!longFired) 1 else 0
                held = false
                holdSec = 0f
                longFired = false
                return result
            }
            return 0
        }
    }

    private val xState = ShortLongState()
    private val yState = ShortLongState()
    private val l3State = ShortLongState()
    private val r3State = ShortLongState()

    private var prevA = false
    private var prevB = false
    private var prevLTrigFire = false
    private var prevRTrigFire = false

    private var lTrigHoldSec = 0f
    private var rTrigHoldSec = 0f

    // Snap-turn hysteresis state
    private var snapArmed = true
    private var snapHeldDir = 0
    private var snapRepeatTimer = 0f

    // OS Back deduplication window against direct B / Y button edges
    private var lastDirectBackButtonTimeSec = -10f
    private var totalTimeSec = 0f

    /** Smooth [0..1] focus-boost intensity when holding trigger in DIVING mode. */
    var torchFocusLeft: Float = 0f
        private set
    var torchFocusRight: Float = 0f
        private set
    val torchFocusMax: Float
        get() = maxOf(torchFocusLeft, torchFocusRight)

    fun reset() {
        xState.reset()
        yState.reset()
        l3State.reset()
        r3State.reset()
        prevA = false
        prevB = false
        prevLTrigFire = false
        prevRTrigFire = false
        lTrigHoldSec = 0f
        rTrigHoldSec = 0f
        snapArmed = true
        snapHeldDir = 0
        snapRepeatTimer = 0f
        torchFocusLeft = 0f
        torchFocusRight = 0f
    }

    /**
     * Handles Android Back / PICO system Back (mapped from Y/B). Deduplicates against raw B/Y
     * button edges within 120ms so firmware that sends both only triggers once, while firmware
     * that swallows raw B/Y still toggles HUD / resumes dive cleanly.
     */
    fun handleSystemBack(
        mode: AppMode,
        hasDivedBefore: Boolean,
        outCommands: MutableList<ControllerCommand>,
    ): Boolean {
        if (mode == AppMode.LOADING) return false
        if (totalTimeSec - lastDirectBackButtonTimeSec < BACK_DEDUP_SEC) {
            return false
        }
        when (mode) {
            AppMode.DIVING -> {
                outCommands.add(ControllerCommand.ToggleHud)
                return true
            }
            AppMode.MENU -> if (hasDivedBefore) {
                outCommands.add(ControllerCommand.DiveIn)
                return true
            }
            AppMode.LOADING -> Unit
        }
        return false
    }

    fun process(
        dtSec: Float,
        frame: ControllerFrameInput,
        mode: AppMode,
        hasDivedBefore: Boolean,
        turnMode: TurnMode,
        preferredSonarHand: ControllerSide,
        outCommands: MutableList<ControllerCommand>,
    ): SwimInput {
        val dt = clamp(dtSec, 0.001f, 0.08f)
        totalTimeSec += dt
        outCommands.clear()

        if (mode == AppMode.LOADING || !frame.actionsFresh) {
            // Smoothly release focus torch & reset held timers when stale or loading
            torchFocusLeft = clamp(torchFocusLeft - dt * 4f, 0f, 1f)
            torchFocusRight = clamp(torchFocusRight - dt * 4f, 0f, 1f)
            if (!frame.actionsFresh) {
                resetButtonHoldsOnly()
            }
            return SwimInput()
        }

        val l = frame.leftButtons
        val r = frame.rightButtons

        // 1. A button (Right Primary): Menu -> Dive in; Diving -> Fire Sonar Pulse (instant edge!)
        val aEdge = r.primaryEdgeLatched || (r.primaryPressed && !prevA)
        prevA = r.primaryPressed
        if (aEdge) {
            if (mode == AppMode.MENU) {
                outCommands.add(ControllerCommand.DiveIn)
            } else {
                outCommands.add(ControllerCommand.FireSonar(preferredSonarHand))
            }
        }

        // 2. B button (Right Secondary): Diving -> Toggle HUD; Menu -> Resume if dived before
        val bEdge = r.secondaryEdgeLatched || (r.secondaryPressed && !prevB)
        prevB = r.secondaryPressed
        if (bEdge) {
            lastDirectBackButtonTimeSec = totalTimeSec
            if (mode == AppMode.DIVING) {
                outCommands.add(ControllerCommand.ToggleHud)
            } else if (mode == AppMode.MENU && hasDivedBefore) {
                outCommands.add(ControllerCommand.DiveIn)
            }
        }

        // 3. X button (Left Primary):
        //    Menu -> Toggle Tour immediately;
        //    Diving -> Short press: Cycle 6 viewpoints + Close-Up; Long press: Toggle 60s Tour
        val xEvent = xState.update(dt, l.primaryPressed, l.primaryEdgeLatched)
        if (mode == AppMode.MENU) {
            if (xEvent == 1 || xEvent == 2) outCommands.add(ControllerCommand.ToggleTour)
        } else {
            when (xEvent) {
                1 -> outCommands.add(ControllerCommand.CycleViewpointOrCloseUp)
                2 -> outCommands.add(ControllerCommand.ToggleTour)
            }
        }

        // 4. Y button (Left Secondary): Short press -> Toggle Menu; Long press -> Toggle Mute
        val yEvent = yState.update(dt, l.secondaryPressed, l.secondaryEdgeLatched)
        if (yEvent != 0) lastDirectBackButtonTimeSec = totalTimeSec
        when (yEvent) {
            1 -> {
                if (mode == AppMode.DIVING || hasDivedBefore) {
                    outCommands.add(ControllerCommand.ToggleMenu)
                }
            }
            2 -> outCommands.add(ControllerCommand.ToggleMute)
        }

        // 5. Left Stick Click (L3): Short -> Recenter; Long -> Toggle Steer Mode (Gaze <-> Left Hand)
        when (l3State.update(dt, l.stickPressed, l.stickEdgeLatched)) {
            1 -> outCommands.add(ControllerCommand.Recenter)
            2 -> outCommands.add(ControllerCommand.ToggleSteerMode)
        }

        // 6. Right Stick Click (R3): Short -> Recenter; Long -> Toggle Menu (OS-Back-proof escape hatch)
        when (r3State.update(dt, r.stickPressed, r.stickEdgeLatched)) {
            1 -> outCommands.add(ControllerCommand.Recenter)
            2 -> if (mode == AppMode.DIVING || hasDivedBefore) {
                outCommands.add(ControllerCommand.ToggleMenu)
            }
        }

        if (mode != AppMode.DIVING) {
            torchFocusLeft = clamp(torchFocusLeft - dt * 5f, 0f, 1f)
            torchFocusRight = clamp(torchFocusRight - dt * 5f, 0f, 1f)
            prevLTrigFire = l.triggerPressed || l.triggerValue >= TRIGGER_FIRE_THRESHOLD
            prevRTrigFire = r.triggerPressed || r.triggerValue >= TRIGGER_FIRE_THRESHOLD
            return SwimInput()
        }

        // 7. Triggers in DIVING mode (guarded against HUD ray click conflict!)
        val lTrig = triggerDeadzone(l.triggerValue)
        val rTrig = triggerDeadzone(r.triggerValue)
        val lTrigHigh = !frame.leftPointingAtHud && (l.triggerPressed || lTrig >= TRIGGER_FIRE_THRESHOLD)
        val rTrigHigh = !frame.rightPointingAtHud && (r.triggerPressed || rTrig >= TRIGGER_FIRE_THRESHOLD)

        val lTrigEdge = !frame.leftPointingAtHud && (l.triggerEdgeLatched || (lTrigHigh && !prevLTrigFire))
        val rTrigEdge = !frame.rightPointingAtHud && (r.triggerEdgeLatched || (rTrigHigh && !prevRTrigFire))
        prevLTrigFire = l.triggerPressed || lTrig >= TRIGGER_FIRE_THRESHOLD || (prevLTrigFire && lTrig >= TRIGGER_RELEASE_THRESHOLD)
        prevRTrigFire = r.triggerPressed || rTrig >= TRIGGER_FIRE_THRESHOLD || (prevRTrigFire && rTrig >= TRIGGER_RELEASE_THRESHOLD)

        if (lTrigEdge) outCommands.add(ControllerCommand.FireSonar(ControllerSide.LEFT))
        if (rTrigEdge) outCommands.add(ControllerCommand.FireSonar(ControllerSide.RIGHT))

        // Hold trigger > 0.30s focuses that hand's underwater dive torch
        if (lTrigHigh) {
            lTrigHoldSec += dt
            val target = if (lTrigHoldSec >= TORCH_FOCUS_HOLD_SEC) lTrig else 0f
            torchFocusLeft += (target - torchFocusLeft) * damp(10f, dt)
        } else {
            lTrigHoldSec = 0f
            torchFocusLeft += (0f - torchFocusLeft) * damp(10f, dt)
        }
        if (rTrigHigh) {
            rTrigHoldSec += dt
            val target = if (rTrigHoldSec >= TORCH_FOCUS_HOLD_SEC) rTrig else 0f
            torchFocusRight += (target - torchFocusRight) * damp(10f, dt)
        } else {
            rTrigHoldSec = 0f
            torchFocusRight += (0f - torchFocusRight) * damp(10f, dt)
        }

        // 8. Left stick 2D radial deadzone + ergonomic power curve (t^1.65)
        val (strafe, forward) = radialDeadzoneCurve(l.stickX, l.stickY, STICK_DEADZONE, STICK_CURVE_EXP)

        // 9. Right stick: Horizontal turn (Snap 30° default OR Smooth) + Vertical buoyancy swim
        //    Apply main-axis crosstalk guard so turning right doesn't accidentally drift vertically
        val rawRx = clamp(r.stickX, -1f, 1f)
        val rawRy = clamp(r.stickY, -1f, 1f)
        val absRx = abs(rawRx)
        val absRy = abs(rawRy)

        var smoothTurnYaw = 0f
        var snapDeltaRad = 0f
        if (turnMode == TurnMode.SNAP_30) {
            val dir = when {
                rawRx >= SNAP_ENTER_THRESHOLD -> 1
                rawRx <= -SNAP_ENTER_THRESHOLD -> -1
                else -> 0
            }
            if (absRx <= SNAP_RELEASE_THRESHOLD) {
                snapArmed = true
                snapHeldDir = 0
                snapRepeatTimer = 0f
            } else if (dir != 0) {
                if (snapArmed || dir != snapHeldDir) {
                    // Positive gardenYaw = clockwise right turn matching forwardFromYaw=(sin, 0, -cos)
                    snapDeltaRad = dir * SNAP_STEP_RAD
                    snapArmed = false
                    snapHeldDir = dir
                    snapRepeatTimer = 0f
                    outCommands.add(ControllerCommand.SnapTurnTick(dir))
                } else {
                    snapRepeatTimer += dt
                    if (snapRepeatTimer >= SNAP_REPEAT_SEC) {
                        snapRepeatTimer -= SNAP_REPEAT_SEC
                        snapDeltaRad = dir * SNAP_STEP_RAD
                        outCommands.add(ControllerCommand.SnapTurnTick(dir))
                    }
                }
            }
        } else {
            snapArmed = true
            snapHeldDir = 0
            snapRepeatTimer = 0f
            // Suppress accidental tiny yaw drift when clearly pushing straight up/down for buoyancy
            val yawIsolated = if (absRy > 0.45f && absRx < absRy * 0.42f) 0f else rawRx
            // FIXED SIGN: positive rx pushes right -> positive turnYaw -> clockwise right turn
            smoothTurnYaw = axisDeadzoneCurve(yawIsolated, STICK_DEADZONE, STICK_CURVE_EXP)
        }

        // Suppress accidental vertical drift when clearly pushing left/right to turn
        val vertIsolated = if (absRx > 0.42f && absRy < absRx * 0.55f) 0f else rawRy
        val vertical = axisDeadzoneCurve(vertIsolated, STICK_DEADZONE, STICK_CURVE_EXP) * 0.85f

        // 10. Left / Right Grip progressive water-jet sprint boost
        val gripMax = maxOf(
            if (l.gripPressed) 1f else clamp(l.gripValue, 0f, 1f),
            if (r.gripPressed) 1f else clamp(r.gripValue, 0f, 1f),
        )
        val boostAmount = if (gripMax >= GRIP_ENGAGE_THRESHOLD) {
            clamp((gripMax - GRIP_ENGAGE_THRESHOLD) / (1f - GRIP_ENGAGE_THRESHOLD), 0f, 1f)
        } else {
            0f
        }

        return SwimInput(
            forward = forward,
            strafe = strafe,
            vertical = vertical,
            turnYaw = smoothTurnYaw,
            boost = boostAmount > 0.05f,
            snapTurnDeltaRad = snapDeltaRad,
            boostAmount = boostAmount,
        )
    }

    private fun resetButtonHoldsOnly() {
        xState.reset()
        yState.reset()
        l3State.reset()
        r3State.reset()
        prevA = false
        prevB = false
        prevLTrigFire = false
        prevRTrigFire = false
        lTrigHoldSec = 0f
        rTrigHoldSec = 0f
        snapArmed = true
        snapHeldDir = 0
        snapRepeatTimer = 0f
    }

    companion object {
        const val STICK_DEADZONE = 0.14f
        const val STICK_CURVE_EXP = 1.65f
        const val TRIGGER_DEADZONE = 0.08f
        const val TRIGGER_FIRE_THRESHOLD = 0.42f
        const val TRIGGER_RELEASE_THRESHOLD = 0.22f
        const val GRIP_ENGAGE_THRESHOLD = 0.40f
        const val LONG_PRESS_SEC = 0.45f
        const val TORCH_FOCUS_HOLD_SEC = 0.30f
        const val SNAP_ENTER_THRESHOLD = 0.58f
        const val SNAP_RELEASE_THRESHOLD = 0.28f
        const val SNAP_REPEAT_SEC = 0.38f
        const val SNAP_STEP_RAD = (PI / 6.0).toFloat() // 30 degrees
        const val BACK_DEDUP_SEC = 0.12f

        /** Radial 2D deadzone + smooth power curve eliminating cross-axis sticking. */
        fun radialDeadzoneCurve(
            rawX: Float,
            rawY: Float,
            deadzone: Float = STICK_DEADZONE,
            exponent: Float = STICK_CURVE_EXP,
        ): Pair<Float, Float> {
            val x = clamp(rawX, -1f, 1f)
            val y = clamp(rawY, -1f, 1f)
            val mag = sqrt(x * x + y * y)
            if (mag <= deadzone) return 0f to 0f
            val normMag = clamp((mag - deadzone) / (1f - deadzone), 0f, 1f)
            val curved = normMag.pow(exponent)
            val scale = curved / mag
            return (x * scale) to (y * scale)
        }

        fun axisDeadzoneCurve(
            raw: Float,
            deadzone: Float = STICK_DEADZONE,
            exponent: Float = STICK_CURVE_EXP,
        ): Float {
            val v = clamp(raw, -1f, 1f)
            val a = abs(v)
            if (a <= deadzone) return 0f
            val norm = clamp((a - deadzone) / (1f - deadzone), 0f, 1f)
            return sign(v) * norm.pow(exponent)
        }

        fun triggerDeadzone(raw: Float): Float {
            val v = clamp(raw, 0f, 1f)
            if (v <= TRIGGER_DEADZONE) return 0f
            return clamp((v - TRIGGER_DEADZONE) / (1f - TRIGGER_DEADZONE), 0f, 1f)
        }
    }
}
