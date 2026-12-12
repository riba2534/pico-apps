package com.riba2534.neonharbor

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class BoundaryTest {
    private val city = Harbor.parse(File("src/main/assets/walls.txt").readText())
    private val w = Walk(city)
    private val game = Shift(w)
    private val head = HeadMotion()

    @Test fun blockedLeanIsReversibleThroughOppositeSnaps() {
        for (turn in listOf(1f,-1f,0f)) {
            assertTrue(w.place(stops[1]))
            head.recenter()
            fun pose(i: Int) = head.sample(0f,1.61f,-.01f*i,0f,0f,w)
            for (i in 0..20) pose(i)
            assertTrue(w.x in -.696f..-.67f)
            val a = w.yaw
            for (direction in listOf(turn,-turn)) {
                w.step(.011f,0f,0f,0f)
                w.step(.011f,0f,0f,direction)
                repeat(20) { pose(20) }
                if (turn != 0f && direction == turn) assertEquals(a-turn*PI.toFloat()/6,w.yaw,1e-5f)
            }
            for (i in 19 downTo 0) pose(i)
            assertEquals(a,w.yaw,1e-5f)
            assertEquals(-.67f,w.x,.001f)
            assertEquals(3.37f,w.z,.001f)
        }
    }

    @Test fun actionTimerIsIndependentOfSamplingAndSimulation() {
        for (ms in listOf(411,420,422,433,444,466,500,502)) {
            val s = Shift(Walk(city))
            s.stamp(100L,true)
            s.visitNext()
            assertEquals(1,s.strike())
            s.stamp(100L + ms * 500_000L,true)
            s.visitNext()
            s.update(.046f)
            s.stamp(100L + ms * 1_000_000L,true)
            assertEquals(if (ms < 420) -1 else 2,s.strike())
        }
    }

    @Test fun pausedAndInterruptedTimeDoNotAdvanceCooldown() {
        game.stamp(0,true)
        game.visitNext()
        game.strike()
        game.pause(true)
        game.stamp(1_000_000_000L,true)
        game.pause(false)
        game.visitNext()
        assertEquals(-1,game.strike())
        game.interruptClock()
        game.stamp(2_000_000_000L,true)
        assertEquals(-1,game.strike())
        game.stamp(2_420_000_000L,true)
        assertEquals(2,game.strike())
    }

    @Test fun fingerReachesRealKnobAndGlazeOnly() {
        assertTrue(w.place(stops[12]))
        for (i in 0..30) assertFalse(game.onDial(-2.18f-.005f*i,1.193f,-5.994f))
        assertFalse(game.onDial(-2.37f,1.193f,-5.994f))
        assertTrue(game.onDial(-2.43f,1.193f,-5.994f))
        assertFalse(game.onDial(-2.43f,1.28f,-5.994f))
        val hand = HandFrame().right
        for (z in listOf(1.72f,3.16f,4.67f)) {
            fun rim(x: Float, y: Float): Boolean {
                hand.sample(x,y,z)
                hand.project(head,w,1.61f,1f,0f)
                return hand.atBowl()
            }
            assertTrue(w.place(Stop("中央",.04f,3.86f)))
            head.recenter()
            head.sample(w.x,1.61f,w.z,0f,0f,w)
            for (i in 0..26) assertFalse(rim(-1.14f,1.38f-.005f*i))
            assertFalse(rim(-1.27f,1.155f))
            assertFalse(rim(-1.14f,1.19f))
            assertTrue(rim(-1.14f,1.155f))
        }
    }

    @Test fun trackingGapsAreNotPhysicalReleases() {
        val hand = HandFrame().right
        for (prop in listOf(-2,-3)) {
            hand.contact = prop
            hand.sample(0f,0f,0f)
            assertFalse(hand.valid)
            hand.sample(.12f,1.23f,.17f)
            assertTrue(hand.valid)
            assertEquals(prop,hand.contact)
        }
    }

    @Test fun verticalBlinkRequiresReturnToLevel() {
        assertTrue(w.place(Stop("桥下",.04f,-14f)))
        for (angle in listOf(84,95,96,-84,-96)) {
            head.sample(.1f,1.61f,.1f,if (abs(angle)>90) PI.toFloat() else 0f,
                sin(angle*PI/180).toFloat(),w)
            assertFalse(head.blink(game))
            assertEquals(-14f,w.z,0f)
        }
        head.sample(.1f,1.61f,.1f,0f,0f,w)
        assertTrue(head.blink(game))
        assertEquals(-15.65f,w.z,.0001f)
    }

    @Test fun healthyStickKeepsMovingDuringOneFrameLossOfTheOtherHand() {
        val controls = Controllers()
        val nav = Navigation()
        var now = 100L
        fun step(mask: Int, y: Float, a: Int = 0): Int {
            now += 11_111_111L
            controls.push(now,0,a,0f,y,0f,0f)
            val keys = controls.take(now,mask)
            if (nav.resolve(false,mask,controls.fresh(now))) controls.clear()
            return keys
        }
        repeat(5) { step(3,0f) }
        repeat(45) { step(3,1f) }
        step(1,1f)
        repeat(135) {
            assertEquals(0,step(3,1f,Key.BLINK))
            assertEquals(1f,controls.forward,0f)
        }
        step(3,1f)
        assertEquals(Key.BLINK,step(3,1f,Key.BLINK))
        assertEquals(0,controls.take(now + 101_000_000L,3))
        assertFalse(controls.walking)
    }

    @Test fun wheelHubAndBumperAreOutsideTheBody() {
        assertTrue(CART_HALF_X > .522f+.18f)
        assertTrue(CART_HALF_Z > .61f+.18f)
        for (x in listOf(.04f,.216f)) {
            assertTrue(CART_X-x >= CART_HALF_X)
            assertTrue(w.place(Stop("通道",x,-4.9f)))
            assertTrue(w.move(0f,-2.6f,true))
        }
        assertTrue(w.place(Stop("正前",CART_X,-4.9f)))
        assertFalse(w.move(0f,-.61f,true))
    }
}
