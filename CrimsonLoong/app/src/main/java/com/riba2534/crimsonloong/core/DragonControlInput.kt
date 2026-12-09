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
 * Lock-free bridge between the 90-120Hz ControllerActionListener background thread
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

    @Synchronized
    fun onSnapshot(snapshot: DualControllerSnapshot) {
        val l = snapshot.left
        val r = snapshot.right
        var bits = 0

        if (r.primaryPressed && !prevA) bits = bits or ButtonLatchBits.A
        if (r.secondaryPressed && !prevB) bits = bits or ButtonLatchBits.B
        if (l.primaryPressed && !prevX) bits = bits or ButtonLatchBits.X
        if (l.secondaryPressed && !prevY) bits = bits or ButtonLatchBits.Y
        if (l.stickPressed && !prevLStick) bits = bits or ButtonLatchBits.L_STICK
        if (r.stickPressed && !prevRStick) bits = bits or ButtonLatchBits.R_STICK

        val lTrig = sanitizeUnit(l.triggerValue)
        val rTrig = sanitizeUnit(r.triggerValue)
        val lTrigNow = if (prevLTrigHigh) lTrig > 0.32f || l.triggerPressed else lTrig >= 0.68f || l.triggerPressed
        val rTrigNow = if (prevRTrigHigh) rTrig > 0.35f || r.triggerPressed else rTrig >= 0.72f || r.triggerPressed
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
        if (bits != 0) {
            latchedBits.getAndUpdate { cur -> cur or bits }
        }
    }

    fun latest(): DualControllerSnapshot? = latestRef.get()

    fun consumeLatchedBits(): Int = latchedBits.getAndSet(0)

    @Synchronized
    fun reset() {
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

    private fun sanitizeUnit(v: Float): Float = if (v.isFinite()) clamp(v, 0f, 1f) else 0f
}

/** Pre-allocated mutable output frame from [DragonInputProcessor] (zero per-frame heap churn). */
class ProcessedControllerFrame {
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

