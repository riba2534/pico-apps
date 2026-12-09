package com.riba2534.abyssalgarden.garden

import kotlin.math.abs

/**
 * Validated linear-motor haptic pulse matching PICO Spatial SDK 6.3.4 bounds:
 * level in 0..255, frequencyHz in 40..500, durationMs in 0..1000.
 */
data class HapticPulse(
    val side: ControllerSide,
    val level: Int,
    val frequencyHz: Int,
    val durationMs: Int,
) {
    fun clamped(): HapticPulse = HapticPulse(
        side = side,
        level = level.coerceIn(MIN_LEVEL, MAX_LEVEL),
        frequencyHz = frequencyHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ),
        durationMs = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS),
    )

    companion object {
        const val MIN_LEVEL = 0
        const val MAX_LEVEL = 255
        const val MIN_FREQ_HZ = 40
        const val MAX_FREQ_HZ = 500
        const val MIN_DURATION_MS = 0
        const val MAX_DURATION_MS = 1000
    }
}

/**
 * Pure-Kotlin tactile choreography scheduler producing refined deep-sea vibration envelopes
 * (two-stage sonar droplet, delayed bio-echo tap, sprint surge & current rhythm, buoyancy ticks,
 * 30° snap detent, reef collision cushion) while enforcing per-hand anti-saturation cooldowns.
 */
class HapticChoreographer {
    private var leftCooldownSec = 0f
    private var rightCooldownSec = 0f
    private var bumpCooldownSec = 0f
    private var sprintPulseTimer = 0f
    private var buoyancyPulseTimer = 0f
    private var wasBoosting = false

    // Delayed second stage of two-stage sonar pulse (zero allocation)
    private var pendingAfterRippleSide: ControllerSide? = null
    private var pendingAfterRippleDelaySec = 0f

    private val queue = ArrayList<HapticPulse>(8)

    fun reset() {
        leftCooldownSec = 0f
        rightCooldownSec = 0f
        bumpCooldownSec = 0f
        sprintPulseTimer = 0f
        buoyancyPulseTimer = 0f
        wasBoosting = false
        pendingAfterRippleSide = null
        pendingAfterRippleDelaySec = 0f
        queue.clear()
    }

    fun triggerSonarLaunch(side: ControllerSide) {
        enqueue(HapticPulse(side, 118, 140, 42), bypassCooldown = true)
        pendingAfterRippleSide = side
        pendingAfterRippleDelaySec = SONAR_AFTER_RIPPLE_DELAY_SEC
    }

    fun triggerSonarEcho(side: ControllerSide) {
        enqueue(HapticPulse(side, 48, 220, 20))
    }

    fun triggerSnapTurn() {
        enqueue(HapticPulse(ControllerSide.RIGHT, 52, 165, 16), bypassCooldown = true)
    }

    fun triggerTransition() {
        enqueue(HapticPulse(ControllerSide.LEFT, 85, 130, 40), bypassCooldown = true)
        enqueue(HapticPulse(ControllerSide.RIGHT, 85, 130, 40), bypassCooldown = true)
    }

    fun triggerUiConfirm(side: ControllerSide = ControllerSide.RIGHT) {
        enqueue(HapticPulse(side, 64, 180, 18))
    }

    fun triggerReefBump(strength01: Float) {
        if (bumpCooldownSec > 0f || strength01 < 0.08f) return
        val s = clamp(strength01, 0f, 1f)
        val level = (52f + 44f * s).toInt()
        enqueue(HapticPulse(ControllerSide.LEFT, level, 65, 42), bypassCooldown = true)
        enqueue(HapticPulse(ControllerSide.RIGHT, level, 65, 42), bypassCooldown = true)
        bumpCooldownSec = BUMP_COOLDOWN_SEC
    }

