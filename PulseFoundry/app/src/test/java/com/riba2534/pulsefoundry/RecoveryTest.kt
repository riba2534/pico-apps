package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test

class RecoveryTest {
    private val anchor=Anchor(P(0f,1.35f,0f),0f)
    private val epoch=1_000_000_000L
    private fun ns(ms: Long)=epoch+ms*1_000_000L
    private fun lesson(setup: Setup=Setup())=Fixture.game(Selection(Mode.LESSON),setup)
    private fun grip(game: Session, height: Float): P {
        val p=game.pads[1]
        val target=p.target()
        val tip=target+p.normal*(p.surface(target)+height)
        return anchor.world(tip+P(0f,0f,.277f))
    }
    private fun send(input: Input, game: Session, now: Long, frame: Long,
                     left: Float?=null, right: Float?=null) {
        val packet=TrackingPacket.data(left?.let { grip(game,it) },right?.let { grip(game,it) },0f,now)
        input.offer(packet,anchor,now,frame,game)
    }

    private fun late(gap: Long, redraw: Boolean, extraNs: Long=0L): Session {
        val game=lesson()
        val input=Input()
        val beat=game.take.chart.start
        fun point(ms: Long,height: Float,extra: Long=0L) {
            val now=ns(ms)+extra
            send(input,game,now,beat+ms*MS,right=height)
            game.advance(beat+ms*MS,now)
        }
        point(107,.036f)
        point(127,.006f)
        if(redraw) {
            val ms=127+gap-1
            game.advance(beat+ms*MS,ns(ms))
        }
        point(127+gap,.006f-.0015f*gap,extraNs)
        return game
    }

    @Test fun sensorGapsAreIndependentOfRenderOrder() {
        for(gap in listOf(20L,30L,40L,80L,190L)) {
            val plain=late(gap,false)
            val redraw=late(gap,true)
            assertEquals(plain.lastHit,redraw.lastHit)
            assertEquals(plain.take.chart.start+131*MS,redraw.lastHit?.frame)
            assertArrayEquals(intArrayOf(0,0,1,0,0,0),plain.take.count)
            assertArrayEquals(plain.take.count,redraw.take.count)
            assertEquals(61,redraw.take.points)
            println("sensor gapMs=$gap withAndWithoutRedraw=late errorMs=${redraw.take.lastError} points=${redraw.take.points}")
        }
    }

    @Test fun expiredSweepCannotHoldBackTimeout() {
        val game=late(190,true,1L)
        assertNull(game.lastHit)
        assertEquals(1,game.take.count[4])
        val active=lesson()
        val first=active.take.chart.start
        send(Input(),active,epoch,first+127*MS,right=.006f)
        active.advance(first+330*MS,epoch+190_000_000L)
        assertEquals(0,active.take.count[4])
        active.advance(first+330*MS,epoch+190_000_001L)
        assertEquals(1,active.take.count[4])
    }

    @Test fun explicitLossAndSongEndFlushUnconfirmedMisses() {
        val game=lesson()
        val input=Input()
        val beat=game.take.chart.start
        send(input,game,ns(127),beat+127*MS,right=.006f)
        send(input,game,ns(166),beat+166*MS)
        game.advance(beat+166*MS,ns(166))
        assertEquals(1,game.take.count[4])
        send(input,game,ns(167),beat+167*MS,right=-.054f)
        assertNull(game.lastHit)
        game.advance(game.take.chart.length,ns(168))
        assertEquals(game.take.chart.notes.size,game.take.count[4])
    }

    private fun recover(setup: Setup, missing: Int) {
        val input=Input()
        val game=lesson(setup)
        val head=Head()
        val frozen=1461L*MS
        fun sample(ms: Long, mask: Int, height: Float=.06f) {
            val frame=head.update((ms*MS).toInt())
            send(input,game,ns(ms),frame,if(mask and 1!=0) height else null,if(mask and 2!=0) height else null)
            game.advance(frame,ns(ms))
        }
        val need=if(setup.single) missing else 3
        val remaining=3 xor missing
        sample(1000,3)
        for(ms in 1010L..1460L step 10) sample(ms,remaining)
        assertTrue(input.connected(game,ns(1460)))
        sample(1461,remaining)
        assertFalse(input.connected(game,ns(1461)))
        head.freeze(frozen.toInt())
        game.pause()
        input.pause(ns(1461))
        assertFalse(input.resume(ns(1461)))
        for(ms in 1470L..5600L step 10) {
            sample(ms,remaining)
            assertFalse(input.resume(ns(ms)))
            assertTrue(input.awaiting)
        }
        assertEquals(0,game.take.count[4])
        assertEquals(frozen,head.value)
        input.clear(keepRequired=true)
        sample(5610,remaining)
        assertFalse(input.ready(ns(5610)))
        sample(5620,need)
        assertFalse(input.ready(ns(5811)))
        sample(5820,need,-.04f)
        assertTrue(input.resume(ns(5820)))
        game.resume()
        head.resume()
        assertFalse(input.awaiting)
        send(input,game,ns(5830),frozen+10*MS,if(need and 1!=0) -.04f else null,if(need and 2!=0) -.04f else null)
        assertNull(game.lastHit)
        send(input,game,ns(6291),frozen+471*MS,if(remaining==1) .06f else null,if(remaining==2) .06f else null)
        assertFalse(input.connected(game,ns(6291)))
        println("required=$need missing=$missing frozen=$frozen misses=0 ghost=0 secondLoss=true")
    }

    @Test fun bothHandsWaitForMissingRight() = recover(Setup(),2)
    @Test fun bothHandsWaitForMissingLeft() = recover(Setup(left=true),1)
    @Test fun onlyLeftCanRestoreLeftSolo() = recover(Setup(single=true,left=true),1)
    @Test fun onlyRightCanRestoreRightSolo() = recover(Setup(single=true),2)

    @Test fun noControllersAndNewTakeNeedNoOldHands() {
        val game=lesson()
        val input=Input()
        assertTrue(input.resume(ns(100)))
        send(input,game,ns(1000),1000L*MS,right=.04f)
        game.pause()
        input.pause(ns(1500))
        assertTrue(input.awaiting)
        input.clear()
        assertTrue(input.resume(ns(1501)))
    }

    private fun calibration(vararg error: Int): Int? {
        val game=Fixture.game(Selection(Mode.SYNC))
        val input=Input()
        for((i,ms) in error.withIndex()) {
            val frame=game.take.chart.notes[i].frame+ms*MS
            for((dt,h) in listOf(-30 to .045f,10 to -.015f,40 to .03f)) {
                val at=frame+dt*MS
                send(input,game,epoch+at*1_000_000_000L/RATE,at,right=h)
                game.advance(at)
            }
        }
        game.advance(game.take.chart.length)
        assertEquals(error.size,game.take.played)
        println("calibration errorsMs=${error.toList()} medianMs=${game.take.correction}")
        return game.take.correction
    }

    @Test fun calibrationUsesMiddlePairOrCentralValue() {
        assertEquals(0,calibration(-90,-70,70,90))
        assertEquals(0,calibration(-90,-70,0,70,90))
        assertEquals(0,calibration(-5,0,0,5))
        assertNull(calibration(-20,20,80))
    }

    @Test fun roundMedianThenLimitSuggestion() {
        assertEquals(21,calibration(80,10,31,-149))
        assertEquals(-20,calibration(-80,-10,-31,149))
        assertEquals(180,calibration(220,240,221,207))
        assertEquals(-180,calibration(-220,-240,-221,-207))
    }
}
