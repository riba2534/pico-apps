package com.riba2534.neonharbor

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ReacquisitionTest {
    private val walk = Walk(Harbor.parse(File("src/main/assets/walls.txt").readText()))
    private val game = Shift(walk)
    private val head = HeadMotion()
    private val frame = HandFrame()
    private val l = frame.left
    private val r = frame.right
    private val sounds = mutableListOf<Int>()

    private fun tick(blink: Boolean = false, forward: Float = 0f) {
        frame.advance(game,head,true,l.valid || r.valid,1/90f,0f,forward,0f,blink)
        if (frame.continuous) for (hand in listOf(l,r)) if (hand.valid) {
            val key = hand.probe.enter(game,hand.x,hand.y,hand.z)
            if (key >= 0) game.strike(key).takeIf { it >= 0 }?.let(sounds::add)
        }
        game.update(1/90f)
    }

    private fun start(z: Float) {
        game.visitNext()
        assertEquals(1,game.strike())
        assertTrue(walk.place(Stop("高架下",-1.05f,z)))
        assertTrue(head.sample(0f,1.61f,0f,0f,0f,walk))
        repeat(50) { tick() }
    }

    private fun Finger.over(y: Float = 1.21f) = sample(-.52f,y,0f)
    private fun Finger.gap() = sample(0f,0f,0f)

    private fun pressAgain(hand: Finger) {
        repeat(45) { tick() }
        assertTrue(sounds.isEmpty())
        hand.over(1.38f)
        tick()
        hand.over()
        repeat(50) { tick() }
        assertEquals(listOf(2), sounds)
        assertEquals(2,game.restored)
    }

    @Test fun missingLeftAtBlinkDoesNotRingOnReturn() {
        start(-7.67f)
        l.over()
        r.sample(.22f,1.3f,-.11f)
        tick()
        l.gap()
        tick(blink=true)
        assertEquals(-9.32f,walk.z,.0001f)
        repeat(4) { l.gap(); tick() }
        l.over()
        tick()
        assertEquals(1,game.touch(l.x,l.y,l.z))
        assertEquals(emptyList<Int>(),sounds)
        assertEquals(1,game.restored)
        pressAgain(l)
    }

    @Test fun bothHandsInitiallyMissingCanReturnOnButtonWithoutSound() {
        start(-9.32f)
        l.over()
        r.over()
        tick()
        assertEquals(emptyList<Int>(),sounds)
        l.gap()
        tick()
        pressAgain(r)
    }

    @Test fun absentRightDuringWalkCannotPressUponRecovery() {
        start(-9.04f)
        l.sample(-.14f,1.44f,-.13f)
        r.over()
        tick()
        r.gap()
        repeat(26) { tick(forward=1f) }
        walk.brake()
        r.over()
        tick()
        assertEquals(1,game.touch(r.x,r.y,r.z))
        assertEquals(emptyList<Int>(),sounds)
        pressAgain(r)
    }

    @Test fun otherHandCanPressWhileReturningHandIsAlreadyInside() {
        start(-9.32f)
        r.over(1.36f)
        tick()
        l.over()
        r.over()
        tick()
        assertEquals(listOf(2),sounds)
        repeat(52) { tick() }
        l.gap()
        r.gap()
        repeat(5) { tick() }
        r.over()
        repeat(50) { tick() }
        assertEquals(listOf(2),sounds)
    }

    @Test fun missingSamplesCanSpanOneOrSeveralFrames() {
        for (gap in listOf(0,1,2,5,10,25)) {
            game.reset()
            sounds.clear()
            l.gap()
            r.gap()
            start(-7.42f)
            assertTrue(walk.place(Stop("高架下",-1.12f,-7.42f)))
            l.sample(-.45f,1.21f,-.25f)
            r.sample(.25f,1.15f,-.35f)
            repeat(44) { tick() }
            if (gap > 0) l.gap()
            tick(blink=true)
            repeat(maxOf(0,gap-1)) { tick() }
            l.sample(-.45f,1.21f,-.25f)
            repeat(48) { tick() }
            assertEquals(-9.07f,walk.z,.0001f)
            assertEquals(1,game.touch(l.x,l.y,l.z))
            assertTrue(sounds.isEmpty())
            l.sample(-.45f,1.34f,-.25f)
            tick()
            l.sample(-.45f,1.21f,-.25f)
            tick()
            assertEquals(listOf(2), sounds)
        }
    }

    @Test fun continuousStickCannotReverseNearVertical() {
        start(-7.67f)
        l.sample(.18f,1.22f,.19f)
        for (sign in listOf(1f,-1f)) {
            for (n in 65..96) {
                val pitch = kotlin.math.sin(n * Math.PI / 180).toFloat()
                head.sample(0f,1.61f,0f,if (n < 96) 0f else -Math.PI.toFloat(),sign*pitch,walk)
                tick(forward=1f)
            }
            val z = walk.z
            repeat(42) { tick(forward=1f) }
            assertEquals(z,walk.z,0f)
            head.sample(0f,1.61f,0f,0f,0f,walk)
            tick(forward=1f)
            assertTrue(walk.z < z)
        }
    }

    @Test fun controllerFreeRouteCanStillAdvance() {
        start(-9.32f)
        repeat(90) { tick() }
        assertEquals(emptyList<Int>(),sounds)
        assertEquals(2,game.strike())
    }
}
