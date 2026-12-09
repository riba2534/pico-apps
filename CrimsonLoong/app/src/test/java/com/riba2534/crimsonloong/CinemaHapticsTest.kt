package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.CinemaHapticsEngine
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.HapticFrameOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaHapticsTest {

    @Test
    fun all90SecondStoryBeatsFireWithinValidSdkBounds() {
        val engine = CinemaHapticsEngine()
        val out = HapticFrameOutput()
        val dt = 1f / 60f

        var totalLeft = 0
        var totalRight = 0
        var roarFired = false
        var strikeFired = false
        var beamSplitVerified = false
        var blastMaxFired = false
        var gongFired = false

        var t = 0f
        while (t < FilmBeats.DUR) {
            engine.update(
                dt = dt,
                filmTimeSec = t,
                playing = true,
                roarCharge = 0f,
                flightBoost = 0f,
                flightSpeedMps = 0f,
                pearlHeld = false,
                pearlGazeWeight = 0f,
                redDragonPan = 0f,
                out = out,
            )
            out.left?.let { p ->
                totalLeft++
                assertTrue("Left level out of [0,255]: ${p.level}", p.level in 0..255)
                assertTrue("Left freq out of [40,500]: ${p.frequencyHz}", p.frequencyHz in 40..500)
                assertTrue("Left duration out of [0,1000]: ${p.durationMs}", p.durationMs in 0..1000)
            }
            out.right?.let { p ->
                totalRight++
                assertTrue("Right level out of [0,255]: ${p.level}", p.level in 0..255)
                assertTrue("Right freq out of [40,500]: ${p.frequencyHz}", p.frequencyHz in 40..500)
                assertTrue("Right duration out of [0,1000]: ${p.durationMs}", p.durationMs in 0..1000)
            }

            if (t in 23.95f..24.4f && (out.left?.level ?: 0) >= 200) roarFired = true
            if (t in 27.4f..29.8f && (out.left?.frequencyHz ?: 0) >= 240) strikeFired = true
            if (t in FilmBeats.BEAM..FilmBeats.BLAST && out.left != null && out.right != null) {
                if (out.left!!.frequencyHz > out.right!!.frequencyHz + 100) {
                    beamSplitVerified = true
                }
            }
            if (t in FilmBeats.BLAST..(FilmBeats.BLAST + 0.3f) && (out.left?.level ?: 0) == 255) blastMaxFired = true
            if (t in FilmBeats.GONG..(FilmBeats.GONG + 0.3f) && (out.left?.level ?: 0) >= 180) gongFired = true

            t += dt
        }

        assertTrue("Expected rich left haptic coverage across 90s film (got $totalLeft)", totalLeft >= 40)
        assertTrue("Expected rich right haptic coverage across 90s film (got $totalRight)", totalRight >= 40)
        assertTrue("Crimson Roar beat should fire strong pulse", roarFired)
        assertTrue("OMEN lightning strike should fire crisp high-frequency pulse", strikeFired)
        assertTrue("BEAM duel must split high-freq frost (left) vs low-freq flame (right)", beamSplitVerified)
        assertTrue("BLAST supernova must fire peak level 255", blastMaxFired)
        assertTrue("GONG finale beat must fire resonant pulse", gongFired)
    }

    @Test
    fun perChannelThrottlingEnforcesMinimum70MsInterval() {
        val engine = CinemaHapticsEngine()
        val out = HapticFrameOutput()
        val dt = 1f / 90f // 11.1ms per frame

        var lastLeftSec = -10f
        var lastRightSec = -10f
        var now = 0f
        repeat(120) {
            engine.queueRoarBurst(power = 1.2f, stereoPan = 0f)
            engine.update(dt, 24.1f, true, 0.9f, 1.0f, 35f, true, 0.8f, 0f, out)
            if (out.left != null) {
                val gap = now - lastLeftSec
                assertTrue("Left channel violated 70ms throttle floor: gap=${gap * 1000f}ms", gap >= 0.066f)
                lastLeftSec = now
            }
            if (out.right != null) {
                val gap = now - lastRightSec
                assertTrue("Right channel violated 70ms throttle floor: gap=${gap * 1000f}ms", gap >= 0.066f)
                lastRightSec = now
            }
            now += dt
        }
    }

    @Test
    fun priorityPreemptionDisabledPausedSeekAndWraparound() {
        val engine = CinemaHapticsEngine()
        val out = HapticFrameOutput()

        // P0 miracle roar preempts P3 UI tick on same frame
        engine.queueButtonTick(isLeft = false)
        engine.queueRoarBurst(power = 1.3f, stereoPan = 0f)
        engine.update(0.016f, 10.0f, playing = false, 0f, 0f, 0f, false, 0f, 0f, out)
        assertNotNull(out.right)
        assertTrue("P0 roar must preempt P3 UI tick (got level=${out.right!!.level})", out.right!!.level >= 220)

        // Disabled engine outputs strictly nothing even when miracles queued
        engine.enabled = false
        engine.queueThunderStrike(isDualResonance = true)
        engine.update(0.10f, FilmBeats.BLAST, playing = true, 0.8f, 1f, 40f, true, 1f, 0f, out)
        assertNull(out.left)
        assertNull(out.right)

        // Re-enable, jump to t=60s: past beats (ROAR, CLASH2, SPLASH) must NOT fire retroactively!
        engine.enabled = true
        engine.onSeekOrChapterJump(60.0f)
        engine.update(0.10f, 60.0f, playing = true, 0f, 0f, 0f, false, 0f, 0f, out)
        assertNull("Seeking to 60s must not trigger historical beats", out.left)
        assertNull("Seeking to 60s must not trigger historical beats", out.right)

        // Paused film suppresses story beats but allows interactive roar
        engine.onSeekOrChapterJump(FilmBeats.BLAST - 0.02f)
        engine.update(0.10f, FilmBeats.BLAST, playing = false, 0f, 0f, 0f, false, 0f, 0f, out)
        assertNull("Paused story must stay silent", out.left)

        // 90s wraparound re-arms beats cleanly for next loop
        engine.onSeekOrChapterJump(89.5f)
        engine.update(0.10f, 89.6f, playing = true, 0f, 0f, 0f, false, 0f, 0f, out)
        engine.update(0.10f, 0.1f, playing = true, 0f, 0f, 0f, false, 0f, 0f, out)
        // Advance to ROAR at 24.0s on second loop
        var roarOnSecondLoop = false
        var t = 23.9f
        repeat(15) {
            engine.update(0.05f, t, playing = true, 0f, 0f, 0f, false, 0f, 0f, out)
            if ((out.left?.level ?: 0) >= 200) roarOnSecondLoop = true
            t += 0.05f
        }
        assertTrue("Wraparound must re-arm ROAR beat for next 90s cycle", roarOnSecondLoop)
        assertEquals(true, engine.enabled)
    }

    @Test
    fun continuousInteractionTexturesFireOnChargePearlAndWindBoost() {
        val engine = CinemaHapticsEngine()
        val out = HapticFrameOutput()

        // Roar charge ramps right hand while paused
        var chargePulses = 0
        repeat(15) {
            engine.update(0.03f, 5.0f, playing = false, roarCharge = 0.75f, flightBoost = 0f, flightSpeedMps = 0f, pearlHeld = false, pearlGazeWeight = 0f, redDragonPan = 0f, out = out)
            if (out.right != null) chargePulses++
        }
        assertTrue("Roar charge must emit tactile buildup pulses (got $chargePulses)", chargePulses >= 2)

        // Left-grip high-speed wind boost emits left airflow rumble & held pearl emits right resonance hum
        var windPulses = 0
        var pearlPulses = 0
        repeat(25) {
            engine.update(0.03f, 5.0f, playing = false, roarCharge = 0f, flightBoost = 0.9f, flightSpeedMps = 42f, pearlHeld = true, pearlGazeWeight = 0.8f, redDragonPan = 0f, out = out)
            if (out.left != null) windPulses++
            if (out.right != null) pearlPulses++
        }
        assertTrue("Wind boost must emit left airflow pulses (got $windPulses)", windPulses >= 3)
        assertTrue("Held pearl must emit right resonance pulses (got $pearlPulses)", pearlPulses >= 2)
    }
}
