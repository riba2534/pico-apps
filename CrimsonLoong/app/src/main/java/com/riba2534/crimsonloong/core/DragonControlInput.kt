package com.riba2534.crimsonloong.core

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/** Comfort turning mode for the right thumbstick horizontal axis. */
enum class TurnMode(
    val id: String,
    val label: String,
) {
    SNAP_30("snap", "分段30°"),
    SMOOTH("smooth", "平滑转向");

    fun toggle(): TurnMode = if (this == SNAP_30) SMOOTH else SNAP_30
}

/** Mechanical switches can close before a full analog pull. Respect any nonzero analog
 * reading, including a resting finger. A pure digital controller reports zero throughout. */
private fun ControllerHandSnapshot.pull(): Float = when {
    !triggerValue.isFinite() -> 0f
    triggerValue == 0f && triggerPressed -> 1f
    else -> clamp(triggerValue)
}

/** Pure Kotlin per-hand controller snapshot (no Spatial SDK dependencies). */
data class ControllerHandSnapshot(
    val stickX: Float = 0f,
    val stickY: Float = 0f,
    val triggerValue: Float = 0f,
    val triggerPressed: Boolean = false,
    val gripValue: Float = 0f,
    val gripPressed: Boolean = false,
    val primaryPressed: Boolean = false,   // Right: A, Left: X
    val secondaryPressed: Boolean = false, // Right: B, Left: Y
    val stickPressed: Boolean = false,
)

data class DualControllerSnapshot(
    val left: ControllerHandSnapshot = ControllerHandSnapshot(),
    val right: ControllerHandSnapshot = ControllerHandSnapshot(),
    val timestampMs: Long = 0L,
)

/** Bitmask constants for lock-free high-frequency button edge latching. */
object ButtonLatchBits {
    const val A = 1 shl 0
    const val B = 1 shl 1
    const val X = 1 shl 2
    const val Y = 1 shl 3
    const val L_STICK = 1 shl 4
    const val R_STICK = 1 shl 5
    const val L_TRIGGER = 1 shl 6
    const val R_TRIGGER = 1 shl 7
}

/**
 * Synchronized bridge between the 90-120Hz ControllerActionListener background thread
 * and the 30-90Hz ECS render loop so rapid button clicks or quick trigger pulls
 * between rendered frames are NEVER lost.
 */
class ControllerEdgeLatch {
    private val latestRef = AtomicReference<DualControllerSnapshot?>(null)
    private val latchedBits = AtomicInteger(0)

    @Volatile private var prevA = false
    @Volatile private var prevB = false
    @Volatile private var prevX = false
    @Volatile private var prevY = false
    @Volatile private var prevLStick = false
    @Volatile private var prevRStick = false
    @Volatile private var prevLTrigHigh = false
    @Volatile private var prevRTrigHigh = false
    private var needBaseline = false
    private var gapPending = false
    private var newSample = false

    @Synchronized
    fun onSnapshot(snapshot: DualControllerSnapshot) {
        val last = latestRef.get()
        val gap = last != null && snapshot.timestampMs - last.timestampMs !in 0..DragonInputProcessor.DISCONNECT_TIMEOUT_MS
        val l = snapshot.left
        val r = snapshot.right
        var bits = 0

        if (r.primaryPressed && !prevA) bits = bits or ButtonLatchBits.A
        if (r.secondaryPressed && !prevB) bits = bits or ButtonLatchBits.B
        if (l.primaryPressed && !prevX) bits = bits or ButtonLatchBits.X
        if (l.secondaryPressed && !prevY) bits = bits or ButtonLatchBits.Y
        if (l.stickPressed && !prevLStick) bits = bits or ButtonLatchBits.L_STICK
        if (r.stickPressed && !prevRStick) bits = bits or ButtonLatchBits.R_STICK

        val lTrig = l.pull()
        val rTrig = r.pull()
        val lTrigNow = if (prevLTrigHigh) lTrig > 0.32f else lTrig >= 0.68f
        val rTrigNow = if (prevRTrigHigh) rTrig > 0.35f else rTrig >= 0.72f
        if (lTrigNow && !prevLTrigHigh) bits = bits or ButtonLatchBits.L_TRIGGER
        if (rTrigNow && !prevRTrigHigh) bits = bits or ButtonLatchBits.R_TRIGGER

        prevA = r.primaryPressed
        prevB = r.secondaryPressed
        prevX = l.primaryPressed
        prevY = l.secondaryPressed
        prevLStick = l.stickPressed
        prevRStick = r.stickPressed
        prevLTrigHigh = lTrigNow
        prevRTrigHigh = rTrigNow

        latestRef.set(snapshot)
        newSample = true
        // A fresh callback may arrive before the next scene tick observes the timeout.
        if (gap) gapPending = true
        if (needBaseline || gap) {
            // The first sample after a break establishes levels. A held key is not a fresh press.
            needBaseline = false
            latchedBits.set(0)
        } else if (bits != 0) {
            latchedBits.getAndUpdate { cur -> cur or bits }
        }
    }

