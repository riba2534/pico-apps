package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class PhotoViewTest {
    private val poses=listOf(
        Hand(.0,1.45,.0),
        Hand(.3,.87,-.6,Rotation.y(.5)*Rotation.x(.38)*Rotation(z=sin(.043),w=cos(.043))),
        Hand(-.1,1.72,.2,Rotation.y(-2.4)*Rotation.x(-.24)*Rotation(z=sin(-.09),w=cos(-.09)))
    )

    private fun Rotation.rotate(x: Double,y: Double,z: Double)=this*Rotation(x,y,z,.0)*inverse()

    @Test fun fixedShotMatchesAnOrdinaryHeadTurnInLaneSpace() {
        for(h in poses) for(view in PhotoView.entries) {
            val (world,desk)=view.place(h)
            val eye=world.q.rotate(view.x,view.y,view.z)
            assertEquals(h.x,world.x+eye.x,1e-8)
            assertEquals(h.y,world.y+eye.y,1e-8)
            assertEquals(h.z,world.z+eye.z,1e-8)
            assertArrayEquals(h.q.matrix(),(world.q*view.look).matrix(),1e-8)
            val d=h.q.inverse().rotate(desk.x-h.x,desk.y-h.y,desk.z-h.z)
            when(view) {
                PhotoView.CONTROLS,PhotoView.RESULT -> {
                    assertTrue(abs(d.x)<.01 && abs(d.y)<.01 && d.z< -1.6)
                }
                PhotoView.RELEASE,PhotoView.MAIN,PhotoView.RESET -> assertTrue(d.x< -1.1)
                else -> assertTrue(d.z>1.9)
            }
        }
    }

    @Test fun physicalStateAndKeyObjectsFitThePreview() {
        val g=Game()
        val rig=Rig()
        for(view in PhotoView.entries) {
            val previous=g.match
            view.prepare(g)
            assertNotSame(view.name,previous,g.match)
            rig.update(g)
            val targets=when(view) {
                PhotoView.MAIN,PhotoView.SWEEP,PhotoView.RESET -> listOf(rig.sweep)
                PhotoView.ROLL,PhotoView.FIRST,PhotoView.CHAIN -> rig.pins+rig.ball
                PhotoView.CONTROLS,PhotoView.RESULT -> emptyList()
                else -> listOf(rig.ball)
            }
            for(b in targets) {
                assertTrue(b.enabled)
                val center=view.look.inverse().rotate(b.x-view.x,b.y-view.y,b.z-view.z)
                val margin=if(b.mesh=="pearl") .108 else .0
                assertTrue(view.name,-center.z>.0)
                assertTrue(view.name,abs(center.x)+margin < -center.z*tan(Math.toRadians(39.0)))
                assertTrue(view.name,abs(center.y)+margin < -center.z*tan(Math.toRadians(24.0)))
            }
            println("view=$view pitch=${view.pitch} yaw=${view.yaw} stage=${g.stage} "+
                "score=${g.match.points} contacts=${g.lane.ballContacts}/${g.lane.pinContacts}")
        }
    }

    @Test fun switchingShotsDoesNotLeakScoresIntoANewGame() {
        val g=Game()
        repeat(3) {
            PhotoView.RESULT.prepare(g)
            assertTrue(g.stage==Phase.DONE && g.match.card.assisted && g.match.points==300)
            PhotoView.RESET.prepare(g)
            assertTrue(g.stage==Phase.READY && !g.match.card.assisted && g.match.frame==1)
            assertEquals(0,g.score)
            assertEquals(FULL,g.lane.remaining)
            PhotoView.GUTTER.prepare(g)
            assertTrue(g.paused && g.lane.gutter)
            PhotoView.CHAIN.prepare(g)
            assertTrue(g.paused && g.lane.pinContacts>=3)
        }
    }

    @Test fun exportPreviewEyes() {
        val dest=File("build/reports/lanes-test/photo-eyes.txt")
        dest.parentFile?.mkdirs()
        dest.printWriter().use { out ->
            for(view in PhotoView.entries) {
                val f=view.look.rotate(.0,.0,-1.0)
                out.println("$view ${view.x} ${view.y} ${view.z} ${view.x+f.x} ${view.y+f.y} ${view.z+f.z}")
            }
        }
    }
}
