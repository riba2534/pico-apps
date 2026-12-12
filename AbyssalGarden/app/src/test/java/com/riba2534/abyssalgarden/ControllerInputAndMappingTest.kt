package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.AppMode
import com.riba2534.abyssalgarden.garden.ControllerActionLatch
import com.riba2534.abyssalgarden.garden.ControllerActionMapper
import com.riba2534.abyssalgarden.garden.ControllerCommand
import com.riba2534.abyssalgarden.garden.ControllerFrameInput
import com.riba2534.abyssalgarden.garden.ControllerSide
import com.riba2534.abyssalgarden.garden.Quat
import com.riba2534.abyssalgarden.garden.SwimInput
import com.riba2534.abyssalgarden.garden.SwimPhysics
import com.riba2534.abyssalgarden.garden.TurnMode
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ControllerInputAndMappingTest {

    @Test
    fun radialDeadzoneCurveEliminatesCrossAxisStickingAndHandlesNan() {
        // Inside radial deadzone -> exact zero
        val (zx, zy) = ControllerActionMapper.radialDeadzoneCurve(0.09f, 0.09f)
        assertEquals(0f, zx, 1e-6f)
        assertEquals(0f, zy, 1e-6f)

        // Pure diagonal preserves exact 45° symmetry (no axial cross sticking)
        val (dx, dy) = ControllerActionMapper.radialDeadzoneCurve(0.5f, 0.5f)
        assertTrue(dx > 0f && dy > 0f)
        assertEquals(dx, dy, 1e-5f)

        // Ergonomic power curve makes fine movement gentler than linear while full push reaches 1.0
        val (midX, _) = ControllerActionMapper.radialDeadzoneCurve(0.57f, 0f)
        assertTrue("Expected curved half-push < 0.5, got $midX", midX in 0.25f..0.42f)
        val (fullX, _) = ControllerActionMapper.radialDeadzoneCurve(1f, 0f)
        assertEquals(1f, fullX, 1e-5f)

        // NaN inputs never propagate NaN
        val (nx, ny) = ControllerActionMapper.radialDeadzoneCurve(Float.NaN, Float.POSITIVE_INFINITY)
        assertTrue(nx.isFinite() && ny.isFinite())
    }

    @Test
    fun smoothTurnPositiveRightStickTurnsClockwiseRight() {
        val mapper = ControllerActionMapper()
        val frame = freshFrame().apply {
            rightButtons.stickX = 0.9f
        }
        val cmds = mutableListOf<ControllerCommand>()
        val swim = mapper.process(
            dtSec = 1f / 60f,
            frame = frame,
            mode = AppMode.DIVING,
            hasDivedBefore = true,
            turnMode = TurnMode.SMOOTH,
            preferredSonarHand = ControllerSide.RIGHT,
            outCommands = cmds,
        )
        // Regression guard for P0-1: pushing right (+rx) MUST yield positive turnYaw (clockwise right)
        assertTrue("Expected positive turnYaw on +rx, got ${swim.turnYaw}", swim.turnYaw > 0.5f)

        val physics = SwimPhysics(Viewpoints.buildAll().first())
        val startYaw = physics.gardenYaw
        repeat(15) {
            physics.step(1f / 60f, SwimInput(turnYaw = swim.turnYaw))
        }
        val deltaYaw = sin(physics.gardenYaw - startYaw)
        assertTrue("Expected clockwise yaw increase, got delta sin=$deltaYaw", deltaYaw > 0.05f)
    }

    @Test
    fun snapTurn30HysteresisPreventsUnintendedRepeatAndSuppressesCrosstalk() {
        val mapper = ControllerActionMapper()
        val cmds = mutableListOf<ControllerCommand>()
        val frame = freshFrame()

        // First push right above 0.58 triggers exactly one +30° snap
        frame.rightButtons.stickX = 0.75f
        frame.rightButtons.stickY = 0.25f // slight accidental thumb drift during turn
        val s1 = mapper.process(0.02f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals((PI / 6.0).toFloat(), s1.snapTurnDeltaRad, 1e-4f)
        assertTrue(cmds.contains(ControllerCommand.SnapTurnTick(1)))
        // Main-axis guard suppresses accidental vertical drift during horizontal turn
        assertEquals(0f, s1.vertical, 1e-5f)

        // Holding briefly does NOT spam snap turns
        val s2 = mapper.process(0.10f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals(0f, s2.snapTurnDeltaRad, 1e-6f)
        assertTrue(cmds.isEmpty())

        // Holding past 0.38s repeat interval fires a comfortable second snap
        var repeated = false
        repeat(4) {
            val s = mapper.process(0.10f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
            if (s.snapTurnDeltaRad > 0.1f) repeated = true
        }
        assertTrue("Expected controlled repeat after hold interval", repeated)

        // Returning stick inside release threshold re-arms immediately for opposite snap
        frame.rightButtons.stickX = 0.10f
        mapper.process(0.02f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        frame.rightButtons.stickX = -0.80f
        val sLeft = mapper.process(0.02f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals(-(PI / 6.0).toFloat(), sLeft.snapTurnDeltaRad, 1e-4f)
    }

    @Test
    fun buttonEdgesPreventHoldSpamAndSeparateShortVsLongPresses() {
        val mapper = ControllerActionMapper()
        val cmds = mutableListOf<ControllerCommand>()
        val frame = freshFrame()

        // Holding A across 15 frames fires Sonar ONLY ONCE
        frame.rightButtons.primaryPressed = true
        var aFires = 0
        repeat(15) {
            mapper.process(0.02f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
            aFires += cmds.count { it is ControllerCommand.FireSonar }
        }
        assertEquals(1, aFires)
        frame.rightButtons.primaryPressed = false
        mapper.process(0.02f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)

        // X short press (< 0.45s) -> CycleViewpointOrCloseUp on release
        frame.leftButtons.primaryPressed = true
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertTrue(cmds.isEmpty())
        frame.leftButtons.primaryPressed = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals(listOf(ControllerCommand.CycleViewpointOrCloseUp), cmds)

        // X long press (>= 0.45s) -> ToggleTour immediately, and release emits nothing extra
        frame.leftButtons.primaryPressed = true
        var tourTriggers = 0
        repeat(12) {
            mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
            tourTriggers += cmds.count { it == ControllerCommand.ToggleTour }
        }
        assertEquals(1, tourTriggers)
        frame.leftButtons.primaryPressed = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertTrue("Release after long-press must not fire short press", cmds.isEmpty())

        // Y short press -> ToggleMenu; Y long press -> ToggleMute
        frame.leftButtons.secondaryPressed = true
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        frame.leftButtons.secondaryPressed = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals(listOf(ControllerCommand.ToggleMenu), cmds)

        frame.leftButtons.secondaryPressed = true
        var muteTriggers = 0
        repeat(12) {
            mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
            muteTriggers += cmds.count { it == ControllerCommand.ToggleMute }
        }
        assertEquals(1, muteTriggers)
        frame.leftButtons.secondaryPressed = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)

        // L3 short -> Recenter; L3 long -> ToggleSteerMode
        frame.leftButtons.stickPressed = true
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        frame.leftButtons.stickPressed = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals(listOf(ControllerCommand.Recenter), cmds)

        frame.leftButtons.stickPressed = true
        var steerToggles = 0
        repeat(12) {
            mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
            steerToggles += cmds.count { it == ControllerCommand.ToggleSteerMode }
        }
        assertEquals(1, steerToggles)
        frame.leftButtons.stickPressed = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)

        // R3 long -> ToggleMenu (guaranteed escape hatch independent of OS Back)
        frame.rightButtons.stickPressed = true
        var menuEscapes = 0
        repeat(12) {
            mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
            menuEscapes += cmds.count { it == ControllerCommand.ToggleMenu }
        }
        assertEquals(1, menuEscapes)
    }

    @Test
    fun actionLatchPreservesFastInterFrameTapAndAutoZerosOnSleepTimeout() {
        val latch = ControllerActionLatch(staleTimeoutNanos = 450_000_000L)
        val out = ControllerFrameInput()
        val t0 = 1_000_000_000L

        // Ultra-fast press + release of X & A between two simulation frames
        latch.onRawAction(
            nowNanos = t0,
            lx = 0.8f, ly = 0.9f, lTriggerVal = 0f, lTriggerPressed = false, lGripVal = 0.9f, lGripPressed = true,
            xPressed = true, yPressed = false, lStickPressed = false,
            rx = 0.7f, ry = 0f, rTriggerVal = 0.9f, rTriggerPressed = true, rGripVal = 0f, rGripPressed = false,
            aPressed = true, bPressed = false, rStickPressed = false,
        )
        latch.onRawAction(
            nowNanos = t0 + 5_000_000L,
            lx = 0.8f, ly = 0.9f, lTriggerVal = 0f, lTriggerPressed = false, lGripVal = 0.9f, lGripPressed = true,
            xPressed = false, yPressed = false, lStickPressed = false,
            rx = 0.7f, ry = 0f, rTriggerVal = 0f, rTriggerPressed = false, rGripVal = 0f, rGripPressed = false,
            aPressed = false, bPressed = false, rStickPressed = false,
        )

        // Drain 16ms later: latched fast-click edges MUST survive!
        latch.drainInto(t0 + 16_000_000L, out)
        assertTrue(out.actionsFresh)
        if (DEBUG_DIAGNOSTICS) {
            assertEquals(2L, out.callbackCount)
            assertTrue(out.actionAgeSec.isFinite())
        } else {
            assertEquals(0L, out.callbackCount)
            assertEquals(Float.POSITIVE_INFINITY, out.actionAgeSec)
        }
        assertTrue(out.actionsFresh)
        assertTrue("Fast X tap must be latched", out.leftButtons.primaryEdgeLatched)
        assertTrue("Fast A tap must be latched", out.rightButtons.primaryEdgeLatched)
        assertTrue("Fast R-Trigger tap must be latched", out.rightButtons.triggerEdgeLatched)

        // Verify mapper converts latched inter-frame X & A taps into commands even though pressed=false now
        val mapper = ControllerActionMapper()
        val cmds = mutableListOf<ControllerCommand>()
        mapper.process(0.016f, out, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertTrue(cmds.contains(ControllerCommand.CycleViewpointOrCloseUp))
        assertTrue(cmds.any { it is ControllerCommand.FireSonar })

        // Controller sleeps (600ms with no callback): sticks & grip MUST auto-zero (no runaway spin/sprint!)
        latch.drainInto(t0 + 600_000_000L, out)
        assertFalse(out.actionsFresh)
        assertFalse(out.actionsFresh)
        assertEquals(0f, out.leftButtons.stickY, 1e-6f)
        assertEquals(0f, out.rightButtons.stickX, 1e-6f)
        assertFalse(out.leftButtons.gripPressed)
    }

    @Test
    fun hudRayGuardSuppressesTriggerSonarWhenAimingAtVisibleHud() {
        val mapper = ControllerActionMapper()
        val cmds = mutableListOf<ControllerCommand>()
        val frame = freshFrame()

        // Place HUD panel 1.5m ahead along -Z
        frame.hudBounds.setFromTransform(
            center = Vec3(0f, 1.15f, -1.5f),
            rotation = Quat.IDENTITY,
            halfWidth = 0.65f,
            halfHeight = 0.20f,
            active = true,
        )
        assertTrue(frame.hudBounds.rayHits(Vec3(0.1f, 1.15f, 0f), Vec3(0f, 0f, -1f)))
        assertFalse(frame.hudBounds.rayHits(Vec3(0.1f, 1.15f, 0f), Vec3(0f, 0.8f, -0.6f).normalized()))

        // Aiming at HUD and squeezing right trigger must NOT fire sonar or focus torch
        frame.rightPointingAtHud = true
        frame.rightButtons.triggerValue = 1f
        frame.rightButtons.triggerPressed = true
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertTrue("Trigger click on HUD must not emit sonar", cmds.none { it is ControllerCommand.FireSonar })

        // Sliding a held click off the panel must not launch a wave.
        frame.rightPointingAtHud = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertTrue(cmds.none { it is ControllerCommand.FireSonar })

        // Release and aim into open ocean -> right trigger fires sonar cleanly
        frame.rightButtons.triggerValue = 0f
        frame.rightButtons.triggerPressed = false
        frame.rightPointingAtHud = false
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)

        frame.rightButtons.triggerValue = 0.9f
        frame.rightButtons.triggerPressed = true
        mapper.process(0.05f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertTrue(cmds.contains(ControllerCommand.FireSonar(ControllerSide.RIGHT)))
    }

    @Test
    fun systemBackDeduplicatesDirectBAndFallsBackWhenFirmwareSwallowsButton() {
        val mapper = ControllerActionMapper()
        val cmds = mutableListOf<ControllerCommand>()
        val frame = freshFrame()

        // Direct B press toggles HUD
        frame.rightButtons.secondaryPressed = true
        mapper.process(0.02f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals(listOf(ControllerCommand.ToggleHud), cmds)

        // OS Back arriving 20ms later for the same physical B press MUST be deduplicated
        cmds.clear()
        val handledDup = mapper.handleSystemBack(AppMode.DIVING, true, cmds)
        assertFalse(handledDup)
        assertTrue(cmds.isEmpty())

        // After 120ms window expires, standalone OS Back (firmware swallowed B) cleanly toggles HUD
        frame.rightButtons.secondaryPressed = false
        repeat(10) {
            mapper.process(0.02f, frame, AppMode.DIVING, true, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        }
        cmds.clear()
        val handledFallback = mapper.handleSystemBack(AppMode.DIVING, true, cmds)
        assertTrue(handledFallback)
        assertEquals(listOf(ControllerCommand.ToggleHud), cmds)
    }

    @Test
    fun menuModeSuppressesSwimAndAEntersDive() {
        val mapper = ControllerActionMapper()
        val cmds = mutableListOf<ControllerCommand>()
        val frame = freshFrame().apply {
            leftButtons.stickY = 1f
            leftButtons.gripPressed = true
            rightButtons.primaryPressed = true
        }
        val swim = mapper.process(0.02f, frame, AppMode.MENU, false, TurnMode.SNAP_30, ControllerSide.RIGHT, cmds)
        assertEquals(0f, abs(swim.forward) + abs(swim.strafe) + abs(swim.vertical), 1e-6f)
        assertFalse(swim.boost)
        assertEquals(listOf(ControllerCommand.DiveIn), cmds)
    }

    @Test
    fun viewpointCycleCoversAllSixViewpointsPlusCloseUpAndWrapsToOne() {
        val sequence = mutableListOf<Int>()
        var idx = 0
        var closeUp = false
        repeat(7) {
            val nextId = Viewpoints.nextCycleId(idx, closeUp, totalViewpoints = 6)
            sequence += nextId
            if (nextId == Viewpoints.CLOSE_UP_ID) {
                closeUp = true
            } else {
                closeUp = false
                idx = nextId - 1
            }
        }
        assertEquals(listOf(2, 3, 4, 5, 6, Viewpoints.CLOSE_UP_ID, 1), sequence)
    }

    private fun freshFrame(): ControllerFrameInput = ControllerFrameInput().apply {
        actionsFresh = true
        actionAgeSec = 0.01f
    }
}
