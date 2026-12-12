package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

/** The palm translates as well as turning. The panel can appear before depth projection starts. */
class DragTest {
    private class Sweep(startMm: Int, endMm: Int, val lock: Boolean, rate: Int = 90) {
        val game = Assembly(Ledger(BenchTest.designs).apply {
            level=2
            repeat(6) { page.commit(it) }
        })
        val input = Input()
        private val dt = 1f/rate
        private fun aim(from: V, to: V): Pose {
            val d = (to-from).unit()
            val a = (FRONT*-1f).cross(d)
            return Pose(from,Q(a.x,a.y,a.z,1-d.z).unit())
        }
        // Keep the original aim point even when the tray feet change.
        private val from = aim(V(-.514f,startMm*.001f,.089f),V(-.514f,.0411f,-.114f))
        private val to = aim(V(0f,endMm*.001f,.35f),V(0f,.3604f,0f))
        fun pose(step: Int) = from.mix(to,step/40f)
        fun send(step: Int, down: Boolean=true, x: Boolean=false, panel: Pose=panelPose): Hand {
            val h = ControllerFixture.send(input,0,pose(step),if (down) .82f else .1f,x,panel,lock)
            game.tick(dt,h,null)
            return h
        }
        init {
            assertEquals(Hand.TAKE,send(0).press)
            assertEquals(Hand.A,send(0,x=true).press)
            assertEquals(6,game.held)
        }

        fun pass(firstPanel: Int) {
            var first = -1
            for (step in 1..40) {
                val h = send(step)
                if (h.ui && first<0) first=step
                assertEquals("lost at step $step",6,game.held)
                assertFalse("cursor hidden at step $step",game.panelBlocks(0,h))
                assertFalse(game.onTray[6])
                assertEquals(63,game.page.mask)
                if (step==firstPanel) {
                    val target = game.target(6).at(game.pieces[6].bounds.mid)
                    val offset = target-h.tip
                    assertTrue(offset.dot(h.dir)<h.panelDepth)
                    if (step<=34) {
                        assertTrue((offset-h.dir*offset.dot(h.dir)).len()>.09f)
                        assertNotEquals(Fit.READY,game.verdict)
                    }
                }
            }
            assertEquals(firstPanel,first)
            assertEquals(Fit.READY,game.verdict)
            send(40,down=false)
            repeat(30) { game.tick(dt,null,null) }
            assertTrue(game.solved)
            assertEquals(127,game.page.mask)
            assertEquals(1,game.page.record)
        }

        fun cancelled() {
            assertEquals(-1,game.held)
            assertEquals(game.home(6),game.location(6))
            assertEquals(63,game.page.mask)
            assertEquals(0,game.page.record)
            assertFalse(game.busy || game.solved)
        }
    }

    @Test fun lowLeftPalmKeepsFinialThroughStep33() {
        for (hz in listOf(90,72,120,30)) Sweep(11,180,false,hz).pass(33)
    }

    @Test fun lockedLeftPalmKeepsFinialThroughStep34() {
        for (hz in listOf(90,72,120,30)) Sweep(50,180,true,hz).pass(34)
    }

    @Test fun higherEndsRemainPlayableWithOrWithoutPanelIntersection() {
        Sweep(11,220,false).pass(36)
        Sweep(11,260,false).pass(39)
        Sweep(11,310,false).pass(-1)
    }

    @Test fun releaseOverMenuBeforeApproachCancelsAndDoesNotUndo() {
        val s = Sweep(11,180,false)
        for (i in 1..32) s.send(i)
        assertTrue(s.send(33,down=false,x=true).ui)
        s.cancelled()
        assertTrue(s.send(34).ui)
        s.cancelled()
    }

    @Test fun explicitCaptureWhileSweepingCancelsAndRequiresNewPress() {
        val s = Sweep(50,180,true)
        for (i in 1..33) s.send(i)
        s.input.overPanel=true
        assertTrue(s.send(34).ui)
        s.cancelled()
        s.input.overPanel=false
        for (i in 35..40) s.send(i)
        s.send(40,down=false)
        s.cancelled()
    }

    @Test fun freshPanelClickBetweenUpdatesDoesNotExtendOldDrag() {
        val s = Sweep(11,180,false)
        for (i in 1..32) s.send(i)
        // Trigger up and a new click can arrive between two scene updates.
        ControllerFixture.send(s.input,0,s.pose(33),.1f,false,panelPose,false)
        val click = s.send(33)
        assertTrue(click.ui)
        assertEquals(Hand.TAKE,click.press)
        s.cancelled()
    }

    @Test fun panelBetweenControllerAndHeldPieceWins() {
        val s = Sweep(11,180,false)
        for (i in 1..32) s.send(i)
        val p = s.pose(33)
        val panel = Pose(p.at(FRONT*-.11f),p.q)
        val h = s.send(33,panel=panel)
        assertTrue(h.ui)
        assertEquals(.063f,h.panelDepth,.0001f)
        s.cancelled()
    }
}
