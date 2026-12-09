package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.sanitizeFinite

/**
 * Pure-Kotlin button & gesture state machine for OilPaint3D dual controllers:
 * - Consumes both live held levels AND fast rising edges latched on the SDK callback thread
 *   (zero dropped taps even when ECS renders slower than controller polling).
 * - Right A: Jump
 * - Left X: Cycle curated landmarks in current painting
 * - Right B: Short press (<0.55s) toggles First-Person <-> 5.3m Step-Back;
 *            Long press (>=0.55s) switches Aurora <-> Autumn wood (with 0.24s pre-cue!)
 * - Left Y: Toggle Studio Glass HUD
 * - L3 / R3 (Thumbstick Click): Reset position & heading
 * - Left Trigger double-tap (<=0.38s, when not hovering HUD): Softly dissolve mid-air brush strokes
 * - Cleanly resets held/pending gestures on pause, focus loss, or controller disconnect.
 */
class ButtonGestureStateMachine {
    private var prevA = false
    private var prevB = false
    private var prevX = false
    private var prevY = false
    private var prevL3 = false
    private var prevR3 = false
    private var prevLeftTriggerHigh = false

    private var bHolding = false
    private var bHoldSec = 0f
    private var bPreCueSent = false
    private var bLongFired = false

    private var leftTriggerTapWindow = 0f
    private var leftTriggerTapCount = 0

    data class Events(
        val jumpPressed: Boolean = false,
        val cycleLandmark: Boolean = false,
        val toggleStepBack: Boolean = false,
        val bLongPreCue: Boolean = false,
        val switchScene: Boolean = false,
        val togglePanel: Boolean = false,
        val resetPosition: Boolean = false,
        val dissolveStrokes: Boolean = false,
    )

    fun reset() {
        prevA = false
        prevB = false
        prevX = false
        prevY = false
        prevL3 = false
        prevR3 = false
        prevLeftTriggerHigh = false
        bHolding = false
        bHoldSec = 0f
        bPreCueSent = false
        bLongFired = false
        leftTriggerTapWindow = 0f
        leftTriggerTapCount = 0
    }

    fun update(
        dtRaw: Float,
        left: HandActionSnapshot,
        right: HandActionSnapshot,
        leftTriggerGuardedOnHud: Boolean,
    ): Events {
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)

        val jumpPressed = right.aEdge || (right.aPressed && !prevA)
        val cycleLandmark = left.xEdge || (left.xPressed && !prevX)
        val togglePanel = left.yEdge || (left.yPressed && !prevY)
        val resetPosition =
            left.stickClickEdge || right.stickClickEdge ||
                (left.stickPressed && !prevL3) || (right.stickPressed && !prevR3)

        // B button: short press -> toggle Step Back; long press (>= 0.55s) -> switch Aurora <-> Autumn
        var toggleStepBack = false
        var bLongPreCue = false
        var switchScene = false

        val bStartEdge = right.bEdge || (right.bPressed && !prevB)
        if (!bHolding && bStartEdge) {
            if (!right.bPressed && right.bReleasedEdge) {
                // Entire quick tap happened between two ECS frames -> crisp short press!
                toggleStepBack = true
            } else {
                bHolding = true
                bHoldSec = 0f
                bPreCueSent = false
                bLongFired = false
            }
        }
        if (bHolding) {
            if (right.bPressed) {
                bHoldSec += dt
                if (!bPreCueSent && bHoldSec >= B_LONG_PRECUE_SEC) {
                    bPreCueSent = true
                    bLongPreCue = true
                }
                if (!bLongFired && bHoldSec >= B_LONG_PRESS_SEC) {
                    bLongFired = true
                    switchScene = true
                }
            } else {
                // Released!
                if (!bLongFired) {
                    toggleStepBack = true
                }
                bHolding = false
                bHoldSec = 0f
                bPreCueSent = false
                bLongFired = false
            }
        }

        // Left trigger double-tap (when not aiming at HUD) -> dissolve painted strokes cleanly
        if (leftTriggerTapWindow > 0f) {
            leftTriggerTapWindow -= dt
            if (leftTriggerTapWindow <= 0f) {
                leftTriggerTapWindow = 0f
                leftTriggerTapCount = 0
            }
        }
        val leftTrigVal = clamp(sanitizeFinite(left.triggerValue), 0f, 1f)
        val leftTrigHigh = left.triggerPressed || leftTrigVal >= LEFT_TRIG_TAP_HIGH
        val leftTrigEdge = (left.triggerEdge || (leftTrigHigh && !prevLeftTriggerHigh)) && !leftTriggerGuardedOnHud
        var dissolveStrokes = false
        if (leftTrigEdge) {
            if (leftTriggerTapCount == 1 && leftTriggerTapWindow > 0f) {
                dissolveStrokes = true
                leftTriggerTapCount = 0
                leftTriggerTapWindow = 0f
            } else {
                leftTriggerTapCount = 1
                leftTriggerTapWindow = DOUBLE_TAP_WINDOW_SEC
            }
        }

        prevA = right.aPressed
        prevB = right.bPressed
        prevX = left.xPressed
        prevY = left.yPressed
        prevL3 = left.stickPressed
        prevR3 = right.stickPressed
        prevLeftTriggerHigh = leftTrigHigh

        return Events(
            jumpPressed = jumpPressed,
            cycleLandmark = cycleLandmark,
            toggleStepBack = toggleStepBack,
            bLongPreCue = bLongPreCue,
            switchScene = switchScene,
            togglePanel = togglePanel,
            resetPosition = resetPosition,
            dissolveStrokes = dissolveStrokes,
        )
    }

    companion object {
        const val B_LONG_PRECUE_SEC = 0.24f
        const val B_LONG_PRESS_SEC = 0.55f
        const val DOUBLE_TAP_WINDOW_SEC = 0.38f
        private const val LEFT_TRIG_TAP_HIGH = 0.55f
    }
}
