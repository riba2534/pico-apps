package com.riba2534.crimsonloong.core

import kotlin.math.roundToInt

/** Hardware-validated haptic pulse parameters matching PICO Spatial SDK 6.3.4 HandControllerHapticType. */
data class HapticPulse(
    val level: Int,       // [0, 255]
    val frequencyHz: Int, // [40, 500]
    val durationMs: Int,  // [0, 1000]
) {
    fun clamped(): HapticPulse = HapticPulse(
        level = level.coerceIn(0, 255),
        frequencyHz = frequencyHz.coerceIn(40, 500),
        durationMs = durationMs.coerceIn(0, 1000),
    )
}

/** Pre-allocated dual-channel haptic output for a single rendered frame. */
class HapticFrameOutput {
    var left: HapticPulse? = null
    var right: HapticPulse? = null

    fun clear() {
        left = null
        right = null
    }
}

/**
 * Dual-channel Cinema Haptics Engine synchronizing PICO Space Pro controller vibrations to:
 * - P0: User-triggered miracles (Dragon Roar burst, Heavenly Thunder strike, Pearl Resonance)
 * - P1: Frozen 90-second story beats (emerge, drums, water surge, roar, 4 strikes, descent,
 *       clashes, cliff bolt, splash, left-frost/right-flame beam duel, 3-stage supernova, gong)
 * - P2: Continuous subtle interaction textures (roar charge ramp, pearl hum, wind-boost airflow)
 * - P3: Comfort Snap-turn & UI tactile feedback
 *
 * Enforces >= 70ms per-channel IPC throttling (SDK PERF-K062) and strict parameter bounds.
 */
class CinemaHapticsEngine {
    var enabled: Boolean = true

    private var leftThrottle = 0f
    private var rightThrottle = 0f
    private var prevFilmTime = -1f
    private var firedBeatMask = 0L

    // Periodic cadence accumulators for continuous envelopes
    private var emergeTimer = 0f
    private var drumTimer = 0f
    private var drumLeftNext = true
    private var chargeTimer = 0f
    private var roarStoryTimer = 0f
    private var beamTimer = 0f
    private var finaleTimer = 0f
    private var interactChargeTimer = 0f
    private var windTimer = 0f
    private var pearlHumTimer = 0f

    // Queued one-shot impulses with priority
    private var pendingLeft: HapticPulse? = null
    private var pendingLeftPrio = Int.MAX_VALUE
    private var pendingRight: HapticPulse? = null
    private var pendingRightPrio = Int.MAX_VALUE

    // Delayed secondary echo pulses (thunder echo / aftershocks)
    private var delayedLeftSec = -1f
    private var delayedLeftPulse: HapticPulse? = null
    private var delayedRightSec = -1f
    private var delayedRightPulse: HapticPulse? = null

    fun onSeekOrChapterJump(newFilmTimeSec: Float) {
        prevFilmTime = newFilmTimeSec
        firedBeatMask = 0L
        clearPending()
        delayedLeftSec = -1f
        delayedLeftPulse = null
        delayedRightSec = -1f
        delayedRightPulse = null
        // Mark beats already passed so jumping mid-film doesn't fire historical one-shots
        for (i in ONE_SHOT_BEATS.indices) {
            if (ONE_SHOT_BEATS[i] < newFilmTimeSec - 0.08f) {
                firedBeatMask = firedBeatMask or (1L shl i)
            }
        }
    }

    fun reset() {
        leftThrottle = 0f
        rightThrottle = 0f
        prevFilmTime = -1f
        firedBeatMask = 0L
        emergeTimer = 0f
        drumTimer = 0f
        chargeTimer = 0f
        roarStoryTimer = 0f
        beamTimer = 0f
        finaleTimer = 0f
        interactChargeTimer = 0f
        windTimer = 0f
        pearlHumTimer = 0f
        pendingLeft = null
        pendingRight = null
        pendingLeftPrio = Int.MAX_VALUE
        pendingRightPrio = Int.MAX_VALUE
        delayedLeftSec = -1f
        delayedLeftPulse = null
        delayedRightSec = -1f
        delayedRightPulse = null
    }

