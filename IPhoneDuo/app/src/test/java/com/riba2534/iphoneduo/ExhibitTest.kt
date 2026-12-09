package com.riba2534.iphoneduo

import com.riba2534.iphoneduo.model.*
import kotlin.math.PI
import org.junit.Assert.*
import org.junit.Test

class ExhibitTest {
    private fun close(a: Point, b: Point, tolerance: Float = .00001f) {
        assertEquals(a.x, b.x, tolerance)
        assertEquals(a.y, b.y, tolerance)
        assertEquals(a.z, b.z, tolerance)
    }

    @Test fun publishedMillimeterDimensions() {
        assertEquals(164.6f, 1000 * DuoSize.OPEN_WIDTH, .001f)
        assertEquals(84.1f, 1000 * DuoSize.CLOSED_WIDTH, .001f)
        assertEquals(117.8f, 1000 * DuoSize.HEIGHT, .001f)
        assertEquals(5.2f, 1000 * DuoSize.OPEN_THICKNESS, .001f)
        assertEquals(11.3f, 1000 * DuoSize.CLOSED_THICKNESS, .001f)
    }

    @Test fun exactFoldEndpointsAndRigidLeaves() {
        assertEquals(0f, DuoSize.foldAngle(180f), 1e-6f)
        assertEquals(PI.toFloat() / 2, DuoSize.foldAngle(0f), 1e-6f)
        val hinge = Point(0f, 0f, DuoSize.PIVOT_Z)
        val outer = Point(-DuoSize.OPEN_WIDTH / 2, .05f, 0f)
        for (degrees in 0..180 step 3) {
            val p = DuoSize.leaf(DuoSize.foldAngle(degrees.toFloat()), true)
            close(hinge, (p * Pose(hinge)).point)
            assertEquals((hinge - outer).length(), ((p * Pose(outer)).point - hinge).length(), 1e-6f)
        }
    }

    @Test fun closedGlassFacesInwardWithPositiveSeparation() {
        val a = DuoSize.foldAngle(0f)
        val left = DuoSize.leaf(a, true)
        val right = DuoSize.leaf(a, false)
        val l = (left * Pose(Point(-.042f, 0f, .00234f))).point
        val r = (right * Pose(Point(.042f, 0f, .00234f))).point
        assertEquals(l.z, r.z, 1e-6f)
        assertEquals(.0012f, r.x - l.x, 1e-6f)
        assertEquals(-1f, left.rotation.apply(Point.FORWARD) dot right.rotation.apply(Point.FORWARD), 1e-6f)
    }

    @Test fun flexibleScreenHasNoGapOrTangentBreakAtLeaves() {
        for (degrees in 0..180 step 5) {
            val a = DuoSize.foldAngle(degrees.toFloat())
            for (sign in listOf(-1f, 1f)) {
                val flat = Point(sign * DuoSize.BEND_HALF, .03f, .00234f)
                val normal = Point(0f, 0f, 1f)
                val hinge = DuoSize.leaf(a, sign < 0f)
                val (p, n) = DuoSize.bend(flat, normal, a)
                close((hinge * Pose(flat)).point, p)
                close(hinge.rotation.apply(normal), n)
            }
        }
    }

    @Test fun onlyActiveScreenEmitsAndPreservesSelection() {
        for (mode in Display.entries) {
            assertEquals(Display.OFF to mode, DuoSize.screens(0f, mode))
            assertEquals(mode to Display.OFF, DuoSize.screens(110f, mode))
            assertEquals(mode to Display.OFF, DuoSize.screens(180f, mode))
        }
        assertEquals(setOf("Star_White", "Night_Sky"), Finish.entries.map { it.assetKey }.toSet())
    }

    @Test fun rayAndGripTranslateAndRotateWithRelativeOffset() {
        val hand = Pose(Point(0f, 1f, 0f))
        val phone = Pose(Point(0f, 1f, -.55f))
        assertTrue(rayHits(hand, phone.point, .1f))
        assertFalse(rayHits(hand, phone.point + Point(.2f, 0f, 0f), .1f))
        val moved = Pose(Point(.1f, 1.2f, 0f), Rotation.axis(Point.UP, PI.toFloat() / 2))
        val next = Grab(hand, phone).follow(moved)
        close(Point(-.45f, 1.2f, 0f), next.point)
        close(Point(-1f, 0f, 0f), next.rotation.apply(Point.FORWARD))
    }

    @Test fun twoHandsRotateAndScaleAroundMidpointWithinBounds() {
        val origin = Point.ORIGIN
        val first = TwoHandGrab(Point(-.1f, 0f, 0f), Point(.1f, 0f, 0f), Pose(origin), 1f)
        val (pose, zoom) = first.follow(Point(0f, -.2f, 0f), Point(0f, .2f, 0f))
        assertEquals(2f, zoom, 1e-6f)
        close(origin, pose.point)
        close(Point.UP, pose.rotation.apply(Point.RIGHT))
        assertEquals(3f, first.follow(Point(-1f, 0f, 0f), Point(1f, 0f, 0f)).second, 1e-6f)
        assertEquals(1f, DuoSize.scale(Float.NaN), 1e-6f)
        assertEquals(Rotation.IDENTITY, Rotation(Float.NaN, 0f, 0f, 1f).unit())
    }
}
