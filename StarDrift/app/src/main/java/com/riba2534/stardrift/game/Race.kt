package com.riba2534.stardrift.game

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

enum class Phase { TITLE, COUNTDOWN, RACING, FINISHED }
enum class Mode { RACE, PRACTICE, DEMO }

/** Deterministic fixed-step physics. The caller supplies untruncated monotonic elapsed seconds. */
class Race(val track: Track = Track(), val totalLaps: Int = 3) {
    val player = Kart(0, true, 0)
    val rivals = List(3) { Kart(it + 1, false, it + 1) }
    val karts = listOf(player) + rivals
    private val ais = listOf(KartAi(3, 0.97f), KartAi(11, 0.93f), KartAi(23, 0.965f), KartAi(37, 0.99f))
    private val previous = FloatArray(karts.size)
    private val crossings = ArrayList<Kart>(4)
    var phase = Phase.TITLE
        private set
    var mode = Mode.RACE
        private set
    var paused = false
        private set
    var countdown = 0f
        private set
    var raceTime = 0f
        private set
    val finishOrder = ArrayList<Int>(4)
    var bestLap = Float.MAX_VALUE
        private set
    var lapStart = 0f
        private set
    var record: LapRecord? = null
    var sectorNotice = ""
        private set
    val sectors = FloatArray(3)
    val lastSectors = FloatArray(3)
    var firstTurbo = 0
        private set
    var driving = DriveInput()
        private set
    private var sector = 0
    private var sectorStart = 0f
    private var sectorUntil = 0f
    private val recording = ArrayList<GhostPoint>()
    private var playerLaps = -1
    private var ticks = 0
    private var carry = 0.0
    private var pendingNitro = false
    private var pendingGrip = false
    val events = ArrayList<GameEvent>()

    init { placeOnGrid() }

    private fun placeOnGrid() {
        player.reset(track, -15f, if (mode == Mode.PRACTICE) 0f else -2.6f)
        rivals[0].reset(track, -15f, 2.6f)
        rivals[1].reset(track, -8f, 2.6f)
        rivals[2].reset(track, -8f, -2.6f)
        ais.forEach { it.reset() }
        events.clear()
        crossings.clear()
        finishOrder.clear()
        bestLap = Float.MAX_VALUE
        recording.clear()
        playerLaps = -1
        raceTime = 0f
        lapStart = 0f
        ticks = 0
        carry = 0.0
        paused = false
        pendingNitro = false
        pendingGrip = false
        driving = DriveInput()
        countdown = 0f
        sector = 0
        sectorNotice = ""
        sectorUntil = 0f
        sectorStart = 0f
        sectors.fill(0f)
        lastSectors.fill(0f)
        firstTurbo = 0
        standings()
    }

    fun startCountdown(selected: Mode = Mode.RACE) {
        mode = selected
        placeOnGrid()
        phase = Phase.COUNTDOWN
        countdown = 3f
    }

    fun backToTitle() {
        mode = Mode.RACE
        placeOnGrid()
        phase = Phase.TITLE
    }

    fun pause(on: Boolean) {
        if (phase != Phase.COUNTDOWN && phase != Phase.RACING) return
        if (on && mode != Mode.DEMO) player.cancelDrift()
        paused = on
        events.clear()
        pendingNitro = false
        pendingGrip = false
        driving = DriveInput()
    }