    /** P0: User-triggered Crimson Roar burst (strong low-frequency dual rumble, stereo weighted). */
    fun queueRoarBurst(power: Float, stereoPan: Float = 0f) {
        if (!enabled) return
        val p = clamp(if (power.isFinite()) power else 0.9f, 0.7f, 1.35f)
        val baseLvl = lerp(185f, 255f, (p - 0.7f) / 0.65f)
        val (lScale, rScale) = stereoHapticScale(stereoPan)
        offerLeft(HapticPulse((baseLvl * lScale).roundToInt(), 78, 320), PRIO_MIRACLE)
        offerRight(HapticPulse((baseLvl * rScale).roundToInt(), 84, 340), PRIO_MIRACLE)
        scheduleDelayed(leftDelay = 0.24f, leftPulse = HapticPulse((baseLvl * 0.52f).roundToInt(), 60, 170),
            rightDelay = 0.24f, rightPulse = HapticPulse((baseLvl * 0.56f).roundToInt(), 64, 180))
    }

    /** P0: User-triggered Heavenly Thunder or Frost-Fire Resonance (sharp left crack + delayed thunder). */
    fun queueThunderStrike(isDualResonance: Boolean) {
        if (!enabled) return
        if (isDualResonance) {
            offerLeft(HapticPulse(235, 290, 150), PRIO_MIRACLE)
            offerRight(HapticPulse(210, 92, 220), PRIO_MIRACLE)
            scheduleDelayed(leftDelay = 0.14f, leftPulse = HapticPulse(140, 195, 130),
                rightDelay = 0.14f, rightPulse = HapticPulse(155, 70, 170))
        } else {
            offerLeft(HapticPulse(240, 310, 130), PRIO_MIRACLE)
            offerRight(HapticPulse(145, 95, 160), PRIO_MIRACLE)
            scheduleDelayed(leftDelay = 0.13f, leftPulse = HapticPulse(135, 72, 190),
                rightDelay = 0.10f, rightPulse = HapticPulse(175, 68, 210))
        }
    }

    /** P0: Dragon Pearl gaze lock / flame-pearl resonance pulse (warm right-hand chime vibration). */
    fun queuePearlResonance(strong: Boolean = false) {
        if (!enabled) return
        val lvl = if (strong) 215 else 110
        val freq = if (strong) 150 else 185
        val ms = if (strong) 220 else 95
        offerRight(HapticPulse(lvl, freq, ms), if (strong) PRIO_MIRACLE else PRIO_CONTINUOUS)
        if (strong) {
            offerLeft(HapticPulse(135, 130, 170), PRIO_MIRACLE)
        }
    }

    /** P3: Crisp comfort Snap Turn tick. */
    fun queueSnapTurn(dir: Int) {
        if (!enabled) return
        val pulse = HapticPulse(62, 140, 28)
        if (dir >= 0) offerRight(pulse, PRIO_UI) else offerLeft(pulse, PRIO_UI)
    }

    /** P3: Subtle UI / button confirmation tick. */
    fun queueButtonTick(isLeft: Boolean = false) {
        if (!enabled) return
        val pulse = HapticPulse(58, 165, 24)
        if (isLeft) offerLeft(pulse, PRIO_UI) else offerRight(pulse, PRIO_UI)
    }

