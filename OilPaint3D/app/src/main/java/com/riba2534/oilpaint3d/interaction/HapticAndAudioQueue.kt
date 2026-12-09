package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.sanitizeFinite

/**
 * Per-hand rate-limited haptic queue & per-clip audio cue throttle.
 * Ensures discrete tactile feedback (jump, land, snap turn, B long-press, aurora ripple) always fires crisply
 * while continuous brush/breeze/lantern textures stay silky and never flood PICO motor IPC.
 */
class HapticAndAudioQueue {
    private var leftContinuousCooldown = 0f
    private var rightContinuousCooldown = 0f
    private var stepHandToggle = false
    private val clipCooldowns = HashMap<String, Float>(8)

    private val pendingHaptics = ArrayList<HapticCommand>(6)
    private val pendingAudio = ArrayList<AudioCue>(6)

    fun reset() {
        leftContinuousCooldown = 0f
        rightContinuousCooldown = 0f
        clipCooldowns.clear()
        pendingHaptics.clear()
        pendingAudio.clear()
    }

    fun beginFrame(dtRaw: Float) {
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)
        pendingHaptics.clear()
        pendingAudio.clear()
        if (leftContinuousCooldown > 0f) leftContinuousCooldown = (leftContinuousCooldown - dt).coerceAtLeast(0f)
        if (rightContinuousCooldown > 0f) rightContinuousCooldown = (rightContinuousCooldown - dt).coerceAtLeast(0f)
        val it = clipCooldowns.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val next = e.value - dt
            if (next <= 0f) it.remove() else e.setValue(next)
        }
    }

    fun emitDiscreteHaptic(hand: HandSide, level: Int, frequency: Int, durationMs: Int) {
        pendingHaptics.add(
            HapticCommand(
                hand = hand,
                level = level.coerceIn(0, 255),
                frequency = frequency.coerceIn(40, 500),
                durationMs = durationMs.coerceIn(0, 1000),
                discrete = true,
            )
        )
    }

    fun emitBothHandsHaptic(level: Int, frequency: Int, durationMs: Int) {
        emitDiscreteHaptic(HandSide.LEFT, level, frequency, durationMs)
        emitDiscreteHaptic(HandSide.RIGHT, level, frequency, durationMs)
    }

    /** Alternates subtle left/right footstep tactile taps as the wanderer walks. */
    fun nextFootstepHaptic(indoors: Boolean, aurora: Boolean): HapticCommand {
        val hand = if (stepHandToggle) HandSide.LEFT else HandSide.RIGHT
        stepHandToggle = !stepHandToggle
        val level = if (indoors) 28 else 32
        val freq = when {
            indoors -> 115
            aurora -> 125
            else -> 175
        }
        return HapticCommand(hand, level, freq, durationMs = 22, discrete = true)
    }

    fun emitContinuousHaptic(hand: HandSide, level: Int, frequency: Int, durationMs: Int, minIntervalSec: Float) {
        val cd = if (hand == HandSide.LEFT) leftContinuousCooldown else rightContinuousCooldown
        if (cd > 0f) return
        if (hand == HandSide.LEFT) leftContinuousCooldown = minIntervalSec else rightContinuousCooldown = minIntervalSec
        pendingHaptics.add(
            HapticCommand(
                hand = hand,
                level = level.coerceIn(0, 255),
                frequency = frequency.coerceIn(40, 500),
                durationMs = durationMs.coerceIn(0, 1000),
                discrete = false,
            )
        )
    }

    fun emitAudio(clip: String, volume: Float = 0.7f, rate: Float = 1f, minCooldownSec: Float = 0f) {
        if (minCooldownSec > 0f && (clipCooldowns[clip] ?: 0f) > 0f) return
        if (minCooldownSec > 0f) clipCooldowns[clip] = minCooldownSec
        pendingAudio.add(AudioCue(clip, volume.coerceIn(0f, 1f), rate.coerceIn(0.5f, 2.0f)))
    }

    fun snapshotHaptics(): List<HapticCommand> = if (pendingHaptics.isEmpty()) emptyList() else ArrayList(pendingHaptics)
    fun snapshotAudio(): List<AudioCue> = if (pendingAudio.isEmpty()) emptyList() else ArrayList(pendingAudio)
}