    fun update(dt: Float, playerInput: DriveInput) {
        events.clear()
        if (phase == Phase.TITLE || paused || !dt.isFinite() || dt <= 0f) return
        if (dt > 0.5f) {
            pause(true)
            return
        }
        pendingNitro = pendingNitro || playerInput.nitroPressed
        pendingGrip = pendingGrip || playerInput.drift
        carry += dt.toDouble()
        while (carry + 1e-9 >= 1.0 / HZ) {
            carry -= 1.0 / HZ
            if (phase == Phase.COUNTDOWN) {
                val old = ceil(countdown).toInt()
                countdown = 3f - ++ticks / HZ.toFloat()
                val shown = ceil(countdown).toInt()
                if (ticks == 1 || shown != old && shown > 0) events += GameEvent.CountdownTick(shown)
                if (countdown <= 0f) {
                    phase = Phase.RACING
                    ticks = 0
                    events += GameEvent.Go
                }
            } else if (phase == Phase.RACING || (mode != Mode.PRACTICE && finishOrder.size < karts.size)) {
                val intent = if (pendingNitro != playerInput.nitroPressed || pendingGrip && !playerInput.drift)
                    playerInput.copy(nitroPressed = pendingNitro, drift = pendingGrip || playerInput.drift)
                else playerInput
                stepKarts(intent)
            }
            pendingNitro = false
            pendingGrip = false
        }
    }

    private fun stepKarts(input: DriveInput) {
        raceTime = ++ticks / HZ.toFloat()
        if (raceTime > sectorUntil) sectorNotice = ""
        previous[0] = player.progress
        driving = when {
            player.finished -> DriveInput()
            mode == Mode.DEMO -> ais[0].drive(player, track, null, STEP)
            mode == Mode.PRACTICE -> practice(input)
            else -> input
        }
        if (!player.finished) player.update(STEP, driving, track, events)
        if (mode != Mode.PRACTICE) {
            for (i in rivals.indices) {
                val k = rivals[i]
                previous[k.id] = k.progress
                if (!k.finished) k.update(STEP, ais[k.id].drive(k, track, player, STEP), track, events)
            }
            resolveKartContacts(karts, track, events)
        }
        if (firstTurbo == 0) for (i in events.indices) {
            val e = events[i]
            if (e is GameEvent.MiniTurbo && e.kartId == 0 && (mode != Mode.PRACTICE || player.progress >= 55f))
                firstTurbo = e.level
        }
        if (mode == Mode.PRACTICE) {
            if (player.progress >= 165f || raceTime >= 30f) {
                player.finished = true
                player.finishTime = raceTime
                phase = Phase.FINISHED
            }
            return
        }
        if (!player.finished) timeLap()
        crossings.clear()
        for (i in karts.indices) {
            val k = karts[i]
            if (k.finished || k.progress < track.length * totalLaps) continue
            k.finishTime = crossing(k, track.length * totalLaps)
            k.finished = true
            crossings += k
        }
        if (crossings.size > 1) crossings.sortBy { it.finishTime }
        for (i in crossings.indices) {
            val k = crossings[i]
            finishOrder += k.id
            k.place = finishOrder.size
            events += GameEvent.Finish(k.id, k.place)
            if (k.isPlayer) phase = Phase.FINISHED
        }
        standings()
    }

    /** Narrow training assist. The driver supplies throttle, direction, grip and release. */
    private fun practice(input: DriveInput): DriveInput {
        val assist = ais[0].drive(player, track, null, STEP)
        val approach = player.progress < 58f
        val steer = when {
            approach -> assist.steer + 0.15f * input.steer
            input.drift && !player.drifting && input.steer > Kart.DRIFT_STEER -> input.steer
            else -> (assist.steer * 0.92f + input.steer * 0.08f).coerceIn(-1f, 1f)
        }
        return input.copy(throttle = if (player.v > 21f) 0f else input.throttle, steer = steer,
            drift = !approach && input.drift && (player.drifting || input.steer > Kart.DRIFT_STEER))
    }

    private fun crossing(k: Kart, line: Float): Float {
        val delta = k.progress - previous[k.id]
        return if (delta <= 0f) raceTime else raceTime - STEP * ((k.progress - line) / delta).coerceIn(0f, 1f)
    }

