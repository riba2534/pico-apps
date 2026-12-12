package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PoseRecoveryTest {
    private var now = 1000L
    private val controls = PlaybackControls { now }
    private val out = controls.frame
    private val neutral = ControllerHandSnapshot()
    private val deflected = ControllerHandSnapshot(stickY = .85f, gripValue = .8f)

    private fun publish(left: ControllerHandSnapshot = neutral, right: ControllerHandSnapshot = neutral) {
        controls.edges.onSnapshot(DualControllerSnapshot(left, right, now))
    }

    private fun read(left: Boolean = true, right: Boolean = true, head: Boolean = true, trial: Boolean = true) {
        controls.read(.016f, false, false, trackingLost = trial && !(left && right && head),
            rightTurnTracked = head && right, leftTracked = head && left)
        now += 16L
    }

    private fun assertNoAnalog() {
        assertEquals(0f, out.moveForward, 0f)
        assertEquals(0f, out.moveStrafe, 0f)
        assertEquals(0f, out.moveVertical, 0f)
        assertEquals(0f, out.boostFactor, 0f)
        assertEquals(0f, out.pearlGripValue, 0f)
        assertEquals(0f, out.roarChargeLevel, 0f)
        assertEquals(0f, out.roarFiredPower, 0f)
        assertFalse(out.pearlHeld || out.thunderFired)
    }

    @Test fun pausedTrialCannotCoastFromUntrackedAxes() {
        val meshes = File("src/main/assets/meshes")
        fun dragon(name: String) = DragonTrack.parse(File(meshes, "dragon_anim_$name.canm").readBytes()).sample(57f)
        val red = dragon("red")
        val white = dragon("white")
        val anchors = FilmAnchors.parseJson(File(meshes, "dragon_rails.json").readText())
        val head = StagePose(Vec3(0f, 1.18f, 0f), Quat.IDENTITY)
        val rig = VrCameraRig()
        fun eye() = rig.update(57f, .016f, red, white, anchors, head).viewerWorldPos
        fun step(lost: Boolean = false): Vec3 {
            read(left = !lost, right = !lost)
            rig.applyFlightInput(out.moveStrafe, out.moveForward, out.moveVertical, out.boostFactor,
                out.smoothTurnInput, out.snapTurnDeltaRad, head, .016f)
            return eye()
        }
        val push = ControllerHandSnapshot(stickY = .85f)
        for (automatic in listOf(true, false)) for (vertical in listOf(false, true)) {
            for (frames in listOf(1, 4, 10, 24, 27)) {
                rig.selectViewpoint(VrViewpoint.DUEL_ARENA, snap = true)
                rig.setRoomAnchor(head.position, 0f)
                val start = eye()
                publish()
                step()
                if (vertical) publish(right = push) else publish(left = push)
                step(lost = true)
                if (automatic) {
                    controls.resetEffects()
                    rig.haltFlight()
                }
                repeat(frames) { assertEquals(0f, step().distanceTo(start), .0001f) }
                repeat(60) {
                    publish()
                    assertEquals(0f, step().distanceTo(start), .0001f)
                }
            }
        }
    }

    @Test fun singleOrDualLossQuarantinesWholeTrialSampleUntilNextCallback() {
        for (missing in listOf("left", "right", "head", "both")) {
            publish()
            read()
            publish(deflected.copy(stickX = -.6f), deflected)
            read(left = missing != "left" && missing != "both",
                right = missing != "right" && missing != "both", head = missing != "head")
            repeat(10) {
                read()
                assertNoAnalog()
                assertTrue(out.timedOut)
            }
            publish(deflected, deflected)
            read()
            assertTrue(out.moveForward > 0f && out.moveVertical > 0f && out.boostFactor > 0f)
            assertTrue(out.pearlHeld && !out.timedOut)
        }
    }

    @Test fun staleNeutralCannotRearmHeldTriggersWhenPosesReturnFirst() {
        publish()
        read()
        publish()
        read(head = false)
        controls.resetEffects()
        read()
        val held = ControllerHandSnapshot(triggerPressed = true, primaryPressed = true)
        repeat(4) {
            publish(held, held)
            read()
            assertNoAnalog()
            assertFalse(out.togglePlay || out.nextChapter)
        }
        publish()
        read()
        publish(held, held)
        read()
        assertTrue(out.togglePlay && out.nextChapter && out.thunderFired && out.roarFiredPower > 0f)
    }

    @Test fun repeatLossBeforePoseRecoveryBlocksLastGripAndBoostAcrossPause() {
        repeat(4) {
            publish(deflected, deflected)
            read(left = false)
        }
        controls.resetEffects()
        repeat(3) {
            read()
            assertFalse(out.pearlHeld)
            assertEquals(0f, out.boostFactor, 0f)
        }
        publish()
        read()
        assertFalse(out.timedOut)
        assertNoAnalog()
    }

    @Test fun validRightTurnDuringLossDoesNotAuthorizeTheSameSamplesAltitude() {
        publish()
        read(left = false)
        publish(deflected, deflected.copy(stickX = .85f))
        read(left = false)
        assertEquals(1, out.snapTurnDir)
        read()
        assertEquals(0, out.snapTurnDir)
        assertNoAnalog()
        publish(deflected, deflected)
        read()
        assertTrue(out.moveForward > 0f && out.moveVertical > 0f)
    }

    @Test fun freeFlightIgnoresMissingHandWithoutFreezingOtherHand() {
        publish(deflected, deflected)
        read(left = false, trial = false)
        assertEquals(0f, out.moveForward, 0f)
        assertEquals(0f, out.boostFactor, 0f)
        assertTrue(out.moveVertical > 0f && out.pearlHeld)
        read(trial = false)
        assertEquals(0f, out.moveForward, 0f)
        publish(deflected, deflected)
        read(right = false, trial = false)
        assertTrue(out.moveForward > 0f && out.boostFactor > 0f)
        assertEquals(0f, out.moveVertical, 0f)
        assertFalse(out.pearlHeld)
        read(trial = false)
        assertEquals(0f, out.moveVertical, 0f)
        publish(deflected, deflected)
        read(head = false, trial = false)
        read(trial = false)
        assertNoAnalog()
    }

    @Test fun freeFlightPoseLossCancelsChargingAndRequiresRealRelease() {
        val pressed = ControllerHandSnapshot(triggerPressed = true)
        repeat(20) {
            publish(right = pressed.copy(gripPressed = true))
            read(trial = false)
        }
        assertTrue(out.roarChargeLevel > 0f)
        publish(left = pressed)
        read(left = false, right = false, trial = false)
        assertNoAnalog()
        read(trial = false)
        publish(pressed, pressed)
        read(trial = false)
        assertNoAnalog()
        publish()
        read(trial = false)
        publish(pressed, pressed)
        read(trial = false)
        assertTrue(out.thunderFired && out.roarFiredPower > 0f)
    }

    @Test fun freshClicksAfterBaselineAndStableSampleSurviveUnequalRates() {
        publish()
        read(left = false)
        // Multiple callbacks between scene reads, including a complete press within one ms.
        publish()
        publish(right = neutral.copy(primaryPressed = true))
        now++
        publish(deflected, deflected)
        read()
        assertTrue(out.togglePlay && out.pearlHeld && out.moveForward > 0f)
        repeat(12) {
            read()
            assertFalse(out.timedOut || out.togglePlay)
            assertTrue(out.pearlHeld && out.moveForward > 0f && out.moveVertical > 0f)
        }
    }
}
