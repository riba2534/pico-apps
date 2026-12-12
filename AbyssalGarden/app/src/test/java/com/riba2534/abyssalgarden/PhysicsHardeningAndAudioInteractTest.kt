package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.audio.AbyssalSoundSynthesizer
import com.riba2534.abyssalgarden.garden.CollisionField
import com.riba2534.abyssalgarden.garden.SwimInput
import com.riba2534.abyssalgarden.garden.SwimPhysics
import com.riba2534.abyssalgarden.garden.TourSpline
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoints
import com.riba2534.abyssalgarden.render.BinaryMeshLoader
import com.riba2534.abyssalgarden.render.InteractMeshFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class PhysicsHardeningAndAudioInteractTest {

    @Test
    fun swimPhysicsResistsNanZeroesTourFirstFrameAndClampsWallVelocity() {
        val vps = Viewpoints.buildAll()
        val physics = SwimPhysics(vps[2], CollisionField.openFloor(floorY = -48f))

        // NaN dt & NaN inputs must NEVER poison position, velocity, or yaw
        physics.step(
            dtSec = Float.NaN,
            input = SwimInput(
                forward = Float.NaN,
                strafe = Float.POSITIVE_INFINITY,
                vertical = Float.NEGATIVE_INFINITY,
                turnYaw = Float.NaN,
                snapTurnDeltaRad = Float.NaN,
                boost = true,
                boostAmount = Float.NaN,
            ),
            steerForwardGarden = Vec3(Float.NaN, 0f, -1f),
        )
        assertTrue(physics.position.isFinite())
        assertTrue(physics.velocity.isFinite())
        assertTrue(physics.gardenYaw.isFinite())

        // First Auto Tour step jumps from VP3 (-25.5,-36.2,-100) to tour start with ZERO velocity spike!
        val spline = TourSpline()
        physics.setTourEnabled(true)
        physics.step(1f / 60f, SwimInput(), spline = spline)
        assertEquals("First Auto Tour frame must have 0 velocity (no howling water spike)", 0f, physics.speed, 1e-4f)
        // Smooth takeoff instead of the previous several-metre-per-second step.
        physics.step(1f / 60f, SwimInput(), spline = spline)
        assertTrue("Tour must ease out of rest, got ${physics.speed}", physics.speed > 0f && physics.speed < 0.25f)
        repeat(180) { physics.step(1f / 60f, SwimInput(), spline = spline) }
        assertTrue(physics.speed in 6f..10.5f)

        // Pressing upward against surface MAX_DEPTH_Y cancels outward +Y velocity (no 22 m/s wall roar!)
        physics.setTourEnabled(false)
        repeat(260) {
            physics.step(1f / 60f, SwimInput(vertical = 1f, boost = true))
        }
        assertEquals(SwimPhysics.MAX_DEPTH_Y, physics.position.y, 1e-3f)
        assertTrue("Outward surface velocity should be projected to 0, got ${physics.velocity.y}", physics.velocity.y <= 0.05f)
    }

    @Test
    fun saturatedRockInteriorEscapesUpwardInsteadOfLockingInPlace() {
        // Construct a completely saturated +127 rock block (zero gradient everywhere)
        val solid = ByteArray(4 * 8 * 4) { 127.toByte() }
        val field = CollisionField(4, 8, 4, solid)
        val start = Vec3(0f, -30f, 0f)
        val (resolvedPos, _) = field.resolveSphere(start, Vec3(0f, -5f, 0f))
        assertTrue("Expected upward escape from saturated SDF interior, y=${resolvedPos.y}", resolvedPos.y > start.y + 0.3f)
    }

    @Test
    fun audioSynthInteractiveSonarEchoSurgeAndBuoyancyBubblesStayBounded() {
        val synth = AbyssalSoundSynthesizer(sampleRate = 24000, seed = 99L)
        val buf = ShortArray(2048 * 2)

        synth.targetSpeed = 19f
        synth.targetDepthY = -28f
        synth.targetVerticalVel = 6.5f
        synth.targetBoost01 = 1f
        synth.triggerSonar(pan = 0.35f, highPitch = true)
        synth.triggerSonar(pan = -0.35f, highPitch = false)
        synth.triggerEcho(pan = 0.25f, isManta = true)
        synth.triggerBoostSurge()
        synth.triggerReefBump(0.8f)

        var peak = 0
        var sumSq = 0.0
        repeat(8) {
            synth.renderStereoPcm16(buf, 2048)
            for (s in buf) {
                val a = abs(s.toInt())
                if (a > peak) peak = a
                sumSq += s.toDouble() * s.toDouble()
            }
        }
        val rms = sqrt(sumSq / (8 * buf.size))
        assertTrue("Expected rich interactive audio RMS > 300, got $rms", rms > 300.0)
        assertTrue("Expected soft-limited peak < 32767, got $peak", peak < 32767)
    }

    @Test
    fun interactMeshFactoryProducesValidAbymMeshesWithinTinyTriangleBudget() {
        val leftWisp = InteractMeshFactory.buildHandWispPayload("HandWispLeft", includeSteerFilament = true)
        val rightWisp = InteractMeshFactory.buildHandWispPayload("HandWispRight", includeSteerFilament = false)
        val torch = InteractMeshFactory.buildTorchConePayload("DiveTorchCone")
        val sonar = InteractMeshFactory.buildSonarShellPayload("SonarRippleShell")

        var totalTris = 0
        for (p in listOf(leftWisp, rightWisp, torch, sonar)) {
            val decoded = BinaryMeshLoader.decode(p.name, p.rawBytes)
            assertEquals(p.vertexCount, decoded.vertexCount)
            assertEquals(p.indexCount, decoded.indexCount)
            assertTrue("${p.name} must have triangles", decoded.indexCount >= 12)
            assertEquals(0, decoded.indexCount % 3)
            totalTris += decoded.indexCount / 3
        }
        // Keep interaction meshes ultra-lightweight (< 0.15% of 1.14M scene budget)
        assertTrue("Expected total interaction tris < 1600, got $totalTris", totalTris < 1600)
    }
}
