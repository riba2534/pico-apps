package com.riba2534.abyssalgarden.garden

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/** All distances are metres in garden space. Timings advance only while diving. */
class WhaleSong {
    enum class Stage { FREE, SANCTUARY, SECOND, GUIDE, LISTEN, REPLY, BLOOM }
    enum class Cue { BEARING, WHALE, LOW, HIGH, AGAIN, COMPLETE }

    var stage = Stage.FREE
        private set
    var assisted = false
        private set
    var following = false
        private set
    var waypoint = 0
        private set
    var beat = 0
        private set
    var mistakes = 0
        private set
    var signal = 0f
        private set
    var whaleTime = 0f
        private set
    private var first: Vec3? = null
    private var firstRay = Vec3.ZERO
    private var returning = Vec3.ZERO
    var fix: Vec3? = null
        private set
    private var waiting = 0f
    private var cueIn = 0f
    private var lightTime = 0f
    private var nextCall = 0f
    private var clock = 0f
    private var previousTap = 0f
    private var round = -1
    private var exitLeg = 0
    private val pattern get() = patterns[round]
    private val intervals get() = gaps[round]
    private val playing get() = stage == Stage.LISTEN || stage == Stage.REPLY
    val active get() = stage != Stage.FREE && stage != Stage.BLOOM
    val destination: Vec3? get() = when (stage) {
        Stage.SANCTUARY -> sanctuary
        Stage.SECOND -> second
        Stage.GUIDE -> if (waypoint == route.lastIndex) fix ?: hold else route[waypoint]
        Stage.LISTEN, Stage.REPLY -> lamps
        Stage.BLOOM -> if (following) exitRoute[exitLeg] else null
        else -> null
    }

    fun start(singleHand: Boolean) {
        leave()
        assisted = singleHand
        round = (round + 1) % patterns.size
        stage = Stage.SANCTUARY
        mistakes = 0
        clock = 0f
        whaleTime = 7f
    }

    fun leave() {
        stage = Stage.FREE
        following = false
        signal = 0f
        waiting = 0f
        first = null
        fix = null
        firstRay = Vec3.ZERO
        beat = 0
        waypoint = 0
        exitLeg = 0
        lightTime = 0f
        nextCall = 0f
    }

    /** Optional glide assists a single controller. No automatic camera rotation.
     * Turning and looking around remain independent of this movement. */
    fun assistedVelocity(eye: Vec3, input: SwimInput): Vec3? {
        if (!following) return null
        if (input.takesOverGlide) {
            following = false
            return null
        }
        val delta = (destination ?: return null) - eye
        val distance = delta.length()
        if (stage == Stage.SECOND && distance < 0.6f) {
            following = false
            return null
        }
        val cap = when (stage) {
            Stage.BLOOM -> if (exitLeg < OPEN_LEG) 1.65f else 4.2f
            Stage.SECOND -> 1.65f
            else -> if (waypoint >= route.size-2) 1.65f else 4.2f
        }
        return delta.normalized() * minOf(cap, distance * 1.4f)
    }

    // Pick up the local leg after a pause or manual detour. A swimmer who
    // already cleared the hatch must not be guided backwards into the ship.
    private fun exitTarget(eye: Vec3): Int? {
        if (stage != Stage.BLOOM) return null
        val p = shipLocal(eye)
        if (insideCabin(p) || (p.z in 3.6f..8.5f && abs(p.x)<1.15f && p.y in -3.5f..-1.1f)) {
            if (p.z < 3.1f) return 0
            if (p.z < 5.9f) return 1
            if (p.z < 8.5f - ARRIVAL) return 2
        }
        if ((eye - overlook).lengthSq() < ARRIVAL * ARRIVAL) return null
        var nearest = 1.5f * 1.5f
        var leg: Int? = null
        for (i in OPEN_LEG..exitRoute.lastIndex) {
            val start = exitRoute[i-1]
            val line = exitRoute[i] - start
            val fraction = (((eye - start) dot line) / line.lengthSq()).coerceIn(0f, 1f)
            val distanceSq = (eye - (start + line * fraction)).lengthSq()
            if (distanceSq < nearest) {
                nearest = distanceSq
                leg = if (i < exitRoute.lastIndex && (1f - fraction) * line.length() < BEND) i+1 else i
            }
        }
        return leg
    }

    fun canExit(eye: Vec3): Boolean = exitTarget(eye) != null

    fun toggleFollow(eye: Vec3? = null) {
        if (stage == Stage.BLOOM) {
            val target = if (following || eye == null) null else exitTarget(eye)
            following = target != null
            if (target != null) exitLeg = target
            return
        }
        following = !following && (stage == Stage.SECOND || stage == Stage.GUIDE)
    }

    fun suspendMovement() {
        following = false
        if (playing) demonstrate()
    }

    private sealed interface ProbeState {
        data object Outside : ProbeState
        data object TooClose : ProbeState
        data object Narrow : ProbeState
        data class Ready(val target: Vec3? = null) : ProbeState
    }

