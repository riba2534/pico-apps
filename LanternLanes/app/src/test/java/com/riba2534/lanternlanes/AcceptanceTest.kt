package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AcceptanceTest {
    private fun firstNineEmpty()=Match(Mode.SOLO).also { m ->
        repeat(18) { m.settle(FULL,false,true) }
        assertEquals(10,m.frame)
    }

    @Test fun strikeStrikeSeven() {
        val m=firstNineEmpty()
        repeat(2) {
            m.settle(0,false,false)
            assertTrue(m.renew && m.rack==FULL && !m.over)
        }
        m.settle(7,false,false)
        assertEquals("XX7",m.card.symbols(9))
        assertEquals(27,m.points)
        assertTrue(m.over)
    }

    @Test fun spareStrike() {
        val m=firstNineEmpty()
        m.settle(7,false,false)
        m.settle(0,false,false)
        assertTrue(m.renew && m.rack==FULL && !m.over)
        m.settle(0,false,false)
        assertEquals("7/X",m.card.symbols(9))
        assertEquals(20,m.points)
        assertTrue(m.over)
    }

    @Test fun onlyThreePinsOnLastBall() {
        val g=Game()
        repeat(18) { g.match.settle(FULL,false,true) }
        g.match.settle(0,false,false)
        assertEquals(FULL,g.match.rack)
        g.target=.05
        g.hook=.2
        g.assist()
        repeat(600) { g.tick(1.0/90) }
        assertEquals("X7",g.match.card.symbols(9))
        assertEquals(3,g.lane.pins.count { it.active })
        assertEquals(88,g.match.rack)
        assertFalse(g.match.renew)
        val rig=Rig()
        rig.update(g)
        assertEquals(3,rig.pins.count { it.enabled })
        assertThrows(IllegalArgumentException::class.java) { g.match.settle(1,false,false) }
        g.match.settle(0,false,false)
        assertEquals("X7/",g.match.card.symbols(9))
        assertEquals(20,g.match.points)
    }

    @Test fun pausedReleaseDoesNotThrow() {
        val g=Game()
        val h=Hand(.11,.75,.7)
        g.grip(1,h,.0,true,true)
        repeat(9) { g.grip(1,h.copy(z=.68-it*.024),.01+it*.01,true,false) }
        g.pause(true)
        g.grip(1,h,.101,false,false)
        g.tick(5.0)
        g.pause(false)
        g.grip(1,h,5.2,false,false)
        assertNull(g.shot)
        assertTrue(g.stage==Phase.READY && g.match.card.current.isEmpty())
        g.grip(0,h,5.32,true,true)
        assertEquals(Phase.HELD,g.stage)
    }

    @Test fun recenterDuringMatchPreservesRackAndScores() {
        val g=Game()
        g.assist()
        repeat(420) { g.tick(1.0/60) }
        val mask=g.lane.remaining
        val before=g.match.card.current.single()
        assertNotEquals(FULL,mask)
        g.grip(0,Hand(.0,.86,.6),.0,true,true)
        g.cancel()
        val a=Anchor(.21,-.14,PI/2,1.31)
        for(i in 0..10) {
            val h=Hand(a.x-.24-i*.022,.74,a.z-.05,a.q)
            g.grip(1,a.local(h),.01*i,i<10,i==0)
        }
        assertEquals(mask,g.lane.remaining)
        assertEquals(before,g.match.card.current.single())
        assertEquals(.05,g.shot!!.x,1e-6)
        assertEquals(.64,g.shot!!.z,1e-6)
        repeat(420) { g.tick(1.0/60) }
        assertEquals(2,g.match.frame)
    }

    @Test fun slowGutterRespectsRails() {
        for(rate in listOf(30,60,90,120)) for(side in listOf(-1,1)) {
            val g=Game()
            for(i in 0..rate/4) {
                val t=i.toDouble()/rate
                val hand=Hand(side*(.24+t*.18),.68,.90-t*.21)
                g.grip(1,hand,t,i<rate/4,i==0)
            }
            assertTrue(g.shot!!.assist)
            var samples=0
            repeat(rate*8) {
                g.tick(1.0/rate)
                val lane=g.lane
                if(g.stage==Phase.ROLL && lane.gutter && lane.z> -19.98) {
                    samples++
                    assertTrue(lane.x*side>.533 && abs(lane.x)+.108<=.791)
                    assertTrue(hypot(abs(lane.x)-.533,lane.y)>=.108-1e-8)
                }
            }
            assertTrue(samples>rate)
            assertEquals(0,g.lane.ballContacts)
            assertEquals(0,g.match.card.current.single())
        }
    }

    @Test fun finalRockingMotionPreventsEarlyScoring() {
        val lane=Lane()
        lane.rack(1)
        lane.launch(Shot.aim(.72))
        while(lane.z> -20.23) lane.step()
        repeat(130) { lane.step() }
        assertFalse(lane.finished)
        val p=lane.pins[0]
        p.impulse(.75,.0,.080)
        p.vx=.0
        lane.step()
        lane.step()
        assertTrue(p.angle<.03 && !p.quiet && !lane.finished)
        repeat(500) { lane.step() }
        assertTrue(lane.finished && lane.remaining==0)
    }

    @Test fun bodiesFallIntoRecessBeforeHiding() {
        val lane=Lane()
        lane.rack(1)
        lane.launch(Shot.aim(.0))
        var falling=false
        var dropping=false
        repeat(1100) {
            lane.step()
            val p=lane.pins[0]
            if (p.dropping && p.drop< -.12) falling=true
            if (lane.y< -.24 && lane.z< -20.23) dropping=true
        }
        assertTrue(falling && dropping)
        assertFalse(lane.pins[0].dropping)
        assertEquals(0,lane.remaining)
    }
}
