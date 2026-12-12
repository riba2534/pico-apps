package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import com.riba2534.crimsonloong.core.DuelLightRange.FULL
import com.riba2534.crimsonloong.core.DuelLightRange.VALLEY
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DuelLightRangeTest {
    private fun asset(name: String) = File("src/main/assets/meshes/$name")
    private fun track(name: String) = DragonTrack.parse(asset("dragon_anim_$name.canm").readBytes())
    private val red = track("red")
    private val white = track("white")
    private val viewer = Vec3(-5.8f, 12.2f, 83.5f)
    private val roar = RoarMiracleState()
    private val bolt = LightningMiracleState()
    private val pearl = DragonPearlState()

    private fun DuelLightRange.selectAt(
        time: Float = 64.5f,
        valley: Boolean = true,
        trial: Boolean = false,
        boltLight: Boolean = false,
        fire: Vec3 = red.sample(time).mouthPos,
        frost: Vec3 = white.sample(time).mouthPos,
    ) = select(time, valley, viewer, fire, frost, trial, boltLight, roar, bolt, pearl)

    @Test fun withoutLightningOrInteractionTheTwoRangeChangesAreInDarkness() {
        var last = FULL
        var changes = 0
        for (frame in 0..9000) {
            val t = frame * .01f
            val next = last.selectAt(t)
            if (next != last) {
                for (pose in listOf(red.sample(t), white.sample(t))) {
                    assertEquals(0f, pose.charge + pose.breath, 0f)
                }
                changes++
            }
            if (t in 59.5f..68f) assertSame(VALLEY, next)
            if (t < 59f || t > 68.5f) assertSame(FULL, next)
            last = next
        }
        assertEquals(2, changes)
        assertEquals(listOf(46f, 48f, 36f, 38f), listOf(FULL.fire, FULL.frost, VALLEY.fire, VALLEY.frost))
    }

    @Test fun seekAndCloseViewsRestoreRangeWithoutWaitingForTimeToAdvance() {
        assertSame(VALLEY, FULL.selectAt())
        assertSame(FULL, VALLEY.selectAt(valley = false))
        assertSame(FULL, VALLEY.selectAt(trial = true))
        assertSame(FULL, VALLEY.selectAt(boltLight = true))
        for (t in listOf(4f, 21.2f, 24.4f, 39.4f, 49.5f, 55.5f, 72f)) assertSame(FULL, VALLEY.selectAt(t))
    }

    @Test fun eitherMouthNearViewerRestoresRangeWithHysteresis() {
        fun at(distance: Float) = viewer + Vec3(distance, 0f, 0f)
        assertSame(FULL, VALLEY.selectAt(fire = at(67.9f)))
        assertSame(FULL, VALLEY.selectAt(frost = at(67.9f)))
        assertSame(VALLEY, VALLEY.selectAt(frost = at(70f)))
        assertSame(FULL, FULL.selectAt(frost = at(70f)))
        assertSame(VALLEY, FULL.selectAt(frost = at(72.1f)))
        assertSame(FULL, VALLEY.selectAt(fire = at(Float.NaN)))
        assertSame(FULL, VALLEY.selectAt(frost = at(Float.POSITIVE_INFINITY)))
    }

    @Test fun controllerOverridesBothLightsAndRecovers() {
        val dragon = red.sample(64.5f)
        roar.update(.02f, .8f)
        assertSame(FULL, VALLEY.selectAt())
        roar.trigger(1f, true, dragon.mouthPos, false)
        assertSame(FULL, VALLEY.selectAt())
        roar.reset()
        pearl.update(.02f, true, null, null, Vec3.ZERO, Quat.IDENTITY, viewer,
            Vec3.FORWARD, VrViewpoint.VALLEY_PANORAMA, dragon)
        assertSame(FULL, VALLEY.selectAt())
        pearl.reset()
        bolt.trigger(dragon, white.sample(64.5f), FilmAnchors.parseJson(asset("dragon_rails.json").readText()), viewer, null)
        assertSame(FULL, VALLEY.selectAt())
        bolt.reset()
        assertSame(VALLEY, FULL.selectAt())
    }

    private val hand = StagePose(viewer + Vec3(.30f, -.20f, -.34f), Quat.IDENTITY)
    private val head = StagePose(viewer, Quat.IDENTITY)

    private fun step(dt: Float, held: Boolean, time: Float = 64.5f, tracked: Boolean = true) {
        pearl.update(dt, held, hand.takeIf { tracked }, head, Vec3.ZERO, Quat.IDENTITY,
            viewer, WorldSpaceMapper.STAGE_FORWARD, VrViewpoint.VALLEY_PANORAMA, red.sample(time))
    }

    @Test fun gazeUsesTheSameStrictBoundaryForSolvingAndRendering() {
        assertFalse(DragonPearlState.hasGazeWeight(Math.nextDown(.01f)))
        assertFalse(DragonPearlState.hasGazeWeight(.01f))
        assertTrue(DragonPearlState.hasGazeWeight(Math.nextUp(.01f)))
        step(1f / 90f, true)
        assertEquals(0f, pearl.gazeLockWeight, 0f)
        assertTrue(pearl.held && pearl.gazeActive)
        assertSame(FULL, VALLEY.selectAt())
        step(1f / 90f, false)
        assertTrue(!pearl.held && pearl.visible && pearl.gazeActive)
        assertSame(FULL, VALLEY.selectAt())
    }

    @Test fun oneFrameGripAt58DoesNotLockTheDuelToFullRange() {
        for (hz in listOf(30, 45, 60, 72, 90, 120)) {
            pearl.reset()
            var range = FULL
            for (frame in 0..(11 * hz)) {
                val time = 58f + frame.toFloat() / hz
                step(1f / hz, frame == 0, time)
                if (hz == 30) when (frame) {
                    0 -> assertEquals(.02791823f, pearl.gazeLockWeight, 1e-6f)
                    3 -> assertTrue(!pearl.visible && pearl.gazeActive)
                    195 -> assertTrue(pearl.gazeLockWeight > 0f && !pearl.gazeActive)
                }
                range = range.selectAt(time)
                assertSame("hz=$hz frame=$frame", if (time in 59f..68.5f) VALLEY else FULL, range)
            }
        }
    }

    @Test fun reacquiringDuringInvisibleGazeTailDoesNotFlashTheLights() {
        for (hz in listOf(30, 45, 72, 90)) {
            pearl.reset()
            val dt = 1f / hz
            var range = VALLEY
            repeat(2) {
                repeat(hz) {
                    step(dt, true)
                    range = range.selectAt()
                    assertSame(FULL, range)
                }
                for (frame in 1..hz) {
                    if (!pearl.visible) break
                    step(dt, false)
                    range = range.selectAt()
                    assertSame(FULL, range)
                }
                assertTrue(!pearl.visible && pearl.gazeActive)
            }
            var changes = 0
            repeat(2 * hz) {
                step(dt, false)
                val next = range.selectAt()
                assertSame(if (pearl.gazeLockWeight > .01f) FULL else VALLEY, next)
                if (next != range) changes++
                range = next
            }
            assertEquals(1, changes)
            assertSame(VALLEY, range)
            assertSame(FULL, range.selectAt(boltLight = true))
            assertSame(FULL, range.selectAt(trial = true))
            assertSame(FULL, range.selectAt(valley = false))
        }
    }

    @Test fun lostHandAndLateCallbackCannotReviveAnInvisiblePearl() {
        var now = 1000L
        val controls = PlaybackControls { now }
        fun read(grip: Boolean?, tracked: Boolean = true) {
            if (grip != null) controls.edges.onSnapshot(DualControllerSnapshot(
                ControllerHandSnapshot(), ControllerHandSnapshot(gripPressed = grip), now))
            controls.read(.016f, false, false, trackingLost = false, rightTurnTracked = tracked)
            step(.016f, controls.frame.pearlHeld, tracked = tracked)
            now += 16
        }
        repeat(20) { read(true) }
        assertSame(FULL, VALLEY.selectAt())
        read(true, tracked = false)
        assertFalse(pearl.held)
        repeat(4) {
            read(null)
            assertTrue(!pearl.held && pearl.visible)
            assertSame(FULL, FULL.selectAt())
        }
        repeat(80) { read(false) }
        assertFalse(pearl.gazeActive)
        assertSame(VALLEY, FULL.selectAt())
        read(true)
        assertTrue(pearl.held)
        assertSame(FULL, VALLEY.selectAt())
    }
}