    // Bearings come from the eye positions. The head direction only rotates
    // the HUD arrows. This distant whale call does not need visual line of sight.
    private fun probeState(eye: Vec3): ProbeState {
        if (stage == Stage.SANCTUARY) {
            return if ((eye - sanctuary).length() <= 2f) ProbeState.Ready() else ProbeState.Outside
        }
        val a = first ?: return ProbeState.Outside
        if (stage != Stage.SECOND || (eye - second).length() > 1.85f) return ProbeState.Outside
        if ((eye - a).length() < 3f) return ProbeState.TooClose
        // Intersect the bearings only when parallax is sufficient.
        val ray = (hold - eye).normalized()
        val normal = firstRay cross ray
        val area = normal.lengthSq()
        if (area < 0.055f * 0.055f) return ProbeState.Narrow
        val range = (((eye - a) cross ray) dot normal) / area
        return if (range > 0f) ProbeState.Ready(a + firstRay * range) else ProbeState.Narrow
    }

    // Each measurement is linked to one accepted launch. The return stays
    // scheduled even if a third pulse takes over a visible shell.
    fun probe(eye: Vec3) {
        if (waiting > 0f) return
        val measurement = probeState(eye) as? ProbeState.Ready ?: return
        when (stage) {
            Stage.SANCTUARY -> {
                first = eye
                firstRay = (hold - eye).normalized()
            }
            Stage.SECOND -> {
                returning = measurement.target ?: return
            }
            else -> return
        }
        following = false
        waiting = (hold - eye).length() / SonarSystem.WAVE_SPEED_MPS
    }

    private fun shipLocal(eye: Vec3): Vec3 {
        val q = Viewpoints.SHIPWRECK_ROTATION
        return Quat(-q.x, -q.y, -q.z, q.w).rotate(eye - Viewpoints.SHIPWRECK_POSITION)
    }

    fun inHold(eye: Vec3): Boolean = insideCabin(shipLocal(eye))

    private fun insideCabin(p: Vec3): Boolean {
        return abs(p.x) < 1.65f && p.y in -3.65f..-1.1f && p.z in -0.4f..3.85f
    }

    private fun demonstrate() {
        stage = Stage.LISTEN
        beat = 0
        cueIn = 0.8f
        signal = 0f
    }

    private fun miss(): Cue {
        mistakes++
        demonstrate()
        return Cue.AGAIN
    }

    // Negative integer part indexes the lantern. The half step selects
    // its upper pair of inlays. Positive values remain the reef bloom.
    private fun lightNote() {
        signal = -(beat + if (pattern[beat]) 1.5f else 1f)
        lightTime = 0.48f
    }

    fun tap(side: ControllerSide, eye: Vec3): Cue? {
        if (stage != Stage.REPLY || !inHold(eye)) return null
        val high = pattern[beat]
        if (!assisted && high != (side == ControllerSide.RIGHT)) return miss()
        val tolerance = if (assisted) 0.48f else 0.34f
        if (beat > 0 && abs(clock - previousTap - intervals[beat-1]) > tolerance) return miss()
        previousTap = clock
        lightNote()
        if (++beat == pattern.size) {
            stage = Stage.BLOOM
            signal = 0f
            return Cue.COMPLETE
        }
        return if (high) Cue.HIGH else Cue.LOW
    }

    fun step(dt: Float, eye: Vec3): Cue? {
        clock += dt
        if (stage == Stage.BLOOM) {
            signal = (signal + dt*0.44f).coerceAtMost(1f)
            val radius = if (exitLeg in OPEN_LEG until exitRoute.lastIndex) BEND else ARRIVAL
            if (following && (eye-exitRoute[exitLeg]).length() < radius) {
                if (exitLeg == exitRoute.lastIndex) following = false else exitLeg++
            }
            return null
        }
        if (stage == Stage.SANCTUARY || stage == Stage.SECOND) {
            whaleTime = minOf(18f, whaleTime+dt*1.05f)
        }
        if (waiting > 0f) {
            waiting -= dt
            if (waiting <= 0f) {
                if (stage == Stage.SANCTUARY) {
                    stage = Stage.SECOND
                    return Cue.BEARING
                }
                fix = returning
                stage = Stage.GUIDE
                nextCall = 4f
                return Cue.WHALE
            }
        }
        if (stage == Stage.GUIDE) {
            // Pace the real animal along its open-water orbit, a little ahead
            // of the diver. It waits above the approach rather than vanishing.
            whaleTime = minOf(whaleTime + dt * 1.4f, 24f + waypoint*4.5f, 35f)
            if (inHold(eye) && (!following || (eye-hold).length() < 0.7f)) {
                following = false
                demonstrate()
            } else if (waypoint < route.lastIndex && (eye - route[waypoint]).length() < if (waypoint >= route.size - 3) 0.75f else 3.5f) {
                waypoint++
                return Cue.BEARING
            } else {
                nextCall -= dt
                if (nextCall <= 0f) {
                    nextCall = 5.5f
                    return Cue.WHALE
                }
            }
        }
        if (playing && !inHold(eye)) {
            stage = Stage.GUIDE
            waypoint = route.lastIndex - 1
            signal = 0f
            return Cue.BEARING
        }
        if (lightTime > 0f) {
            lightTime -= dt
            if (lightTime <= 0f) signal = 0f
        }
        if (stage == Stage.LISTEN) {
            cueIn -= dt
            if (cueIn <= 0f) {
                if (beat == pattern.size) {
                    stage = Stage.REPLY
                    beat = 0
                    return null
                }
                lightNote()
                cueIn = intervals.getOrElse(beat) { 0.85f }
                return if (pattern[beat++]) Cue.HIGH else Cue.LOW
            }
        }
        if (stage == Stage.REPLY && beat > 0 && clock - previousTap > intervals[beat-1] + 0.55f) return miss()
        return null
    }

