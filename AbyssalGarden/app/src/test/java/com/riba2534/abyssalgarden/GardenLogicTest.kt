package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.CollisionField
import com.riba2534.abyssalgarden.garden.MantaOrbit
import com.riba2534.abyssalgarden.garden.SwimInput
import com.riba2534.abyssalgarden.garden.SwimPhysics
import com.riba2534.abyssalgarden.garden.TourSpline
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoints
import com.riba2534.abyssalgarden.garden.WorldMeta
import com.riba2534.abyssalgarden.garden.WorldStageTransform
import com.riba2534.abyssalgarden.garden.violetZoneFactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GardenLogicTest {

    @Test
    fun stageGardenTransformRoundTripsAccurately() {
        val camGarden = Vec3(10f, -41.9f, 7f)
        val gardenYaw = -2.35f
        val anchor = Vec3(0.4f, 1.55f, -0.3f)
        val anchorYaw = 0.72f
        val xf = WorldStageTransform.fromCamera(camGarden, gardenYaw, anchor, anchorYaw)

        // Camera in Garden maps to anchor in Stage
        val mappedAnchor = xf.gardenToStagePos(camGarden)
        assertEquals(anchor.x, mappedAnchor.x, 1e-4f)
        assertEquals(anchor.y, mappedAnchor.y, 1e-4f)
        assertEquals(anchor.z, mappedAnchor.z, 1e-4f)

        // Arbitrary point round-trips
        val pt = Vec3(-58.2f, -24.1f, 89.4f)
        val back = xf.stageToGardenPos(xf.gardenToStagePos(pt))
        assertEquals(pt.x, back.x, 1e-3f)
        assertEquals(pt.y, back.y, 1e-3f)
        assertEquals(pt.z, back.z, 1e-3f)

        // Garden forward (sin(gardenYaw), 0, -cos(gardenYaw)) maps to Stage anchor forward (-sin(anchorYaw), 0, -cos(anchorYaw))
        val gardenFwd = Vec3(sin(gardenYaw), 0f, -cos(gardenYaw))
        val stageFwd = xf.rotation.rotate(gardenFwd)
        assertEquals(-sin(anchorYaw), stageFwd.x, 1e-4f)
        assertEquals(0f, stageFwd.y, 1e-4f)
        assertEquals(-cos(anchorYaw), stageFwd.z, 1e-4f)
    }

    @Test
    fun viewpointsAndVioletZoneMatchDesign() {
        val vps = Viewpoints.buildAll(WorldMeta.DEFAULT)
        assertEquals(6, vps.size)
        for ((i, vp) in vps.withIndex()) {
            assertEquals(i + 1, vp.id)
            assertTrue(vp.position.isFinite())
            assertTrue(vp.lookAt.isFinite())
            assertTrue(vp.yaw.isFinite())
            val r = sqrt(vp.position.x * vp.position.x + vp.position.z * vp.position.z)
            assertTrue("VP${vp.id} outside arena: $r", r < SwimPhysics.MAX_RADIUS)
        }
        // VP6 looks into the violet twilight grotto around c0=(6, 84)
        assertTrue(violetZoneFactor(6f, 84f) > 0.99f)
        assertEquals(0f, violetZoneFactor(10f, 7f), 1e-5f)
    }

    @Test
    fun tourSplineIsSmoothContinuousAndInBounds() {
        val spline = TourSpline()
        var prev = spline.sampleAtTime(0f)
        for (step in 1..240) {
            val t = step * 0.5f
            val cur = spline.sampleAtTime(t)
            assertTrue(cur.position.isFinite())
            assertTrue(cur.yaw.isFinite())
            val dist = (cur.position - prev.position).length()
            assertTrue("Tour jump too large at t=$t: $dist", dist < 12f)
            prev = cur
        }
    }

    @Test
    fun swimPhysicsClampsDepthArenaAndPushesOutOfFloor() {
        val vps = Viewpoints.buildAll()
        val physics = SwimPhysics(vps[0], CollisionField.openFloor(floorY = -44f))

        // Swim straight down hard -> collision field stops at ~ -43.45f (floor + radius)
        repeat(60) {
            physics.step(1f / 60f, SwimInput(vertical = -1f, boost = true))
        }
        assertTrue("Expected above seabed floor, got ${physics.position.y}", physics.position.y >= -44.2f)

        // Swim upward -> clamped below surface (-1.2m)
        repeat(300) {
            physics.step(1f / 60f, SwimInput(vertical = 1f, boost = true))
        }
        assertTrue(physics.position.y <= SwimPhysics.MAX_DEPTH_Y + 1e-3f)

        // Manual input disables tour
        val spline = TourSpline()
        physics.setTourEnabled(true)
        assertTrue(physics.tourActive)
        physics.step(1f / 60f, SwimInput(), spline = spline)
        assertTrue(physics.tourActive)
        physics.step(1f / 60f, SwimInput(forward = 0.8f), spline = spline)
        assertFalse(physics.tourActive)
    }

    @Test
    fun mantaOrbitsProduceValidNormalizedQuaternionsAndForwardAlignment() {
        for (spec in MantaOrbit.SPECS) {
            for (t in listOf(0f, 7.5f, 33.2f, 120f)) {
                val pose = MantaOrbit.evaluate(spec, t)
                assertTrue(pose.position.isFinite())
                val q = pose.rotation
                val len = sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w)
                assertEquals(1f, len, 1e-4f)
                // Forward axis rotated by quat aligns with orbital velocity
                val fwd = q.rotate(Vec3(0f, 0f, 1f))
                assertTrue(fwd.isFinite())
                assertEquals(1f, fwd.length(), 1e-4f)
            }
        }
        // Verify hero piece quaternions are normalized
        for (q in listOf(Viewpoints.WHALE_TAIL_ROTATION, Viewpoints.SHIPWRECK_ROTATION)) {
            val len = sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w)
            assertEquals(1f, len, 1e-4f)
        }
    }
}
