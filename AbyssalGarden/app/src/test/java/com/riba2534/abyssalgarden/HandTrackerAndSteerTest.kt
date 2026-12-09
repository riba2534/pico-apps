package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.ControllerFrameInput
import com.riba2534.abyssalgarden.garden.HandTracker
import com.riba2534.abyssalgarden.garden.Quat
import com.riba2534.abyssalgarden.garden.SwimInput
import com.riba2534.abyssalgarden.garden.SwimPhysics
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoints
import com.riba2534.abyssalgarden.garden.WorldStageTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandTrackerAndSteerTest {

    @Test
    fun rejectsZeroSleepSentinelAndNanAndFadesCleanlyOnDisconnectReconnect() {
        val tracker = HandTracker()
        val xf = WorldStageTransform.fromCamera(Vec3(10f, -41.9f, 7f), 0f, Vec3(0f, 1.45f, 0f), 0f)
        val frame = ControllerFrameInput()

        // SDK sleep sentinel (0,0,0) must NEVER activate tracking
        frame.leftPose.set(true, 0f, 0f, 0f, 0f, 0f, 0f, 1f)
        frame.rightPose.set(true, Float.NaN, 1.2f, -0.3f, 0f, 0f, 0f, 1f)
        tracker.update(0.02f, frame, xf)
        assertFalse(tracker.left.trackingActive)
        assertFalse(tracker.right.trackingActive)
        assertEquals(0f, tracker.left.visibilityAlpha, 1e-6f)
        assertEquals(0f, tracker.right.visibilityAlpha, 1e-6f)

        // Valid 6DoF poses connect and fade in smoothly to 1.0
        frame.leftPose.set(true, -0.25f, 1.15f, -0.35f, 0f, 0f, 0f, 1f)
        frame.rightPose.set(true, 0.25f, 1.15f, -0.35f, 0f, 0f, 0f, 1f)
        repeat(20) { tracker.update(0.02f, frame, xf) }
        assertTrue(tracker.left.trackingActive)
        assertTrue(tracker.right.trackingActive)
        assertEquals(1f, tracker.left.visibilityAlpha, 1e-4f)
        assertTrue(tracker.left.gardenTipPos.isFinite())

        // Disconnect left controller -> smooth fade-out to exact 0
        frame.leftPose.clear()
        repeat(25) { tracker.update(0.02f, frame, xf) }
        assertFalse(tracker.left.trackingActive)
        assertEquals(0f, tracker.left.visibilityAlpha, 1e-4f)
        // Right controller remains active as primary torch hand
        assertEquals(tracker.right, tracker.primaryTorchHand)

        // Reconnect left controller at new location -> recovers immediately without NaN
        frame.leftPose.set(true, -0.30f, 1.30f, -0.40f, 0f, 0f, 0f, 1f)
        tracker.update(0.02f, frame, xf)
        assertTrue(tracker.left.trackingActive)
        assertTrue(tracker.left.visibilityAlpha > 0f)
        assertEquals(-0.30f, tracker.left.stagePos.x, 1e-4f)
    }

    @Test
    fun projectsStageToGardenWithWristPitchBiasAndNearEyeSafetyFade() {
        val tracker = HandTracker()
        val camGarden = Vec3(10f, -41.9f, 7f)
        val anchor = Vec3(0f, 1.45f, 0f)
        val xf = WorldStageTransform.fromCamera(camGarden, 0f, anchor, 0f)
        val frame = ControllerFrameInput().apply {
            hmdPosStage = anchor
        }

        // Hand 0.50m in front of eyes -> full near-eye alpha (1.0)
        frame.leftPose.set(true, -0.20f, 1.25f, -0.50f, 0f, 0f, 0f, 1f)
        repeat(20) { tracker.update(0.02f, frame, xf) }
        assertEquals(1f, tracker.left.nearEyeAlpha, 1e-4f)
        // Neutral level controller gets +12° comfortable upward wrist pitch bias
        assertTrue("Expected +12 deg wrist bias (y ~ 0.208), got ${tracker.left.gardenSteerForward.y}",
            tracker.left.gardenSteerForward.y in 0.18f..0.24f)

        // Hand brought right next to eyes (< 0.20m) -> fades to 0 so light never blinds wearer
        frame.leftPose.set(true, 0f, 1.45f, -0.10f, 0f, 0f, 0f, 1f)
        repeat(30) { tracker.update(0.02f, frame, xf) }
        assertEquals(0f, tracker.left.nearEyeAlpha, 1e-3f)
    }

    @Test
    fun leftHandSteerSwimAndOverheadLookStrafeStayStable() {
        val tracker = HandTracker()
        val physics = SwimPhysics(Viewpoints.buildAll().first())
        val xf = WorldStageTransform.fromCamera(physics.position, physics.gardenYaw, Vec3(0f, 1.45f, 0f), 0f)

        // Point left hand 45° to the right (rotate -45° around +Y)
        val qRight45 = Quat.yawY(-0.7853982f)
        val frame = ControllerFrameInput()
        frame.leftPose.set(true, -0.2f, 1.2f, -0.4f, qRight45.x, qRight45.y, qRight45.z, qRight45.w)
        repeat(5) { tracker.update(0.02f, frame, xf) }

        val startPos = physics.position
        repeat(30) {
            physics.step(
                dtSec = 1f / 60f,
                input = SwimInput(forward = 1f),
                steerForwardGarden = tracker.left.gardenSteerForward,
                steerRightGarden = tracker.left.gardenSteerRight,
            )
        }
        val moved = physics.position - startPos
        assertTrue("Expected forward movement along left-hand aim", moved.length() > 1.0f)
        assertTrue("Expected upward component from +12° wrist aim", moved.y > 0.1f)

        // Looking straight up 90° (Snell's Window) with explicit HMD right axis keeps clean horizontal strafe
        val preStrafe = physics.position
        repeat(20) {
            physics.step(
                dtSec = 1f / 60f,
                input = SwimInput(strafe = 1f),
                steerForwardGarden = Vec3(0f, 1f, 0f),
                steerRightGarden = Vec3(1f, 0f, 0f),
            )
        }
        assertTrue("Strafe while looking straight up must move along explicit +X right",
            physics.position.x - preStrafe.x > 0.5f)
    }
}
