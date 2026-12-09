package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.ButtonLatchBits
import com.riba2534.crimsonloong.core.ControllerEdgeLatch
import com.riba2534.crimsonloong.core.ControllerHandSnapshot
import com.riba2534.crimsonloong.core.DEG2RAD
import com.riba2534.crimsonloong.core.DragonInputProcessor
import com.riba2534.crimsonloong.core.DragonInteractionOverlay
import com.riba2534.crimsonloong.core.DragonPearlState
import com.riba2534.crimsonloong.core.DragonTrack
import com.riba2534.crimsonloong.core.DualControllerSnapshot
import com.riba2534.crimsonloong.core.FilmAnchors
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.LightningMiracleState
import com.riba2534.crimsonloong.core.PanelBounds
import com.riba2534.crimsonloong.core.PanelRayGuard
import com.riba2534.crimsonloong.core.ProcessedControllerFrame
import com.riba2534.crimsonloong.core.Quat
import com.riba2534.crimsonloong.core.RoarMiracleState
import com.riba2534.crimsonloong.core.StagePose
import com.riba2534.crimsonloong.core.StoryChapter
import com.riba2534.crimsonloong.core.TurnMode
import com.riba2534.crimsonloong.core.Vec3
import com.riba2534.crimsonloong.core.VrCameraRig
import com.riba2534.crimsonloong.core.VrViewpoint
import com.riba2534.crimsonloong.core.WorldSpaceMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

class ControllerAndMiraclesTest {

