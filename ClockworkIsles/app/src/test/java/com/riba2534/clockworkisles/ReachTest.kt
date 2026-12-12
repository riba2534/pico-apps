package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ReachTest {
    private val dt = 1f/90
    private fun tray(level: Int) = Assembly(Ledger(BenchTest.designs).apply { this.level=level })
    private fun aim(origin: V, point: V): Pose {
        val dir = (point-origin).unit()
        val a = (FRONT*-1f).cross(dir)
        return Pose(origin,Q(a.x,a.y,a.z,1-dir.z).unit())
    }

    @Test fun flippedMisplacedOccupiedAndReversedQuaternionForEveryMount() {
        for (l in titles.indices) {
            val g = tray(l)
            for ((i,p) in g.pieces.withIndex()) {
                val t = g.target(i)
                assertEquals(Fit.TURN,g.checkFit(i,t.copy(q=axis(RIGHT,PI_F))))
                assertEquals(Fit.TURN,g.checkFit(i,t.copy(q=axis(p.normal,STEP))))
                assertNotEquals(Fit.READY,g.checkFit(i,t.copy(p=t.p+RIGHT*.087f)))
                if (max(p.pin.first,p.pin.second)<=18) {
                    assertNotEquals(Fit.READY,g.checkFit(i,t.copy(p=t.p+RIGHT*.038f)))
                }
                for (q in p.rotations) {
                    assertEquals(Fit.READY,g.checkFit(i,t.copy(q=Q(-q.x,-q.y,-q.z,-q.w))))
                    assertEquals(Fit.READY,g.checkFit(i,t.copy(q=q)))
                }
                g.page.commit(i)
                assertEquals(Fit.FULL,g.checkFit(i,t))
                g.undo()
                assertEquals(Fit.READY,g.checkFit(i,t))
                g.page.commit(i)
            }
        }
    }

    @Test fun oneOwnerPerPartEvenWithSimultaneousHandsAndTrackingLoss() {
        for (level in titles.indices) {
            val game = tray(level)
            for ((i,piece) in game.pieces.withIndex()) {
                val h = Hand(Pose(game.home(i).at(piece.bounds.mid)+FRONT*.047f),true,press=Hand.TAKE)
                game.tick(dt,h,h)
                assertEquals(i,game.held)
                assertEquals(0,game.carrying)
                assertEquals(1,game.pieces.indices.count { !game.onTray[it] })
                game.tick(dt,null,h)
                assertEquals(-1,game.held)
                assertEquals(0,game.page.mask)
                assertEquals(game.home(i),game.location(i))
            }
        }
    }

    private fun remote(g: Assembly, i: Int, side: Int) {
        val p = g.pieces[i]
        val hand = V(0f,.32f,.51f)
        val input = Input()
        val a = aim(hand,g.home(i).at(p.bounds.mid))
        val b = aim(hand,g.target(i).at(p.bounds.mid))
        fun send(pose: Pose, trigger: Float, rotate: Boolean=false) {
            val h = ControllerFixture.feed(input,side,pose,trigger,rotate)
            assertFalse(h.ui)
            g.tick(dt,if (side==0) h else null,if (side==1) h else null)
        }
        send(a,.1f)
        send(a,.7f)
        assertEquals("reach ${p.key} replay ${g.page.replay}",i,g.held)
        val turns = (0..7).first { p.fits(yaw(STEP*it)*g.home(i).q) }
        for (n in 1..48) send(a.mix(b,n/48f),.44f,n%2==1 && n<=turns*2)
        repeat(28) { send(b,.8f) }
        assertEquals("fit ${p.key}",Fit.READY,g.verdict)
        send(b,.11f)
        repeat(25) { g.tick(dt,null,null) }
        assertTrue("commit ${p.key}",g.page.mask and p.bit!=0)
        assertEquals(g.target(i),g.location(i))
    }

    @Test fun fixedPalmUsesSdkTriggerHysteresisGripAndEitherControllerInEveryTray() {
        for (level in titles.indices) {
            val g = tray(level)
            repeat(8) { replay ->
                assertFalse(g.solved)
                g.pieces.indices.forEach { remote(g,it,replay%2) }
                assertTrue(g.solved)
                assertEquals(1,g.page.record)
                g.display()
                g.restart()
                assertTrue(g.page.displayed)
                assertEquals(1,g.page.record)
                assertFalse(g.solved)
            }
        }
    }

    @Test fun scaledShaftReleaseOnOppositeSeatBouncesThenInstallsAndUndoes() {
        for (zoom in listOf(-1f,0f,1f)) {
            val game = tray(1)
            repeat(3) { remote(game,it,0) }
            repeat(60) { game.tick(dt,null,Hand(Pose(FRONT*.41f),y=zoom)) }
            for (i in 3..4) {
                val input = Input()
                val part = game.pieces[i]
                val a = game.home(i)
                val b = game.target(7-i)
                val q = b.q*a.q.inverse()
                val grip = Pose(a.at(part.bounds.mid)+FRONT*.047f)
                val wrong = Pose(b.at(part.bounds.mid)+q*FRONT*.047f,q)
                fun send(p: Pose,t: Float) {
                    game.tick(dt,null,ControllerFixture.feed(input,1,p,t,false))
                }
                send(grip,.9f)
                assertEquals(i,game.held)
                repeat(36) { send(wrong,.9f) }
                assertEquals(if (i==3) Fit.WRONG else Fit.FULL,game.verdict)
                val before = game.book.encode()
                send(wrong,.05f)
                assertEquals(i,game.returning)
                repeat(70) {
                    game.tick(dt,null,null)
                    if (it in 22..42) assertTrue(game.location(i).at(part.bounds.mid).y>.16f)
                }
                assertEquals(before,game.book.encode())
                assertEquals(game.home(i),game.location(i))
                remote(game,i,1)
                game.undo()
                remote(game,i,0)
            }
            assertEquals(31,game.page.mask)
            assertFalse(game.solved)
        }
    }

    @Test fun midGrabRestoreEveryPrefixAndRetryHasNoDuplicatedOrMissingPieces() {
        for (level in titles.indices) {
            var slot: String? = null
            var g = Assembly(Ledger(BenchTest.designs).apply { this.level=level },{slot=it})
            for (i in g.pieces.indices) {
                if (i>0) {
                    val pos = g.location(i).at(g.pieces[i].bounds.mid)
                    g.tick(dt,null,Hand(Pose(pos+FRONT*.047f),true,press=Hand.TAKE))
                    assertEquals(i,g.held)
                    g = Assembly(Ledger.restore(BenchTest.designs,slot,"damaged"),{slot=it})
                    assertEquals(i,g.page.past.size)
                    assertFalse(g.solved)
                    assertEquals(0,g.page.record)
                    assertEquals(-1,g.held)
                    for ((j,part) in g.pieces.withIndex()) {
                        assertEquals(j>=i,g.onTray[j])
                        val location = g.location(j)
                        assertEquals(if (j<i) g.target(j) else g.home(j),location)
                        val center = location.at(part.bounds.mid)
                        if (j>=i) {
                            val x = abs(center.x)-hypot(part.bounds.half.x,part.bounds.half.z)
                            assertTrue("tray ${part.key}",x>.14f)
                        } else assertTrue(abs(center.x)+part.bounds.half.x<.14f)
                    }
                }
                remote(g,i,0)
                g.undo()
                assertFalse(g.solved)
                remote(g,i,1)
            }
            assertTrue(g.solved)
        }
    }
}
