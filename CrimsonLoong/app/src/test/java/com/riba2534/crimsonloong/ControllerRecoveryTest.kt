package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.atan2

class ControllerRecoveryTest {
    private var now = 1000L
    private val controls = PlaybackControls { now }
    private val out = controls.frame

    private fun stick(x: Float, left: Boolean = true, right: Boolean = true, head: Boolean = true,
                      trial: Boolean = true, buttons: Boolean = false, step: Long = 16L): Int {
        now += step
        controls.edges.onSnapshot(DualControllerSnapshot(
            ControllerHandSnapshot(stickY = .8f, primaryPressed = buttons, triggerPressed = buttons),
            ControllerHandSnapshot(stickX = x, primaryPressed = buttons, triggerPressed = buttons), now,
        ))
        controls.read(.016f, false, false, trackingLost = trial && !(left && right && head),
            rightTurnTracked = head && right)
        return out.snapTurnDir
    }

    @Test fun pausedFlickerCannotMultiplySnapOrCameraYaw() {
        for (stride in listOf(3, 1, 5)) {
            val rig = VrCameraRig()
            val hmd = StagePose(Vec3(0f, 1.5f, 0f), Quat.fromYaw(0f))
            val snaps = mutableListOf<Int>()
            stick(0f)
            for (i in 1..12) {
                if (stick(.85f, left = (i / stride) % 2 == 0) != 0) snaps += i
                rig.applyFlightInput(out.moveStrafe, out.moveForward, out.moveVertical, out.boostFactor,
                    out.smoothTurnInput, out.snapTurnDeltaRad, hmd, .016f)
            }
            val expected = if (stride == 1) emptyList() else listOf(1)
            assertEquals("left flicker every $stride frames", expected, snaps)
            val f = rig.lastViewerForward
            assertEquals(expected.size * 30f * DEG2RAD, atan2(f.x, -f.z) - .08f, .0001f)
        }
    }

    @Test fun automaticPauseAndRecoveryRequireActualRightCenter() {
        for (missing in listOf("head", "left", "right", "both")) {
            stick(0f)
            assertEquals(1, stick(.85f))
            // A disconnected controller's default zero must not count as a release.
            val right = missing == "left"
            assertEquals(0, stick(if (right) .85f else 0f, left = missing != "left" && missing != "both",
                right = missing != "right" && missing != "both", head = missing != "head"))
            assertTrue(out.timedOut)
            controls.resetEffects() // first automatic pause
            repeat(45) { assertEquals(0, stick(-.85f)) }
            stick(Float.NaN)
            stick(DragonInputProcessor.SNAP_RELEASE)
            assertEquals(0, stick(.85f))
            stick(.29f)
            assertEquals(-1, stick(-.85f))
        }
    }

    @Test fun leftMissingDoesNotBlockDeliberateRightTurnsOrRestoreCasts() {
        stick(0f)
        stick(.85f)
        assertEquals(0, stick(.85f, left = false))
        stick(0f, left = false)
        val snaps = (1..60).filter {
            val dir = stick(-.85f, left = false, buttons = true)
            assertTrue(out.timedOut)
            assertFalse(out.nextChapter || out.togglePlay || out.thunderFired)
            assertEquals(0f, out.roarFiredPower, 0f)
            assertEquals(0f, out.moveForward, 0f)
            dir == -1
        }
        assertEquals(listOf(1, 25, 49), snaps)
        assertEquals(0, stick(-.85f, buttons = true))
        assertFalse(out.togglePlay || out.nextChapter || out.thunderFired)
        assertEquals(0f, out.roarFiredPower, 0f)
    }

    @Test fun singleControllerFreeFlightAndStableSnapCadence() {
        stick(0f, left = false, trial = false)
        assertEquals(listOf(1, 25, 49), (1..60).filter { stick(.85f, left = false, trial = false) == 1 })
        stick(0f, right = false, trial = false)
        assertTrue(out.moveForward > 0f)
        assertEquals(0, stick(.85f, trial = false))
        stick(.1f, trial = false)
        assertEquals(1, stick(.85f, trial = false))
    }