    private fun buildDragonTrack(headPitchRad: Float = 0f): DragonTrack {
        val nFrames = 16
        val nKnots = 10
        val fps = 15f
        val frameBytes = 208 + nKnots * 16
        val buf = ByteBuffer.allocate(32 + nFrames * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('C'.code.toByte()).put('A'.code.toByte()).put('N'.code.toByte()).put('M'.code.toByte())
        buf.putInt(1).putInt(nFrames).putInt(nKnots).putFloat(fps).putFloat(172f).putFloat(3.6f).putFloat(1f)
        val qHead = Quat.fromAxisAngle(Vec3.RIGHT, headPitchRad)
        for (fi in 0 until nFrames) {
            val hx = 0f; val hy = 30f; val hz = 0f
            buf.putFloat(hx).putFloat(hy).putFloat(hz)
            buf.putFloat(qHead.x).putFloat(qHead.y).putFloat(qHead.z).putFloat(qHead.w)
            buf.putFloat(1f)
            val mouthWorld = Vec3(hx, hy, hz) + qHead.rotate(Vec3(0f, -0.5f, 3.0f))
            buf.putFloat(mouthWorld.x).putFloat(mouthWorld.y).putFloat(mouthWorld.z)
            for (v in floatArrayOf(0.1f, 0f, 0.1f, 0f, 0.2f, 0f, 0.1f, 1f, 10f)) buf.putFloat(v)
            for (li in 0 until 4) {
                buf.putFloat(hx).putFloat(hy - 2f).putFloat(hz - 8f - li * 5f)
                buf.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(1f).putFloat(1f)
            }
            for (ki in 0 until nKnots) {
                val frac = ki.toFloat() / (nKnots - 1)
                buf.putFloat(hx + sin(frac * 2f) * 3f).putFloat(hy - frac * 10f).putFloat(hz - frac * 80f)
                buf.put(0).put(127).put(0).put(120)
            }
        }
        return DragonTrack.parse(buf.array())
    }

    private fun sampleAnchors(): FilmAnchors = FilmAnchors.parseJson(
        """
        {
          "film": {
            "dt": 0.5,
            "cam": [-10.0, 8.0, 80.0, -5.0, 12.0, 72.0, 0.0, 20.0, 60.0],
            "look": [4.0, 32.0, -40.0, 4.0, 35.0, -35.0, 5.0, 45.0, -20.0],
            "pearl": [6.0, 75.0, -15.0, 8.0, 95.0, -30.0, 8.5, 127.0, -66.0]
          },
          "anchors": {
            "rift": [-18.0, 148.0, -138.0],
            "clash1": [5.0, 51.5, 13.5],
            "boltHit": [-56.1, 78.6, 2.5],
            "clash2": [7.0, 70.0, -4.0],
            "splash": [-6.0, 0.05, 45.1],
            "exitR": [-1.0, 0.05, 25.5],
            "exitW": [2.2, 0.05, 50.0]
          }
        }
        """.trimIndent(),
    )

    @Test
    fun radialStickDeadzoneAndPowerCurveAreMonotonicAndFinite() {
        val proc = DragonInputProcessor()
        val out = ProcessedControllerFrame()

        // Inside deadzone produces exact zero
        proc.process(
            DualControllerSnapshot(left = ControllerHandSnapshot(stickX = 0.09f, stickY = 0.09f), timestampMs = 1000L),
            latchedBits = 0, nowMs = 1016L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(0f, out.moveStrafe, 1e-6f)
        assertEquals(0f, out.moveForward, 1e-6f)

        // Monotonic power curve inside unit circle, and corner (1,1) clamps smoothly to radial magnitude 1.0
        var prevMag = 0f
        for (raw in listOf(0.18f, 0.35f, 0.52f, 0.68f)) {
            proc.process(
                DualControllerSnapshot(left = ControllerHandSnapshot(stickX = raw, stickY = raw), timestampMs = 1000L),
                latchedBits = 0, nowMs = 1016L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
            )
            val mag = hypot(out.moveStrafe, out.moveForward)
            assertTrue("Expected monotonic increase at raw=$raw (prev=$prevMag, now=$mag)", mag > prevMag)
            assertTrue("Radial magnitude must stay <= 1.0, was $mag", mag <= 1.0001f)
            prevMag = mag
        }
        proc.process(
            DualControllerSnapshot(left = ControllerHandSnapshot(stickX = 1.0f, stickY = 1.0f), timestampMs = 1000L),
            latchedBits = 0, nowMs = 1016L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(1.0f, hypot(out.moveStrafe, out.moveForward), 1e-4f)

        // Non-finite stick inputs sanitize to zero without propagating NaN
        proc.process(
            DualControllerSnapshot(
                left = ControllerHandSnapshot(stickX = Float.NaN, stickY = Float.POSITIVE_INFINITY),
                right = ControllerHandSnapshot(stickX = Float.NEGATIVE_INFINITY, stickY = Float.NaN),
                timestampMs = 1000L,
            ),
            latchedBits = 0, nowMs = 1016L, dt = Float.NaN, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(0f, out.moveStrafe, 1e-6f)
        assertEquals(0f, out.moveForward, 1e-6f)
        assertEquals(0f, out.moveVertical, 1e-6f)
        assertEquals(0f, out.smoothTurnInput, 1e-6f)
    }

    @Test
    fun rightStickDominantAxisLockPreventsTurnAltitudeCrosstalk() {
        val proc = DragonInputProcessor(turnMode = TurnMode.SMOOTH)
        val out = ProcessedControllerFrame()

        // Turning strongly right with slight accidental vertical deflection -> vertical suppressed
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(stickX = 0.85f, stickY = 0.22f), timestampMs = 1000L),
            latchedBits = 0, nowMs = 1016L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertTrue(out.smoothTurnInput > 0.6f)
        assertEquals(0f, out.moveVertical, 1e-6f)

        // Ascending strongly with slight accidental horizontal deflection -> turn suppressed
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(stickX = -0.20f, stickY = 0.85f), timestampMs = 1016L),
            latchedBits = 0, nowMs = 1032L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertTrue(out.moveVertical > 0.6f)
        assertEquals(0f, out.smoothTurnInput, 1e-6f)
    }

    @Test
    fun snapTurn30HysteresisRearmRepeatAndSmoothModeSwitch() {
        val proc = DragonInputProcessor(turnMode = TurnMode.SNAP_30)
        val out = ProcessedControllerFrame()

        // First push right triggers exact +30 deg snap
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(stickX = 0.78f), timestampMs = 1000L),
            latchedBits = 0, nowMs = 1016L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(1, out.snapTurnDir)
        assertEquals(30f * DEG2RAD, out.snapTurnDeltaRad, 1e-4f)
        assertEquals(0f, out.smoothTurnInput, 1e-6f)

        // Holding next frame does NOT spam snap
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(stickX = 0.78f), timestampMs = 1032L),
            latchedBits = 0, nowMs = 1032L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(0, out.snapTurnDir)
        assertEquals(0f, out.snapTurnDeltaRad, 1e-6f)

        // Holding past 0.38s repeat interval fires a second clean +30 deg snap
        var repeated = false
        var tMs = 1050L
        repeat(26) {
            proc.process(
                DualControllerSnapshot(right = ControllerHandSnapshot(stickX = 0.78f), timestampMs = tMs),
                latchedBits = 0, nowMs = tMs, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
            )
            if (out.snapTurnDir == 1) repeated = true
            tMs += 16L
        }
        assertTrue("Continuous hold past repeat timer should snap again", repeated)

        // Releasing below 0.30 re-arms immediately for opposite -30 deg snap
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(stickX = 0.10f), timestampMs = tMs),
            latchedBits = 0, nowMs = tMs, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(stickX = -0.80f), timestampMs = tMs + 16L),
            latchedBits = 0, nowMs = tMs + 16L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(-1, out.snapTurnDir)
        assertEquals(-30f * DEG2RAD, out.snapTurnDeltaRad, 1e-4f)

        // Switch to SMOOTH mode: continuous turn, zero snap impulses
        proc.turnMode = TurnMode.SMOOTH
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(stickX = 0.80f), timestampMs = tMs + 32L),
            latchedBits = 0, nowMs = tMs + 32L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(0, out.snapTurnDir)
        assertTrue("Smooth mode should produce continuous turn input", out.smoothTurnInput > 0.55f)
    }

    @Test
    fun buttonEdgeLatchCapturesRapidPressesBetweenRenderedFrames() {
        val latch = ControllerEdgeLatch()
        // Simulate 120Hz press AND release happening completely between two 30Hz rendered ticks
        latch.onSnapshot(DualControllerSnapshot(timestampMs = 100L))
        latch.onSnapshot(
            DualControllerSnapshot(
                left = ControllerHandSnapshot(primaryPressed = true, secondaryPressed = true, stickPressed = true),
                right = ControllerHandSnapshot(primaryPressed = true, secondaryPressed = true),
                timestampMs = 108L,
            ),
        )
        latch.onSnapshot(DualControllerSnapshot(timestampMs = 116L)) // already released before tick!

        val bits = latch.consumeLatchedBits()
        assertTrue((bits and ButtonLatchBits.A) != 0)
        assertTrue((bits and ButtonLatchBits.B) != 0)
        assertTrue((bits and ButtonLatchBits.X) != 0)
        assertTrue((bits and ButtonLatchBits.Y) != 0)
        assertTrue((bits and ButtonLatchBits.L_STICK) != 0)
        assertEquals("Consuming bits clears latch", 0, latch.consumeLatchedBits())

        // Holding A across multiple callbacks does NOT re-latch
        latch.onSnapshot(DualControllerSnapshot(right = ControllerHandSnapshot(primaryPressed = true), timestampMs = 130L))
        assertTrue((latch.consumeLatchedBits() and ButtonLatchBits.A) != 0)
        latch.onSnapshot(DualControllerSnapshot(right = ControllerHandSnapshot(primaryPressed = true), timestampMs = 138L))
        assertEquals(0, latch.consumeLatchedBits() and ButtonLatchBits.A)
    }

    @Test
    fun disconnectTimeoutZeroesAxesAndHotReconnectRecovers() {
        val proc = DragonInputProcessor()
        val out = ProcessedControllerFrame()

        // Active flight + pearl held at t=1000ms
        val activeSnap = DualControllerSnapshot(
            left = ControllerHandSnapshot(stickY = 0.9f, gripValue = 0.9f),
            right = ControllerHandSnapshot(gripValue = 0.9f),
            timestampMs = 1000L,
        )
        proc.process(activeSnap, 0, nowMs = 1020L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out)
        assertFalse(out.timedOut)
        assertTrue(out.moveForward > 0.7f)
        assertTrue(out.pearlHeld)

        // Controller sleeps / disconnects (> 400ms stale snapshot): MUST zero all axes & release pearl
        proc.process(activeSnap, 0, nowMs = 1600L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out)
        assertTrue(out.timedOut)
        assertEquals(0f, out.moveForward, 1e-6f)
        assertEquals(0f, out.boostFactor, 1e-6f)
        assertFalse(out.pearlHeld)

        // Controller hot-reconnects with fresh snapshot -> immediately responsive again
        val reconnected = activeSnap.copy(timestampMs = 1650L)
        proc.process(reconnected, 0, nowMs = 1666L, dt = 0.016f, leftUiBlocked = false, rightUiBlocked = false, out = out)
        assertFalse(out.timedOut)
        assertTrue(out.moveForward > 0.7f)
        assertTrue(out.pearlHeld)
    }

    @Test
    fun uiRayGuardAndBlockedFlagsPreventTriggerMiracleConflicts() {
        val panel = PanelBounds(
            center = Vec3(0f, 1.2f, -2.1f),
            rotation = Quat.IDENTITY,
            widthMeters = 1.4f,
            heightMeters = 0.6f,
            enabled = true,
        )
        val mini = PanelBounds(enabled = false)

        // Aiming straight at panel center -> HIT
        val aimCenter = StagePose(Vec3(0f, 1.2f, 0f), Quat.IDENTITY)
        assertTrue(PanelRayGuard.isRayTargetingAnyUi(aimCenter, panel, mini))

        // Aiming up into the sky above panel -> MISS
        val aimSky = StagePose(Vec3(0f, 1.2f, 0f), Quat.fromAxisAngle(Vec3.RIGHT, 35f * DEG2RAD))
        assertFalse(PanelRayGuard.isRayTargetingAnyUi(aimSky, panel, mini))

        // Panel disabled -> MISS
        assertFalse(PanelRayGuard.rayHitsPanel(Vec3(0f, 1.2f, 0f), Vec3(0f, 0f, -1f), panel.copy(enabled = false)))

        // Aiming away (behind ray) -> MISS
        assertFalse(PanelRayGuard.rayHitsPanel(Vec3(0f, 1.2f, 0f), Vec3(0f, 0f, 1f), panel))

        // InputProcessor must suppress both Right Trigger roar and Left Trigger thunder when UI blocked
        val proc = DragonInputProcessor()
        val out = ProcessedControllerFrame()
        proc.process(
            DualControllerSnapshot(
                left = ControllerHandSnapshot(triggerValue = 0.95f, triggerPressed = true),
                right = ControllerHandSnapshot(triggerValue = 0.95f, triggerPressed = true),
                timestampMs = 2000L,
            ),
            latchedBits = ButtonLatchBits.L_TRIGGER or ButtonLatchBits.R_TRIGGER,
            nowMs = 2016L,
            dt = 0.016f,
            leftUiBlocked = true,
            rightUiBlocked = true,
            out = out,
        )
        assertEquals(0f, out.roarFiredPower, 1e-6f)
        assertEquals(0f, out.roarChargeLevel, 1e-6f)
        assertFalse(out.thunderFired)
    }

    @Test
    fun analogRoarQuickPullVsFullChargeAndThunderHysteresis() {
        val proc = DragonInputProcessor()
        val out = ProcessedControllerFrame()

        // 1) Half-hold right trigger builds charge smoothly, then releasing after > 0.22s fires enhanced roar
        var tMs = 1000L
        repeat(20) {
            proc.process(
                DualControllerSnapshot(right = ControllerHandSnapshot(triggerValue = 0.55f), timestampMs = tMs),
                latchedBits = 0, nowMs = tMs, dt = 0.02f, leftUiBlocked = false, rightUiBlocked = false, out = out,
            )
            tMs += 20L
        }
        assertTrue("Roar should be charging while held at 0.55", out.roarChargeLevel > 0.25f)
        assertEquals(0f, out.roarFiredPower, 1e-6f)

        // Release triggers charged roar burst
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(triggerValue = 0.05f), timestampMs = tMs),
            latchedBits = 0, nowMs = tMs, dt = 0.02f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertTrue("Releasing charged trigger should fire roar burst", out.roarFiredPower >= 0.85f)

        // Cooldown prevents immediate spam
        proc.process(
            DualControllerSnapshot(right = ControllerHandSnapshot(triggerValue = 0.95f, triggerPressed = true), timestampMs = tMs + 40L),
            latchedBits = ButtonLatchBits.R_TRIGGER, nowMs = tMs + 40L, dt = 0.02f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertEquals(0f, out.roarFiredPower, 1e-6f)

        // 2) Left trigger fires thunder once, requires cooldown + hysteresis drop below 0.32 to re-arm
        proc.process(
            DualControllerSnapshot(left = ControllerHandSnapshot(triggerValue = 0.80f), timestampMs = tMs + 60L),
            latchedBits = 0, nowMs = tMs + 60L, dt = 0.02f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertTrue(out.thunderFired)

        // Still held above 0.32 even after cooldown -> must NOT re-trigger
        proc.process(
            DualControllerSnapshot(left = ControllerHandSnapshot(triggerValue = 0.50f), timestampMs = tMs + 2000L),
            latchedBits = 0, nowMs = tMs + 2000L, dt = 0.1f, leftUiBlocked = false, rightUiBlocked = false, out = out,
        )
        assertFalse(out.thunderFired)

        // LightningMiracleState double-restrike envelope decays cleanly to inactive after 0.48s
        val track = buildDragonTrack()
        val redPose = track.sample(0.2f)
        val hiddenWhite = redPose.copy(vis = 0f)
        val anchors = sampleAnchors()
        val bolt = LightningMiracleState()
        bolt.trigger(redPose, hiddenWhite, anchors, Vec3(0f, 12f, 80f), Vec3(0f, 0f, -1f))
        assertTrue(bolt.isActive)
        assertFalse(bolt.isDualResonance)
        bolt.update(0.06f)
        bolt.update(0.06f) // activeAge = 0.12s -> secondary restrike brightens bolt!
        assertTrue("Restrike peak keeps envelope bright near 0.12s (got ${bolt.envelope})", bolt.envelope > 0.55f)
        repeat(10) { bolt.update(0.06f) }
        assertFalse("Bolt must extinguish cleanly after 0.48s", bolt.isActive)

        // Dual dragon mode switches thunder to frost-fire resonance
        bolt.trigger(redPose, redPose, anchors, Vec3(0f, 12f, 80f), null)
        assertTrue(bolt.isDualResonance)

        // RoarMiracleState decays crisply within ~3.5s (no legacy 12s hang!)
        val roar = RoarMiracleState()
        roar.trigger(power = 1.25f, whiteVisible = true, redMouthPos = redPose.mouthPos, pearlResonance = true)
        assertTrue(roar.redBurst > 1.0f)
        assertTrue(roar.shockRingAge >= 0f)
        repeat(70) { roar.update(0.05f, 0f) } // 3.5 seconds
        assertTrue("Roar burst should settle crisply within 3.5s, was ${roar.redBurst}", roar.redBurst < 0.02f)
    }

    @Test
    fun vrCameraRigGazeAlignedFlightEyePivotTurnBoundsAndSingularityGuard() {
        val track = buildDragonTrack()
        val pose = track.sample(0.2f)
        val anchors = sampleAnchors()
        val rig = VrCameraRig()
        rig.setRoomAnchor(Vec3(0f, 1.5f, 0f), yawRad = 0f)
        rig.selectViewpoint(VrViewpoint.VALLEY_PANORAMA, snap = true)
        val base = rig.update(4.0f, 0.016f, pose, pose, anchors)

        // 1) HMD rotated 90 deg right (-Y yaw = -PI/2 -> forward = +X in Stage): pushing Left Stick forward moves toward +X!
        val lookRightHmd = StagePose(Vec3(0f, 1.5f, 0f), Quat.fromYaw(-(PI / 2.0).toFloat()))
        repeat(15) {
            rig.applyFlightInput(
                strafe = 0f, forward = 1f, vertical = 0f, boostFactor = 1f,
                smoothTurn = 0f, snapTurnDeltaRad = 0f, liveHmdPose = lookRightHmd, dt = 0.03f,
            )
        }
        val flown = rig.update(4.0f, 0.016f, pose, pose, anchors, lookRightHmd)
        assertTrue("Gaze-aligned flight should move right (+X), dx=${flown.viewerWorldPos.x - base.viewerWorldPos.x}",
            flown.viewerWorldPos.x - base.viewerWorldPos.x > 8.0f)

        // 2) Eye-pivot turning: standing 1.2m away from anchor in real room, Snap Turn keeps live eye world position invariant!
        rig.recenter()
        val walkedHmd = StagePose(Vec3(1.2f, 1.5f, -0.8f), Quat.IDENTITY)
        val beforeTurn = rig.update(4.0f, 0.016f, pose, pose, anchors, walkedHmd)
        val eyeWorldBefore = WorldSpaceMapper.stagePointToWorld(walkedHmd.position, beforeTurn.worldPos, beforeTurn.worldQuat)

        rig.applyFlightInput(
            strafe = 0f, forward = 0f, vertical = 0f, boostFactor = 0f,
            smoothTurn = 0f, snapTurnDeltaRad = 30f * DEG2RAD, liveHmdPose = walkedHmd, dt = 0.016f,
        )
        val afterTurn = rig.update(4.0f, 0.016f, pose, pose, anchors, walkedHmd)
        val eyeWorldAfter = WorldSpaceMapper.stagePointToWorld(walkedHmd.position, afterTurn.worldPos, afterTurn.worldQuat)
        assertEquals("Eye-pivot snap turn keeps X stationary", eyeWorldBefore.x, eyeWorldAfter.x, 0.05f)
        assertEquals("Eye-pivot snap turn keeps Z stationary", eyeWorldBefore.z, eyeWorldAfter.z, 0.05f)

        // 3) Altitude bounds & no sink-hole bug: push DOWN for 4s, then UP for 0.3s -> MUST immediately rise above 2.2m!
        rig.selectViewpoint(VrViewpoint.LAKESIDE_PAVILION, snap = true)
        rig.update(4.0f, 0.016f, pose, pose, anchors)
        repeat(80) {
            rig.applyFlightInput(0f, 0f, vertical = -1f, 0f, 0f, 0f, null, dt = 0.05f)
        }
        val atFloor = rig.update(4.0f, 0.016f, pose, pose, anchors)
        assertTrue("Floor clamp must stay >= 2.2m, was ${atFloor.viewerWorldPos.y}", atFloor.viewerWorldPos.y >= VrCameraRig.MIN_WORLD_Y - 1e-3f)

        repeat(6) {
            rig.applyFlightInput(0f, 0f, vertical = 1f, 0f, 0f, 0f, null, dt = 0.05f)
        }
        val roseImmediately = rig.update(4.0f, 0.016f, pose, pose, anchors)
        assertTrue("No altitude sink-hole: viewer must rise immediately above floor (y=${roseImmediately.viewerWorldPos.y})",
            roseImmediately.viewerWorldPos.y > atFloor.viewerWorldPos.y + 1.0f)

        // 4) Ceiling clamp & outer valley radius clamp
        repeat(200) {
            rig.applyFlightInput(strafe = 1f, forward = 1f, vertical = 1f, boostFactor = 1f, 0f, 0f, null, dt = 0.05f)
        }
        val atBounds = rig.update(4.0f, 0.016f, pose, pose, anchors)
        assertTrue("Ceiling must stay <= 175m", atBounds.viewerWorldPos.y <= VrCameraRig.MAX_WORLD_Y + 1e-3f)
        val rFromValley = hypot(
            atBounds.viewerWorldPos.x - VrCameraRig.VALLEY_CENTER_X,
            atBounds.viewerWorldPos.z - VrCameraRig.VALLEY_CENTER_Z,
        )
        assertTrue("Valley radius must stay <= 165m, was $rFromValley", rFromValley <= VrCameraRig.VALLEY_MAX_RADIUS + 0.05f)

        // 5) DRAGON_CLOSEUP vertical-dive singularity never flips 180 deg
        val diveTrack = buildDragonTrack(headPitchRad = (PI / 2.0 - 0.001).toFloat())
        val divingPose = diveTrack.sample(0.2f)
        rig.selectViewpoint(VrViewpoint.DRAGON_CLOSEUP, snap = true)
        val normalClose = rig.update(4.0f, 0.016f, pose, pose, anchors)
        val diveClose = rig.update(4.0f, 0.016f, divingPose, divingPose, anchors)
        assertTrue(diveClose.worldPos.isFinite() && diveClose.worldQuat.isFinite())
        assertEquals("Horizon stays strictly level during vertical dive", 0f, diveClose.worldQuat.x, 1e-5f)
        assertTrue("Closeup yaw should not flip wildly on vertical dive", abs(diveClose.viewerYawRad - normalClose.viewerYawRad) < 0.8f)

        // 6) DUEL_ARENA smooth bridge across BLAST..FINALE
        rig.selectViewpoint(VrViewpoint.DUEL_ARENA, snap = true)
        val bridgeTf = rig.update(FilmBeats.BLAST + 0.75f, 0.016f, pose, pose, anchors)
        assertTrue(bridgeTf.worldPos.isFinite() && bridgeTf.worldQuat.isFinite())
    }

    @Test
    fun all5ViewpointsAnd8ChaptersCycleAndMapCleanly() {
        assertEquals(5, VrViewpoint.entries.size)
        var vp = VrViewpoint.VALLEY_PANORAMA
        val seenVps = mutableSetOf<VrViewpoint>()
        repeat(5) {
            seenVps.add(vp)
            vp = vp.next()
        }
        assertEquals(5, seenVps.size)
        assertEquals(VrViewpoint.VALLEY_PANORAMA, vp)

        assertEquals(8, StoryChapter.entries.size)
        var ch = StoryChapter.AWAKEN
        val seenChs = mutableSetOf<StoryChapter>()
        repeat(8) {
            seenChs.add(ch)
            assertEquals("Chapter activeAt its own startTime", ch, StoryChapter.activeAt(ch.startTimeSec))
            ch = ch.next()
        }
        assertEquals(8, seenChs.size)
        assertEquals(StoryChapter.AWAKEN, ch)
    }

    @Test
    fun worldSpaceMapperRoundTripAndStereoPan() {
        val worldQ = Quat.fromYaw(0.73f)
        val worldP = Vec3(14.5f, -9.2f, 52.3f)
        val original = Vec3(-18.4f, 44.1f, -27.6f)
        val inStage = WorldSpaceMapper.worldPointToStage(original, worldP, worldQ)
        val roundTrip = WorldSpaceMapper.stagePointToWorld(inStage, worldP, worldQ)
        assertEquals(original.x, roundTrip.x, 1e-4f)
        assertEquals(original.y, roundTrip.y, 1e-4f)
        assertEquals(original.z, roundTrip.z, 1e-4f)

        // Stereo pan: source to the right (+X) -> pan == +1, rightVol > leftVol
        val panRight = WorldSpaceMapper.computeStereoPan(Vec3(30f, 10f, 0f), Vec3(0f, 10f, 0f), Vec3.RIGHT)
        assertEquals(1f, panRight, 1e-4f)
        val (lVol, rVol) = WorldSpaceMapper.panToVolumes(panRight, 0.95f)
        assertTrue("Right pan makes right channel louder (l=$lVol, r=$rVol)", rVol > lVol)
    }

    @Test
    fun dragonPearl6DoFTrackingBoundedGazeMouthSyncAndNanTolerance() {
        val track = buildDragonTrack()
        val redBase = track.sample(0.2f)
        val pearl = DragonPearlState()

        val worldQ = Quat.fromYaw(0.35f)
        val worldP = Vec3(0f, 1.5f, 0f) - worldQ.rotate(Vec3(0f, 30f, 16f))
        val hmdStage = StagePose(Vec3(0f, 1.5f, 0f), Quat.IDENTITY)
        // Right hand extended forward slightly to the right of the dragon's snout
        val rightHandStage = StagePose(Vec3(0.35f, 1.45f, -0.55f), Quat.IDENTITY)

        repeat(40) {
            pearl.update(
                dt = 0.03f,
                isHeld = true,
                rightPoseStage = rightHandStage,
                hmdPoseStage = hmdStage,
                worldPosRoot = worldP,
                worldQuatRoot = worldQ,
                viewerWorldPos = Vec3(0f, 30f, 16f),
                viewerWorldForward = Vec3(0f, 0f, -1f),
                viewpoint = VrViewpoint.DRAGON_CLOSEUP,
                redPose = redBase,
            )
        }

        assertTrue(pearl.held && pearl.visible)
        assertTrue(pearl.alpha > 0.95f)
        assertTrue("Pearl stays above emerald lake", pearl.worldPos.y >= DragonPearlState.MIN_PEARL_Y)
        assertTrue("Dragon gaze lock active when pearl is in front of snout", pearl.gazeLockWeight > 0.5f)
        assertTrue("Gaze yaw bounded within +-26 deg", abs(pearl.gazeYawRad) <= DragonPearlState.MAX_GAZE_YAW_RAD + 1e-4f)
        assertTrue("Gaze pitch bounded within +-18 deg", abs(pearl.gazePitchRad) <= DragonPearlState.MAX_GAZE_PITCH_RAD + 1e-4f)

        // Overlay rotates mouthPos around headPos consistently with tilted headQuat!
        val overlay = DragonInteractionOverlay().apply {
            roarBurst = 1.0f
            gazeYawRad = 0.35f
            gazePitchRad = -0.15f
            gazeLockWeight = 0.9f
            wallTimeSec = 1.2f
        }
        val adjusted = track.sample(0.2f, overlay = overlay)
        val baseMouthDist = redBase.mouthPos.distanceTo(redBase.headPos)
        val adjMouthDist = adjusted.mouthPos.distanceTo(adjusted.headPos)
        assertEquals("Rigid head rotation preserves head-to-mouth radius", baseMouthDist, adjMouthDist, 1e-3f)
        assertFalse("Mouth position rotates along with roaring/gazing head", adjusted.mouthPos == redBase.mouthPos)

        // Releasing grip smoothly fades pearl out
        repeat(30) {
            pearl.update(0.03f, false, rightHandStage, hmdStage, worldP, worldQ, Vec3(0f, 30f, 16f), Vec3(0f, 0f, -1f), VrViewpoint.DRAGON_CLOSEUP, redBase)
        }
        assertFalse("Pearl fades out cleanly after release", pearl.visible)

        // NaN / Infinity controller & HMD poses never produce NaN pearl or gaze
        val badPose = StagePose(Vec3(Float.NaN, Float.POSITIVE_INFINITY, 0f), Quat(Float.NaN, 0f, 0f, 0f))
        assertFalse(badPose.isTrackedPose())
        pearl.update(0.03f, true, badPose, badPose, worldP, worldQ, Vec3(0f, 30f, 16f), Vec3(0f, 0f, -1f), VrViewpoint.VALLEY_PANORAMA, redBase)
        assertTrue(pearl.worldPos.isFinite())
        assertTrue(pearl.gazeYawRad.isFinite() && pearl.gazePitchRad.isFinite())
    }

    @Test
    fun mainSpireAntiClippingFullChargeAutoBurstAndNeckSafeBehindHeadGaze() {
        val track = buildDragonTrack()
        val redBase = track.sample(0.2f)
        val anchors = sampleAnchors()

        // 1) Main karst spire anti-clipping: flying straight into rockMain (10, 40, -66) pushes viewer outside rMin
        val rig = VrCameraRig()
        rig.selectViewpoint(VrViewpoint.VALLEY_PANORAMA, snap = true)
        rig.update(4.0f, 0.016f, redBase, redBase, anchors)
        // Fly deep forward & up toward spire center (10, 40, -66)
        repeat(160) {
            rig.applyFlightInput(strafe = 0.22f, forward = 1.0f, vertical = 0.4f, boostFactor = 1f, 0f, 0f, null, dt = 0.05f)
        }
        val nearSpire = rig.update(4.0f, 0.016f, redBase, redBase, anchors)
        if (nearSpire.viewerWorldPos.y < VrCameraRig.SPIRE_TOP_Y) {
            val dSpire = hypot(
                nearSpire.viewerWorldPos.x - VrCameraRig.SPIRE_CENTER_X,
                nearSpire.viewerWorldPos.z - VrCameraRig.SPIRE_CENTER_Z,
            )
            assertTrue("Viewer must never clip inside main spire core (dist=$dSpire)", dSpire >= VrCameraRig.SPIRE_TOP_RADIUS - 0.05f)
        }

        // 2) Full-charge right trigger auto-bursts at max power (~1.32) once charge hits 1.0
        val proc = DragonInputProcessor()
        val out = ProcessedControllerFrame()
        var maxPowerFired = 0f
        var tMs = 1000L
        repeat(60) {
            proc.process(
                DualControllerSnapshot(right = ControllerHandSnapshot(triggerValue = 0.70f), timestampMs = tMs),
                latchedBits = 0, nowMs = tMs, dt = 0.02f, leftUiBlocked = false, rightUiBlocked = false, out = out,
            )
            if (out.roarFiredPower > maxPowerFired) maxPowerFired = out.roarFiredPower
            tMs += 20L
        }
        assertTrue("Full-charge auto-burst must fire super roar >= 1.25 (got $maxPowerFired)", maxPowerFired >= 1.25f)

        // 3) Neck-safe gaze cone: pearl placed directly BEHIND dragon skull (z = -25 vs head at z = 0 facing +Z)
        val pearl = DragonPearlState()
        val behindViewer = Vec3(0f, 30f, -25f)
        val worldP = Vec3(0f, 1.5f, 0f) - behindViewer
        val hmdStage = StagePose(Vec3(0f, 1.5f, 0f), Quat.IDENTITY)
        val handStage = StagePose(Vec3(0f, 1.45f, -0.30f), Quat.IDENTITY)
        repeat(25) {
            pearl.update(
                dt = 0.03f,
                isHeld = true,
                rightPoseStage = handStage,
                hmdPoseStage = hmdStage,
                worldPosRoot = worldP,
                worldQuatRoot = Quat.IDENTITY,
                viewerWorldPos = behindViewer,
                viewerWorldForward = Vec3(0f, 0f, -1f),
                viewpoint = VrViewpoint.VALLEY_PANORAMA,
                redPose = redBase,
            )
        }
        assertTrue("Behind-head pearl must keep gazeLockWeight near zero (was ${pearl.gazeLockWeight})", pearl.gazeLockWeight < 0.05f)
        assertTrue("Behind-head pearl must not twist neck (yaw=${pearl.gazeYawRad})", abs(pearl.gazeYawRad) < 0.05f)
    }
}
