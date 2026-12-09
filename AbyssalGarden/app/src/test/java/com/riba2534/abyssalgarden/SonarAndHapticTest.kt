package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.ControllerSide
import com.riba2534.abyssalgarden.garden.HapticChoreographer
import com.riba2534.abyssalgarden.garden.HapticPulse
import com.riba2534.abyssalgarden.garden.MantaOrbit
import com.riba2534.abyssalgarden.garden.SonarEchoEvent
import com.riba2534.abyssalgarden.garden.SonarEchoKind
import com.riba2534.abyssalgarden.garden.SonarSystem
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonarAndHapticTest {

    @Test
    fun sonarDualSlotsExpandIndependentlyEnforceCooldownAndExpireCleanly() {
        val sonar = SonarSystem()
        val mantas = Array(MantaOrbit.SPECS.size) { Vec3(999f, -10f, 999f) }
        val echoes = mutableListOf<SonarEchoEvent>()

        // Launch right wave, verify per-hand cooldown blocks immediate second right launch
        assertTrue(sonar.trigger(ControllerSide.RIGHT, Vec3(10f, -40f, 7f), inVioletZone = false))
        assertFalse(sonar.trigger(ControllerSide.RIGHT, Vec3(10f, -40f, 7f), inVioletZone = false))
        // Left hand can launch concurrently into slot 1!
        assertTrue(sonar.trigger(ControllerSide.LEFT, Vec3(8f, -40f, 6f), inVioletZone = true))
        assertTrue(sonar.slots[0].active && sonar.slots[1].active)

        // Advance 1 second -> radius ~ 0.25 + 16.5 = 16.75m, both slots active and smooth strength > 0
        repeat(50) { sonar.step(0.02f, mantas, echoes) }
        assertEquals(16.75f, sonar.slots[0].radius, 0.35f)
        assertTrue(sonar.slots[0].strength > 0.2f)
        // Per-hand cooldown (0.65s) has cleared
        assertTrue(sonar.isReady(ControllerSide.RIGHT))

        // Advance past full 3.8s lifetime -> both waves cleanly deactivate
        repeat(160) { sonar.step(0.02f, mantas, echoes) }
        assertFalse(sonar.slots[0].active)
        assertFalse(sonar.slots[1].active)
    }

    @Test
    fun sonarWavefrontTriggersDelayedJellyfishAndMantaEchoesAndExcitesMantas() {
        val sonar = SonarSystem()
        val vp1 = Viewpoints.buildAll().first().position
        val mantaPos = Array(MantaOrbit.SPECS.size) { i ->
            if (i == 0) vp1 + Vec3(0f, 12f, 0f) else Vec3(200f, -20f, 200f)
        }
        val echoes = mutableListOf<SonarEchoEvent>()

        assertTrue(sonar.trigger(ControllerSide.RIGHT, vp1, inVioletZone = false))
        var sawJellyEcho = false
        var sawMantaEcho = false
        repeat(80) {
            sonar.step(0.02f, mantaPos, echoes)
            for (e in echoes) {
                if (e.kind == SonarEchoKind.JELLYFISH) sawJellyEcho = true
                if (e.kind == SonarEchoKind.MANTA) sawMantaEcho = true
            }
        }
        assertTrue("Expected delayed jellyfish cluster echo near VP1", sawJellyEcho)
        assertTrue("Expected manta echo at 12m distance", sawMantaEcho)
        assertTrue("Expected Manta #0 excitement > 0.3", sonar.mantaExcitement[0] > 0.3f)

        // Verify MantaOrbit reflects excitement with graceful lift and valid normalized quaternion
        val calm = MantaOrbit.evaluate(MantaOrbit.SPECS[0], 5f, excitement = 0f)
        val excited = MantaOrbit.evaluate(MantaOrbit.SPECS[0], 5f, excitement = 1f)
        assertTrue("Excited manta should glide slightly higher", excited.position.y > calm.position.y + 0.5f)
        assertTrue(excited.rotation.isValidFinite())
    }

    @Test
    fun hapticChoreographerClampsBoundsSchedulesTwoStageSonarAndModulatesMotion() {
        // SDK 6.3.4 legal bounds clamping
        val extreme = HapticPulse(ControllerSide.LEFT, level = 999, frequencyHz = 5, durationMs = 5000).clamped()
        assertEquals(255, extreme.level)
        assertEquals(40, extreme.frequencyHz)
        assertEquals(1000, extreme.durationMs)

        val haptics = HapticChoreographer()
        val out = mutableListOf<HapticPulse>()

        // Two-stage sonar launch: immediate strong pulse + delayed 65ms after-ripple
        haptics.triggerSonarLaunch(ControllerSide.RIGHT)
        haptics.step(0.02f, 0f, 0f, 0f, false, false, out)
        assertEquals(1, out.size)
        assertEquals(ControllerSide.RIGHT, out[0].side)
        assertTrue(out[0].level >= 100)

        var sawAfterRipple = false
        repeat(6) {
            haptics.step(0.02f, 0f, 0f, 0f, false, false, out)
            if (out.any { it.side == ControllerSide.RIGHT && it.frequencyHz >= 220 }) {
                sawAfterRipple = true
            }
        }
        assertTrue("Expected delayed sonar after-ripple pulse", sawAfterRipple)

        // Sprint engage emits surge + sustained pulse rhythm on gripping hand
        var sprintPulses = 0
        repeat(20) {
            haptics.step(0.02f, 18f, 0f, 1f, leftGripping = true, rightGripping = false, outPulses = out)
            sprintPulses += out.count { it.side == ControllerSide.LEFT }
        }
        assertTrue("Expected sprint launch + sustained fluid pulses (>=2), got $sprintPulses", sprintPulses >= 2)

        // Buoyancy ascent pulses right hand, descent pulses left hand
        var ascendRight = 0
        repeat(20) {
            haptics.step(0.02f, 4f, +3.5f, 0f, false, false, out)
            ascendRight += out.count { it.side == ControllerSide.RIGHT }
        }
        assertTrue("Expected right-hand buoyancy tick on ascent", ascendRight >= 1)

        var descendLeft = 0
        repeat(20) {
            haptics.step(0.02f, 4f, -3.5f, 0f, false, false, out)
            descendLeft += out.count { it.side == ControllerSide.LEFT }
        }
        assertTrue("Expected left-hand buoyancy tick on descent", descendLeft >= 1)
    }
}
