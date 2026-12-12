package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ThrowTest {
    @Test fun calibratedSpace() {
        val a=Anchor(.2,.6,PI*.5,1.21)
        val h=a.local(Hand(-.3,.92,.42,a.q))
        assertEquals(.18,h.x,1e-6)
        assertEquals(.6,h.z,1e-6)
        assertEquals(.92,h.y,1e-6)
        assertEquals(0.0,h.q.yaw(),1e-6)
    }

    @Test fun multiFrameRotationSign() {
        val s=Swing()
        repeat(12) { i ->
            val t=i*.010
            val sign=if(i%2==0) 1 else -1
            s.add(t,Hand(.1,.72,.8-t,Rotation(z=sin(t*2)*sign,w=cos(t*2)*sign)))
        }
        val shot=s.release(false)!!
        assertEquals(4.0,shot.spin,1e-7)
        assertEquals(5.15,shot.speed,1e-7)
        assertFalse(shot.assist)
        assertTrue(s.release(true)!!.assist)
    }

    @Test fun invalidTrackingOrGapCancels() {
        val s=Swing()
        for(i in 0..10) s.add(i*.01,Hand(.1,.8,1-i*.02))
        s.add(.38,Hand(.1,.8,.32))
        assertNull(s.release(false))
        s.add(.4,Hand(.1,.8,Double.NaN))
        assertNull(s.release(false))
    }

    @Test fun handLossReturnsBall() {
        val g=Game()
        val h=Hand(-.26,.7,.73)
        assertTrue(g.grab(0,h,0.0))
        assertFalse(g.grab(1,h,0.0))
        g.release(1)
        assertEquals(Phase.HELD,g.stage)
        g.move(0,null,.01)
        assertEquals(Phase.READY,g.stage)
        assertTrue(g.match.card.current.isEmpty())
    }

    @Test fun accidentalDropAndBackwardSwingDoNotScore() {
        val g=Game()
        for(direction in 0..1) {
            g.grab(0,Hand(.0,.7,.70),0.0)
            for(i in 1..12) g.move(0,Hand(.0,.7,.70+direction*.01*i),i*.01)
            g.release(0)
            assertEquals(Phase.READY,g.stage)
        }
    }

    @Test fun slowAndSeatedUseRealLane() {
        for (speed in listOf(.23,1.12)) {
            val g=Game()
            g.seated=speed>1
            g.grab(0,Hand(.0,1.05,.90),0.0)
            for(i in 1..12) g.move(0,Hand(.0,1.05,.90-.01*i*speed),i*.01)
            g.release(0)
            assertTrue(g.shot!!.assist)
            repeat(550) { g.tick(.01) }
            assertTrue(g.lane.ballContacts>0)
            assertTrue(g.match.card.assisted)
        }
    }

    @Test fun pauseFreezesMidFlight() {
        val g=Game()
        g.assist()
        g.tick(.12)
        val z=g.lane.z
        g.pause(true)
        g.tick(3.7)
        assertEquals(z,g.lane.z,0.0)
        g.pause(false)
        g.tick(.12)
        assertTrue(g.lane.z<z)
    }

    @Test fun spinBendsPathAndFrictionSlows() {
        fun at(spin: Double): Lane {
            val lane=Lane()
            lane.launch(Shot(0.0,7.1,0.0,spin))
            repeat(540) { lane.step() }
            assertTrue(lane.z< -14 && -lane.vz<7.1 && lane.roll< -100)
            return lane
        }
        val a=at(6.0)
        val b=at(-6.0)
        assertTrue(a.x>.10)
        assertEquals(-a.x,b.x,1e-10)
    }

    @Test fun rockingCanRecoverOrFall() {
        val pin=Pin(0)
        pin.reset(FULL)
        pin.impulse(.12,0.0,.08)
        repeat(250) { pin.step() }
        assertTrue(pin.standing)
        pin.impulse(1.3,0.0,.11)
        repeat(250) { pin.step() }
        assertTrue(pin.active && !pin.standing && pin.angle>1.4)
    }

    @Test fun repeatedRestartsClearScoreAndBodies() {
        val g=Game()
        val rig=Rig()
        repeat(80) {
            g.assist()
            repeat(it%22) { g.tick(.205) }
            g.pause(true)
            g.restart()
            rig.update(g)
            assertEquals(0,g.score)
            assertTrue(g.lane.remaining==FULL && rig.pins.all { p -> p.enabled })
            assertTrue(rig.ball.enabled)
            assertEquals(.83,rig.ball.x,1e-6)
        }
    }
}
