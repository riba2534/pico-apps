package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test

/** Fourth lesson, opening chord. The two tips can cross between the same pair of packets. */
class ChordOrderTest {
    private fun exercise(l: Int,r: Int,swap: Boolean=false,stale: Boolean=false) {
        val game=Fixture.game(Selection(mode=Mode.LESSON,lesson=3))
        val chart=game.take.chart
        val anchor=Anchor(P(0f,1.24f,0f),0f)
        val input=Input()
        val beat=chart.notes.first().frame
        assertEquals(beat,chart.notes[1].frame)
        assertEquals(listOf(3,0),chart.notes.take(2).map { it.pad })
        val start=minOf(l,r)-20*MS
        val end=maxOf(l,r)+12*MS
        fun sample(time: Int) {
            fun grip(pad: Pad, contact: Int): P {
                val at=pad.target()
                val h=pad.surface(at)+(contact-time)*2f/RATE
                return anchor.world(at+pad.normal*h+P(0f,0f,.277f))
            }
            val ns=1_000_000_000L+time*1_000_000_000L/RATE
            val packet=TrackingPacket.data(grip(game.pads[if(swap) 3 else 0],l),
                grip(game.pads[if(swap) 0 else 3],r),0f,ns)
            input.offer(packet,anchor,ns,beat+time,game)
        }
        sample(start)
        if(stale) sample(start-4*MS)
        sample(end)
        if(stale) {
            sample(start)
            sample(end)
        }
        val hits=game.recent(beat+end)
        val expected=listOf(l,r).count { kotlin.math.abs(it)<=chart.window }
        val text="offsetSamples=[$l,$r] swappedPads=$swap stale=$stale ordered=${hits.map { it.frame-beat }} points=${game.take.points} counts=${game.take.count.toList()}"
        println("chordOrder $text")
        assertEquals(text,listOf(0,61,123)[expected],game.take.points)
        assertEquals(listOf(l.toLong(),r.toLong()).sorted(),hits.map { it.frame-beat })
        assertEquals(2,hits.map { it.hand }.distinct().size)
        game.advance(beat+chart.window+30*MS)
        assertEquals(expected,game.take.played)
        assertEquals(2-expected,game.take.count[Verdict.MISS.ordinal])
        assertEquals(2-expected,game.take.count[Verdict.EXTRA.ordinal])
    }

    @Test fun leftLater() = exercise(136*MS,134*MS)
    @Test fun rightLater() = exercise(134*MS,136*MS)
    @Test fun leftLaterSwappedSurfaces() = exercise(136*MS,134*MS,swap=true)
    @Test fun staleAndDuplicatePackets() = exercise(136*MS,134*MS,stale=true)
    @Test fun oneSampleOutside() = exercise(135*MS+1,135*MS)
    @Test fun oneSampleOutsideReflected() = exercise(135*MS,135*MS+1)
    @Test fun bothOnInclusiveBoundary() = exercise(135*MS,135*MS)
    @Test fun bothTooLate() = exercise(136*MS,136*MS)
    @Test fun earlyBoundaryReverseOrder() = exercise(-135*MS,-135*MS-1)
}
