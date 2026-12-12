package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import kotlin.math.*

class MusicTest {
    private fun event(note: Note, offset: Int=0) = Strike(1,note.pad,note.frame+offset*MS,.85f,false)

    @Test fun windowBoundariesAndComboBreak() {
        val t=Fixture.game().take
        val n=t.chart.notes
        assertEquals(Verdict.EARLY,t.judge(event(n[0],-135)))
        assertEquals(Verdict.EXACT,t.judge(event(n[1],-39)))
        assertEquals(Verdict.EXACT,t.judge(event(n[2],39)))
        assertEquals(Verdict.LATE,t.judge(event(n[3],135)))
        assertEquals(4,t.combo)
        t.advance(n[4].frame+t.chart.window+1)
        assertEquals(0,t.combo)
        assertEquals(4,t.best)
        assertEquals(1,t.count[Verdict.MISS.ordinal])
        println("early=-135 exact=[-39,39] late=135 combo=4->${t.combo} missed=${t.count[4]}")
    }

    @Test fun sameNoteCannotPayTwice() {
        val t=Fixture.game().take
        val s=event(t.chart.notes.first())
        t.judge(s)
        assertEquals(Verdict.EXTRA,t.judge(s))
        assertEquals(101,t.points)
        assertEquals(0,t.combo)
    }

    @Test fun wrongLaneBreaksCombo() {
        val t=Fixture.game().take
        val n=t.chart.notes
        t.judge(event(n[0]))
        assertEquals(Verdict.EXTRA,t.judge(event(n[1]).copy(pad=4)))
        assertEquals(0,t.combo)
    }

    @Test fun lateFrameConsumesAllMisses() {
        val t=Fixture.game(Selection(song=2,hard=true)).take
        t.judge(event(t.chart.notes[0]))
        t.advance(t.chart.length)
        t.advance(t.chart.length+5000)
        assertEquals(t.chart.notes.size-1,t.count[4])
        assertEquals(0,t.combo)
        println("skip end misses=${t.count[4]}")
    }

    @Test fun driftAndChunkBoundaries() {
        for(song in album.indices) {
            val chart=Chart(Selection(song=song))
            val ideal=RATE*60.0*100/chart.bpm
            val drift=chart.length-RATE-ideal
            assertTrue(abs(drift)<=.5)
            val a=Mix(chart,Fixture.bank)
            val b=Mix(chart,Fixture.bank)
            val one=ShortArray(2*192)
            val two=ShortArray(2*512)
            val hash1=MessageDigest.getInstance("SHA-256")
            val hash2=MessageDigest.getInstance("SHA-256")
            val frames=((chart.length+1535)/1536)*1536
            fun write(mix: Mix,buf: ShortArray,hash: MessageDigest) {
                val bytes=ByteArray(2*buf.size)
                while(mix.written<frames) {
                    mix.fill(buf)
                    for(i in buf.indices) {
                        bytes[2*i]=buf[i].toByte()
                        bytes[2*i+1]=(buf[i].toInt() shr 8).toByte()
                    }
                    hash.update(bytes)
                }
            }
            write(a,one,hash1)
            write(b,two,hash2)
            val checksum=hash1.digest()
            assertArrayEquals(checksum,hash2.digest())
            println("song=$song frames=$frames idealEnd=$ideal driftSamples=$drift equalChunks192x512 sha256="+checksum.joinToString("") { "%02x".format(it) })
        }
    }

    @Test fun scoreAllChartsAtDifferentRates() {
        for(song in album.indices) for(hard in listOf(false,true)) for(single in listOf(false,true)) {
            var verdict=-1
            for(hz in listOf(12,30,60,90,120)) {
                val t=Fixture.game(Selection(song=song,hard=hard),Setup(single=single)).take
                val c=t.chart
                var pointer=0
                var head=0L
                while(head<=c.length+RATE/hz) {
                    while(pointer<c.notes.size && c.notes[pointer].frame<=head) t.judge(event(c.notes[pointer++]))
                    t.advance(head)
                    head+=RATE/hz
                }
                if(verdict<0) verdict=t.points
                assertEquals(verdict,t.points)
                assertEquals(c.notes.size,t.best)
                assertEquals(100,t.percent)
            }
            println("full song=$song hard=$hard single=$single hz=12/30/60/90/120 score=$verdict")
        }
    }

