package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.Vec2
import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.sanitizeFinite
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure-Kotlin thumbstick signal conditioning & comfort turn processor:
 * - True radial deadzone (0.14) with unit-circle clamping & NaN safety
 * - Calligraphic expo response curve for smooth fine control inside the cabin
 * - Right-stick dominant-axis hysteresis (eliminates 45-degree turn/zoom flicker)
 * - Default anti-sickness 30-degree Snap Turn (Schmitt trigger + comfortable hold-repeat)
 *   or optional Smooth Turn toggled in HUD.
 */
class StickAndTurnProcessor {
    private enum class RightAxisLock { NONE, TURN, ZOOM }

    private var rightLock: RightAxisLock = RightAxisLock.NONE
    private var snapArmed: Boolean = true
    private var snapHoldTimer: Float = 0f
    private var snapHoldDir: Int = 0

    data class Output(
        val moveX: Float = 0f,
        val moveY: Float = 0f,
        val smoothTurnX: Float = 0f,
        val snapTurnRad: Float = 0f,
        val stepBackDelta: Float = 0f,
        val snapFired: Boolean = false,
    )

    fun reset() {
        rightLock = RightAxisLock.NONE
        snapArmed = true
        snapHoldTimer = 0f
        snapHoldDir = 0
    }

    fun process(
        dtRaw: Float,
        leftX: Float,
        leftY: Float,
        rightX: Float,
        rightY: Float,
        turnMode: TurnMode,
    ): Output {
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)
        val left = shapeRadialStick(leftX, leftY, DEADZONE)
        val right = shapeRadialStick(rightX, rightY, DEADZONE)

        val ax = abs(right.x)
        val ay = abs(right.y)

        // Release axis lock when stick returns close to center
        if (hypot(right.x, right.y) < AXIS_RELEASE) {
            rightLock = RightAxisLock.NONE
        } else if (rightLock == RightAxisLock.NONE) {
            rightLock = when {
                ax >= ay * AXIS_RATIO -> RightAxisLock.TURN
                ay > ax * AXIS_RATIO -> RightAxisLock.ZOOM
                else -> if (ax >= ay) RightAxisLock.TURN else RightAxisLock.ZOOM
            }
        } else if (rightLock == RightAxisLock.TURN && ay > ax * AXIS_SWITCH_RATIO && ay > 0.35f) {
            rightLock = RightAxisLock.ZOOM
        } else if (rightLock == RightAxisLock.ZOOM && ax > ay * AXIS_SWITCH_RATIO && ax > 0.35f) {
            rightLock = RightAxisLock.TURN
        }

        val effTurnX = if (rightLock == RightAxisLock.TURN) right.x else 0f
        val effZoomY = if (rightLock == RightAxisLock.ZOOM) right.y else 0f

        var smoothTurnX = 0f
        var snapTurnRad = 0f
        var snapFired = false

        when (turnMode) {
            TurnMode.SMOOTH -> {
                snapArmed = true
                snapHoldDir = 0
                snapHoldTimer = 0f
                smoothTurnX = effTurnX
            }
            TurnMode.SNAP_30 -> {
                // Evaluate Schmitt trigger on raw conditioned horizontal axis so snap feels crisp & predictable
                val rawRx = clamp(sanitizeFinite(rightX), -1f, 1f)
                val gatedRx = if (rightLock == RightAxisLock.TURN) rawRx else 0f
                val absRx = abs(gatedRx)
                if (absRx <= SNAP_RELEASE) {
                    snapArmed = true
                    snapHoldDir = 0
                    snapHoldTimer = 0f
                } else if (absRx >= SNAP_ENGAGE) {
                    val dir = if (gatedRx > 0f) -1 else 1 // +X right stick -> clockwise (-yaw)
                    if (snapArmed || dir != snapHoldDir) {
                        snapTurnRad = dir * SNAP_ANGLE_RAD
                        snapFired = true
                        snapArmed = false
                        snapHoldDir = dir
                        snapHoldTimer = SNAP_INITIAL_REPEAT_SEC
                    } else {
                        snapHoldTimer -= dt
                        if (snapHoldTimer <= 0f) {
                            snapTurnRad = dir * SNAP_ANGLE_RAD
                            snapFired = true
                            snapHoldTimer = SNAP_REPEAT_SEC
                        }
                    }
                }
            }
        }

        return Output(
            moveX = left.x,
            moveY = left.y,
            smoothTurnX = smoothTurnX,
            snapTurnRad = snapTurnRad,
            stepBackDelta = effZoomY,
            snapFired = snapFired,
        )
    }

    companion object {
        const val DEADZONE = 0.14f
        const val SNAP_ANGLE_RAD = (PI / 6.0).toFloat() // 30 degrees
        const val SNAP_ENGAGE = 0.60f
        const val SNAP_RELEASE = 0.30f
        const val SNAP_INITIAL_REPEAT_SEC = 0.42f
        const val SNAP_REPEAT_SEC = 0.32f
        private const val AXIS_RELEASE = 0.12f
        private const val AXIS_RATIO = 1.15f
        private const val AXIS_SWITCH_RATIO = 1.85f

        /**
         * Radial deadzone with unit-circle clamp and smooth calligraphic cubic-blend response curve:
         * `outMag = r * (0.42 + 0.58 * r^2)` preserves gentle micro-steps while reaching 1.0 cleanly.
         */
        fun shapeRadialStick(rawX: Float, rawY: Float, dz: Float = DEADZONE): Vec2 {
            val sx = sanitizeFinite(rawX)
            val sy = sanitizeFinite(rawY)
            val rawMag = hypot(sx, sy)
            if (!rawMag.isFinite() || rawMag <= dz) return Vec2(0f, 0f)
            val clamped = minOf(1f, rawMag)
            val rescaled = ((clamped - dz) / (1f - dz)).coerceIn(0f, 1f)
            val curved = rescaled * (0.42f + 0.58f * rescaled * rescaled)
            val scale = curved / rawMag
            return Vec2(sx * scale, sy * scale)
        }
    }
}
