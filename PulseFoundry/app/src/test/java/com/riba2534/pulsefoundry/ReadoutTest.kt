package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test

class ReadoutTest {
    private val pick=Selection(song=2,hard=true)
    private val head=Head()

    @Test fun pauseIncludesAssistedChordBetweenTwoDisplayUpdates() {
        val g=Fixture.game(pick)
        val notes=g.take.chart.notes
        for(n in notes.take(2)) g.assist(n.pad,n.frame)
        val previous=g.readout(head.update(103296),0)
        assertEquals("辅助   203 分    连击 2",previous.status)
        for(n in notes.slice(2..3)) g.assist(n.pad,n.frame)
        head.freeze(104448)
        val panel=g.pauseAndRead(head.value,0)
        assertEquals("辅助   410 分    连击 4",panel.status)
        assertEquals(104448L,panel.frame)
        assertEquals(4,panel.history.size)
        assertEquals(2,previous.history.size)
        assertEquals(104348L,panel.history.last().frame)
        repeat(270) { frame ->
            val now=head.update(104448+frame*RATE/90)
            g.advance(now)
            g.assist(1,now)
        }
        assertFalse(g.running)
        assertEquals(panel,g.readout(head.value,0))
        g.resume()
        head.resume()
        assertEquals(panel,g.readout(head.update(104448),0))
    }

    @Test fun snapshotNeverExpiresUnconfirmedNotesOrCarriesHistoryToRetry() {
        val g=Fixture.game(pick)
        val first=g.take.chart.notes.first()
        g.assist(first.pad,first.frame)
        val lateHead=g.take.chart.notes[2].frame+g.take.chart.window+1L
        val frozen=g.pauseAndRead(lateHead,0)
        assertEquals("辅助   101 分    连击 1",frozen.status)
        assertEquals(0,g.take.count[Verdict.MISS.ordinal])
        assertEquals(lateHead,frozen.frame)
        g.resume()
        g.advance(g.take.chart.length)
        val finished=g.pauseAndRead(g.take.chart.length+595,0)
        assertEquals(1f,finished.progress)
        assertEquals("辅助   101 分    连击 0",finished.status)
        val retry=Fixture.game(pick).readout(0,0)
        assertEquals("双手   0 分    连击 0",retry.status)
        assertEquals(0L,retry.frame)
        assertTrue(retry.history.isEmpty())
        assertEquals(0f,retry.progress)
    }

    @Test fun confirmedControllerHitSurvivesPauseAndChangeToAssistance() {
        val game=Fixture.game(Selection(Mode.LESSON),Setup(single=true))
        val pad=game.pads[1]
        val start=game.take.chart.start
        val input=Input()
        fun step(ms: Int) {
            val p=pad.target()+pad.normal*(pad.surface(pad.target())-.002f*ms)
            input.samples(null,Pose(p+P(0f,0f,.277f),p),(100L+ms)*1_000_000,start+ms*MS,game)
        }
        step(-24)
        step(2)
        val paused=game.pauseAndRead(start+3*MS,0)
        assertEquals("单手   101 分    连击 1",paused.status)
        assertEquals(1,paused.history.size)
        assertEquals(lessons.first(),paused.title)
        game.take.assisted=true
        val assisted=game.readout(paused.frame,0)
        assertEquals(paused.copy(status="辅助   101 分    连击 1"),assisted)
    }
}