    /** Pair the edge set with the exact same (or later, released) grip and trigger sample. */
    @Synchronized
    fun consumeInto(frame: ProcessedControllerFrame, suppressActions: Boolean = false): DualControllerSnapshot? {
        frame.buttons = consumeLatchedBits()
        frame.newSample = newSample
        newSample = false
        frame.callbackGap = gapPending
        gapPending = false
        if (suppressActions) {
            // Retain the right stick sample for turning while waiting for the other hand.
            frame.buttons = 0
            needBaseline = true
        }
        return latest()
    }

    fun latest(): DualControllerSnapshot? = latestRef.get()

    fun consumeLatchedBits(): Int = latchedBits.getAndSet(0)

    /** A panel action supersedes pending edges, but does not release any physical button. */
    @Synchronized
    fun discardPending() {
        latchedBits.set(0)
    }

    /** Only for an interruption in the physical input stream. */
    @Synchronized
    fun reset() {
        needBaseline = true
        newSample = false
        gapPending = false
        latestRef.set(null)
        latchedBits.set(0)
        prevA = false
        prevB = false
        prevX = false
        prevY = false
        prevLStick = false
        prevRStick = false
        prevLTrigHigh = false
        prevRTrigHigh = false
    }

}

/** Input ownership across scene updates and playback transitions. */
internal class PlaybackControls(private val nowMs: () -> Long) {
    val edges = ControllerEdgeLatch()
    val processor = DragonInputProcessor()
    val frame = ProcessedControllerFrame()
    private var turnOnly = false
    private var leftSampleValid = false
    private var rightSampleValid = false

    fun resetEffects() {
        // A callback may already have recorded the next press since consumeInto().
        processor.resetTransientState(requireRelease = true)
        frame.reset()
    }

    fun read(
        dt: Float, leftUiBlocked: Boolean, rightUiBlocked: Boolean, trackingLost: Boolean,
        rightTurnTracked: Boolean = !trackingLost, leftTracked: Boolean = !trackingLost,
    ) {
        val snapshot = edges.consumeInto(frame, suppressActions = trackingLost)
        val gap = frame.callbackGap
        if (gap || trackingLost && !turnOnly) processor.resetTransientState(requireRelease = true)
        // Pose and action callbacks have independent clocks. A sample can lose validity
        // between scene updates, but only another callback can restore it.
        turnOnly = trackingLost || turnOnly && !frame.newSample
        leftSampleValid = leftTracked && (frame.newSample || leftSampleValid)
        rightSampleValid = rightTurnTracked && (frame.newSample || rightSampleValid)
        // Read the clock after the callback snapshot so a concurrent press cannot look future-dated.
        processor.process(snapshot, frame.buttons, nowMs(), dt, leftUiBlocked, rightUiBlocked, frame,
            rightTurnTracked = rightSampleValid, turnOnly = turnOnly, leftTracked = leftSampleValid)
        // Let this sample establish neutral and retain fresh clicks, but pause scoring for the break.
        if (gap) frame.timedOut = true
    }
}

/** Pre-allocated mutable output frame from [DragonInputProcessor] (zero per-frame heap churn). */
class ProcessedControllerFrame {
    internal var buttons = 0
    internal var callbackGap = false
    internal var newSample = false
    var moveStrafe: Float = 0f
    var moveForward: Float = 0f
    var moveVertical: Float = 0f
    var boostFactor: Float = 0f
    var smoothTurnInput: Float = 0f
    var snapTurnDeltaRad: Float = 0f
    var snapTurnDir: Int = 0

