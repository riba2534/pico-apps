package com.riba2534.neonharbor

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class ReviewTest {
    @Test fun bothEyesAndMirrorRetainTheSamePanelCornersThroughInspection() {
        for (yaw in listOf(-1.35f,0f,.71f)) for (pitch in listOf(.09f,.21f,.35f)) {
            val t = ReviewTilt(.21f,1.24f,-.14f,yaw,.333f-pitch)
            for ((depth,slope,dock) in listOf(Triple(.98f,.19f,true),Triple(.55f,.085f,false),
                Triple(.46f,.19f,true),Triple(.66f,.26f,false))) {
                val w = depth*PanelPlacement.width(dock)/2
                val h = w*(if (dock) 168 else 760)/960
                for (eye in listOf(-.04f,.04f,.032f)) for (x in listOf(-w,w)) for (y in listOf(-h,h)) {
                    val forward = if (eye==.032f) .249f else 0f
                    t.stage(t.px+eye,t.py,t.pz-forward)
                    val ex=t.x
                    val ey=t.y
                    val ez=t.z
                    t.stage(t.px+x,t.py+depth*slope+y,t.pz-depth)
                    t.rotate(t.x-ex,t.y-ey,t.z-ez,true)
                    assertEquals(x-eye,t.x,.000002f)
                    assertEquals(depth*slope+y,t.y,.000002f)
                    assertEquals(forward-depth,t.z,.000002f)
                }
            }
        }
    }

    @Test fun physicalRayAndHandsRoundTripAtTheSelectedEye() {
        for (yaw in listOf(-2.3f,0f,.8f)) for (pitch in listOf(-.5f,.58f)) {
            val target = -.21f
            val t = ReviewTilt(.1f,1.46f,-.32f,yaw,pitch-target)
            t.rotate(-sin(yaw)*cos(pitch),sin(pitch),-cos(yaw)*cos(pitch),true)
            assertEquals(target,asin(t.y),1e-5f)
            assertEquals(yaw,atan2(-t.x,-t.z),1e-5f)
            for (dx in listOf(-.33f,0f,.21f)) {
                t.local(t.px+dx,t.py-.14f,t.pz-.45f)
                t.rotate(t.x-t.px,t.y-t.py,t.z-t.pz,false)
                assertEquals(dx,t.x,.000003f)
                assertEquals(-.14f,t.y,.000003f)
                assertEquals(-.45f,t.z,.000003f)
            }
        }
    }

    @Test fun inspectedViewCanReadTheSameNavigationAndPauseControls() {
        val assets = java.io.File("src/main/assets")
        val w = Walk(Harbor.parse(assets.resolve("walls.txt").readText()))
        val field = PanelSpace(assets.resolve("panels.z").inputStream())
        val placement = PanelPlacement().apply { space = field }
        for (stop in stops) for (seat in listOf(false,true)) for (dock in listOf(true,false)) {
            assertTrue(w.place(stop))
            w.seated = seat
            val pitch = sin(requireNotNull(ReviewPlan.pitch(stop.title,seat)))
            placement.update(w,w.eye,w.yaw,pitch,dock,true)
            val a = w.yaw+placement.offset
            val free = field.reach(w,w.eye,a,placement.slope,dock)
            val d = placement.depth
            val args = listOf("debug-"+stop.title,seat,dock,w.x,w.eye,w.z,a,d,placement.slope,
                d*PanelPlacement.width(dock),free)
            println("placement " + args.joinToString(" "))
            assertTrue(args.toString(),d <= free)
        }
    }

    @Test fun stationaryReviewUsesTheOriginalViewAndRequiresTheMatchingLayer() {
        val assets = java.io.File("src/main/assets")
        val w = Walk(Harbor.parse(assets.resolve("walls.txt").readText()))
        assertFalse(ReviewPlan.fixedPanel("open",w,Panel.TIP))
        assertTrue(w.place(stops[12]))
        val x = w.x
        val z = w.z
        val yaw = w.yaw
        for (key in listOf("open","close","reset")) for (p in Panel.entries) {
            val expected = (key=="open" && p==Panel.TIP) || (key=="close" && p==Panel.MAP)
            assertEquals(expected,ReviewPlan.fixedPanel(key,w,p))
            if (key != "reset") assertNull(ReviewPlan.pitch(key,false))
        }
        assertEquals(x,w.x,0f)
        assertEquals(z,w.z,0f)
        assertEquals(yaw,w.yaw,0f)
        w.seated = true
        assertFalse(ReviewPlan.fixedPanel("open",w,Panel.TIP))
        w.seated = false
        w.yaw += .03f
        assertFalse(ReviewPlan.fixedPanel("close",w,Panel.MAP))
    }

    @Test fun boardReviewPreservesPlayerPlacementAtTheSameStop() {
        val assets = java.io.File("src/main/assets")
        val w = Walk(Harbor.parse(assets.resolve("walls.txt").readText()))
        val field = PanelSpace(assets.resolve("panels.z").inputStream())
        val deskPitch = .33525f
        for ((stop,seat,dock) in listOf(Triple(12,false,true),Triple(12,true,true),
            Triple(12,true,false),Triple(7,true,true))) {
            assertTrue(w.place(stops[stop]))
            w.seated = seat
            if (!dock) {
                assertTrue(ReviewPlan.backstep(w))
                assertFalse(ReviewPlan.backstep(w))
                assertEquals(.22f,hypot(w.x-stops[12].x,w.z-stops[12].z),.001f)
            }
            val key = if (dock) stops[stop].title else "open"
            val target = requireNotNull(ReviewPlan.boardPitch(key,seat))
            val t = ReviewTilt(0f,1.61f,0f,0f,deskPitch-target)
            t.rotate(0f,sin(deskPitch),-cos(deskPitch),true)
            assertEquals(target,asin(t.y),1e-5f)
            fun placement(pitch: Float): PanelPlacement {
                val head = HeadMotion()
                head.sample(0f,1.61f,0f,0f,pitch,w)
                return PanelPlacement().also {
                    it.space = field
                    it.follow(w,head,dock,true,false)
                }
            }
            val p = placement(t.y)
            val ordinary = placement(0f)
            if (!dock) assertTrue(p.depth >= .55f)
            assertEquals(ordinary.depth,p.depth,.0001f)
            assertEquals(ordinary.slope,p.slope,.0001f)
            assertEquals(0f,p.offset,.0001f)
            val free = field.reach(w,w.eye,w.yaw,p.slope,dock)
            assertTrue(p.depth <= free)
            println("placement " + listOf("board-"+stops[stop].title,seat,dock,w.x,w.eye,w.z,
                w.yaw,p.depth,p.slope,p.depth*PanelPlacement.width(dock),free).joinToString(" "))
        }
        assertNull(ReviewPlan.boardPitch("open",false))
        assertNull(ReviewPlan.boardPitch("trace",true))
        assertNull(ReviewPlan.pitch("open",true))
        assertEquals(-.105f, ReviewPlan.pitch("电台",true)!!,.0001f)
    }

    @Test fun onlyMarkedNamedViewsAndAppCommandsAreAccepted() {
        assertNull(ReviewPlan.key(null,1))
        assertNull(ReviewPlan.key("3",0))
        assertNull(ReviewPlan.key("19",1))
        assertNull(ReviewPlan.key("x=1,y=2",1))
        assertEquals("夜市",ReviewPlan.key("3",1))
        assertEquals("天桥",ReviewPlan.key("7",2))
        assertEquals("ring",ReviewPlan.key("ring",3))
        assertNull(ReviewPlan.pitch("ring",false))
        assertNull(ReviewPlan.pitch("trace",false))
        assertTrue(ReviewPlan.pitch("汤碗",true)!! < -.2f)
    }
}
