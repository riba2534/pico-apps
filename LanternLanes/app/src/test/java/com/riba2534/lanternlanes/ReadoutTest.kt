package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.hypot

class ReadoutTest {
    private fun swing(g: Game,hand: Int,speed: Double=1.8) {
        for (i in 0..18) {
            g.grip(hand,Hand(.0,.73,.95-speed*i/90),i/90.0,i<18,i==0)
        }
        assertEquals(Phase.ROLL,g.stage)
    }

    private fun settle(g: Game) {
        repeat(800) {
            if (g.stage==Phase.READY || g.stage==Phase.DONE) return
            g.tick(if (it%13==12) .105 else 1.0/90)
        }
        fail("未完成回球")
    }

    @Test fun inFlightAssistBelongsOnlyToTheActivePlayer() {
        val g=Game()
        g.restart(Mode.DUO)
        val first=g.match.cards[0]
        val pending=first.line
        g.assist(1)
        g.pause(true)
        g.tick(.45)
        assertTrue(g.showsAssisted(0))
        assertFalse(g.showsAssisted(1))
        assertSame(pending,first.line)
        assertFalse(first.assisted)
        assertTrue(first.current.isEmpty())
        g.pause(false)
        settle(g)
        assertTrue(first.assisted)
        swing(g,0)
        assertFalse(g.shot!!.assist)
        assertTrue(g.showsAssisted(0))
        settle(g)
        assertEquals(1,g.match.player)
        swing(g,1)
        assertFalse(g.showsAssisted(1))
        assertTrue(g.showsAssisted(0))
        settle(g)
        assertFalse(g.match.cards[1].assisted)
    }

    @Test fun nextBallRetiresGutterNoteButKeepsHistory() {
        val g=Game()
        g.target=.72
        g.assist(1)
        settle(g)
        assertTrue(g.note.startsWith("落沟"))
        g.target=.0
        g.assist()
        assertEquals("",g.note)
        repeat(45) { g.tick(1.0/90) }
        assertTrue(g.stage==Phase.ROLL && !g.lane.gutter && g.note.isEmpty())
        assertEquals("–",g.match.card.symbols(0))
        settle(g)
        assertEquals("–7",g.match.card.symbols(0))
        assertEquals(7,g.score)
        assertTrue(g.note.startsWith("击倒 7 瓶"))
        swing(g,0)
        assertTrue(g.note.isEmpty() && g.showsAssisted(0) && !g.shot!!.assist)
        settle(g)
        assertEquals("–7",g.match.card.symbols(0))
    }

    @Test fun slowOrSeatedAssistAndRestartAreEventDriven() {
        for (seat in listOf(false,true)) for (side in 0..1) {
            val g=Game()
            val events=PanelEvents()
            g.seated=seat
            swing(g,side,if (seat) 1.8 else .3)
            var notifications=0
            var i=0
            while (g.stage==Phase.ROLL && i<800) {
                if (events.changed(g)) notifications++
                assertTrue(g.showsAssisted(0))
                assertFalse(g.match.card.assisted)
                g.tick(if (i++%13==12) .105 else 1.0/90)
            }
            assertEquals(Phase.SWEEP,g.stage)
            assertEquals(1,notifications)
            assertTrue(g.showsAssisted(0) && g.match.card.assisted)
            g.restart()
            g.assist(side)
            assertTrue(g.showsAssisted(0))
            g.restart()
            assertFalse(g.showsAssisted(0))
            assertTrue(g.note.isEmpty() && g.match.card.current.isEmpty())
        }
    }

    @Test fun lastFrameAssistWaitsForTheBonusBallToSettle() {
        val g=Game()
        repeat(18) { g.match.settle(FULL,false,true) }
        repeat(2) { g.match.settle(0,false,false) }
        val pending=g.match.card.line
        g.assist(0)
        assertTrue(g.showsAssisted(0))
        assertFalse(pending.assisted)
        assertEquals("XX",pending.marks[9])
        assertNull(g.match.card.cumulative()[9])
        settle(g)
        assertEquals(Phase.DONE,g.stage)
        assertEquals("XX7",g.match.card.symbols(9))
        assertEquals(27,g.score)
        assertTrue(g.showsAssisted(0) && g.match.card.assisted)
        assertNull(pending.totals[9])
        g.restart()
        assertFalse(g.showsAssisted(0))
        assertEquals(0,g.score)
    }

    @Test fun rollOnlyPublishesLaunchGutterAndTransitions() {
        for (hz in listOf(15,30,90,120)) for (target in listOf(.0,-.72,.72)) {
            val game=Game()
            val events=PanelEvents()
            val visible=mutableListOf<String>()
            assertTrue(events.changed(game))
            game.target=target
            game.assist()
            repeat(9*hz) {
                if (events.changed(game)) {
                    visible+=if (game.stage==Phase.ROLL && game.lane.gutter) "GUTTER" else game.stage.name
                }
                if (game.stage==Phase.ROLL) assertEquals(7.1,game.shot!!.speed,.0)
                game.tick(1.0/hz)
            }
            val expected=if (target==.0) listOf("ROLL","SWEEP","READY")
                else listOf("ROLL","GUTTER","SWEEP","READY")
            assertEquals(expected,visible)
            assertTrue(game.match.card.assisted)
        }
    }

