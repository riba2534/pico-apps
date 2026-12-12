package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test

/** Identical downward sweeps through the physical overlap of hat and snare. */
class OverlapTest {
    @Test fun rightLayoutLeftStick() = sweep(false,false,0)
    @Test fun rightLayoutRightStick() = sweep(false,false,1)
    @Test fun leftLayoutLeftStick() = sweep(true,false,0)
    @Test fun leftLayoutRightStick() = sweep(true,false,1)
    @Test fun leftHandOnly() = sweep(true,true,0)
    @Test fun rightHandOnly() = sweep(false,true,1)

    private fun sweep(left: Boolean,single: Boolean,hand: Int) {
        val game=Fixture.game(Selection(Mode.FREE),Setup(left=left,single=single))
        val input=Input()
        val anchor=Anchor(P(0f,1.16f,0f),0f)
        val x=if(left) .303f else -.303f
        var t=0L
        fun send(y: Float, lateral: Float=x) {
            val grip=anchor.world(P(lateral,y,-.421f+.277f))
            val ns=1_000_000_000L+t*1_000_000L
            val data=TrackingPacket.data(if(hand==0) grip else null,if(hand==1) grip else null,0f,ns)
            input.offer(data,anchor,ns,t*MS,game)
            t+=10
        }
        for(i in 0..14) send(-.225f-i*.020f)
        val hits=game.recent(t*MS)
        val log="left=$left single=$single hand=$hand lanes=${hits.map { it.pad }} ms=${hits.map { it.frame.toDouble()/MS }}"
        println("overlap $log")
        assertEquals(log,listOf(0),hits.map { it.pad })
        assertEquals(hand,hits.single().hand)
        assertEquals(45.03,hits.single().frame.toDouble()/MS,.025)
        assertTrue(hits.single().edge)
        // The physical sensor can rebound below the upper surface without leaving it.
        send(-.456f)
        send(-.505f)
        assertEquals(1,game.take.count[5])
        for(i in 1..7) send(-.505f+i*.04f)
        for(i in 1..5) send(-.225f-i*.02f)
        assertEquals(2,game.take.count[5])
        val snare=game.pads[1].center.x
        for(i in 1..5) send(-.325f+i*.012f,x+(snare-x)*i/5)
        for(i in 1..6) send(-.265f-i*.04f,snare)
        assertEquals(listOf(0,0,1),game.recent(t*MS).map { it.pad })
    }
}
