package com.riba2534.crimsonloong.core

import kotlin.math.abs
import kotlin.math.roundToInt

enum class PearlEnding(val title: String) {
    HARMONY("日月同辉"), FLAME("赤焰凌云"), FROST("霜雷封谷"), LOST("明珠沉潭")
}

/** Three downbeats in the existing score. Simulation time is the film clock, frozen on pause.
 * Each hand can claim a beat once. A trigger without the grip or without prior charge cannot score. */
class PearlTrial {
    var active = false
        private set
    var round = 0
        private set
    var points = 0
        private set
    var best = 0
        private set
    var ending: PearlEnding? = null
        private set
    enum class Verdict { IN_SYNC, APART, RED, WHITE, MISS }
    var verdict: Verdict? = null
        private set
    var feedback = ""
        private set
    var aim = 0f
        private set
    var balance = 0f
        private set
    var harmony = 0
        private set
    private var oldBalance = 0f
    private var changedAt = 0f
    private var heat = 0
    private var frost = 0
    private var charged = false
    private var flameAt = Float.NaN
    private var thunderAt = Float.NaN
    private var feedbackUntil = -1f
    val finished get() = ending != null
    val beat get() = BEATS[round.coerceAtMost(BEATS.lastIndex)]

    // Scoring freezes at the third beat. The ending still owns the camera until STOP.
    fun exitOnPlayToggle(time: Float, playing: Boolean) = active && !playing && time >= STOP

    fun start() {
        reset()
        active = true
    }

    fun reset() {
        active = false
        round = 0
        points = 0
        heat = 0
        frost = 0
        harmony = 0
        aim = 0f
        balance = 0f
        oldBalance = 0f
        changedAt = 0f
        verdict = null
        ending = null
        feedback = ""
        feedbackUntil = -1f
        clearHands()
    }

    fun clearHands() {
        charged = false
        flameAt = Float.NaN
        thunderAt = Float.NaN
    }

    /** True exactly on a judgement, for one-shot audio and haptic feedback. */
    fun update(time: Float, held: Boolean, charge: Float, power: Float, thunder: Boolean, direction: Float): Boolean {
        if (!active || finished || !time.isFinite()) return false
        val error = time - beat
        if (!held || charge <= 0f && power <= 0f) charged = false
        if (held && charge >= 0.40f) charged = true
        if (power > 0f || thunder) {
            when {
                !held -> hint(time, "先握右握把托珠")
                error < -WINDOW -> hint(time, "太早 · 看准金环")
                error <= WINDOW -> {
                    if (power > 0f && flameAt.isNaN()) {
                        if (charged) {
                            flameAt = time
                            aim = if (direction.isFinite()) direction.coerceIn(-1f, 1f) else 0f
                            hint(time, "焰到 · 左扣引雷")
                        } else hint(time, "蓄焰不足 · 至少四成")
                    }
                    if (thunder && thunderAt.isNaN()) {
                        thunderAt = time
                        hint(time, "雷到 · 右松放焰")
                    }
                }
            }
            if (power > 0f) charged = false
        }
        val fire = flameAt.isFinite()
        val ice = thunderAt.isFinite()
        if (error <= WINDOW && !(fire && ice)) return false
        if (fire) heat++
        if (ice) frost++
        val gap = abs(flameAt - thunderAt)
        val synced = fire && ice && gap <= SYNC
        val award = when {
            synced -> {
                harmony++
                val timing = (abs(flameAt - beat) + abs(thunderAt - beat)) / (2f * WINDOW)
                (100 - 22 * timing - 12 * gap / SYNC).roundToInt()
            }
            fire && ice -> 45
            fire || ice -> 20
            else -> 0
        }
        points += award
        oldBalance = balance
        changedAt = time
        balance = when {
            synced -> ((thunderAt - flameAt) / SYNC * 0.35f + aim * 0.55f)
            fire && ice -> if (flameAt < thunderAt) 0.64f else -0.64f
            fire -> 1f
            ice -> -1f
            else -> balance * 0.5f
        }
        verdict = when {
            synced -> Verdict.IN_SYNC
            fire && ice -> Verdict.APART
            fire -> Verdict.RED
            ice -> Verdict.WHITE
            else -> Verdict.MISS
        }
        val text = when {
            synced -> "合璧"
            fire && ice -> "错拍"
            fire -> "独焰"
            ice -> "独雷"
            else -> "错过"
        }
        hint(time, "$text +$award")
        round++
        clearHands()
        if (round == BEATS.size) {
            ending = when {
                harmony >= 2 -> PearlEnding.HARMONY
                heat + frost == 0 -> PearlEnding.LOST
                heat > frost || (heat == frost && balance >= 0f) -> PearlEnding.FLAME
                else -> PearlEnding.FROST
            }
            best = maxOf(points, best)
        }
        return true
    }

