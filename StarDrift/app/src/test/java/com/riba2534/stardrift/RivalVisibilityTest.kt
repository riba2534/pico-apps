package com.riba2534.stardrift

import com.riba2534.stardrift.game.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class RivalVisibilityTest {
    private val camera = ChaseCamera()
    private fun at(x: Float, z: Float, y: Float = 0f) =
        RivalVisibility.opacity(camera, camera.position + Vec3(x, y, z))

    @Test fun rearWingAndHeadCannotSplitTheTwoEyes() {
        // Replay at the 22.13 s readout, then the trailing kart passes the chase rig.
        for (x in listOf(-1.34f, -1.29f, 0f, 1.34f)) {
            for (z in listOf(-1.73f, 0f, 1.73f)) {
                for (y in listOf(-0.9f, -1.05f, -2.2f)) assertEquals(0f, at(x, z, y))
            }
        }
    }

    @Test fun smoothApproachAndDepartureHaveNoHistoryOrFacingDependency() {
        var last = 0f
        for (i in 0..600) {
            val distance = i / 100f
            val value = at(0f, distance)
            assertTrue(value in last..1f)
            assertTrue(value - last < 0.008f)
            assertEquals(value, at(-distance, 0f))
            assertEquals(value, at(0f, -distance))
            last = value
        }
        assertEquals(0f, at(2.85f, 0f))
        assertEquals(0.5f, at(3.825f, 0f), 0.00001f)
        assertEquals(1f, at(4.8f, 0f))
        assertEquals(0f, at(0f, 0f))
        assertEquals(1f, at(0f, 8.9f))
    }

    @Test fun cockpitAndOverviewNeverCullOpponentsOnViewSwitch() {
        for (mode in listOf(ViewMode.COCKPIT, ViewMode.OVERVIEW)) {
            camera.mode = mode
            assertEquals(1f, at(0f, 0f))
            assertEquals(1f, at(-2.08f, 1.73f))
            camera.mode = ViewMode.CHASE
            assertEquals(0f, at(0f, 0f))
        }
    }

    @Test fun demoNearPassAndNormalOvertakesAcrossAllChaseDistances() {
        val race = Race()
        race.startCountdown(Mode.DEMO)
        val idle = DriveInput()
        val cameras = listOf(5.4f, 8.9f, 10f).map { ChaseCamera().apply { distance = it } }
        var near = 0
        var passing = 0
        repeat(270 + 32 * 90) {
            race.update(Race.STEP, idle)
            val player = race.track.sampleAt(race.player.s)
            for (cam in cameras) {
                cam.update(race.player, player, Race.STEP)
                val forward = Vec3(-sin(cam.yaw), 0f, -cos(cam.yaw))
                for (i in 1..3) {
                    val rival = race.karts[i]
                    val sample = race.track.sampleAt(rival.s)
                    val kart = sample.pos + sample.right * rival.d
                    val value = RivalVisibility.opacity(cam, kart)
                    val depth = (kart - cam.position) dot forward
                    if (abs(depth - cam.distance) <= 1f || depth > cam.distance) {
                        assertEquals(1f, value)
                        if (abs(depth - cam.distance) <= 1f) passing++
                    }
                    if (i == 2 && cam.distance == 8.9f &&
                        (race.raceTime in 22.13f..22.22f || race.raceTime in 29.4f..29.8f)) {
                        assertEquals(0f, value)
                        near++
                    }
                }
            }
        }
        assertTrue(near >= 40)
        assertTrue(passing > 100)
    }
}
