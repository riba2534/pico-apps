package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.*
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class TourRecoveryTest {
    private fun asset(name: String) = File("src/main/assets/abyssal/$name.bin").readBytes()
    private val world = WorldMeta.fromBytes(asset("world_meta"))
    private val field = CollisionField.fromBytes(asset("sdf_collision"), asset("obstacles"))
    private val route = TourSpline()
    private val vp1 = Viewpoints.buildAll(world).first()
    private val idle = SwimInput()
    private val anchor = Vec3(0f, 1.58f, 0f)

    private fun SwimPhysics.offset(room: Vec3) =
        WorldStageTransform.fromCamera(position, gardenYaw, anchor, 0f).stageToGardenDir(room)

    private fun runTour(
        hz: Int,
        shift: Vec3,
        start: Float = 75f,
        guided: Boolean = false,
        routeClock: Boolean = false,
        holdUntil: Float = start + 2f,
    ): Boolean {
        val s = SwimPhysics(vp1, field)
        s.guidedYaw = guided
        s.setTourEnabled(true)
        val dt = 1f / hz
        var blockedAt = -1f
        var stuck = 0
        var longest = 0
        var maxError = 0f
        var errorAt108 = 0f
        var maxStep = 0f
        var firstRestart = 0f
        var maxPausedProgress = 0f
        var addedPenetration = 0f
        var driftStall = 0
        var maxDriftStall = 0
        var endError = 0f
        fun clearance(p: Vec3) = minOf(field.obstacleClearance(p), -field.sample(p) - SwimPhysics.PLAYER_RADIUS)
        repeat(125 * hz) { frame ->
            val wall = frame * dt
            val phase = (if (routeClock) s.tourTimeSec else wall) - start
            val room = shift * minOf(phase * 2f, (holdUntil - start - phase) * 2f).coerceIn(0f, 1f)
            val previous = s.position
            val previousTime = s.tourTimeSec
            val from = previous + s.offset(room)
            s.step(dt, idle, spline = route, trackedOffset = s.offset(room))
            val distance = (s.position - previous).length()
            val error = (s.position - route.sampleAtTime(s.tourTimeSec).position).length()
            if (frame > 0) maxStep = maxOf(maxStep, distance)
            maxError = maxOf(maxError, error)
            if (frame == (107.84f * hz).toInt()) errorAt108 = error
            if (frame == 120 * hz - 1) endError = error
            if (s.lastCollisionStrength > 0f || s.tourTimeSec == previousTime) {
                if (blockedAt < 0f) blockedAt = previousTime
                maxPausedProgress = maxOf(maxPausedProgress, s.tourTimeSec - previousTime)
            } else if (blockedAt >= 0f && firstRestart == 0f && distance > 0f) firstRestart = distance
            if (error > 1f && distance < 0.1f * dt) driftStall++ else driftStall = 0
            maxDriftStall = maxOf(maxDriftStall, driftStall)
            if (phase in 2f..12f && distance < 0.1f * dt) {
                stuck++
                longest = maxOf(longest, stuck)
            } else stuck = 0
            if (frame > 0 && phase in 0f..12f) {
                val eye = s.position + s.offset(room)
                addedPenetration = maxOf(addedPenetration, minOf(0f, clearance(from)) - clearance(eye))
            }
        }
        println("hz=$hz shift=$shift start=$start guided=$guided first=$blockedAt routeClock=$routeClock stall=${maxDriftStall * dt} " +
            "stuckSec=${longest * dt} maxError=$maxError error107=$errorAt108 error120=$endError " +
            "step=$maxStep restart=$firstRestart blockedTimeDelta=$maxPausedProgress penetration=$addedPenetration end=${s.tourTimeSec}")
        assertTrue("lost the route by $maxError m", maxError < 0.002f)
        assertTrue("blocked after returning to seat", longest * dt < 0.15f)
        assertTrue("unsafe step $maxStep", maxStep <= 10.51f * dt)
        assertTrue("extra penetration $addedPenetration", addedPenetration < 0.001f)
        assertTrue("did not finish the return leg", s.tourTimeSec > 120f)
        if (blockedAt >= 0f) {
            assertEquals(0f, maxPausedProgress, 0.00001f)
            assertTrue("restart step $firstRestart", firstRestart > 0f && firstRestart < 1f * dt)
        } else if (shift == Vec3.ZERO) {
            assertEquals(125f, s.tourTimeSec, 0.03f)
        }
        return blockedAt >= 0f
    }

    @Test fun bothReturnLegReprosAndSingleAxisControls() {
        val failures = mutableListOf<String>()
        for (hz in listOf(30, 60, 72, 90)) {
            for (shift in listOf(Vec3.ZERO, Vec3(0.2f, 0f, 0f), Vec3(0f, -0.2f, 0f), Vec3(0f, 0f, 0.17f),
                Vec3(0.2f, -0.2f, 0f), Vec3(0.2f, 0f, 0.17f))) {
                // Match the independent replay's spline-time input, including its hold and return.
                try {
                    assertFalse(runTour(hz, shift, routeClock = true))
                } catch (e: AssertionError) {
                    failures += "$hz $shift ${e.message}"
                }
            }
        }
        assertTrue(failures.joinToString(), failures.isEmpty())
    }

    @Test fun sameSwimmerFinishesAfterARealContact() {
        // Physical time keeps advancing even while a blocked tour is paused.
        for (hz in listOf(30, 60, 72, 90)) {
            runTour(hz, Vec3(0.2f, -0.2f, 0f))
            runTour(hz, Vec3(0.2f, 0f, 0.17f))
            runTour(hz, Vec3(0.2f, -0.31f, 0.17f), start = 74.8f)
            runTour(hz, Vec3(0.2f, -0.2f, 0f), start = 75.2f, guided = true)
            assertTrue(runTour(hz, Vec3(0.4f, -0.6f, 0.3f)))
        }
    }

    @Test fun sustainedCrouchClearsTheSanctuaryOnReturn() {
        for (hz in listOf(30, 60, 72, 90)) {
            for (shift in listOf(Vec3(0f, -0.1f, 0f), Vec3(0f, -0.2f, 0f), Vec3(0f, -0.4f, 0f),
                Vec3(0.2f, -0.31f, 0.17f))) {
                assertFalse(runTour(hz, shift, start = 1f, routeClock = true, holdUntil = 130f))
            }
        }
        assertEquals(vp1.position, route.sampleAtTime(0f).position)
        assertEquals(vp1.position, route.sampleAtTime(120f).position)
    }

    @Test fun persistentObstacleAllowsImmediateTakeover() {
        val s = SwimPhysics(vp1, field)
        s.setTourEnabled(true, 60f)
        val shift = Vec3(0.4f, -0.6f, 0.3f)
        repeat(17 * 60) {
            val room = if (s.tourTimeSec < 75f) Vec3.ZERO else shift
            s.step(1f / 60, idle, spline = route, trackedOffset = s.offset(room))
        }
        val point = s.position
        val pausedAt = s.tourTimeSec
        assertTrue(pausedAt in 75f..76.5f)
        repeat(180) { s.step(1f / 60, idle, spline = route, trackedOffset = s.offset(shift)) }
        assertEquals(point, s.position)
        assertEquals(pausedAt, s.tourTimeSec, 0f)
        assertTrue(s.tourActive && s.speed == 0f)
        s.step(1f / 60, SwimInput(strafe = -0.7f), spline = route, trackedOffset = s.offset(shift))
        assertTrue(!s.tourActive && s.tourCancelledByInputThisStep)
    }
}