    @Test fun hardChartsUseChordsSingleNeverDoes() {
        for(song in album.indices) {
            val p=Selection(song=song,hard=true)
            assertTrue(Chart(p).notes.zipWithNext().any { (a,b) -> a.frame==b.frame && a.pad!=b.pad })
            val one=Chart(p,true)
            assertTrue(one.notes.all { it.pad==1 || it.pad==3 })
            assertTrue(one.notes.zipWithNext().all { (a,b) -> b.frame-a.frame>one.beat*.48 })
        }
    }

    @Test fun syncMedianRejectsOutliersAndAppliesSignedOffset() {
        val t=Fixture.game(Selection(Mode.SYNC),Setup(delayMs=90)).take
        listOf(58,58,64,-145,211).forEachIndexed { i,ms -> t.judge(event(t.chart.notes[i],ms)) }
        assertEquals(58,t.correction)
        val c=Fixture.game(setup=Setup(delayMs=58)).take
        assertEquals(Verdict.EXACT,c.judge(event(c.chart.notes[0],58)))
        assertEquals(0,c.lastError)
    }

    @Test fun loopSegmentsAreOriginalNotes() {
        for(song in album.indices) {
            val p=Selection(song=song,hard=true)
            val full=Chart(p)
            for(i in 0 until 6) {
                val loop=Chart(p.copy(mode=Mode.LOOP,section=i))
                val source=full.notes.filter { it.bar/4==i }
                assertEquals(source.map { it.pad },loop.notes.map { it.pad })
                for((a,b) in source.zip(loop.notes)) assertTrue(abs((a.frame-b.frame)-16*i*full.beat)<1)
                assertEquals(4,loop.bars)
            }
        }
    }

    @Test fun orderedLessonsAndFree() {
        val steps=List(4) { Chart(Selection(Mode.LESSON,lesson=it)) }
        assertTrue(steps.zipWithNext().all { it.first.bpm<it.second.bpm })
        assertEquals(1,steps[0].notes.map { it.pad }.toSet().size)
        val free=Fixture.game(Selection(Mode.FREE))
        free.assist(3,147L)
        assertEquals(1,free.take.count[5])
        assertEquals(0,free.take.points)
        assertTrue(free.take.chart.backing.isEmpty())
    }

    @Test fun pauseAndAssist() {
        val s=Fixture.game()
        val n=s.take.chart.notes.first()
        s.pause()
        s.assist(n.pad,n.frame)
        s.advance(s.take.chart.length)
        assertFalse(s.take.assisted)
        assertEquals(0,s.take.count.sum())
        s.resume()
        s.assist(n.pad,n.frame)
        assertTrue(s.take.assisted)
        assertEquals(1,s.take.combo)
        assertNotNull(s.display(if(n.pad==0 || n.pad==1) 0 else 1,n.frame))
    }

    @Test fun stereoAndVelocity() {
        fun energy(force: Float): Pair<Long,Long> {
            val mix=Fixture.game(Selection(Mode.FREE)).mix
            mix.strike(Strike(0,1,0,force,false),-.65f)
            val samples=ShortArray(1800)
            mix.fill(samples)
            var l=0L
            var r=0L
            for(i in samples.indices step 2) {
                l+=abs(samples[i].toInt())
                r+=abs(samples[i+1].toInt())
            }
            return l to r
        }
        val loud=energy(.97f)
        assertTrue(loud.first>loud.second*2)
        assertTrue(loud.first>energy(.1f).first*2)
    }

    @Test fun signedPlaybackAndRollover() {
        val head=Head()
        assertEquals(98L,head.update(98))
        assertEquals(98L,head.update(88))
        assertEquals(4294967294L,head.update(-2))
        assertEquals(4294967396L,head.update(100))
    }

    @Test fun actualClickOnsetsStayAlignedAcrossBlocks() {
        val game=Fixture.game(Selection(Mode.SYNC))
        val chart=game.take.chart
        val samples=ShortArray(758)
        val detected=ArrayList<Long>()
        var sounding=false
        var lastSound=0L
        while(game.mix.written<chart.length) {
            val base=game.mix.written
            game.mix.fill(samples)
            for(i in samples.indices step 2) {
                val frame=base+i/2
                if(samples[i].toInt()!=0) {
                    if(!sounding) detected+=frame
                    sounding=true
                    lastSound=frame
                } else if(frame-lastSound>200) sounding=false
            }
        }
        val planned=chart.backing.map { it.frame }
        assertEquals(planned.size,detected.size)
        val errors=detected.zip(planned).map { (a,b) -> a-b }
        assertTrue(errors.all { it in 0L..1L })
        println("metronome actual onsets=${detected.size} offsetSamples=${errors.toSet()} blockFrames=379")
    }
}
