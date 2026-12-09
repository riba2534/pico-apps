package com.riba2534.iphoneduo

import com.riba2534.iphoneduo.model.*
import org.junit.Assert.*
import org.junit.Test

class FramingTest {
    private val head = Pose(Point.ORIGIN)

    @Test fun defaultPresetsKeepTheWholeControlPanelClear() {
        for (view in Viewpoint.entries) {
            val phone = exhibitionPose(view, head, view.fold, view.zoom)
            val projectedPhone = checkNotNull(phoneProjection(head, phone, view.fold, view.zoom))
            val panel = placeControls(projectedPhone, collapsed = false)
            assertNotNull("No display area for $view ($projectedPhone)", panel)
            assertFalse("Panel intersects $view", projectedPhone.intersects(panel!!.area))
        }
    }

    @Test fun modePanelNeverIntersectsModelThroughFoldAndZoomSweep() {
        for (view in Viewpoint.entries) for (angle in 0..180 step 3) for (size in listOf(1f, 2f, 2.7f, 3f)) {
            val phone = exhibitionPose(view, head, angle.toFloat(), size)
            val model = phoneProjection(head, phone, angle.toFloat(), size) ?: continue
            val placement = placeControls(model, collapsed = false) ?: placeControls(model, collapsed = true)
            if (placement != null) {
                assertFalse("$view at $angle° and ${size}×", placement.area.intersects(model))
            } else {
                assertTrue("No safe panel slot at $view $angle $size", view == Viewpoint.CAMERA_MACRO || view == Viewpoint.HINGE_MACRO)
            }
        }
    }

    @Test fun panelYieldsWhenUserMovesPhoneAcrossTheViewingFrustum() {
        val fullyBlocked = ViewBounds(-.95f, .92f, -.9f, .9f)
        assertNull(placeControls(fullyBlocked, collapsed = false))
        assertNull(placeControls(fullyBlocked, collapsed = true))
        val offscreen = ViewBounds(.87f, .96f, -.55f, .8f)
        assertNotNull(placeControls(offscreen, collapsed = false))
    }

    @Test fun deskSelectionStaysInFrontAndLeavesPhysicalClearance() {
        val usable = TableSurface(Point(.02f, -.41f, -.53f), .50f, .35f)
        val behind = TableSurface(Point(0f, -.20f, .25f), .60f, .60f)
        val narrow = TableSurface(Point(0f, -.31f, -.28f), .12f, .15f)
        val floor = TableSurface(Point(0f, -1.60f, -.50f), 1.0f, 1.0f)
        assertEquals(usable, nearestTable(head, listOf(behind, narrow, floor, usable)))
        assertNull(nearestTable(head, listOf(behind, narrow, floor)))
        val placement = hoverAtTable(head, usable)
        val lowestCorner = placement.point + placement.rotation.apply(Point(0f, -DuoSize.HEIGHT / 2f, -DuoSize.OPEN_THICKNESS))
        assertTrue(lowestCorner.y - usable.center.y > .028f)
    }
}