    fun update(
        dt: Float,
        filmTimeSec: Float,
        playing: Boolean,
        roarCharge: Float,
        flightBoost: Float,
        flightSpeedMps: Float,
        pearlHeld: Boolean,
        pearlGazeWeight: Float,
        redDragonPan: Float,
        out: HapticFrameOutput,
    ) {
        out.clear()
        val safeDt = if (dt.isFinite()) clamp(dt, 0f, 0.1f) else 0f

        if (leftThrottle > 0f) leftThrottle = (leftThrottle - safeDt).coerceAtLeast(0f)
        if (rightThrottle > 0f) rightThrottle = (rightThrottle - safeDt).coerceAtLeast(0f)

        // Advance delayed echoes even if muted/disabled so stale timers expire cleanly
        if (delayedLeftSec >= 0f) {
            delayedLeftSec -= safeDt
            if (delayedLeftSec <= 0f) {
                delayedLeftPulse?.let { offerLeft(it, PRIO_STORY) }
                delayedLeftSec = -1f
                delayedLeftPulse = null
            }
        }
        if (delayedRightSec >= 0f) {
            delayedRightSec -= safeDt
            if (delayedRightSec <= 0f) {
                delayedRightPulse?.let { offerRight(it, PRIO_STORY) }
                delayedRightSec = -1f
                delayedRightPulse = null
            }
        }

        if (!enabled) {
            clearPending()
            prevFilmTime = filmTimeSec
            return
        }

        // ---- P1: 90-second story beats (only while playing) ----
        if (playing) {
            if (prevFilmTime < 0f) {
                onSeekOrChapterJump(filmTimeSec)
            } else if (filmTimeSec < prevFilmTime - 5f) {
                // Wrapped cleanly across 90s loop end
                firedBeatMask = 0L
            }
            evaluateStoryBeats(safeDt, filmTimeSec, redDragonPan)
            prevFilmTime = filmTimeSec
        }

        // ---- P2: Continuous interaction textures ----
        if (roarCharge > 0.08f) {
            interactChargeTimer -= safeDt
            if (interactChargeTimer <= 0f) {
                interactChargeTimer = 0.095f
                val lvl = lerp(55f, 165f, roarCharge).roundToInt()
                val freq = lerp(68f, 165f, roarCharge).roundToInt()
                offerRight(HapticPulse(lvl, freq, 80), PRIO_CONTINUOUS)
            }
        } else {
            interactChargeTimer = 0f
        }

        if (pearlHeld) {
            pearlHumTimer -= safeDt
            if (pearlHumTimer <= 0f) {
                pearlHumTimer = 0.28f
                val lvl = lerp(42f, 88f, clamp(pearlGazeWeight, 0f, 1f)).roundToInt()
                val freq = lerp(175f, 220f, clamp(pearlGazeWeight, 0f, 1f)).roundToInt()
                offerRight(HapticPulse(lvl, freq, 75), PRIO_CONTINUOUS)
            }
        } else {
            pearlHumTimer = 0f
        }

        if (flightBoost > 0.20f && flightSpeedMps > 12f) {
            windTimer -= safeDt
            if (windTimer <= 0f) {
                windTimer = 0.14f
                val spdFrac = clamp((flightSpeedMps - 12f) / 38f, 0f, 1f)
                val lvl = lerp(46f, 108f, flightBoost * spdFrac).roundToInt()
                val freq = lerp(52f, 82f, spdFrac).roundToInt()
                offerLeft(HapticPulse(lvl, freq, 95), PRIO_CONTINUOUS)
            }
        } else {
            windTimer = 0f
        }

        // ---- Final per-channel throttled dispatch (SDK >= 70ms safety floor) ----
        // High-priority P0/P1 impulses waiting on a brief throttle stay queued until the channel opens
        val pL = pendingLeft
        if (pL != null && leftThrottle <= 0f) {
            out.left = pL.clamped()
            leftThrottle = MIN_CHANNEL_INTERVAL_SEC
            pendingLeft = null
            pendingLeftPrio = Int.MAX_VALUE
        } else if (pendingLeftPrio > PRIO_STORY) {
            pendingLeft = null
            pendingLeftPrio = Int.MAX_VALUE
        }

        val pR = pendingRight
        if (pR != null && rightThrottle <= 0f) {
            out.right = pR.clamped()
            rightThrottle = MIN_CHANNEL_INTERVAL_SEC
            pendingRight = null
            pendingRightPrio = Int.MAX_VALUE
        } else if (pendingRightPrio > PRIO_STORY) {
            pendingRight = null
            pendingRightPrio = Int.MAX_VALUE
        }
    }