    @Test fun pauseCancelAndRestartCannotLeaveOldControls() {
        val g=Game()
        val events=PanelEvents()
        fun refresh(stage: Phase) {
            assertEquals(stage,g.stage)
            assertTrue(events.changed(g))
            assertFalse(events.changed(g))
        }
        refresh(Phase.READY)
        g.grab(1,Hand(.1,.7,.1),.0)
        refresh(Phase.HELD)
        g.pause(true)
        refresh(Phase.READY)
        g.pause(false)
        refresh(Phase.READY)
        g.assist()
        refresh(Phase.ROLL)
        g.pause(true)
        refresh(Phase.ROLL)
        g.restart(Mode.SPARE)
        refresh(Phase.READY)
        g.restart(Mode.DUO)
        refresh(Phase.READY)
    }

    @Test fun scoreLineIsReusedUntilItsOwnerRollsAgain() {
        val m=Match(Mode.DUO)
        val a=m.cards[0]
        val b=m.cards[1]
        val empty=a.line
        m.settle(0,false,false)
        val pending=a.line
        assertNotSame(empty,pending)
        assertEquals("",empty.marks[0])
        assertEquals("X",pending.marks[0])
        assertSame(pending.totals,a.cumulative())
        m.settle(7,true,false)
        val first=b.line
        assertEquals("7",first.marks[0])
        m.settle(0,false,false)
        assertEquals("7/",b.line.marks[0])
        assertTrue(b.line.assisted)
        assertSame(pending,a.line)
        m.settle(0,false,false)
        assertNotSame(pending,a.line)
        assertNull(a.cumulative()[0])
        assertFalse(a.line.assisted)
        assertSame(b,m.card)
        m.settle(0,false,false)
        assertEquals(20,b.score)
        assertSame(a,m.card)
        m.settle(1,false,false)
        assertEquals(29,a.score)
        assertNull(pending.totals[0])
    }

    @Test fun selectiveWritesPreserveEveryVisiblePose() {
        val game=Game()
        val rig=Rig()
        val displayed=rig.bodies.map { Body(it.mesh) }
        var original=0
        var writes=0
        for (target in listOf(.0,.0,-.72,.13)) {
            game.target=target
            game.assist()
            repeat(720) {
                game.tick(1.0/90)
                rig.update(game)
                for ((i,b) in rig.bodies.withIndex()) {
                    val d=displayed[i]
                    if (b.dirty) {
                        d.enable(b.enabled)
                        if (b.enabled) {
                            original+=if (b.mesh=="shade") 3 else 2
                            d.mesh=b.mesh
                            if (b.moved) { d.x=b.x; d.y=b.y; d.z=b.z; writes++ }
                            if (b.rotated) { d.q=b.q; writes++ }
                            if (b.resized && b.mesh=="shade") { d.sx=b.sx; d.sz=b.sz; writes++ }
                        }
                        b.synced()
                    }
                    assertEquals(b.enabled,d.enabled)
                    if (!b.enabled) continue
                    assertEquals(b.mesh,d.mesh)
                    assertEquals(b.x,d.x,.0)
                    assertEquals(b.y,d.y,.0)
                    assertEquals(b.z,d.z,.0)
                    assertEquals(b.sx,d.sx,.0)
                    assertEquals(b.sz,d.sz,.0)
                    assertEquals(b.q,d.q)
                }
            }
        }
        println("四球实体变换写入次数 $original → $writes")
        assertTrue(writes<original*.9)
    }

    @Test fun rackContactIsInThePublishedMetalAndFollowsTheLift() {
        fun checkTrack(mesh: String,x: Double,y: Double,seats: List<Double>) {
            val bytes=File("src/main/assets/$mesh.llm").readBytes()
            val buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val vertices=buf.int
            for (sign in listOf(-1,1)) for (seat in seats) {
                var closest=Double.POSITIVE_INFINITY
                val contact=mutableListOf<Float>()
                val clear=mutableListOf<Float>()
                for (i in 0 until vertices) {
                    val base=32+48*i
                    val dx=buf.getFloat(base)-x
                    val dy=buf.getFloat(base+4)-y
                    val dz=abs(buf.getFloat(base+8)-seat)
                    if (abs(hypot(dx-sign*.077,dy)-.012)>.0001 || dy<.006) continue
                    closest=minOf(closest,hypot(hypot(dx,dy-.092),dz))
                    val green=buf.getFloat(base+36)
                    if (dz<.012) contact+=green
                    if (dz in 0.091..0.113) clear+=green
                }
                assertEquals(.108,closest,.0007)
                assertTrue(contact.isNotEmpty() && clear.isNotEmpty())
                assertTrue(contact.average()<clear.average()*.45)
            }
        }
        checkTrack("club",.83,.741,listOf(-.17,-.43))
        checkTrack("lift",.0,.0,listOf(.0))
    }
}
