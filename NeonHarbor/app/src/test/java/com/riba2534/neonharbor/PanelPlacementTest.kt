package com.riba2534.neonharbor

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PanelPlacementTest {
    private val walk = Walk(Harbor.parse(File("src/main/assets/walls.txt").readText()))
    private val space = PanelSpace(File("src/main/assets/panels.z").inputStream())
    private val placement = PanelPlacement().apply { space = this@PanelPlacementTest.space }

    @Test fun panelAndControlsUseBothEyeClearanceAtEveryLanding() {
        for (stop in stops) {
            assertTrue(walk.place(stop))
            for (seated in listOf(false,true)) {
                walk.seated = seated
                for (dock in listOf(true,false)) {
                    checkPlacement(dock,stop.title,0f)
                }
            }
        }
    }

    @Test fun bridgeCrouchAndPauseStillHaveAnExit() {
        assertTrue(walk.place(stops[7]))
        for (n in 0..40) checkPlacement(true,"bridge$n",0f,walk.eye-n*.01f)
        for (dx in listOf(-.20f,.20f)) {
            assertTrue(walk.place(stops[7]))
            walk.move(dx,0f)
            checkPlacement(true,"side$dx",0f)
        }
    }

    private fun checkPlacement(dock: Boolean, label: String, pitch: Float, eye: Float = walk.eye) {
        placement.update(walk,eye,walk.yaw,pitch,dock,true)
        val bearing = walk.yaw + placement.offset
        val available = space.reach(walk,eye,bearing,placement.slope,dock)
        val d = placement.depth
        val args = listOf(label,walk.seated,dock,walk.x,eye,walk.z,bearing,d,placement.slope,
            d*PanelPlacement.width(dock),available)
        println("placement " + args.joinToString(" "))
        assertTrue(args.toString(),d in .46f..1f && d <= available)
        assertTrue(abs(placement.offset) < .7f)
    }

    @Test fun stationaryPanelsDoNotChaseSmallHeadMovements() {
        walk.place(stops[3])
        placement.update(walk,walk.eye,walk.yaw,0f,true,true)
        repeat(100) {
            assertFalse(placement.update(walk,walk.eye+.003f,walk.yaw,.003f,true,false))
        }
        val font = PanelPlacement.width(true)*44/960
        assertTrue(Math.toDegrees(2*atan(font/2.0)) > 1.2)
    }
}