    private fun evaluateStoryBeats(dt: Float, t: Float, redPan: Float) {
        val (lPan, rPan) = stereoHapticScale(redPan)

        // One-shot story peaks
        for (i in ONE_SHOT_BEATS.indices) {
            val bit = 1L shl i
            if ((firedBeatMask and bit) == 0L && t >= ONE_SHOT_BEATS[i] && t < ONE_SHOT_BEATS[i] + 0.55f) {
                firedBeatMask = firedBeatMask or bit
                triggerStoryOneShot(i, lPan, rPan)
            }
        }

        // Continuous chapter envelopes
        when {
            t in 4.0f..9.0f -> {
                emergeTimer -= dt
                if (emergeTimer <= 0f) {
                    emergeTimer = 1.10f
                    val u = sm(4.0f, 9.0f, t)
                    val lvl = lerp(48f, 76f, u).roundToInt()
                    offerBoth(HapticPulse(lvl, 52, 120), PRIO_STORY)
                }
            }
            t in FilmBeats.DRUMS..18.2f -> {
                drumTimer -= dt
                if (drumTimer <= 0f) {
                    drumTimer = 0.75f // 80 BPM war drum
                    val pulse = HapticPulse(118, 65, 95)
                    if (drumLeftNext) offerLeft(pulse, PRIO_STORY) else offerRight(pulse, PRIO_STORY)
                    drumLeftNext = !drumLeftNext
                }
            }
            t in FilmBeats.CHARGE..(FilmBeats.ROAR - 0.12f) -> {
                chargeTimer -= dt
                if (chargeTimer <= 0f) {
                    chargeTimer = 0.18f
                    val u = sm(FilmBeats.CHARGE, FilmBeats.ROAR, t)
                    val lvl = lerp(62f, 172f, u).roundToInt()
                    val freq = lerp(60f, 145f, u).roundToInt()
                    offerLeft(HapticPulse((lvl * lPan).roundToInt(), freq, 95), PRIO_STORY)
                    offerRight(HapticPulse((lvl * rPan).roundToInt(), freq, 95), PRIO_STORY)
                }
            }
            t in (FilmBeats.ROAR + 0.35f)..FilmBeats.ROAR_END -> {
                roarStoryTimer -= dt
                if (roarStoryTimer <= 0f) {
                    roarStoryTimer = 0.24f
                    val decay = 1f - sm(FilmBeats.ROAR + 0.35f, FilmBeats.ROAR_END, t)
                    val lvl = lerp(92f, 192f, decay).roundToInt()
                    offerLeft(HapticPulse((lvl * lPan).roundToInt(), 72, 175), PRIO_STORY)
                    offerRight(HapticPulse((lvl * rPan).roundToInt(), 74, 175), PRIO_STORY)
                }
            }
            t in FilmBeats.BEAM..(FilmBeats.BLAST - 0.08f) -> {
                beamTimer -= dt
                if (beamTimer <= 0f) {
                    beamTimer = 0.13f
                    val u = (t - FilmBeats.BEAM) / (FilmBeats.BLAST - FilmBeats.BEAM)
                    // Frost-vs-fire tug of war: Left = crisp high-freq frost, Right = heavy low-freq flame
                    val frostLvl = lerp(145f, 220f, 0.5f + 0.45f * kotlin.math.sin(u * TAU)).roundToInt()
                    val fireLvl = lerp(145f, 220f, 0.5f - 0.45f * kotlin.math.sin(u * TAU)).roundToInt()
                    offerLeft(HapticPulse(frostLvl, 220, 110), PRIO_STORY)
                    offerRight(HapticPulse(fireLvl, 76, 110), PRIO_STORY)
                }
            }
            t in FilmBeats.FINALE..FilmBeats.GONG -> {
                finaleTimer -= dt
                if (finaleTimer <= 0f) {
                    finaleTimer = 1.35f
                    offerBoth(HapticPulse(56, 165, 72), PRIO_STORY)
                }
            }
        }
    }