    @Synchronized
    fun reset() {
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
    private var snapArmed = true
    private var snapRepeatTimer = 0f

    private var roarCharging = false
    private var roarChargeValue = 0f
    private var roarHoldSec = 0f
    private var roarCooldown = 0f

    private var thunderArmed = true
    private var thunderCooldown = 0f

    private var pearlEngaged = false

    fun resetTransientState() {
        snapArmed = true
        snapRepeatTimer = 0f
        roarCharging = false
        roarChargeValue = 0f
        roarHoldSec = 0f
        roarCooldown = 0f
        thunderArmed = true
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
    ) {
        out.reset()
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f

        if (roarCooldown > 0f) roarCooldown = (roarCooldown - safeDt).coerceAtLeast(0f)
        if (thunderCooldown > 0f) thunderCooldown = (thunderCooldown - safeDt).coerceAtLeast(0f)

        // Always honor latched discrete button presses (even on brief packet boundary)
        if ((latchedBits and ButtonLatchBits.A) != 0) out.togglePlay = true
        if ((latchedBits and ButtonLatchBits.B) != 0) out.cycleViewpoint = true
        if ((latchedBits and ButtonLatchBits.X) != 0) out.nextChapter = true
        if ((latchedBits and ButtonLatchBits.Y) != 0) out.togglePanel = true
        if ((latchedBits and (ButtonLatchBits.L_STICK or ButtonLatchBits.R_STICK)) != 0) out.recenter = true

        // Controller sleep / disconnect guard: zero all continuous axes & reset hold states
        if (snapshot == null || (nowMs - snapshot.timestampMs) > DISCONNECT_TIMEOUT_MS) {
            out.timedOut = true
            snapArmed = true
            snapRepeatTimer = 0f
            roarCharging = false
            roarChargeValue = 0f
            roarHoldSec = 0f
            thunderArmed = true
            pearlEngaged = false
            return
        }

        val ySign = if (invertStickY) -1f else 1f
        val l = snapshot.left
        val r = snapshot.right

        // ---- 1) Left stick: 6DoF horizontal flight with radial deadzone + exponential curve ----
        val lRawX = sanitizeAxis(l.stickX)
        val lRawY = sanitizeAxis(l.stickY) * ySign
        val lMag = hypot(lRawX, lRawY)
        if (lMag > STICK_DEADZONE) {
            val curved = ((lMag - STICK_DEADZONE) / (1f - STICK_DEADZONE)).coerceIn(0f, 1f).pow(STICK_CURVE_EXP)
            out.moveStrafe = (lRawX / lMag) * curved
            out.moveForward = (lRawY / lMag) * curved
        }

        // ---- 2) Right stick: turn (X) & altitude (Y) with dominant-axis anti-crosstalk ----
        var rRawX = sanitizeAxis(r.stickX)
        var rRawY = sanitizeAxis(r.stickY) * ySign
        if (abs(rRawX) > AXIS_LOCK_PRIMARY && abs(rRawY) < AXIS_LOCK_SUPPRESS) rRawY = 0f
        if (abs(rRawY) > AXIS_LOCK_PRIMARY && abs(rRawX) < AXIS_LOCK_SUPPRESS) rRawX = 0f

        val rY = applyAxisCurve(rRawY)
        out.moveVertical = rY

        when (turnMode) {
            TurnMode.SNAP_30 -> {
                val ax = abs(rRawX)
                if (ax < SNAP_RELEASE) {
                    snapArmed = true
                    snapRepeatTimer = 0f
                } else if (ax >= SNAP_TRIGGER) {
                    val dir = if (rRawX > 0f) 1 else -1
                    if (snapArmed) {
                        snapArmed = false
                        snapRepeatTimer = SNAP_REPEAT_SEC
                        out.snapTurnDir = dir
                        out.snapTurnDeltaRad = dir * SNAP_STEP_RAD
                    } else {
                        snapRepeatTimer -= safeDt
                        if (snapRepeatTimer <= 0f) {
                            snapRepeatTimer = SNAP_REPEAT_SEC
                            out.snapTurnDir = dir
                            out.snapTurnDeltaRad = dir * SNAP_STEP_RAD
                        }
                    }
                }
            }
            TurnMode.SMOOTH -> {
                snapArmed = true
                snapRepeatTimer = 0f
                out.smoothTurnInput = applyAxisCurve(rRawX)
            }
        }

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
        val rTrig = if (r.triggerPressed) maxOf(sanitizeUnit(r.triggerValue), 0.90f) else sanitizeUnit(r.triggerValue)
        val rTrigLatched = (latchedBits and ButtonLatchBits.R_TRIGGER) != 0
        if (rightUiBlocked) {
            roarCharging = false
            roarChargeValue = 0f
            roarHoldSec = 0f
        } else if (roarCooldown <= 0f) {
            if (!roarCharging) {
                if (rTrig >= TRIGGER_CHARGE_START) {
                    roarCharging = true
                    roarHoldSec = safeDt
                    roarChargeValue = clamp((rTrig - TRIGGER_CHARGE_START) * 0.45f, 0f, 1f)
                    // Fast deep pull fires an immediate crisp roar
                    if (rTrig >= TRIGGER_QUICK_FIRE && rTrigLatched) {
                        fireRoar(power = 0.90f, out = out)
                    }
                } else if (rTrigLatched) {
                    // Ultra-quick pull completed between two rendered frames
                    fireRoar(power = 0.85f, out = out)
                }
            } else {
                roarHoldSec += safeDt
                roarChargeValue = clamp(
                    roarChargeValue + (safeDt / ROAR_CHARGE_TIME) * (0.45f + 0.55f * rTrig),
                    0f,
                    1f,
                )
                if (rTrig >= TRIGGER_QUICK_FIRE && roarHoldSec < ROAR_QUICK_WINDOW) {
                    fireRoar(power = 0.92f, out = out)
                } else if (roarChargeValue >= 1.0f) {
                    fireRoar(power = 1.32f, out = out)
                } else if (rTrig < TRIGGER_RELEASE_FIRE) {
                    val pwr = if (roarHoldSec >= ROAR_QUICK_WINDOW) {
                        lerp(0.82f, 1.30f, roarChargeValue)
                    } else {
                        0.85f
                    }
                    fireRoar(power = pwr, out = out)
                }
            }
        } else if (rTrig < TRIGGER_CHARGE_START) {
            roarCharging = false
            roarChargeValue = 0f
            roarHoldSec = 0f
        }
        out.roarChargeLevel = if (roarCharging) roarChargeValue else 0f

        // ---- 6) Left trigger: Heavenly Thunder / Frost-Fire Resonance (UI-ray isolated + Schmitt hysteresis) ----
        val lTrig = if (l.triggerPressed) maxOf(sanitizeUnit(l.triggerValue), 0.90f) else sanitizeUnit(l.triggerValue)
        val lTrigLatched = (latchedBits and ButtonLatchBits.L_TRIGGER) != 0
        if (leftUiBlocked) {
            if (lTrig < THUNDER_LOW) thunderArmed = true
        } else {
            if (!thunderArmed && lTrig < THUNDER_LOW) {
                thunderArmed = true
            }
            if (thunderCooldown <= 0f && ((thunderArmed && lTrig >= THUNDER_HIGH) || lTrigLatched)) {
                thunderArmed = false
                thunderCooldown = THUNDER_COOLDOWN_SEC
                out.thunderFired = true
            }
        }
    }

    private fun fireRoar(power: Float, out: ProcessedControllerFrame) {
        out.roarFiredPower = clamp(power, 0.75f, 1.35f)
        roarCharging = false
        roarChargeValue = 0f
        roarHoldSec = 0f
        roarCooldown = ROAR_COOLDOWN_SEC
    }

    private fun sanitizeAxis(v: Float): Float = if (v.isFinite()) clamp(v, -1f, 1f) else 0f
    private fun sanitizeUnit(v: Float): Float = if (v.isFinite()) clamp(v, 0f, 1f) else 0f

    companion object {
        const val STICK_DEADZONE = 0.14f
        const val STICK_CURVE_EXP = 1.35f
        const val AXIS_LOCK_PRIMARY = 0.48f
        const val AXIS_LOCK_SUPPRESS = 0.28f

        const val SNAP_TRIGGER = 0.62f
        const val SNAP_RELEASE = 0.30f
        const val SNAP_REPEAT_SEC = 0.38f
        val SNAP_STEP_RAD: Float = 30f * DEG2RAD

        const val TRIGGER_CHARGE_START = 0.18f
        const val TRIGGER_QUICK_FIRE = 0.80f
        const val TRIGGER_RELEASE_FIRE = 0.34f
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
