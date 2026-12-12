package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class ReplayTest {
    @Test fun postedPauseUsesConfirmedChordAtFrozenHead() {
        val g=Fixture.game(Selection(song=2,hard=true))
        val demo=Showcase(crossed=true)
        demo.tick(g,103296)
        g.advance(103296)
        val old=g.readout(103296,0)
        demo.tick(g,104448)
        g.advance(104448)
        val frozen=g.pauseAndRead(104448,0)
        assertEquals("辅助   203 分    连击 2",old.status)
        assertEquals("辅助   410 分    连击 4",frozen.status)
        assertEquals(listOf(1,0),frozen.history.takeLast(2).map { it.pad })
        assertEquals(listOf(104348L,104348L),frozen.history.takeLast(2).map { it.frame })
        assertEquals(104448L,frozen.frame)
        g.resume()
        demo.tick(g,g.take.chart.length)
        g.advance(g.take.chart.length)
        val final=g.pauseAndRead(g.take.chart.length+595L,0)
        assertEquals(1f,final.progress)
        assertEquals("辅助   27200 分    连击 220",final.status)
    }

    @Test fun finishedCrossedReplayCannotReplaceAnAssistedRecordOrUserChoice() {
        val data=MemoryTakes("song" to 0,"class" to 2,"best_2_true_false_true" to 77,"left" to true)
        val old=data.values.toMap()
        val pick=Selection(song=2,hard=true)
        val game=Fixture.game(pick)
        data.open().remember(pick,true)
        val end=game.take.chart.length
        Showcase(true).tick(game,end)
        game.advance(end)
        assertEquals(27200,game.take.points)
        assertTrue(game.take.assisted)
        assertEquals(0,data.open().bestFor(game.take,true))
        assertEquals(old,data.values)
        assertEquals(0,data.writes)
        assertEquals(Selection(lesson=2),data.open().selection())
    }

    @Test fun captureRealCuesAndHands() {
        val chart=Chart(Selection(song=1,hard=true))
        val frame=chart.notes.zipWithNext().first { (a,b) -> a.frame==b.frame }.first.frame
        val tom=chart.notes.first { it.pad==2 }.frame
        capture("at",frame-55*MS)
        capture("cross",frame-28*MS,true)
        capture("tom",tom-729*MS)
    }

    private fun capture(name: String, frame: Long, crossed: Boolean=false) {
        val game=Fixture.game(Selection(song=1,hard=true))
        val replay=Showcase(crossed)
        replay.tick(game,frame)
        game.advance(frame)
        val rows=ArrayList<String>()
        fun P.line()="$x $y $z"
        game.cues(frame) { id,pos -> rows.add("cue$id "+pos.line()) }
        assertTrue(rows.size>=2)
        if(name=="tom") assertTrue(rows.any { it.startsWith("cue2 ") })
        repeat(2) { i ->
            val hand=checkNotNull(game.display(i,frame))
            rows.add("stick$i "+hand.grip.line()+" "+(hand.tip-hand.grip).line())
        }
        System.getenv("PULSE_EVIDENCE")?.let {
            File(it,"scene-$name.txt").writeText("frame $frame\n"+rows.joinToString("\n")+"\n")
        }
        if(crossed) {
            replay.tick(game,frame+55*MS)
            val chord=game.recent(frame+55*MS).takeLast(2)
            assertEquals(listOf(1,0),chord.map { it.pad })
            assertEquals(listOf(0,1),chord.map { it.hand })
            assertEquals(chord.first().frame,chord.last().frame)
            assertEquals(4,game.take.count[0])
            println("crossed chord=$chord")
        }
    }

    @Test fun sameTimestampedInputThroughUniformAndLongFramesWithReplayRestart() {
        val replay=Showcase()
        for(single in listOf(false,true)) for(hard in listOf(false,true)) {
            fun play(stall: Boolean): List<Strike> {
                val input=ArrayList<Strike>()
                val setup=Setup(single=single,left=single,scale=if(single) .8f else 1f)
                val chart=Chart(Selection(song=1,hard=hard),single)
                val game=Session(Take(chart,setup),setup.layout(Fixture.pads),Mix(chart,Fixture.bank)) { input+=it }
                assertEquals(0,game.take.points)
                assertTrue(game.recent(0).isEmpty())
                var at=0L
                var i=0
                while(at<chart.length) {
                    replay.tick(game,at)
                    game.advance(at)
                    at+=if(stall && i++%97==63) 331*MS else RATE/90
                }
                replay.tick(game,chart.length)
                game.advance(chart.length)
                assertEquals(100,game.take.percent)
                assertEquals(chart.notes.size,game.take.count[0])
                assertEquals(chart.notes.size,game.take.combo)
                assertEquals(chart.notes.size,game.take.best)
                assertEquals(chart.notes.size,input.size)
                println("restarted single=$single hard=$hard stalled=$stall hits=${input.size} points=${game.take.points} combo=${game.take.combo} end=${chart.length}")
                return input
            }
            val uniform=play(false)
            val delayed=play(true)
            assertEquals(uniform,delayed)
            println("timestamp comparison single=$single hard=$hard maxFrameDiff=0")
        }
    }

    @Test fun captureRouteWithChordPauseAndRetry() {
        val replay=Showcase(crossed=true)
        fun fresh()=Fixture.game(Selection(song=2,hard=true))
        val game=fresh()
        val chart=game.take.chart
        var at=0L
        var paused=false
        while(at<chart.length) {
            replay.tick(game,at)
            game.advance(at)
            if(!paused && game.take.played>=4) {
                val pair=game.recent(at).takeLast(2)
                assertEquals(listOf(1,0),pair.map { it.pad })
                assertEquals(pair[0].frame,pair[1].frame)
                game.pause()
                replay.tick(game,at+RATE*5)
                assertEquals(4,game.take.played)
                game.resume()
                paused=true
                println("captureRoute paused chord=${pair[0].frame} head=$at")
            }
            at+=RATE/90
        }
        replay.tick(game,chart.length)
        game.advance(chart.length)
        assertTrue(paused)
        assertEquals(chart.notes.size,game.take.best)
        val retry=fresh()
        replay.tick(retry,0)
        assertEquals(0,retry.take.points)
        replay.tick(retry,chart.start+50*MS)
        assertEquals(1,retry.take.played)
        println("captureRoute finished=${game.take.played} maxCombo=${game.take.best} score=${game.take.points} retryPoints=${retry.take.points}")
    }

    @Test fun bothSticksEndToEnd() {
        for(song in album.indices) for (hard in listOf(false,true)) for(hz in listOf(9,30,90,120)) {
            val game=Fixture.game(Selection(song=song,hard=hard))
            val show=Showcase()
            val chart=game.take.chart
            var head=0L
            while(head<chart.length) {
                show.tick(game,head)
                game.advance(head)
                // Include a dropped-update burst across a bar transition.
                head+=if (head in chart.start*3..chart.start*3+RATE/hz) 331*MS else RATE/hz
            }
            show.tick(game,chart.length)
            game.advance(chart.length)
            val counts=game.take.count
            println("replay song=$song hard=$hard hz=$hz stalls=331ms exact=${counts[0]}/${chart.notes.size} extra=${counts[3]} miss=${counts[4]} maxCombo=${game.take.best}")
            assertEquals(chart.notes.size,counts[0])
            assertEquals(chart.notes.size,game.take.best)
            assertTrue(game.take.assisted)
        }
    }

    @Test fun synthesizeThreeFullPerformances() {
        val evidence=System.getenv("PULSE_EVIDENCE")?.let { File(it) }
        for(song in album.indices) {
            val game=Fixture.game(Selection(song=song,hard=true))
            val replay=Showcase()
            val block=ShortArray(384)
            val chart=game.take.chart
            val bytes=ByteBuffer.allocate(((chart.length+191)/192).toInt()*768+44).order(ByteOrder.LITTLE_ENDIAN)
            bytes.put("RIFF".toByteArray()).putInt(bytes.capacity()-8).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(2).putInt(RATE).putInt(RATE*4)
                .putShort(4).putShort(16).put("data".toByteArray()).putInt(bytes.capacity()-44)
            var peak=0
            var energy=0.0
            while(game.mix.written<chart.length) {
                val head=game.mix.written
                replay.tick(game,head)
                game.advance(head)
                game.mix.fill(block)
                for(s in block) {
                    bytes.putShort(s)
                    peak=max(peak,abs(s.toInt()))
                    energy+=s.toDouble()*s
                }
            }
            replay.tick(game,chart.length)
            game.advance(chart.length)
            assertEquals(chart.notes.size,game.take.best)
            val pad=game.mix.written-chart.length
            assertTrue(pad in 0L..191L)
            val rms=sqrt(energy/(2*game.mix.written))
            assertTrue(peak in 1000..32766)
            assertTrue(rms in 300.0..19000.0)
            println("mixed song=$song frames=${game.mix.written} peak=$peak rms=$rms")
            println("settled song=$song chartEnd=${chart.length} lastBlockPad=$pad combo=${game.take.combo} points=${game.take.points} percent=${game.take.percent}")
            if(evidence!=null) File(evidence,"take-${song+1}.wav").writeBytes(bytes.array())
        }
    }
}