    private fun timeLap() {
        if (playerLaps == -1 && player.progress >= 0f) {
            playerLaps = 0
            startLap(crossing(player, 0f))
        }
        if (playerLaps < 0) return
        val end = (playerLaps + 1) * track.length
        val line = if (sector == 2) end else track.length * (playerLaps + (sector + 1) / 3f)
        if (player.progress >= line) {
            val at = crossing(player, line)
            sectors[sector] = at - sectorStart
            sectorStart = at
            val delta = record?.let { sectors[sector] - it.sectors[sector] }
            // The instrument atlas contains ASCII digits, signs, spaces and a decimal point.
            sectorNotice = "第 ${sector + 1} 段 %.2f 秒".format(Locale.ROOT, sectors[sector]) +
                if (delta != null && mode == Mode.RACE) "  %+.2f".format(Locale.ROOT, delta) else ""
            sectorUntil = raceTime + 2f
            if (++sector == 3) {
                val lap = at - lapStart
                bestLap = minOf(lap, bestLap)
                sectors.copyInto(lastSectors)
                if (mode == Mode.RACE && lap < (record?.seconds ?: Float.MAX_VALUE) &&
                    recording.size < LapRecord.MAX_POINTS) {
                    recording += GhostPoint(lap, track.length, player.d, player.visualYaw)
                    record = LapRecord(lap, sectors.toList(), recording.toList())
                }
                playerLaps++
                if (playerLaps < totalLaps) {
                    events += GameEvent.Lap(0, playerLaps + 1)
                    startLap(at)
                }
            }
        }
        if (mode == Mode.RACE && playerLaps < totalLaps && recording.size < LapRecord.MAX_POINTS &&
            raceTime - lapStart - recording.last().seconds >= 0.06f) {
            recording += GhostPoint(raceTime - lapStart, player.progress - playerLaps * track.length, player.d, player.visualYaw)
        }
    }

    private fun startLap(at: Float) {
        lapStart = at
        sectorStart = at
        sector = 0
        sectors.fill(0f)
        recording.clear()
        if (mode == Mode.RACE) recording += GhostPoint(0f, 0f, player.d, player.visualYaw)
    }

    fun ghost(): GhostPoint? = if (mode == Mode.RACE && playerLaps >= 0 && !player.finished)
        record?.at(raceTime - lapStart) else null

    private fun standings() {
        for (i in karts.indices) {
            val k = karts[i]
            if (k.finished) continue
            k.place = 1 + finishOrder.size
            for (j in karts.indices) {
                val other = karts[j]
                if (!other.finished && (other.progress > k.progress || other.progress == k.progress && j > i)) k.place++
            }
        }
    }

    fun hint(input: DriveInput): String = when {
        mode == Mode.DEMO -> "模拟驾驶回放  ·  左摇杆按下暂停"
        phase == Phase.COUNTDOWN -> "右扳机加速  ·  左右推摇杆转向"
        mode == Mode.PRACTICE && firstTurbo > 0 -> "小喷成功  ·  继续驶过练习终点"
        player.drifting && player.chargeLevel > 0 -> "已集气 ${player.chargeLevel} 档  ·  松握把喷射"
        player.drifting -> "保持握把  ·  等第一格亮起"
        player.v <= Kart.DRIFT_SPEED -> "扣右扳机  ·  加速到 44 km/h"
        mode == Mode.PRACTICE && player.progress < 58f -> "前方右弯  ·  保持油门，等转向提示"
        mode == Mode.PRACTICE && input.steer <= Kart.DRIFT_STEER -> "向右推摇杆至少四成"
        firstTurbo > 0 && player.nitroCount > 0 -> "按 A 或 X 使用氮气"
        firstTurbo > 0 -> ""
        abs(input.steer) <= Kart.DRIFT_STEER -> "入弯时横推任意摇杆至少四成"
        !input.drift -> "保持转向  ·  捏住侧面握把"
        else -> "松开握把后再捏住"
    }

    fun playerLapDisplay() = (playerLaps + 1).coerceIn(1, totalLaps)

    fun lastSectorTimes() = lastSectors.joinToString("  /  ") { "%.2f".format(Locale.ROOT, it) }

    companion object {
        const val HZ = 90
        const val STEP = 1f / HZ
    }
}
