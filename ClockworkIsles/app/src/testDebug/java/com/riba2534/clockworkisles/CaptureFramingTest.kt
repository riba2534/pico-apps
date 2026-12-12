package com.riba2534.clockworkisles

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class CaptureFramingTest {
    private val eye = V(.42f,1.27f,-.28f)
    private val view = V(0f,-.34f,-.585f)
    private fun tracked(pitch: Float) = Pose(eye,yaw(-.87f)*axis(RIGHT,pitch))

    @Test fun optInIsConsumedOnceAndTimingCannotEnableIt() {
        val frame = CaptureFraming()
        val head = tracked(.41f)
        for (mode in Showcase.modes) {
            frame.request(mode,false)
            assertFalse(frame.waiting)
            assertEquals(anchor(head,view),frame.place(head,view))
            assertEquals("",frame.stamp)
        }
        for (mode in listOf("idle","play","solved","exit","unknown")) {
            frame.request("wrong",true)
            assertTrue(frame.waiting)
            frame.request(mode,true)
            assertFalse(frame.waiting)
            assertEquals(anchor(head,view),frame.place(head,view))
            assertEquals("",frame.stamp)
        }
        frame.request("retry",true)
        assertTrue(frame.waiting)
        val world = frame.place(head,view)
        assertFalse(frame.waiting)
        assertTrue(frame.stamp.contains("framed=true"))
        assertEquals(.615f,asin((world.q.inverse()*(head.q*FRONT)).y),1e-5f)
        // A tracked step and turn change the eye relative to the anchored board.
        val moved = Pose(eye+RIGHT*.12f,yaw(.22f)*head.q)
        assertEquals(.12f,(world.local(moved.p)-world.local(head.p)).len(),1e-5f)
        assertNotEquals(localPose(head,world).q,localPose(moved,world).q)
        assertEquals(anchor(moved,view),frame.place(moved,view))
    }

    @Test fun initialPitchIsRemovedAroundEyeForEachComposition() {
        val frame = CaptureFraming()
        val show = Showcase(BenchTest.designs) {}
        for (mode in Showcase.modes - setOf("idle","play","solved","exit")) {
            show.start(mode)
            val origin = show.view
            var reference: Pose? = null
            for (pitch in listOf(0f,.33478f,.41020656f,.5051664f,-.29f,.72f)) {
                val head = tracked(pitch).copy(q=tracked(pitch).q*axis(FRONT,pitch*.27f))
                frame.request(mode,true)
                assertTrue(frame.waiting)
                val world = frame.place(head,origin)
                val relative = localPose(world,head)
                if (reference==null) reference=relative
                assertTrue(mode,(relative.p-reference.p).len()<1e-5f)
                assertEquals(mode,1f,abs(relative.q.dot(reference.q)),1e-5f)
                assertEquals(0f,(relative.q*RIGHT).y,1e-5f)
                assertTrue((relative.q*RIGHT).x>.9999f)
            }
        }
    }

    private fun projected(p: V): Pair<Float,Float> {
        val local = p - V(.018f,-.088f,-.224f)
        assertTrue(local.z<0)
        return 1154f-1348f*local.x/local.z to 733f+1348f*local.y/local.z
    }

    @Test fun measuredRecordingCropIncludesActualAssemblyAndBothTrays() {
        val framing = CaptureFraming()
        val show = Showcase(BenchTest.designs) {}
        val head = tracked(.33478f).copy(q=tracked(.33478f).q*axis(FRONT,.09f))
        for (mode in listOf("desk","wrong","retry","pause","half","finish","restart","bloom","coast",
                "panel","hint","clearHint","reward")) {
            show.start(mode)
            framing.request(mode,true)
            val relative = localPose(framing.place(head,show.view),head)
            repeat(1600) { show.advance(1f/90) }
            val g = show.game
            fun check(p: V) {
                val (x,y) = projected(relative.at(p))
                assertTrue("$mode $p at $x $y",x in 64f..2496f && y in 48f..1392f)
            }
            if (mode in setOf("panel","hint","clearHint","reward")) {
                for (x in listOf(-.495f,.495f)) for (y in listOf(-.18f,.18f))
                    check(panelPose.at(V(x,y,0f)))
                assertEquals(mode=="hint",g.hint>=0)
                assertEquals(mode=="reward",g.solved)
                continue
            }
            if (mode=="desk") {
                for (x in listOf(-.495f,.495f)) for (y in listOf(-.18f,.18f))
                    check(panelPose.at(V(x,y,0f)))
            } else {
                val (_,bottom) = projected(relative.at(panelPose.at(V(0f,-.18f,0f))))
                assertTrue("$mode panel bottom $bottom",bottom<0f)
            }
            if (mode in setOf("desk","wrong","retry","restart")) {
                for (x in listOf(-.642f,.642f)) for (z in listOf(-.25f,.25f)) check(V(x,.026f,z))
            }
            if (mode in setOf("finish","bloom","coast")) {
                for (i in 0 until 32) check(UP*.001f+yaw(i*STEP/4)*FRONT*.154f)
            }
            for (i in g.pieces.indices) {
                if (mode=="half" && g.onTray[i]) continue
                val b = g.pieces[i].bounds
                for (x in listOf(b.lo.x,b.hi.x)) for (y in listOf(b.lo.y,b.hi.y))
                    for (z in listOf(b.lo.z,b.hi.z)) check(g.location(i).at(V(x,y,z)))
            }
        }
    }
}
