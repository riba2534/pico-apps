package com.riba2534.stardrift

import com.riba2534.stardrift.game.DriveInput
import com.riba2534.stardrift.game.GameEvent
import com.riba2534.stardrift.game.Kart
import com.riba2534.stardrift.game.KartAi
import com.riba2534.stardrift.game.Phase
import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Race
import com.riba2534.stardrift.game.Track
import com.riba2534.stardrift.game.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GameLogicTest {
    private val track = Track()

    @Test
    fun trackIsClosedAndFramesOrthonormal() {
        assertTrue("track length ${track.length}", track.length in 600f..1500f)
        val first = track.samples.first().pos
        val last = track.samples.last().pos
        assertTrue("loop gap", (first - last).length() < track.step * 1.5f)
        for (smp in track.samples) {
            assertEquals(1f, smp.forward.length(), 1e-3f)
            assertEquals(0f, smp.forward dot smp.right, 1e-2f)
            assertEquals(0f, smp.forward dot smp.up, 1e-2f)
            assertTrue("up points up", smp.up.y > 0.9f)
        }
    }

    @Test
    fun startDirectionFacesMinusZ() {
        val f = track.sampleAt(5f).forward
        assertTrue("forward=$f", f.z < -0.9f)
        // right vector should be +X when facing -Z
        assertTrue(track.sampleAt(5f).right.x > 0.9f)
    }

    @Test
    fun lookRotationMapsMinusZToForward() {
        val fwd = Vec3(1f, 0f, -1f).normalized()
        val q = Quat.lookRotation(fwd, Vec3.UP)
        val mapped = q.rotate(Vec3(0f, 0f, -1f))
        assertEquals(0f, (mapped - fwd).length(), 1e-4f)
    }

    @Test
    fun aiCompletesRaceWithoutLeavingTrack() {
        val race = Race(track)
        race.startCountdown()
        val ai = KartAi(3, 0.95f)
        var t = 0f
        val dt = 1f / 72f
        while (race.phase != Phase.FINISHED && t < 400f) {
            race.update(dt, ai.drive(race.player, track, null, dt))
            for (k in race.karts) assertTrue("kart ${k.id} off track d=${k.d}", abs(k.d) <= track.halfWidth)
            t += dt
        }
        println("STATS length=${track.length} raceTime=$t bestLap=${race.bestLap} order=${race.finishOrder} playerPlace=${race.player.place}")
        assertEquals(Phase.FINISHED, race.phase)
        assertTrue("race took $t s", t in 40f..300f)
        assertTrue(race.bestLap < 120f)
    }

    @Test
    fun driftChargesThreeLevelsAndReleasesMiniTurbo() {
        val kart = Kart(0, true, 0)
        kart.reset(track, 0f, 0f)
        kart.v = 30f
        val events = mutableListOf<GameEvent>()
        repeat((3.2f * 72).toInt()) {
            kart.update(1f / 72f, DriveInput(throttle = 1f, steer = 0.8f, drift = true), track, events)
            kart.d = 0f // keep it in the middle so walls don't cancel the drift
        }
        val levels = events.filterIsInstance<GameEvent.ChargeLevel>().map { it.level }
        assertEquals(listOf(1, 2, 3), levels)
        kart.update(1f / 72f, DriveInput(throttle = 1f), track, events)
        assertTrue(events.any { it is GameEvent.MiniTurbo && it.level == 3 })
        assertTrue(kart.boostTime > 1f)
    }

    @Test
    fun wallHitSlowsKartAndClamps() {
        val kart = Kart(0, true, 0)
        kart.reset(track, 20f, 0f)
        kart.v = 30f
        kart.phi = -0.6f
        kart.psi = -0.6f
        val events = mutableListOf<GameEvent>()
        repeat(72) { kart.update(1f / 72f, DriveInput(throttle = 0f), track, events) }
        assertTrue(events.any { it is GameEvent.Hit })
        assertTrue(abs(kart.d) <= track.halfWidth - 1.1f + 1e-3f)
        assertTrue(kart.v < 30f)
    }

    @Test
    fun nitroNeedsCharges() {
        val kart = Kart(0, true, 0)
        kart.reset(track, 0f, 0f)
        val events = mutableListOf<GameEvent>()
        kart.update(1f / 72f, DriveInput(nitroPressed = true), track, events)
        assertTrue(events.none { it is GameEvent.Nitro })
        kart.nitroCount = 1
        kart.update(1f / 72f, DriveInput(nitroPressed = true), track, events)
        assertTrue(events.any { it is GameEvent.Nitro })
        assertEquals(0, kart.nitroCount)
    }
}
