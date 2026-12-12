package com.riba2534.neonharbor

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class HandFrameTest {
    private val walk = Walk(Harbor.parse(File("src/main/assets/walls.txt").readText()))
    private val game = Shift(walk)
    private val head = HeadMotion()
    private val frame = HandFrame()

    private fun start(stop: Stop) {
        assertTrue(walk.place(stop))
        assertTrue(head.sample(.09f,1.61f,.22f,0f,0f,walk))
        frame.left.sample(-.18f,1.30f,-.03f)
        frame.right.sample(.435f,1.22f,.22f)
        tick()
    }

    private fun tick(turn: Float = 0f, blink: Boolean = false, forward: Float = 0f) {
        frame.advance(game,head,true,true,1/90f,0f,forward,turn,blink)
        assertEquals(head.height(walk),frame.eye,1e-6f)
        if (frame.continuous) {
            val f = frame.right
            val i = f.probe.enter(game,f.x,f.y,f.z)
            if (i>=0) game.strike(i)
        }
    }

    // Apply the scene root transform back into tracking space on this same frame.
    private fun applied(f: Finger, x: Float, y: Float, z: Float) {
        val a = walk.yaw - head.yaw
        val dx = f.x-walk.x
        val dz = f.z-walk.z
        assertEquals(x,head.x+dx*cos(a)-dz*sin(a),.000003f)
        assertEquals(y,head.y+f.y-frame.eye,.000003f)
        assertEquals(z,head.z+dx*sin(a)+dz*cos(a),.000003f)
    }

    @Test fun snapAtFishButtonUsesFinalHandNotPreTurnPosition() {
        for (height in listOf(1.16f,1.22f)) {
            start(Stop("鱼市",1.019945f,-1.309972f))
            // At 1.16 the old pose really would touch even with the accurate cap profile.
            if (height < 1.2f) assertEquals(0,game.touch(walk.x+.355f,height,walk.z))
            frame.right.sample(.445f,height,.22f)
            tick(turn=1f)
            assertEquals(0,game.restored)
            applied(frame.right,.445f,height,.22f)
            applied(frame.left,-.18f,1.3f,-.03f)
            assertEquals(.276988f,hypot(frame.right.x-1.54f,frame.right.z+1.31f),.00001f)
            repeat(5) { tick() }
            assertEquals(0,game.restored)
        }
    }

    @Test fun singleHandSnappingOntoTheUpperCapDoesNotPressIt() {
        start(Stop("上层",2.48f,-17.16f,true))
        frame.left.sample(0f,0f,0f)
        // The inverse of a right snap sends this controller to the centre of the top bell.
        frame.right.sample(.09f+.52f*cos(PI.toFloat()/6),1.21f,.22f-.26f)
        tick(turn=1f)
        assertEquals(3,game.touch(frame.right.x,frame.right.y,frame.right.z))
        repeat(50) { tick() }
        assertEquals(-1,game.pressed)
        frame.right.sample(.09f+.52f*cos(PI.toFloat()/6),1.41f,.22f-.26f)
        tick()
        frame.right.sample(.09f+.52f*cos(PI.toFloat()/6),1.21f,.22f-.26f)
        tick()
        assertEquals(3,game.pressed)
        assertEquals(0,game.restored)
    }

    @Test fun flatAndStairBlinkProjectBothHandsImmediately() {
        for (stairs in listOf(false,true)) {
            start(if (stairs) Stop("西梯",-6.5f,-10f,true) else Stop("面馆",.04f,3.86f))
            val oldZ=frame.right.z
            val oldY=frame.right.y
            tick(blink=true)
            applied(frame.right,.435f,1.22f,.22f)
            applied(frame.left,-.18f,1.30f,-.03f)
            assertEquals(1.65f,oldZ-frame.right.z,.00002f)
            assertEquals(if (stairs) .825f else 0f,frame.right.y-oldY,.00001f)
            repeat(30) {
                tick(forward=1f)
                applied(frame.right,.435f,1.22f,.22f)
            }
        }
    }

    @Test fun blinkLandingInsideButtonRequiresPhysicalExitThenReentry() {
        start(Stop("近岸",1.02f,.34f))
        frame.right.sample(.61f,1.21f,.22f)
        tick(blink=true)
        assertEquals(0,game.touch(frame.right.x,frame.right.y,frame.right.z))
        repeat(50) { tick() }
        assertEquals(0,game.restored)
        frame.right.sample(.61f,1.41f,.22f)
        tick()
        frame.right.sample(.61f,1.21f,.22f)
        tick()
        assertEquals(1,game.restored)
    }

    @Test fun stairLimitIsContinuousAtBothEndsAndAllowsFiveBlinks() {
        for (x in listOf(-6.5f,9.8f)) {
            for (side in listOf(-1f,0f,1f)) {
                val lane = x + side*.68f
                if (side != 0f) {
                    assertFalse(walk.city.open(x+side*.755f,-9.2f,true))
                    assertFalse(walk.city.open(x+side*.755f,-8.32f,false))
                }
                assertTrue(walk.place(Stop("梯前",lane,-8.042f)))
                repeat(5) { assertTrue(walk.blink()) }
                assertEquals(3.4f,walk.floor,.0001f)
                val edge = walk.z
                assertFalse(walk.blink())
                assertEquals(edge,walk.z,0f)
                repeat(5) { assertTrue(walk.move(0f,1.65f,true)) }
                assertFalse(walk.upper)
                assertEquals(-8.042f,walk.z,.0001f)
                repeat(165) { assertTrue(walk.move(0f,-.05f,true)) }
                assertTrue(walk.upper)
                repeat(165) { assertTrue(walk.move(0f,.05f,true)) }
                assertFalse(walk.upper)
            }
        }
    }

    @Test fun fishPassagePermitsFullLeanAtEitherSignDepth() {
        for (z in listOf(-4.109f,-4.05f)) {
            assertTrue(walk.place(Stop("街心",.04f,z)))
            assertTrue(walk.move(-2.8f,0f,true))
            assertTrue(walk.move(-.4f,0f,true))
            assertTrue(walk.move(-.2f,0f,true))
            assertEquals(-3.36f,walk.x,.0001f)
        }
    }

    @Test fun allFourStationsAndReturnOnThe57BlinkPanelRoute() {
        walk.porterZ = -6.3f
        var jump = 0
        val legs = listOf(-30 to 1,0 to 2,30 to 1,0 to 9,-90 to 1,90 to 1,
            180 to 5,120 to 1,90 to 3,0 to 5,-90 to 10,180 to 12,90 to 6)
        for ((angle, count) in legs) {
            walk.yaw = angle * (PI.toFloat()/180f)
            repeat(count) {
                val old = walk.distance
                assertTrue("step ${jump+1} at ${walk.x},${walk.z}",walk.blink())
                jump++
                assertEquals(1.65f,walk.distance-old,.00025f)
                if (jump in listOf(3,8,14,35)) {
                    val expected = game.restored + 1
                    assertEquals(expected,game.strike())
                    repeat(45) { game.update(.011f) }
                }
            }
        }
        assertTrue(game.done)
        assertEquals(57,jump)
        assertEquals(94.05f,walk.distance,.003f)
        assertFalse(walk.upper)
        assertTrue(walk.z > 0 && abs(walk.x)<1.2f)
    }
}
