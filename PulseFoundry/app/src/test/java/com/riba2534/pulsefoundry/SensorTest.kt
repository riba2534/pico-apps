package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SensorTest {
    private fun sample(pad: Pad, height: Float): Pose {
        val point=pad.target()
        val tip=point+pad.normal*(height+pad.surface(point))
        return Pose(tip+P(0f,.1f,.25f),tip)
    }

    @Test fun audioAndScoreWithoutRenderTicks() {
        val input=Input()
        val g=Fixture.game(Selection(Mode.FREE))
        val drum=g.pads[1]
        val ride=g.pads[4]
        val stereo=ShortArray(384)
        // No call to advance() or update() during the six strokes.
        for(i in 0..5) {
            val time=i*85L+1
            input.samples(sample(drum,.06f),sample(ride,.06f),time*1_000_000,time*MS,g)
            input.samples(sample(drum,-.03f),sample(ride,-.03f),(time+30)*1_000_000,(time+30)*MS,g)
            g.mix.fill(stereo)
            assertTrue(stereo.any { it.toInt()!=0 })
        }
        assertEquals(12,g.take.count[5])
        assertFalse(g.take.assisted)
        println("no render updates, live callback strokes=12, stereo active")
    }

    @Test fun lossTimeoutAndLiftToResume() {
        val input=Input()
        val g=Fixture.game(Selection(Mode.FREE))
        val p=g.pads[1]
        input.samples(sample(p,.04f),null,1_000_000L,100,g)
        assertFalse(input.connected(g,462_000_000L))
        assertNull(g.display(0,101))
        g.pause()
        input.clear()
        input.samples(sample(p,.05f),null,503_000_000L,100,g)
        g.resume()
        input.samples(sample(p,-.05f),null,548_000_000L,104,g)
        assertEquals(0,g.take.count[5])
        input.samples(sample(p,.05f),null,588_000_000L,123,g)
        input.samples(sample(p,-.05f),null,628_000_000L,132,g)
        assertEquals(1,g.take.count[5])
    }

    @Test fun singleSideOnly() {
        for(left in listOf(true,false)) {
            val input=Input()
            val g=Fixture.game(Selection(Mode.FREE),Setup(single=true,left=left))
            val p=g.pads[1]
            input.samples(sample(p,.05f),sample(p,.05f),10_000_000L,100,g)
            input.samples(sample(p,-.05f),sample(p,-.05f),50_000_000L,132,g)
            assertEquals(1,g.take.count[5])
            assertEquals(if(left) 0 else 1,g.lastHit?.hand)
        }
    }

    @Test fun assistedRouteCompletesWholeChart() {
        val g=Fixture.game(Selection(song=2),Setup(single=true,left=true,scale=.8f))
        for(n in g.take.chart.notes) g.assist(n.pad,n.frame)
        g.advance(g.take.chart.length)
        assertEquals(g.take.chart.notes.size,g.take.best)
        assertTrue(g.take.assisted)
        assertEquals(0,g.take.count[3])
    }

    @Test fun cueTrajectoryUsesPlaybackHeadAndVisualCalibration() {
        fun height(ms: Int): Float {
            val g=Fixture.game(setup=Setup(visualMs=ms))
            val note=g.take.chart.notes.first()
            var y=0f
            g.cues(note.frame-100*MS) { i,pos ->
                if(i==note.pad) y=pos.y-g.pads[i].center.y
            }
            return y
        }
        assertTrue(height(-100)>height(0))
        assertEquals(.032f,height(100),1e-5f)
    }

    @Test fun anchorRoundTrip() {
        val a=Anchor(P(1f,1.23f,-.4f),2.61f)
        val p=P(.4f,-.45f,.82f)
        val diff=a.local(a.world(p))-p
        assertTrue(diff.norm2()<1e-10f)
    }

    @Test fun visibleHistoryRemembersBothHandsThenExpires() {
        val input=Input()
        val g=Fixture.game(Selection(Mode.FREE))
        val p=g.pads[1]
        input.samples(sample(p,.06f),sample(p,.06f),1_000_000L,1L,g)
        input.samples(sample(p,-.02f),sample(p,-.02f),41_000_000L,1921L,g)
        assertEquals(setOf(0,1),g.recent(2000).map { it.hand }.toSet())
        assertTrue(g.recent(3L*RATE).isEmpty())
    }

    @Test fun singleNoteCanBeStruckOnEachPadInEveryLayout() {
        for(s in listOf(.8f,.9f,1f)) for(left in listOf(false,true)) {
            val g=Fixture.game(Selection(Mode.FREE),Setup(P(.01f,.06f,-.05f),s,left))
            var time=1L
            for(p in g.pads) {
                g.lose(0)
                g.pose(0,sample(p,.07f),time,100)
                val hit=g.pose(0,sample(p,-.07f),time+48_000_000L,148)
                assertEquals(p.id,hit?.pad)
                time+=105_000_000L
            }
        }
    }
}