    private fun triggerStoryOneShot(index: Int, lPan: Float, rPan: Float) {
        when (index) {
            BEAT_SURGE_1 -> offerBoth(HapticPulse(135, 76, 130), PRIO_STORY)
            BEAT_SURGE_2 -> offerBoth(HapticPulse(160, 78, 145), PRIO_STORY)
            BEAT_SURGE_3 -> offerBoth(HapticPulse(170, 80, 150), PRIO_STORY)
            BEAT_ROAR -> {
                offerLeft(HapticPulse((245 * lPan).roundToInt(), 84, 340), PRIO_STORY)
                offerRight(HapticPulse((245 * rPan).roundToInt(), 86, 340), PRIO_STORY)
            }
            BEAT_STRIKE_1, BEAT_STRIKE_2, BEAT_STRIKE_3, BEAT_STRIKE_4 -> {
                offerLeft(HapticPulse(215, 280, 95), PRIO_STORY)
                scheduleDelayed(leftDelay = -1f, leftPulse = null, rightDelay = 0.08f, rightPulse = HapticPulse(135, 82, 140))
            }
            BEAT_DESCENT -> {
                offerLeft(HapticPulse(230, 115, 260), PRIO_STORY)
                scheduleDelayed(leftDelay = -1f, leftPulse = null, rightDelay = 0.12f, rightPulse = HapticPulse(150, 62, 220))
            }
            BEAT_WROAR -> {
                offerLeft(HapticPulse(220, 210, 280), PRIO_STORY)
                offerRight(HapticPulse(160, 160, 220), PRIO_STORY)
            }
            BEAT_CLASH1 -> {
                offerBoth(HapticPulse(245, 95, 260), PRIO_STORY)
                scheduleDelayed(0.28f, HapticPulse(130, 55, 160), 0.28f, HapticPulse(130, 55, 160))
            }
            BEAT_FIRE2 -> {
                offerRight(HapticPulse(200, 88, 240), PRIO_STORY)
                offerLeft(HapticPulse(125, 76, 180), PRIO_STORY)
            }
            BEAT_BOLT -> {
                offerLeft(HapticPulse(250, 320, 145), PRIO_STORY)
                scheduleDelayed(0.15f, HapticPulse(185, 62, 240), 0.15f, HapticPulse(185, 62, 240))
            }
            BEAT_CLASH2 -> {
                offerBoth(HapticPulse(255, 90, 320), PRIO_STORY)
                scheduleDelayed(0.32f, HapticPulse(165, 58, 220), 0.32f, HapticPulse(165, 58, 220))
            }
            BEAT_SPLASH -> {
                offerBoth(HapticPulse(235, 58, 350), PRIO_STORY)
                scheduleDelayed(0.35f, HapticPulse(115, 130, 150), 0.35f, HapticPulse(115, 130, 150))
            }
            BEAT_BLAST_1 -> offerBoth(HapticPulse(255, 72, 450), PRIO_STORY)
            BEAT_BLAST_2 -> offerBoth(HapticPulse(185, 55, 320), PRIO_STORY)
            BEAT_BLAST_3 -> offerBoth(HapticPulse(100, 48, 250), PRIO_STORY)
            BEAT_GONG -> {
                offerBoth(HapticPulse(195, 120, 340), PRIO_STORY)
                scheduleDelayed(0.45f, HapticPulse(95, 88, 380), 0.45f, HapticPulse(95, 88, 380))
            }
        }
    }

