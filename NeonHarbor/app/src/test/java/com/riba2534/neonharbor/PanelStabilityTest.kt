package com.riba2534.neonharbor

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class PanelStabilityTest {
    private val assets = File("src/main/assets")
    private val city = Harbor.parse(assets.resolve("walls.txt").readText())
    private val space = PanelSpace(assets.resolve("panels.z").inputStream())

    @Test fun stationaryControllerRayStaysOnTargetThroughThreeLeans() {
        for (stop in listOf(12,7)) for (dock in listOf(false,true)) for (held in listOf(false,true)) {
            val walk = Walk(city)
            val head = HeadMotion()
            val pose = PanelPlacement().also { it.space = space }
            assertTrue(walk.place(stops[stop]))
            walk.seated = true
            fun frame(mm: Int, jitter: Float, fresh: Boolean = false) {
                assertTrue(head.sample(jitter,1.26f+jitter,-mm*.001f,0f,0f,walk))
                pose.follow(walk,head,dock,fresh,held)
            }
            frame(0,0f,true)
            val px = pose.depth * PanelPlacement.width(dock)/960f
            val targetX = if (dock) 840f else 480f
            val targetY = if (dock) 84f else 380f
            val dx = pose.x + (targetX-480f)*px - .16f
            val dy = pose.y-1.115f
            val dz = pose.z+.19f
            val before = pose.depth
            fun checkHit(mm: Int, jitter: Float = 0f) {
                frame(mm,jitter)
                assertEquals(0f,pose.angle,1e-5f)
                assertEquals(before,pose.depth,1e-6f)
                val t = (pose.z+.19f)/dz
                assertTrue(t>0f)
                val x = 480f + (.16f+t*dx-pose.x)/px
                val y = targetY - (1.115f+t*dy-pose.y)/px
                assertEquals(targetX,x,.01f)
                assertEquals(targetY,y,.01f)
                if (dock) assertTrue(x in 742f..938f && y in 22f..146f)
            }
            repeat(3) {
                for (mm in 1..55) checkHit(mm)
                repeat(45) { checkHit(55) }
                for (mm in 54 downTo 0) checkHit(mm)
                for (mm in 0 downTo -55) checkHit(mm)
                for (mm in -54..0) checkHit(mm)
            }
            repeat(120) { checkHit(if (it%2==0) 46 else 47,if (it%3==0) .003f else -.003f) }
        }
    }

    @Test fun meterHoodLeavesRoomForTheStandingPressAfterRecovery() {
        val w = Walk(city)
        assertTrue(w.place(stops[12]))
        val head = HeadMotion()
        val p = PanelPlacement().also { it.space = space }
        for (mm in 0..50) {
            assertTrue(head.sample(0f,1.61f,-mm*.001f,0f,0f,w))
            assertEquals("forward mm=$mm",mm == 0,p.follow(w,head,true,mm==0,true,true))
            assertEquals(.98f,p.depth,1e-6f)
        }
    }

    @Test fun largerLeansAndCrouchesDoNotSwitchSidesOrSnapInDepth() {
        for (stop in listOf(12,7)) for (dock in listOf(false,true)) for (seat in listOf(true,false)) {
            val walk = Walk(city)
            val h = HeadMotion()
            val p = PanelPlacement().also { it.space = space }
            assertTrue(walk.place(stops[stop]))
            walk.seated = seat
            assertTrue(h.sample(0f,1.61f,0f,0f,0f,walk))
            p.follow(walk,h,dock,true,false)
            for (axis in 0..4) for (step in 1..80) {
                val m = .005f*min(step,80-step)
                val x = when (axis) { 2 -> m; 3 -> -m; else -> 0f }
                val z = when (axis) { 0 -> -m; 1 -> m; else -> 0f }
                val y = if (axis==4) 1.61f-m else 1.61f
                val ox = p.x
                val oy = p.y
                val oz = p.z
                val yaw = p.angle
                assertTrue(h.sample(x,y,z,0f,0f,walk))
                p.follow(walk,h,dock,false,dock)
                assertEquals(yaw,p.angle,.001f)
                assertTrue(hypot(hypot(p.x-ox,p.y-oy),p.z-oz)<.013f)
            }
        }
    }

    @Test fun lookingBackDoesNotLeaveButtonsOffToTheSide() {
        for (stop in listOf(7,12)) for (dock in listOf(true,false)) for (peak in listOf(45,90)) {
            val w = Walk(city)
            val h = HeadMotion()
            val p = PanelPlacement().also { it.space = space }
            w.place(stops[stop])
            w.seated = true
            fun look(degrees: Int, fresh: Boolean = false) {
                val yaw = degrees*PI.toFloat()/180
                h.sample(0f,1.26f,0f,yaw,0f,w)
                val before = p.angle
                p.follow(w,h,dock,fresh,false)
                assertTrue(abs(before-p.angle)<.075f)
            }
            look(0,true)
            for (i in 1..peak) look(i)
            for (i in peak-1 downTo 0) look(i)
            repeat(45) { look(0) }
            assertEquals(0f,p.angle,.01f)
        }
    }

    @Test fun lookingAwayAndRestingAtTheRadioReturnsToTheOriginalRay() {
        for (dock in listOf(true,false)) for (degrees in listOf(45,90,120,179))
            for (sign in listOf(-1,1)) for (rate in listOf(.5f,1f,1.5f)) {
                val w = Walk(city)
                val h = HeadMotion()
                val p = PanelPlacement().also { it.space = space }
                assertTrue(w.place(stops[12]))
                w.seated = true
                val count = ceil(degrees/rate).toInt()
                fun look(i: Int, fresh: Boolean = false) {
                    val yaw = sign*degrees*PI.toFloat()/180f*i/count
                    h.sample(0f,1.26f,0f,yaw,0f,w)
                    p.follow(w,h,dock,fresh,false)
                }
                look(0,true)
                val size = p.depth
                val height = p.y
                for (i in 1..count) look(i)
                repeat(40) { look(count) }
                for (i in count-1 downTo 0) look(i)
                repeat(100) { look(0) }
                val path = "$dock $degrees $sign $rate"
                assertEquals(path,0f,p.angle,.001f)
                assertEquals(path,0f,p.x,.001f)
                assertEquals(path,height,p.y,.001f)
                assertEquals(path,-size,p.z,.001f)
                assertEquals(path,size,p.depth,.001f)
            }
    }

    @Test fun leavingAConfinedSpaceRestoresReadingDepth() {
        val w = Walk(city)
        val p = PanelPlacement().also { it.space = space }
        val h = HeadMotion()
        assertTrue(w.place(stops[12]))
        w.seated = true
        h.sample(0f,1.26f,0f,0f,0f,w)
        p.follow(w,h,true,true,false)
        assertEquals(.46f,p.depth,.001f)
        repeat(245) { index ->
            if (index < 125) assertTrue(w.move(.006f,0f))
            val d = p.depth
            p.follow(w,h,true,false,false)
            assertTrue(abs(p.depth-d) < .007f)
        }
        assertEquals(.98f,p.depth,.001f)
    }

    @Test fun slowTurnWhilePressingPinsOnlyAClearFaceAndCanResumeFollowing() {
        for (seat in listOf(false,true)) for (dock in listOf(false,true))
            for (rate in listOf(.05f,.06f,.08f,.12f)) {
                val w = Walk(city)
                w.seated = seat
                val h = HeadMotion()
                val p = PanelPlacement().also { it.space = space }
                fun look(deg: Float, pressed: Boolean = false): Boolean {
                    assertTrue(h.sample(0f,w.eye,0f,deg*PI.toFloat()/180,0f,w))
                    return p.follow(w,h,dock,false,pressed,pressed)
                }
                for (i in 0..45) look(i.toFloat())
                repeat(40) { look(45f) }
                for (i in 44 downTo 5) look(i.toFloat())
                for (i in 1..10) look(.05f*(10-i)*(10-i)+.005f*i*(10-i))
                for (i in 1..45) look(-i*rate)
                val atDown = p.angle
                for (i in 46..60) {
                    assertFalse(look(-i*rate,true))
                    assertEquals(atDown,p.angle,0f)
                }
                for (i in 1..70) look(-60*rate-i,true)
                assertTrue(abs(p.angle-atDown) > .42f)
                for (i in 70 downTo 0) look(-i.toFloat())
                repeat(60) { look(0f) }
                assertEquals(0f,p.angle,.01f)
            }
    }

    @Test fun firstInvalidFrameRejectsQueuedReleaseAndAllowsANewPress() {
        for (mask in 0..3) for (next in 0..3) for (tracked in listOf(false,true))
            for (delay in listOf(11_111_111L,250_000_000L,250_000_001L,300_000_000L)) {
                val p = PanelPress()
                val start = 1_000_000_000L
                p.headSample(start,true)
                p.handSample(start,mask)
                p.beforeQueue(start,true,mask,mask)
                p.begin(Panel.MAP,start)
                assertTrue(p.end(Panel.MAP,start))
                val queued = p.ticket(Panel.MAP,start)
                // Isolate scene timing: source updates continue between frames.
                for (offset in 50_000_000L until delay step 50_000_000L) {
                    p.headSample(start+offset,true)
                    p.handSample(start+offset,mask)
                }
                val now = start+delay
                p.headSample(now,tracked)
                p.handSample(now,next)
                p.beforeQueue(start+delay,tracked,mask,next)
                val accepted = tracked && (mask and next) == mask && delay <= 250_000_000L
                assertEquals(accepted,p.current(queued,now))
                if (!accepted) p.begin(Panel.MAP,now)
                val retry = now+11_111_111L
                p.headSample(retry,true)
                p.handSample(retry,next)
                p.beforeQueue(retry,true,next,next)
                if (!accepted) {
                    assertFalse(p.current(queued,retry))
                    assertFalse(p.end(Panel.MAP,retry))
                }
                p.begin(Panel.MAP,retry)
                assertTrue(p.end(Panel.MAP,retry))
                assertTrue(p.current(p.ticket(Panel.MAP,retry),retry))
            }
    }

    @Test fun poseAndFocusChangesCancelTheOldPressOnly() {
        val gate = PanelPress()
        val now = 1_000_000_000L
        gate.headSample(now,true)
        gate.beforeQueue(now,true,0,0)
        for (panel in listOf(Panel.MAP,Panel.TIP)) {
            gate.begin(panel,now)
            assertTrue(gate.held)
            gate.invalidate()
            assertFalse(gate.end(panel,now))
            assertFalse(gate.current(gate.ticket(panel,now),now))
            gate.begin(panel,now)
            gate.cancel(panel)
            assertFalse(gate.end(panel,now))
            gate.begin(panel,now)
            assertTrue(gate.end(panel,now))
            assertFalse(gate.held)
            val queued = gate.ticket(panel,now)
            assertTrue(gate.current(queued,now))
            gate.invalidate()
            assertFalse(gate.current(queued,now))
            gate.begin(panel,now)
            assertTrue(gate.end(panel,now))
            assertTrue(gate.current(gate.ticket(panel,now),now))
        }
    }
}