    var togglePlay: Boolean = false
    var cycleViewpoint: Boolean = false
    var nextChapter: Boolean = false
    var togglePanel: Boolean = false
    var recenter: Boolean = false

    var roarChargeLevel: Float = 0f
    var roarFiredPower: Float = 0f
    var thunderFired: Boolean = false
    var pearlHeld: Boolean = false
    var pearlGripValue: Float = 0f
    var timedOut: Boolean = false

    fun reset() {
        buttons = 0
        callbackGap = false
        newSample = false
        moveStrafe = 0f
        moveForward = 0f
        moveVertical = 0f
        boostFactor = 0f
        smoothTurnInput = 0f
        snapTurnDeltaRad = 0f
        snapTurnDir = 0
        togglePlay = false
        cycleViewpoint = false
        nextChapter = false
        togglePanel = false
        recenter = false
        roarChargeLevel = 0f
        roarFiredPower = 0f
        thunderFired = false
        pearlHeld = false
        pearlGripValue = 0f
        timedOut = false
    }
}

/**
 * Pure Kotlin dual-controller input processor implementing:
 * - Radial deadzone + exponential feel curve for precision flight & dragon scale inspection
 * - Right-stick dominant-axis anti-crosstalk (turning never causes accidental bobbing)
 * - Comfort 30-degree Snap Turn (with hysteresis re-arm & repeat) or Smooth Turn toggle
 * - Dual-layer UI-blocked trigger isolation + analog roar charge/quick-fire state machine
 * - Left-trigger heavenly thunder with Schmitt hysteresis & cooldown
 * - Left-grip wind-boost + Right-grip Dragon Pearl engagement with hysteresis
 * - Stale-snapshot disconnect timeout zeroing (prevents runaway drift on controller sleep)
 */