    private fun stereoHapticScale(pan: Float): Pair<Float, Float> {
        val p = clamp(if (pan.isFinite()) pan else 0f, -1f, 1f)
        val left = clamp(1f - p * 0.18f, 0.80f, 1.0f)
        val right = clamp(1f + p * 0.18f, 0.80f, 1.0f)
        return left to right
    }

    private fun offerBoth(pulse: HapticPulse, prio: Int) {
        offerLeft(pulse, prio)
        offerRight(pulse, prio)
    }

    private fun offerLeft(pulse: HapticPulse, prio: Int) {
        if (prio < pendingLeftPrio || (prio == pendingLeftPrio && pulse.level > (pendingLeft?.level ?: -1))) {
            pendingLeft = pulse
            pendingLeftPrio = prio
        }
    }

    private fun offerRight(pulse: HapticPulse, prio: Int) {
        if (prio < pendingRightPrio || (prio == pendingRightPrio && pulse.level > (pendingRight?.level ?: -1))) {
            pendingRight = pulse
            pendingRightPrio = prio
        }
    }

    private fun scheduleDelayed(
        leftDelay: Float,
        leftPulse: HapticPulse?,
        rightDelay: Float,
        rightPulse: HapticPulse?,
    ) {
        if (leftDelay > 0f && leftPulse != null) {
            delayedLeftSec = leftDelay
            delayedLeftPulse = leftPulse
        }
        if (rightDelay > 0f && rightPulse != null) {
            delayedRightSec = rightDelay
            delayedRightPulse = rightPulse
        }
    }

    private fun clearPending() {
        pendingLeft = null
        pendingRight = null
        pendingLeftPrio = Int.MAX_VALUE
        pendingRightPrio = Int.MAX_VALUE
    }

    companion object {
        const val MIN_CHANNEL_INTERVAL_SEC = 0.070f

        private const val PRIO_MIRACLE = 0
        private const val PRIO_STORY = 1
        private const val PRIO_CONTINUOUS = 2
        private const val PRIO_UI = 3

        private const val BEAT_SURGE_1 = 0
        private const val BEAT_SURGE_2 = 1
        private const val BEAT_SURGE_3 = 2
        private const val BEAT_ROAR = 3
        private const val BEAT_STRIKE_1 = 4
        private const val BEAT_STRIKE_2 = 5
        private const val BEAT_STRIKE_3 = 6
        private const val BEAT_STRIKE_4 = 7
        private const val BEAT_DESCENT = 8
        private const val BEAT_WROAR = 9
        private const val BEAT_CLASH1 = 10
        private const val BEAT_FIRE2 = 11
        private const val BEAT_BOLT = 12
        private const val BEAT_CLASH2 = 13
        private const val BEAT_SPLASH = 14
        private const val BEAT_BLAST_1 = 15
        private const val BEAT_BLAST_2 = 16
        private const val BEAT_BLAST_3 = 17
        private const val BEAT_GONG = 18

        private val ONE_SHOT_BEATS = floatArrayOf(
            17.15f,                  // SURGE_1
            19.55f,                  // SURGE_2
            20.90f,                  // SURGE_3
            FilmBeats.ROAR,          // ROAR
            FilmBeats.STRIKES[0],    // STRIKE_1
            FilmBeats.STRIKES[1],    // STRIKE_2
            FilmBeats.STRIKES[2],    // STRIKE_3
            FilmBeats.STRIKES[3],    // STRIKE_4
            FilmBeats.DESCENT,       // DESCENT
            FilmBeats.WROAR,         // WROAR
            FilmBeats.CLASH1,        // CLASH1
            FilmBeats.FIRE2,         // FIRE2
            FilmBeats.BOLT,          // BOLT
            FilmBeats.CLASH2,        // CLASH2
            FilmBeats.SPLASH,        // SPLASH
            FilmBeats.BLAST,         // BLAST_1
            FilmBeats.BLAST + 0.45f, // BLAST_2
            FilmBeats.BLAST + 0.95f, // BLAST_3
            FilmBeats.GONG,          // GONG
        )
    }
}