    fun description(eye: Vec3, forward: Vec3, right: Vec3, sonarReady: Boolean = true): String {
        val goal = destination ?: exitTarget(eye)?.let { exitRoute[it] } ?:
            return if (stage == Stage.BLOOM) "鲸歌寻舱完成 · 鱼群回游，珊瑚绽放 · 可在菜单重玩" else ""
        val delta = goal - eye
        val degrees = (atan2(delta dot right, delta dot forward) * 57.296f).roundToInt()
        val turn = when {
            abs(degrees) <= 10 -> "正前"
            degrees < 0 -> "左转${-degrees}°"
            else -> "右转$degrees°"
        }
        val bearing = atan2(firstRay dot right, firstRay dot forward) * 57.296f
        val echo = "回声" + (if (bearing < 0) "左" else "右") + abs(bearing).roundToInt() + "°"
        val depth = if (delta.y > 0) "上浮" else "下潜"
        val nav = "$turn · ${delta.length().roundToInt()} 米 · $depth${abs(delta.y).roundToInt()} 米"
        if (waiting > 0) return "等待沉船回声 · ${(waiting * 10).roundToInt()/10f} 秒"
        return when (stage) {
            Stage.SANCTUARY, Stage.SECOND -> when (probeState(eye)) {
                ProbeState.Outside -> if (stage == Stage.SANCTUARY) "返回鲸尾 · $nav" else "$echo · 前往亮带 2/2 · $nav"
                ProbeState.TooClose -> "距首测点不足 3 米 · 继续向亮带中心游 · $nav"
                ProbeState.Narrow -> "回声夹角太小 · 向亮带中心移动 · $nav"
                is ProbeState.Ready -> when {
                    !sonarReady -> "声呐充能中 · 稍候"
                    stage == Stage.SANCTUARY -> "鲸歌寻舱  1/2 · 在鲸尾按扳机或 A 探测"
                    else -> "$echo · 水母亮带 2/2 · 再次探测"
                }
            }
            Stage.GUIDE -> if (waypoint < route.size-2) "已定位 · 跟随鲸歌 · $nav" else "穿过双灯舱门 · $nav"
            Stage.LISTEN -> (if (mistakes > 0) "再试一次" else "听鲸歌") +
                " · 铜灯$turn · " + if (beat == 0 || lightTime <= 0) "下单环低音 · 上双环高音" else if (pattern[beat-1]) "高音 · 上双环 · 右" else "低音 · 下单环 · 左"
            Stage.BLOOM -> if (following) "跟游出舱至亮区 · $nav" else "珊瑚绽放 · $nav · 可跟游出舱至亮区"
            Stage.REPLY -> {
                val key = if (assisted) "任一扳机或 A" else if (pattern[beat]) "右扳机 · 高" else "左扳机 · 低"
                val countdown = if (beat == 0) "现在开始" else {
                    val left = intervals[beat-1] - (clock - previousTap)
                    if (left > 0.18f) "等${(left*10).roundToInt()/10f}秒" else "现在按"
                }
                "回奏 ${beat+1}/3 · $key · $countdown"
            }
            else -> ""
        }
    }

    companion object {
        val sanctuary = Vec3(10f,-41.681446f,7f)
        val second = Vec3(8.1f,-39.7f,1.35f)
        fun ship(z: Float) = Viewpoints.SHIPWRECK_POSITION + Viewpoints.SHIPWRECK_ROTATION.rotate(Vec3(0f,-2.3f,z))
        val hold = ship(2.2f)
        val lamps = ship(-1.38f)
        val route = listOf(Vec3(18f,-25f,24f), Vec3(30f,-16f,30f), Vec3(47f,-20f,24f),
            Vec3(51f,-27f,13f), ship(8.5f), ship(6f), hold)
        private const val OPEN_LEG = 3
        private const val BEND = 1.3f
        private const val ARRIVAL = .46f
        val overlook = Vec3(27f,-15.5f,24f)
        // Retrace the entrance channel before rounding the submerged ridge.
        private val exitRoute = listOf(ship(3.4f), ship(6.2f), ship(8.5f),
            route[3], route[2], Vec3(35f,-14.7f,22f), Vec3(30f,-14.6f,22f), overlook)
        private val patterns = arrayOf(booleanArrayOf(false,true,false), booleanArrayOf(true,false,true))
        private val gaps = arrayOf(floatArrayOf(0.86f,1.34f), floatArrayOf(1.34f,0.86f))
    }
}
