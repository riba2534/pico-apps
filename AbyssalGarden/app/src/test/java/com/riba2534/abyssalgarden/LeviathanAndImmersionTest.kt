package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.audio.AbyssalSoundSynthesizer
import com.riba2534.abyssalgarden.garden.ControllerSide
import com.riba2534.abyssalgarden.garden.LeviathanOrbit
import com.riba2534.abyssalgarden.garden.MantaOrbit
import com.riba2534.abyssalgarden.garden.SonarEchoEvent
import com.riba2534.abyssalgarden.garden.SonarEchoKind
import com.riba2534.abyssalgarden.garden.SonarSystem
import com.riba2534.abyssalgarden.garden.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class LeviathanAndImmersionTest {

    @Test
    fun leviathanOrbitIsSmoothPeriodicOpenWaterAndRespondsToExcitement() {
        val samples = 180
        var prev = LeviathanOrbit.evaluate(0f).position
        val start = prev
        for (i in 1..samples) {
            val t = LeviathanOrbit.PERIOD_SEC * (i.toFloat() / samples)
            val pose = LeviathanOrbit.evaluate(t)
            assertTrue("Position must be finite at t=$t", pose.position.isFinite())
            assertTrue("Rotation must be valid finite quat at t=$t", pose.rotation.isValidFinite())
            val qLen = sqrt(
                pose.rotation.x * pose.rotation.x +
                    pose.rotation.y * pose.rotation.y +
                    pose.rotation.z * pose.rotation.z +
                    pose.rotation.w * pose.rotation.w,
            )
            assertEquals("Quaternion should be unit length", 1f, qLen, 1e-3f)
            // Forward vector (+Z rotated by pose.rotation) should align with pose.forward
            val rotFwd = pose.rotation.rotate(Vec3(0f, 0f, 1f))
            assertTrue("Mesh +Z should align with travel forward (dot=${rotFwd dot pose.forward})", (rotFwd dot pose.forward) > 0.98f)
            // Stays safely beneath water surface (y < -4m) and well above canyon floor (y > -22m)
            assertTrue("Leviathan depth y=${pose.position.y} should stay in pelagic band", pose.position.y in -22f..-4f)
            // Smooth step without jumps
            val stepDist = (pose.position - prev).length()
            assertTrue("Step distance $stepDist should be smooth (< 4m)", stepDist < 4.0f)
            prev = pose.position
        }
        // Closed orbit returns smoothly near start (modulo bobbing sine)
        val endHorizontalDist = sqrt(
            (prev.x - start.x) * (prev.x - start.x) +
                (prev.z - start.z) * (prev.z - start.z),
        )
        assertTrue("Closed orbit should return to start XZ (dist=$endHorizontalDist)", endHorizontalDist < 0.25f)

        // Sonar excitement gracefully lifts the Leviathan
        val calm = LeviathanOrbit.evaluate(12f, excitement = 0f)
        val excited = LeviathanOrbit.evaluate(12f, excitement = 1f)
        assertTrue("Excited Leviathan should rise gracefully", excited.position.y > calm.position.y + 1.0f)
    }

    @Test
    fun proximityHelpersComputeAccurateStereoPanAndDistanceAttenuation() {
        val out = LeviathanOrbit.ProximityResult()
        val listener = Vec3(0f, -40f, 0f)
        val right = Vec3(1f, 0f, 0f)

        // Source directly to the right at mid-range -> positive pan and mid proximity
        LeviathanOrbit.evaluateSingleProximity(
            source = Vec3(10f, -40f, 0f),
            listenerPos = listener,
            listenerRight = right,
            nearDist = 4f,
            farDist = 20f,
            out = out,
        )
        assertEquals(10f, out.distanceMeters, 1e-3f)
        assertTrue("Expected positive proximity in mid range, got ${out.proximity01}", out.proximity01 in 0.4f..0.9f)
        assertTrue("Expected right-ear positive pan, got ${out.pan}", out.pan > 0.7f)

        // Source to the left -> negative pan
        LeviathanOrbit.evaluateSingleProximity(
            source = Vec3(-6f, -40f, 0f),
            listenerPos = listener,
            listenerRight = right,
            nearDist = 4f,
            farDist = 20f,
            out = out,
        )
        assertTrue("Expected left-ear negative pan, got ${out.pan}", out.pan < -0.7f)

        // Nearest hydrothermal vent selection picks the closest vent with valid coordinates
        val targetVent = LeviathanOrbit.HYDROTHERMAL_VENTS[0]
        LeviathanOrbit.evaluateNearestProximity(
            sources = LeviathanOrbit.HYDROTHERMAL_VENTS,
            listenerPos = targetVent + Vec3(-4f, 0f, 0f),
            listenerRight = right,
            nearDist = 3f,
            farDist = 20f,
            out = out,
        )
        assertEquals(4f, out.distanceMeters, 1e-2f)
        assertTrue("Near vent should have strong proximity (> 0.9)", out.proximity01 > 0.9f)
        assertTrue("Vent to listener's right should pan right", out.pan > 0.7f)
    }

    @Test
    fun sonarWavefrontTriggersLeviathanResonanceEchoAndExcitement() {
        val sonar = SonarSystem()
        val origin = Vec3(0f, -38f, -10f)
        val leviathanPos = origin + Vec3(0f, 22f, 0f) // 22m overhead (within 60m LEVIATHAN_ECHO_RANGE_M)
        val farMantas = Array(MantaOrbit.SPECS.size) { Vec3(300f, -10f, 300f) }
        val echoes = mutableListOf<SonarEchoEvent>()

        assertTrue(sonar.trigger(ControllerSide.LEFT, origin, inVioletZone = false))
        var leviathanEchoCount = 0
        repeat(120) {
            sonar.step(0.02f, farMantas, echoes, leviathanPosition = leviathanPos)
            for (e in echoes) {
                if (e.kind == SonarEchoKind.LEVIATHAN) {
                    leviathanEchoCount++
                    assertEquals(22f, e.distanceMeters, 0.5f)
                }
            }
        }
        assertEquals("Expected exactly one Leviathan echo per sonar wave", 1, leviathanEchoCount)
        assertTrue("Expected Leviathan excitement > 0.4 after echo", sonar.leviathanExcitement > 0.4f)
        assertEquals("Expected 23 curated hero jellyfish landmarks", 23, sonar.jellyfishPositions.size)

        // Excitement decays monotonically and snaps cleanly to 0 after ~6.5 time constants (tau=4.5s)
        val peakExcite = sonar.leviathanExcitement
        repeat(200) { sonar.step(0.05f, farMantas, echoes, leviathanPosition = leviathanPos) }
        assertTrue("Expected monotonic decay after 10s", sonar.leviathanExcitement < peakExcite * 0.20f)
        repeat(450) { sonar.step(0.05f, farMantas, echoes, leviathanPosition = leviathanPos) }
        assertEquals(0f, sonar.leviathanExcitement, 1e-3f)
    }

    @Test
    fun spatialAudioLayersAddBoundedStereoEnergyForLeviathanVentsAndJellyfish() {
        val baseSynth = AbyssalSoundSynthesizer(sampleRate = 24000, seed = 777L)
        val activeSynth = AbyssalSoundSynthesizer(sampleRate = 24000, seed = 777L)
        val baseBuf = ShortArray(4096 * 2)
        val activeBuf = ShortArray(4096 * 2)

        // Activate all 3 new spatial proximity soundscape layers + Leviathan sonar response call
        activeSynth.targetLeviathanProx01 = 0.95f
        activeSynth.targetLeviathanPan = 0.55f
        activeSynth.targetVentProx01 = 0.90f
        activeSynth.targetVentPan = -0.50f
        activeSynth.targetJellyProx01 = 0.85f
        activeSynth.targetJellyPan = 0.40f
        activeSynth.triggerLeviathanCall(pan = 0.55f, isSonarResponse = true)

        var baseEnergy = 0.0
        var activeEnergy = 0.0
        var activePeak = 0
        var leftEnergy = 0.0
        var rightEnergy = 0.0
        repeat(6) {
            baseSynth.renderStereoPcm16(baseBuf, 4096)
            activeSynth.renderStereoPcm16(activeBuf, 4096)
            for (i in 0 until 4096) {
                val bL = baseBuf[i * 2].toDouble()
                val bR = baseBuf[i * 2 + 1].toDouble()
                val aL = activeBuf[i * 2].toDouble()
                val aR = activeBuf[i * 2 + 1].toDouble()
                baseEnergy += bL * bL + bR * bR
                activeEnergy += aL * aL + aR * aR
                leftEnergy += aL * aL
                rightEnergy += aR * aR
                val p = maxOf(abs(activeBuf[i * 2].toInt()), abs(activeBuf[i * 2 + 1].toInt()))
                if (p > activePeak) activePeak = p
            }
        }
        val baseRms = sqrt(baseEnergy / (6 * baseBuf.size))
        val activeRms = sqrt(activeEnergy / (6 * activeBuf.size))
        assertTrue(
            "Spatial Leviathan + Vent + Jellyfish soundscape ($activeRms) should exceed calm baseline ($baseRms)",
            activeRms > baseRms * 1.15,
        )
        assertTrue("Spatial mix peak ($activePeak) must remain soft-limited (< 32767)", activePeak < 32767)
        assertTrue("Both stereo channels must carry substantial energy", leftEnergy > 0.0 && rightEnergy > 0.0)
    }
}