    @Test fun poseRestoredBeforeNextPacketDoesNotRecycleUntrackedZero() {
        stick(0f)
        assertEquals(1, stick(.85f))
        stick(0f, right = false)
        repeat(2) {
            now += 16
            controls.read(.016f, false, false, trackingLost = false)
            assertEquals(0, out.snapTurnDir)
        }
        assertEquals(0, stick(.85f))
        stick(0f)
        assertEquals(1, stick(.85f))
    }

    @Test fun smoothTurnAndFocusResetDoNotBypassNeutral() {
        controls.processor.turnMode = TurnMode.SMOOTH
        stick(.85f)
        assertTrue(out.smoothTurnInput > 0f)
        controls.edges.reset()
        controls.resetEffects()
        stick(.85f)
        assertEquals(0f, out.smoothTurnInput, 0f)
        stick(0f)
        stick(.85f)
        assertTrue(out.smoothTurnInput > 0f)
        stick(0f, right = false)
        stick(-.85f)
        assertEquals(0f, out.smoothTurnInput, 0f)
        stick(0f)
        stick(-.85f)
        assertTrue(out.smoothTurnInput < 0f)
    }

    private fun publish(t: Long, pull: Boolean, thunder: Boolean = false, a: Boolean = false) {
        controls.edges.onSnapshot(DualControllerSnapshot(
            ControllerHandSnapshot(triggerPressed = thunder),
            ControllerHandSnapshot(triggerPressed = pull, gripPressed = true, primaryPressed = a), t,
        ))
    }

    private fun read() = controls.read(.01f, false, false, trackingLost = false)

    @Test fun callbackGapCutoffAcrossRenderTicks() {
        for (gap in listOf(395, 400, 401, 405, 410, 415, 425)) {
            val trial = PearlTrial().apply { start() }
            val last = now + 1200L
            val releaseTick = (gap + 9) / 10 * 10
            var expired = false
            for (ms in -1100..releaseTick step 10) {
                now = last + ms
                if (ms <= 0) publish(now, pull = ms != -1100)
                if (ms == releaseTick) publish(last + gap, pull = false, thunder = true)
                read()
                expired = expired || out.timedOut
                if (ms == 400 && ms < releaseTick) assertEquals(1f, out.roarChargeLevel, 0f)
                if (expired) trial.clearHands()
                else trial.update(59.25f + (ms - releaseTick) * .001f, out.pearlHeld, out.roarChargeLevel,
                    out.roarFiredPower, out.thunderFired, 0f)
            }
            val valid = gap <= 400
            assertEquals("gap=$gap", valid, out.thunderFired)
            assertEquals("gap=$gap", valid, out.roarFiredPower > 0f)
            assertEquals("gap=$gap", if (valid) 100 else 0, trial.points)
            assertEquals(!valid, expired)
            assertTrue(out.pearlHeld)
            controls.resetEffects()
        }
    }

    @Test fun callbackGapIsStickyUntilReadAndNeverReplaysHeldTriggers() {
        repeat(100) { now += 10; publish(now, true); read() }
        assertEquals(1f, out.roarChargeLevel, 0f)
        now += 405
        publish(now, true, thunder = true, a = true)
        controls.edges.discardPending()
        publish(++now, true, thunder = true, a = true)
        read()
        assertTrue(out.timedOut)
        assertTrue(out.pearlHeld)
        repeat(50) {
            now += 10
            publish(now, true, thunder = true, a = true)
            read()
            assertFalse(out.timedOut || out.thunderFired || out.togglePlay)
            assertEquals(0f, out.roarChargeLevel, 0f)
        }
        publish(++now, false)
        read()
        assertEquals(0f, out.roarFiredPower, 0f)
        publish(++now, true, thunder = true, a = true)
        read()
        assertTrue(out.thunderFired && out.togglePlay && out.roarChargeLevel > 0f)
    }

    @Test fun firstFreshSampleAfterGapCanEstablishNeutralAndPreserveSubsequentClick() {
        stick(.85f)
        now += 410
        publish(now, false)
        publish(++now, false, a = true)
        publish(++now, false)
        read()
        assertTrue(out.togglePlay)
        assertTrue(out.timedOut)
        assertEquals(1, stick(.85f))
        assertFalse(out.togglePlay || out.timedOut)
    }
}