    private fun hint(time: Float, message: String) {
        feedback = message
        feedbackUntil = time + 0.88f
    }

    fun status(time: Float, held: Boolean, charge: Float): String {
        if (!active) return ""
        ending?.let { return "${it.title} · $points / 300 分 · 合璧 $harmony 次 · 最佳 $best" }
        val left = beat - time
        val cue = when {
            time < feedbackUntil -> feedback
            !held -> "握右握把托珠"
            abs(left) <= WINDOW -> "右松放焰 · 左扣引雷"
            else -> "右扣蓄焰 ${(charge * 100).toInt()}%"
        }
        return "${round + 1}/3 · $points 分  $cue  ${if (left <= 0f) "此刻" else "%.1f 秒".format(left)}"
    }

    /** Smooth transition into the player's shot, limited to the inner 64% of the mouth span. */
    fun contact(time: Float, story: Vec3, redMouth: Vec3, whiteMouth: Vec3): Vec3 {
        if (!active) return story
        val push = if (ending == PearlEnding.HARMONY) balance * 0.36f else balance
        val target = redMouth.lerpTo(whiteMouth, 0.5f + 0.27f * push) +
            Vec3(0f, 2f + 2.6f * aim, 0f)
        val previous = redMouth.lerpTo(whiteMouth, .5f + .27f * oldBalance) + Vec3(0f, 2f, 0f)
        return story.lerpTo(previous.lerpTo(target, sm(changedAt, changedAt + .32f, time)), sm(59f, 60f, time))
    }

    /** The outcome is visible during the ascent, even with the console hidden. */
    fun ascent(time: Float, base: Vec3): Vec3 {
        val target = when (ending) {
            PearlEnding.HARMONY -> base + Vec3(0f, 18f, 0f)
            PearlEnding.FLAME -> base + Vec3(-19f, 6f, -3f)
            PearlEnding.FROST -> base + Vec3(19f, -6f, 4f)
            PearlEnding.LOST -> Vec3(0f, 0.65f, 9f)
            null -> return base
        }
        return base.lerpTo(target, sm(67.65f, 74.5f, time))
    }

    fun atmosphere(base: AtmosphereState): AtmosphereState {
        val outcome = ending ?: return base
        val weight = win(base.time, FilmBeats.BLAST, 76f, 0.9f, 1.2f)
        val sky = when (outcome) {
            PearlEnding.HARMONY -> 0f
            PearlEnding.FLAME -> 0.28f
            PearlEnding.FROST -> 1f
            PearlEnding.LOST -> 0.88f
        }
        return base.copy(stormMix = lerp(base.stormMix, sky, weight),
            gust = base.gust + weight * if (outcome == PearlEnding.LOST) 0.8f else 0.18f)
    }

    companion object {
        const val START = 55.5f
        const val STOP = 75f
        const val WINDOW = 0.65f
        const val SYNC = 0.30f
        private val BEATS = floatArrayOf(59.25f, 63f, 66.75f)
    }
}
