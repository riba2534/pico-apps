package com.riba2534.stardrift.game

import kotlin.math.ceil

enum class Phase { TITLE, COUNTDOWN, RACING, FINISHED }

/** Owns all karts and the race state machine. Pure logic; rendering reads its state each frame. */
class Race(val track: Track = Track(), val totalLaps: Int = 3) {
    val player = Kart(0, isPlayer = true, colorIndex = 0)
    val rivals = listOf(
        Kart(1, isPlayer = false, colorIndex = 1),
        Kart(2, isPlayer = false, colorIndex = 2),
        Kart(3, isPlayer = false, colorIndex = 3),
    )
    val karts: List<Kart> = listOf(player) + rivals
    private val ais = listOf(KartAi(11, 0.93f), KartAi(23, 0.965f), KartAi(37, 0.99f))

    var phase = Phase.TITLE
        private set
    var countdown = 0f
        private set
    var raceTime = 0f
        private set
    var finishOrder = mutableListOf<Int>()
        private set
    var bestLap = Float.MAX_VALUE
        private set
    var lapStart = 0f
        private set
    private var lastCountShown = 0
    private var playerLaps = -1

    val events = ArrayList<GameEvent>()

    init {
        placeOnGrid()
    }

    fun placeOnGrid() {
        // 2x2 grid behind the start line
        val slots = listOf(-8f to -2.6f, -8f to 2.6f, -15f to -2.6f, -15f to 2.6f)
        val order = listOf(rivals[2], rivals[1], player, rivals[0])
        order.forEachIndexed { i, k -> k.reset(track, slots[i].first, slots[i].second) }
        raceTime = 0f
        finishOrder.clear()
        bestLap = Float.MAX_VALUE
        playerLaps = -1
    }

    fun startCountdown() {
        placeOnGrid()
        phase = Phase.COUNTDOWN
        countdown = 3.999f
        lastCountShown = 4
    }

    fun backToTitle() {
        placeOnGrid()
        phase = Phase.TITLE
    }

    fun update(dt: Float, playerInput: DriveInput) {
        events.clear()
        when (phase) {
            Phase.TITLE -> Unit
            Phase.COUNTDOWN -> {
                countdown -= dt
                val shown = ceil(countdown).toInt()
                if (shown != lastCountShown && shown in 1..3) events += GameEvent.CountdownTick(shown)
                lastCountShown = shown
                if (countdown <= 0f) {
                    phase = Phase.RACING
                    raceTime = 0f
                    lapStart = 0f
                    events += GameEvent.Go
                }
            }
            Phase.RACING, Phase.FINISHED -> stepKarts(dt, playerInput)
        }
    }

    private fun stepKarts(dt: Float, playerInput: DriveInput) {
        raceTime += dt
        val pin = if (player.finished) DriveInput(throttle = 0.6f, steer = 0f) else playerInput
        player.update(dt, if (player.finished) autopilot(player, dt) else pin, track, events)
        rivals.forEachIndexed { i, k ->
            k.update(dt, if (k.finished) autopilot(k, dt) else ais[i].drive(k, track, player, dt), track, events)
        }
        resolveKartContacts(karts, track, events)

        for (k in karts) {
            if (k.finished) continue
            val laps = k.completedLaps(track)
            if (k.isPlayer && laps > playerLaps) {
                if (playerLaps >= 0) {
                    val lapTime = raceTime - lapStart
                    if (lapTime < bestLap) bestLap = lapTime
                }
                lapStart = raceTime
                playerLaps = laps
                if (laps in 1 until totalLaps) events += GameEvent.Lap(k.id, laps + 1)
            }
            if (laps >= totalLaps) {
                k.finished = true
                k.finishTime = raceTime
                finishOrder += k.id
                k.place = finishOrder.size
                events += GameEvent.Finish(k.id, k.place)
                if (k.isPlayer) phase = Phase.FINISHED
            }
        }
        // live standings
        val running = karts.filter { !it.finished }.sortedByDescending { it.progress }
        running.forEachIndexed { i, k -> k.place = finishOrder.size + i + 1 }
    }

    private val autoAi = KartAi(5, 0.8f)
    private fun autopilot(k: Kart, dt: Float) = autoAi.drive(k, track, null, dt).copy(drift = false, nitroPressed = false)

    /** 1-based lap shown on the HUD. */
    fun playerLapDisplay(): Int = (player.completedLaps(track) + 1).coerceIn(1, totalLaps)
}
