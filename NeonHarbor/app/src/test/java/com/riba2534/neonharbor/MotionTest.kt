package com.riba2534.neonharbor

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*

class MotionTest {
    private val w = Walk(Harbor.parse(File("src/main/assets/walls.txt").readText()))
    private val head = HeadMotion()
    private val input = Controllers()
    private var time = 100L

    private fun sample(mask: Int, l: Int=0, r: Int=0, y: Float=0f, turn: Float=0f): Int {
        time += 11_000_000L
        input.push(time,l,r,0f,y,turn,0f)
        return input.take(time,mask)
    }

    @Test fun rightReconnectionWithAHeldNeverBlinksUntilRightGoesNeutral() {
        assertTrue(w.place(Stop("门内",.04f,3.86f)))
        repeat(3) { sample(3) }
        repeat(40) { sample(1) }
        repeat(45) {
            val edge = sample(3, r=Key.BLINK)
            if (edge and Key.BLINK != 0) w.blink()
            assertEquals(3.86f,w.z,.0001f)
        }
        sample(3)
        val next = sample(3,r=Key.BLINK)
        assertEquals(Key.BLINK,next)
        assertTrue(w.blink())
        assertEquals(2.21f,w.z,.0001f)
    }

    @Test fun missingLeftCannotArmFromRightNeutralOrResetWhileRightIsUsable() {
        repeat(4) { sample(3) }
        repeat(40) { sample(2) }
        assertEquals(0,sample(3,l=Key.HOME or Key.PANEL,y=1f))
        assertEquals(0f,input.forward,0f)
        assertEquals(Key.PAUSE,sample(3,Key.LEFT,Key.PAUSE,1f))
        assertEquals(0f,input.forward,0f)
        sample(3)
        assertEquals(Key.HOME,sample(3,l=Key.HOME))
    }

    @Test fun heldTurnCannotArmAfterMissingPoseOrTrackingTimeout() {
        repeat(3) { sample(3) }
        repeat(12) { sample(1) }
        repeat(3) {
            sample(3,turn=1f)
            assertEquals(0f,input.turn,0f)
        }
        sample(3)
        sample(3,turn=.86f)
        assertEquals(.86f,input.turn,0f)
        time += 500_000_000L
        assertEquals(0,sample(3,Key.LEFT,Key.RIGHT,1f,.8f))
        assertEquals(0f,input.forward,0f)
        assertEquals(0f,input.turn,0f)
        sample(3)
        assertEquals(Key.LEFT or Key.RIGHT,sample(3,Key.LEFT,Key.RIGHT))
    }

    private fun pose(x: Float=0f, y: Float=1.61f, z: Float=0f, yaw: Float=0f) {
        assertTrue(head.sample(x,y,z,yaw,0f,w))
    }

    @Test fun crouchedFocusLossAndInvalidTrackingNeverRecalibrateHeight() {
        pose()
        pose(y=1.06f)
        assertEquals(1.06f,head.height(w),.0001f)
        head.anchor = true
        pose(y=1.06f)
        assertEquals(1.06f,head.height(w),.0001f)
        assertFalse(head.sample(0f,Float.NaN,0f,0f,0f,w))
        pose(y=1.08f)
        assertEquals(1.08f,head.height(w),.0001f)
        pose()
        assertEquals(1.61f,head.height(w),.0001f)
        pose(.9f,.88f)
        assertEquals(.88f,head.height(w),.0001f)
        pose()
        assertEquals(1.61f,head.height(w),.0001f)
    }

    @Test fun realPostureChangeAndExplicitRecenterOnUpperDeck() {
        pose(y=1.78f)
        w.place(stops[7])
        w.seated = true
        head.recenter()
        pose(y=1.17f)
        assertEquals(4.66f,head.height(w),.0001f)
        pose(y=.96f)
        head.lost()
        pose(y=.96f)
        assertEquals(4.45f,head.height(w),.0001f)
        w.seated = false
        head.recenter()
        pose(y=1.78f)
        assertEquals(5.01f,head.height(w),.0001f)
    }

    @Test fun bowlLeanAndReturnConsumeClippedDistanceBeforeMovingAway() {
        assertTrue(w.place(stops[1]))
        pose()
        val ox = w.x
        val oz = w.z
        repeat(10) {
            pose(z=-.2f)
            assertTrue(w.x in -.697f..ox)
            val blocked = w.x
            pose(z=-.15f)
            assertEquals(blocked,w.x,.0001f)
            pose()
            assertEquals(ox,w.x,.0001f)
            assertEquals(oz,w.z,.0001f)
        }
    }

    @Test fun reversibleAcrossBriefTrackingLossAndNoDebtAfterBlinkOrPlacement() {
        w.place(stops[1])
        pose()
        pose(z=-.2f)
        head.lost()
        pose(z=-.2f)
        pose()
        assertEquals(stops[1].x,w.x,.0001f)
        pose(z=-.2f)
        w.place(Stop("入口",.04f,3.86f))
        pose()
        assertEquals(4.06f,w.z,.0001f)
        assertTrue(w.blink())
        pose(z=.08f)
        assertEquals(2.49f,w.z,.0001f)
    }

    @Test fun clearSpaceTracksPhysicalTranslationAndHeadYawWithoutDrift() {
        w.place(Stop("入口",.04f,3.86f))
        pose()
        repeat(15) {
            pose(.16f,1.5f,-.17f,.45f)
            assertEquals(.2f,w.x,.0001f)
            assertEquals(3.69f,w.z,.0001f)
            assertEquals(.45f,w.yaw,.0001f)
            pose()
            assertEquals(.04f,w.x,.0001f)
            assertEquals(3.86f,w.z,.0001f)
            assertEquals(0f,w.yaw,.0001f)
        }
    }
}