    fun step(
        dtSec: Float,
        speedMps: Float,
        verticalVelMps: Float,
        boostAmount: Float,
        leftGripping: Boolean,
        rightGripping: Boolean,
        outPulses: MutableList<HapticPulse>,
    ) {
        val dt = clamp(dtSec, 0.001f, 0.08f)
        outPulses.clear()

        if (leftCooldownSec > 0f) leftCooldownSec = (leftCooldownSec - dt).coerceAtLeast(0f)
        if (rightCooldownSec > 0f) rightCooldownSec = (rightCooldownSec - dt).coerceAtLeast(0f)
        if (bumpCooldownSec > 0f) bumpCooldownSec = (bumpCooldownSec - dt).coerceAtLeast(0f)

        // Two-stage sonar after-ripple
        val afterSide = pendingAfterRippleSide
        if (afterSide != null) {
            pendingAfterRippleDelaySec -= dt
            if (pendingAfterRippleDelaySec <= 0f) {
                pendingAfterRippleSide = null
                enqueue(HapticPulse(afterSide, 56, 240, 28))
            }
        }

        // Sprint launch surge + gentle continuous underwater current pulse
        val boosting = boostAmount > 0.12f
        val speed01 = clamp(speedMps / SwimPhysics.BOOST_SPEED, 0f, 1f)
        if (boosting && !wasBoosting) {
            val useLeft = leftGripping || !rightGripping
            val useRight = rightGripping || !leftGripping
            if (useLeft) enqueue(HapticPulse(ControllerSide.LEFT, 102, 95, 52), bypassCooldown = true)
            if (useRight) enqueue(HapticPulse(ControllerSide.RIGHT, 102, 95, 52), bypassCooldown = true)
            sprintPulseTimer = 0f
        } else if (boosting && speedMps > 4.5f) {
            sprintPulseTimer += dt
            if (sprintPulseTimer >= SPRINT_PULSE_INTERVAL_SEC) {
                sprintPulseTimer -= SPRINT_PULSE_INTERVAL_SEC
                val lvl = (30f + 24f * speed01 * boostAmount).toInt()
                if (leftGripping) enqueue(HapticPulse(ControllerSide.LEFT, lvl, 75, 36))
                if (rightGripping) enqueue(HapticPulse(ControllerSide.RIGHT, lvl, 75, 36))
                if (!leftGripping && !rightGripping) {
                    enqueue(HapticPulse(ControllerSide.RIGHT, lvl, 75, 36))
                }
            }
        } else {
            sprintPulseTimer = 0f
        }
        wasBoosting = boosting

        // Gentle buoyancy bubbles feel while ascending or descending noticeably
        if (!boosting && abs(verticalVelMps) > 1.8f) {
            buoyancyPulseTimer += dt
            if (buoyancyPulseTimer >= BUOYANCY_PULSE_INTERVAL_SEC) {
                buoyancyPulseTimer -= BUOYANCY_PULSE_INTERVAL_SEC
                if (verticalVelMps > 0f) {
                    enqueue(HapticPulse(ControllerSide.RIGHT, 30, 190, 22))
                } else {
                    enqueue(HapticPulse(ControllerSide.LEFT, 36, 85, 26))
                }
            }
        } else {
            buoyancyPulseTimer = 0f
        }

        if (queue.isNotEmpty()) {
            for (i in queue.indices) {
                outPulses.add(queue[i])
            }
            queue.clear()
        }
    }

    private fun enqueue(pulse: HapticPulse, bypassCooldown: Boolean = false) {
        val safe = pulse.clamped()
        if (safe.level <= 0 || safe.durationMs <= 0) return
        val cd = if (safe.side == ControllerSide.LEFT) leftCooldownSec else rightCooldownSec
        if (!bypassCooldown && cd > 0f) return
        queue.add(safe)
        if (safe.side == ControllerSide.LEFT) {
            leftCooldownSec = MIN_HAND_COOLDOWN_SEC
        } else {
            rightCooldownSec = MIN_HAND_COOLDOWN_SEC
        }
    }

    companion object {
        const val MIN_HAND_COOLDOWN_SEC = 0.055f
        const val SONAR_AFTER_RIPPLE_DELAY_SEC = 0.065f
        const val SPRINT_PULSE_INTERVAL_SEC = 0.18f
        const val BUOYANCY_PULSE_INTERVAL_SEC = 0.24f
        const val BUMP_COOLDOWN_SEC = 0.35f
    }
}
