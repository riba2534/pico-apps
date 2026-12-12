package com.riba2534.stardrift

import com.riba2534.stardrift.game.*
import org.junit.Assert.*
import org.junit.Test

class DriftPauseTest {
    private val gas = DriveInput(throttle = 1f)
    private val held = Buttons(HandLatch.GRIP, x = 0.65f, trigger = 1f)

    private fun charged(level: Int): Race {
        val race = Race()
        race.startCountdown(Mode.PRACTICE)
        repeat(270) { race.update(Race.STEP, DriveInput()) }
        val k = race.player
        while (k.chargeLevel < level && race.phase == Phase.RACING) {
            race.update(Race.STEP, gas.copy(steer = if (k.progress > 58f) 0.6f else 0f, drift = k.progress > 61f))
        }
        assertTrue(k.drifting && k.chargeLevel == level && k.wallContacts == 0 && race.firstTurbo == 0)
        return race
    }

    private enum class Stop { STICK, FOCUS, TRACKING, STALE, STALL }

    private fun interrupted(level: Int, stop: Stop, releaseWhilePaused: Boolean) {
        val race = charged(level)
        val k = race.player
        val right = HandLatch()
        val left = HandLatch()
        right.push(Buttons(), 0)
        right.push(held, 1)
        assertEquals(HandLatch.GRIP, right.take(2, true).pressed)
        left.push(Buttons(), 0)
        fun stick(time: Long) {
            left.push(Buttons(HandLatch.STICK), time)
            assertEquals(HandLatch.STICK, left.take(time, true).pressed)
            race.pause(!race.paused)
        }
        // Pending input between two physics steps must not survive an interruption.
        race.update(Race.STEP / 3, gas.copy(drift = true, nitroPressed = true))
        val before = race.raceTime
        when (stop) {
            Stop.STICK -> stick(3)
            Stop.FOCUS -> race.pause(true)
            Stop.TRACKING, Stop.STALE -> {
                val lost = right.take(400, stop == Stop.STALE)
                assertTrue(lost.lost)
                race.pause(lost.lost)
            }
            Stop.STALL -> race.update(0.51f, DriveInput())
        }
        assertTrue(race.paused)
        val cleared = !k.drifting && k.chargeLevel == 0 && k.driftTime == 0f && k.driftDir == 0f
        left.reset()
        right.reset()
        right.push(if (releaseWhilePaused) Buttons() else held, 410)
        left.push(Buttons(), 410)
        race.update(1f, DriveInput())
        assertEquals(before, race.raceTime, 0f)
        stick(420)
        assertFalse(race.paused)
        left.reset()
        right.reset()
        repeat(20) { i ->
            val now = 430L + i * 11
            right.push(if (releaseWhilePaused) Buttons() else held, now)
            val frame = right.take(now, true)
            assertEquals(Buttons(), frame.buttons)
            assertEquals(0, frame.pressed)
            race.update(Race.STEP, DriveInput(drift = frame.buttons.down and HandLatch.GRIP != 0))
            if (i == 0) println("resume stop=$stop level=$level released=$releaseWhilePaused events=${race.events} " +
                "firstTurbo=${race.firstTurbo} boost=${k.boostTime} walls=${k.wallContacts}")
            assertFalse(race.events.any { it is GameEvent.MiniTurbo || it is GameEvent.DriftEnd })
            assertEquals(0, race.firstTurbo)
            assertEquals(0f, k.boostTime, 0f)
        }
        assertTrue(cleared)
        assertFalse(k.drifting)
        while (race.phase == Phase.RACING) race.update(Race.STEP, gas)
        assertEquals(Phase.FINISHED, race.phase)
        assertEquals(0, race.firstTurbo)
    }

    @Test fun heldThroughPauseTierOne() = interrupted(1, Stop.STICK, false)
    @Test fun heldThroughPauseTierTwo() = interrupted(2, Stop.STICK, false)
    @Test fun heldThroughPauseTierThree() = interrupted(3, Stop.STICK, false)

    @Test fun releasedWhilePausedDoesNotPassPractice() {
        for (level in 1..3) interrupted(level, Stop.STICK, true)
    }

    @Test fun focusLossAndDisconnectedControllersCancelAllTiers() {
        for (stop in Stop.entries - Stop.STICK) for (level in 1..3) for (released in listOf(false, true)) {
            interrupted(level, stop, released)
        }
    }

    @Test fun validReleaseFiresOnceAndEarnedBoostSurvivesPause() {
        for (level in 1..3) {
            val race = charged(level)
            val k = race.player
            race.update(Race.STEP, gas)
            assertEquals(listOf(GameEvent.MiniTurbo(0, level)), race.events.filterIsInstance<GameEvent.MiniTurbo>())
            assertEquals(level, race.firstTurbo)
            val reward = k.boostTime
            assertEquals(listOf(0.6f, 1f, 1.5f)[level - 1], reward, 0f)
            race.pause(true)
            race.update(3f, DriveInput())
            assertEquals(reward, k.boostTime, 0f)
            race.pause(false)
            race.update(Race.STEP, gas)
            assertEquals(reward - Race.STEP, k.boostTime, 1e-6f)
            assertTrue(race.events.none { it is GameEvent.MiniTurbo })
            assertEquals(level, race.firstTurbo)
        }
    }

    @Test fun pauseDuringAnotherDriftKeepsThePreviousRewardAndNitro() {
        val race = charged(1)
        val k = race.player
        race.update(Race.STEP, gas)
        k.nitroCount = 1
        race.update(Race.STEP, gas.copy(steer = 0.6f, drift = true, nitroPressed = true))
        assertTrue(k.drifting && k.boostTime > 0 && k.nitroTime > 0)
        val boost = k.boostTime
        val nitro = k.nitroTime
        val gauge = k.nitroGauge
        race.pause(true)
        race.pause(true)
        assertFalse(k.drifting)
        assertEquals(0f, k.hop, 0f)
        assertEquals(boost, k.boostTime, 0f)
        assertEquals(nitro, k.nitroTime, 0f)
        assertEquals(gauge, k.nitroGauge, 0f)
        assertEquals(1, race.firstTurbo)
        race.pause(false)
        repeat(4) { race.update(Race.STEP, gas.copy(steer = 0.6f, drift = true)) }
        assertFalse(k.drifting)
        race.update(Race.STEP, gas)
        race.update(Race.STEP, gas.copy(steer = 0.6f, drift = true))
        assertTrue(k.drifting)
    }

    @Test fun demoDriverKeepsItsDriftAcrossPause() {
        val race = Race()
        race.startCountdown(Mode.DEMO)
        while (race.firstTurbo == 0 && race.player.chargeLevel == 0 && race.phase != Phase.FINISHED) {
            race.update(Race.STEP, DriveInput())
        }
        val time = race.player.driftTime
        assertTrue(time > 0f)
        race.pause(true)
        race.pause(false)
        assertTrue(race.player.drifting)
        assertEquals(time, race.player.driftTime, 0f)
    }
}