class DragonInputProcessor(
    var turnMode: TurnMode = TurnMode.SNAP_30,
    var invertStickY: Boolean = false,
) {
    private var snapRepeatTimer = 0f
    private var needsTurnCenter = false

    private var roarArmed = true
    private var roarCharging = false
    private var roarChargeValue = 0f
    private var roarHoldSec = 0f
    private var roarCooldown = 0f

    private var thunderArmed = true
    private var thunderCooldown = 0f

    private var pearlEngaged = false

    fun resetTransientState(requireRelease: Boolean = false) {
        roarArmed = !requireRelease
        needsTurnCenter = requireRelease
        snapRepeatTimer = 0f
        roarCharging = false
        roarChargeValue = 0f
        roarHoldSec = 0f
        roarCooldown = 0f
        thunderArmed = !requireRelease
        thunderCooldown = 0f
        pearlEngaged = false
    }

    fun process(
        snapshot: DualControllerSnapshot?,
        latchedBits: Int,
        nowMs: Long,
        dt: Float,
        leftUiBlocked: Boolean,
        rightUiBlocked: Boolean,
        out: ProcessedControllerFrame,
        rightTurnTracked: Boolean = true,
        turnOnly: Boolean = false,
        leftTracked: Boolean = true,
    ) {
        out.reset()
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f

        if (roarCooldown > 0f) roarCooldown = (roarCooldown - safeDt).coerceAtLeast(0f)
        if (thunderCooldown > 0f) thunderCooldown = (thunderCooldown - safeDt).coerceAtLeast(0f)

        // Discard stale edges with the sample. A held trigger must return to neutral after reconnect.
        if (snapshot == null || nowMs - snapshot.timestampMs !in 0..DISCONNECT_TIMEOUT_MS) {
            resetTransientState(requireRelease = true)
            out.timedOut = true
            return
        }
        val r = if (rightTurnTracked) snapshot.right else IDLE_HAND
        processTurn(r, rightTurnTracked, safeDt, out)
        if (turnOnly) {
            out.timedOut = true
            return
        }

        out.togglePlay = latchedBits and ButtonLatchBits.A != 0
        out.cycleViewpoint = latchedBits and ButtonLatchBits.B != 0
        out.nextChapter = latchedBits and ButtonLatchBits.X != 0
        out.togglePanel = latchedBits and ButtonLatchBits.Y != 0
        out.recenter = latchedBits and (ButtonLatchBits.L_STICK or ButtonLatchBits.R_STICK) != 0

        val ySign = if (invertStickY) -1f else 1f
        val l = if (leftTracked) snapshot.left else IDLE_HAND

        // ---- 1) Left stick: 6DoF horizontal flight with radial deadzone + exponential curve ----
        val lRawX = sanitizeAxis(l.stickX)
        val lRawY = sanitizeAxis(l.stickY) * ySign
        val lMag = hypot(lRawX, lRawY)
        if (lMag > STICK_DEADZONE) {
            val curved = ((lMag - STICK_DEADZONE) / (1f - STICK_DEADZONE)).coerceIn(0f, 1f).pow(STICK_CURVE_EXP)
            out.moveStrafe = (lRawX / lMag) * curved
            out.moveForward = (lRawY / lMag) * curved
        }

        // ---- 2) Right stick altitude, isolated from horizontal turns ----
        val vertical = sanitizeAxis(r.stickY) * ySign
        if (abs(sanitizeAxis(r.stickX)) <= AXIS_LOCK_PRIMARY || abs(vertical) >= AXIS_LOCK_SUPPRESS)
            out.moveVertical = applyAxisCurve(vertical)

        // ---- 3) Left grip: smooth wind-flight boost ----
        val lGrip = if (l.gripPressed) maxOf(sanitizeUnit(l.gripValue), 0.85f) else sanitizeUnit(l.gripValue)
        out.boostFactor = sm(0.18f, 0.85f, lGrip)

        // ---- 4) Right grip: Dragon Pearl 6DoF engagement (with hysteresis) ----
        val rGrip = if (r.gripPressed) maxOf(sanitizeUnit(r.gripValue), 0.85f) else sanitizeUnit(r.gripValue)
        pearlEngaged = if (pearlEngaged) {
            rGrip >= GRIP_RELEASE || r.gripPressed
        } else {
            rGrip >= GRIP_ENGAGE || r.gripPressed
        }
        out.pearlHeld = pearlEngaged
        out.pearlGripValue = if (pearlEngaged) rGrip else 0f

        // ---- 5) Right trigger: Analog Dragon Roar (UI-ray isolated, supports quick-pull & full-charge) ----
        val rTrig = r.pull()
        val rTrigLatched = (latchedBits and ButtonLatchBits.R_TRIGGER) != 0
        // An unavailable hand cannot release a charged spell or re-arm a held trigger.
        val released = rightTurnTracked && rTrig <= TRIGGER_RELEASE_FIRE
        // A release ends the previous pull. With the pearl a new pull may charge
        // immediately, but neither a release nor an automatic shot can fire in cooldown.
        val cooldownBlocks = roarCooldown > 0f && (!pearlEngaged || released)
        if (!rightTurnTracked || rightUiBlocked || cooldownBlocks || !roarArmed) {
            roarCharging = false
            roarChargeValue = 0f
            roarHoldSec = 0f
            roarArmed = released
        } else if (roarCharging && released) {
            val power = if (roarHoldSec < ROAR_QUICK_WINDOW) 0.85f else lerp(0.82f, 1.30f, roarChargeValue)
            fireRoar(power, out)
        } else if (rTrigLatched && released) {
            // Entire deep pull completed between render frames.
            fireRoar(0.85f, out)
        } else if (rTrig >= TRIGGER_CHARGE_START || roarCharging || rTrigLatched) {
            roarCharging = true
            roarHoldSec += safeDt
            if (rTrig >= TRIGGER_CHARGE_START) {
                roarChargeValue = clamp(roarChargeValue + safeDt / ROAR_CHARGE_TIME * (0.45f + 0.55f * rTrig))
            }
            // With a pearl, even a fast deep pull can be held to charge.
            if (!pearlEngaged && rTrig >= TRIGGER_QUICK_FIRE && roarHoldSec < ROAR_QUICK_WINDOW) {
                fireRoar(0.90f, out)
            } else if (!pearlEngaged && roarChargeValue >= 1f) {
                fireRoar(1.32f, out)
            }
        }
        if (released) roarArmed = true
        out.roarChargeLevel = if (roarCharging) roarChargeValue else 0f

        // ---- 6) Left trigger: Heavenly Thunder / Frost-Fire Resonance (UI-ray isolated + Schmitt hysteresis) ----
        val lTrig = l.pull()
        val lTrigLatched = (latchedBits and ButtonLatchBits.L_TRIGGER) != 0
        if (leftTracked && thunderArmed && !leftUiBlocked && thunderCooldown <= 0f && (lTrig >= THUNDER_HIGH || lTrigLatched)) {
            thunderCooldown = THUNDER_COOLDOWN_SEC
            out.thunderFired = true
        }
        if (lTrig >= THUNDER_HIGH || lTrigLatched || leftUiBlocked) thunderArmed = false
        if (lTrig < THUNDER_LOW) thunderArmed = leftTracked
    }

    private fun processTurn(r: ControllerHandSnapshot, tracked: Boolean, dt: Float, out: ProcessedControllerFrame) {
        // Only a real, tracked horizontal sample can release a held turn after an interruption.
        if (!tracked || !r.stickX.isFinite()) {
            needsTurnCenter = true
            return
        }
        val x = sanitizeAxis(r.stickX)
        if (needsTurnCenter) {
            if (abs(x) >= SNAP_RELEASE || turnMode == TurnMode.SMOOTH && abs(x) > STICK_DEADZONE) return
            needsTurnCenter = false
            snapRepeatTimer = 0f
        }
        if (turnMode == TurnMode.SMOOTH) {
            snapRepeatTimer = 0f
            if (abs(sanitizeAxis(r.stickY)) <= AXIS_LOCK_PRIMARY || abs(x) >= AXIS_LOCK_SUPPRESS)
                out.smoothTurnInput = applyAxisCurve(x)
        } else if (abs(x) < SNAP_RELEASE) {
            snapRepeatTimer = 0f
        } else if (abs(x) >= SNAP_TRIGGER) {
            snapRepeatTimer -= dt
            if (snapRepeatTimer <= 0f) {
                snapRepeatTimer = SNAP_REPEAT_SEC
                out.snapTurnDir = if (x > 0f) 1 else -1
                out.snapTurnDeltaRad = out.snapTurnDir * SNAP_STEP_RAD
            }
        }
    }

    private fun fireRoar(power: Float, out: ProcessedControllerFrame) {
        roarArmed = false
        out.roarFiredPower = clamp(power, 0.75f, 1.35f)
        roarCharging = false
        roarChargeValue = 0f
        roarHoldSec = 0f
        roarCooldown = ROAR_COOLDOWN_SEC
    }

    private fun sanitizeAxis(v: Float): Float = if (v.isFinite()) clamp(v, -1f, 1f) else 0f
    private fun sanitizeUnit(v: Float): Float = if (v.isFinite()) clamp(v, 0f, 1f) else 0f

    companion object {
        private val IDLE_HAND = ControllerHandSnapshot()
        const val STICK_DEADZONE = 0.14f
        const val STICK_CURVE_EXP = 1.35f
        const val AXIS_LOCK_PRIMARY = 0.48f
        const val AXIS_LOCK_SUPPRESS = 0.28f

        const val SNAP_TRIGGER = 0.62f
        const val SNAP_RELEASE = 0.30f
        const val SNAP_REPEAT_SEC = 0.38f
        val SNAP_STEP_RAD: Float = 30f * DEG2RAD

        const val TRIGGER_CHARGE_START = 0.42f
        const val TRIGGER_QUICK_FIRE = 0.80f
        const val TRIGGER_RELEASE_FIRE = 0.18f
        const val ROAR_CHARGE_TIME = 0.85f
        const val ROAR_QUICK_WINDOW = 0.22f
        const val ROAR_COOLDOWN_SEC = 1.15f

        const val THUNDER_HIGH = 0.68f
        const val THUNDER_LOW = 0.32f
        const val THUNDER_COOLDOWN_SEC = 1.65f

        const val GRIP_ENGAGE = 0.45f
        const val GRIP_RELEASE = 0.25f

        const val DISCONNECT_TIMEOUT_MS = 400L

        fun applyAxisCurve(raw: Float): Float {
            if (!raw.isFinite()) return 0f
            val a = abs(raw)
            if (a <= STICK_DEADZONE) return 0f
            val norm = ((a - STICK_DEADZONE) / (1f - STICK_DEADZONE)).coerceIn(0f, 1f)
            return Math.signum(raw) * norm.pow(STICK_CURVE_EXP)
        }
    }
}
