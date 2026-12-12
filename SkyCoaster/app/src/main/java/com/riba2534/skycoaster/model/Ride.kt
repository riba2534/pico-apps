package com.riba2534.skycoaster.model

import kotlin.math.*

enum class Phase { PLATFORM, LOCKING, MOVING, PAUSED, RESULT }
enum class Mode(val label: String, val limit: Double, val tilt: Double, val roll: Double) {
    CALM("舒适", 16.0, .66, 0.0),
    THRILL("疾驰", 26.0, .94, .78)
}

class Ride(val track: Track) {
    var phase = Phase.PLATFORM
        private set
    var mode = Mode.CALM
        private set
    var challenge = false
        private set
    var vignette = true
    var reason = ""
    var s = 0.0
        private set
    var speed = 0.0
        private set
    var peak = 0.0
        private set
    var elapsed = 0.0
        private set
    var score = 0
        private set
    var hits = 0
        private set
    var next = 0
        private set
    var combo = 0
        private set
    var feedback = ""
        private set
    private var feedbackUntil = 0.0
    private var cooldown = 0.0
    private var previous = 0.0
    private var lastSpeed = 0.0
    val renderedSpeed get() = lastSpeed + (speed-lastSpeed)*(residual / STEP).coerceIn(0.0,1.0)
    private var residual = 0.0
    private var ramp = 0.0
    private var locking = 0.0
    private var beforePause = Phase.PLATFORM
    private var resumed = false
    val moving get() = phase == Phase.MOVING || phase == Phase.LOCKING
    val renderDistance get() = previous + (s-previous)*(residual / STEP).coerceIn(0.0,1.0)
    val restraint get() = smooth(locking/1.25)
    val gap get() = (track.targets.getOrNull(next) ?: Double.POSITIVE_INFINITY)-s
    val window get() = max(2.0, speed*.39)
    val ready get() = abs(gap) <= window
    val canCapture get() = challenge && phase==Phase.MOVING && elapsed>=cooldown && ready
    val lifting get() = s < track.distance(137)
    val braking get() = s > track.length-74

    fun toggleMode() { if (phase == Phase.PLATFORM) mode = if (mode == Mode.CALM) Mode.THRILL else Mode.CALM }
    fun toggleChallenge() { if (phase == Phase.PLATFORM) challenge = !challenge }
    fun station() {
        phase = Phase.PLATFORM
        s = 0.0; previous = 0.0; speed = 0.0; lastSpeed = 0.0; residual = 0.0
        locking = 0.0; ramp = 0.0; elapsed = 0.0; peak = 0.0; resumed = false
        next = 0; combo = 0; score = 0; hits = 0
        feedback = ""; feedbackUntil = 0.0; cooldown = 0.0; reason = ""
    }
    fun start() {
        if (phase != Phase.PLATFORM && phase != Phase.RESULT) return
        station()
        phase = Phase.LOCKING
    }
    fun pause(why: String) {
        if (!moving) return
        beforePause = phase
        resumed = false
        reason = why
        phase = Phase.PAUSED
    }
    fun resume() {
        if (phase != Phase.PAUSED) return
        ramp = 0.0
        resumed = true
        reason = ""
        phase = beforePause
    }
    fun shoot(): Int {
        if (!challenge || phase != Phase.MOVING || elapsed < cooldown || next == track.targets.size) return 0
        cooldown = elapsed+.47
        feedbackUntil = elapsed+.95
        if (!ready) {
            combo = 0
            feedback = "稍早了"
            return 0
        }
        val perfect = abs(gap) < window*.36
        val reward = (if (perfect) 150 else 100) + 10*min(combo,5)
        score += reward; hits++; combo++; next++
        feedback = (if (perfect) "正中" else "捕获") + "  +$reward"
        return reward
    }

    // Time warp only on explicit resume. Never consume a background interval as movement.
    fun tick(delta: Double, focused: Boolean, tracked: Boolean, lostPad: Boolean) {
        if (!moving) return
        when {
            !focused -> return pause("已离开应用")
            !tracked -> return pause("头部追踪中断")
            lostPad -> return pause("手柄已断开，可用面板继续")
            !delta.isFinite() -> return pause("画面中断")
            // The resume command is processed at the end of this wall-clock interval.
            // Keep interpolation residual, but never advance by time spent paused.
            resumed -> { resumed=false; return }
            delta > MAX_GAP -> return pause("画面中断")
            delta <= 0.0 -> return
        }
        ramp = min(1.0,ramp+delta/.85)
        residual += min(delta, .075)*smooth(ramp)
        while (residual >= STEP && moving) {
            residual -= STEP
            if (phase == Phase.LOCKING) {
                locking += STEP
                if (locking >= 1.6) phase = Phase.MOVING
            } else integrate()
        }
    }

    private fun integrate() {
        previous = s
        val remaining = track.length-s
        val v = speed
        lastSpeed = v
        val gravity = -9.81*track.grade(s)
        val rolling = .17 + .0032*v*v
        // Chain and booster drives, an eddy-current governor, then a stopping-distance envelope.
        val free = gravity-rolling
        val motor = (max(0.0,10.0-v)*1.4 - min(0.0,free)).coerceIn(0.0,6.0)
        val target = mode.limit - (mode.limit-20).coerceAtLeast(0.0) *
            smooth((s-track.distance(204))/65)
        val governed = min(free + motor * (1-smooth((v-10)/2)), (target-v)*1.5).coerceIn(-5.8,6.8)
        val chain = ((6.7-v)*1.6).coerceIn(-1.8,2.25)*smooth(elapsed/.72)
        val release = smooth((s-track.distance(132))/11)
        val coast = chain+(governed-chain)*release
        val eddy = ((4.0-v)*1.15).coerceIn(-5.2,1.4)
        val approach = coast+(eddy-coast)*smooth((78-remaining)/11)
        val accel = approach+(-v*v/(2*remaining)-approach)*smooth((18-remaining)/6)
        speed = max(0.0,v+accel*STEP)
        s += (speed+v)*STEP/2
        peak = max(speed,peak)
        elapsed += STEP
        if (elapsed >= feedbackUntil) feedback = ""
        if (challenge && gap < -window) {
            combo = 0; next++
            feedback = "错过"; feedbackUntil = elapsed+.8
        }
        if (s >= track.length-.00002) {
            s = track.length; previous = s; speed = 0.0; lastSpeed = 0.0
            phase = Phase.RESULT
        }
    }

    companion object {
        const val STEP = 1.0/120
        const val MAX_GAP = .3
    }
}
