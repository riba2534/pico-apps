package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test

class AcceptanceTest {
    @Test fun pressSlideLeaveThenHitForAllPads() {
        // Descend from each of the two cymbals and the raised rack tom onto a lower drum.
        // Near drums slide against each other at nearly equal elevation.
        val neighbors=intArrayOf(1,3,1,1,3)
        for(pad in Fixture.pads) {
            val input=Input()
            val game=Fixture.game(Selection(Mode.FREE))
            val neighbor=game.pads[neighbors[pad.id]]
            fun at(p: Pad): P = p.target()+p.normal*(p.surface(p.target())-.004f)
            var time=1L
            fun move(tip: P) {
                input.samples(Pose(tip+P(0f,.08f,.26f),tip),null,time*1_000_000L,time*MS,game)
                time+=12
            }
            val a=at(pad)
            val b=at(neighbor)
            move(a+pad.normal*.078f)
            move(a)
            repeat(38) { move(a+pad.normal*(if(it%2==0) .002f else -.001f)) }
            assertEquals(pad.id,game.lastHit?.pad)
            assertEquals(1,game.take.count[5])
            repeat(24) { move(a+(b-a)*((it+1)/24f)) }
            assertEquals("slide ${pad.id}->${neighbor.id}",1,game.take.count[5])
            move(b+neighbor.normal*.069f)
            move(b)
            assertEquals(neighbor.id,game.lastHit?.pad)
            assertEquals(2,game.take.count[5])
            repeat(24) { move(b+(a-b)*((it+1)/24f)+P(0f,.092f,0f)) }
            move(a)
            assertEquals(pad.id,game.lastHit?.pad)
            assertEquals(3,game.take.count[5])
            println("press ${pad.id} hold=1 slideTo=${neighbor.id} slideExtra=0 liftAndHit=2 rehit=3")
        }
    }

    @Test fun sdkPoseAndSyntheticInputScoreTheSameChord() {
        fun run(useSdk: Boolean): List<Strike> {
            val game=Fixture.game(Selection(song=1,hard=true))
            val input=Input()
            val notes=game.take.chart.notes
            val chord=notes.zipWithNext().first { (a,b) -> a.frame==b.frame }
            for(note in notes.takeWhile { it.frame<chord.first.frame })
                game.take.judge(Strike(0,note.pad,note.frame,.6f,false))
            val frame=chord.first.frame
            val left=game.pads[chord.first.pad]
            val right=game.pads[chord.second.pad]
            fun pose(pad: Pad, d: Float): Pose {
                val target=pad.target()
                val tip=target+pad.normal*(pad.surface(target)+d)
                return Pose(tip+P(0f,0f,.277f),tip)
            }
            val anchor=Anchor(P(.42f,1.16f,-.34f),.87f)
            val before=game.take.points
            for(step in listOf(-1,1)) {
                val l=pose(left,-step*.04f)
                val r=pose(right,-step*.04f)
                val ns=1_000_000_000L+step*21_000_000L
                val sample=frame+step*21*MS
                if(useSdk) {
                    val raw=TrackingPacket.data(anchor.world(l.grip),anchor.world(r.grip),anchor.angle,ns)
                    input.offer(raw,anchor,ns,sample,game)
                } else input.samples(l,r,ns,sample,game)
            }
            val strikes=game.recent(frame+1)
            assertEquals(listOf(1,0),strikes.map { it.pad })
            assertEquals(listOf(0,1),strikes.map { it.hand })
            assertTrue(strikes.all { it.frame==frame })
            assertEquals(game.take.played,game.take.count[0])
            assertTrue(game.take.points>=before+200)
            assertFalse(game.take.assisted)
            val remaining=ArrayList<Int>()
            game.cues(frame) { lane,_ -> remaining.add(lane) }
            assertEquals(listOf(3,0),remaining)
            println("sdk=$useSdk frame=$frame scored=${strikes.map { it.pad }} next=$remaining points=${game.take.points-before}")
            return strikes
        }
        run(true).zip(run(false)).forEach { (a,b) ->
            assertEquals(a.force,b.force,1e-5f)
            assertEquals(a.copy(force=b.force),b)
        }
    }

    @Test fun pauseFreezesHeadCueMixAndScoreForFiveSeconds() {
        val game=Fixture.game(Selection(song=1,hard=true))
        val control=Fixture.game(Selection(song=1,hard=true))
        val clock=Head()
        val block=ShortArray(384)
        val expected=ShortArray(384)
        fun advance() {
            game.mix.fill(block)
            control.mix.fill(expected)
            clock.update(game.mix.written.toInt())
            game.advance(clock.value)
        }
        repeat(1513) { advance() }
        val frame=clock.value
        fun cues()=buildList { game.cues(clock.value) { id,p -> add(id to p) } }
        val cues=cues()
        assertTrue(cues.isNotEmpty())
        val misses=game.take.count[4]
        val progress=game.take.chart.progress(clock.value)
        clock.freeze(frame.toInt())
        game.pause()
        repeat(450) { i ->
            // Simulate an untrusted head advancing with wall time while the device is paused.
            val wall=frame+(i+1L)*RATE/90
            game.advance(wall)
            assertEquals(frame,clock.update(wall.toInt()))
        }
        clock.resume()
        game.resume()
        assertEquals(frame,clock.update(frame.toInt()))
        assertEquals(progress,game.take.chart.progress(clock.value))
        assertEquals(cues,cues())
        assertEquals(misses,game.take.count[4])
        assertEquals(frame,game.mix.written)
        repeat(300) {
            advance()
            assertArrayEquals(expected,block)
        }
        println("pause=5000ms freezeFrame=$frame cueCount=${cues.size} resumedStereoFrames=57600 delta=0")
    }

    @Test fun allRubberFeetMeetCarpet() {
        val meshes=Fixture.archive.meshes
        for(pad in Fixture.pads) {
            val m=meshes.single { it.name=="stand${pad.id}" }
            val data=java.nio.ByteBuffer.wrap(m.data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            var contact=0
            repeat(m.vertices) {
                val offset=m.offset+48*it
                val tip=P(data.getFloat(offset),data.getFloat(offset+4),data.getFloat(offset+8))
                val d=tip-pad.center
                if(tip.y in -1.1501f..-1.1499f && d.x*d.x+d.z*d.z in .02f.. .035f) contact++
            }
            assertTrue(contact>=36)
            println("stand=${pad.id} rugContactVertices=$contact")
        }
    }

    @Test fun visibleCushionAndDiffuserGaps() {
        val m=Fixture.archive.meshes.single { it.name=="room" }
        val data=java.nio.ByteBuffer.wrap(m.data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        // A box begins at its lower left near corner and has six independently shaded faces.
        fun coord(i: Int, axis: Int)=data.getFloat(m.offset+48*i+axis*4)
        fun matching(w: Float,h: Float,d: Float): List<Pair<P,P>> {
            val out=ArrayList<Pair<P,P>>()
            for(i in 0..m.vertices-24) {
                if(kotlin.math.abs(coord(i+4,0)-coord(i,0)-w)>.0001f ||
                    kotlin.math.abs(coord(i+2,1)-coord(i,1)-h)>.0001f ||
                    kotlin.math.abs(coord(i+1,2)-coord(i,2)-d)>.0001f) continue
                val a=P(coord(i,0),coord(i,1),coord(i,2))
                val b=P(coord(i+6,0),coord(i+6,1),coord(i+6,2))
                out.add(a to b)
            }
            return out
        }
        val seats=matching(1.14f,.14f,.72f)
        val backs=matching(1.13f,.46f,.14f)
        assertEquals(3,seats.size)
        assertEquals(3,backs.size)
        for(row in listOf(seats,backs)) {
            for((a,b) in row.zipWithNext()) assertTrue(b.first.x-a.second.x>=.019f)
        }
        for((seat,back) in seats.zip(backs)) assertTrue(back.first.y-seat.second.y>=.005f)
        val blocks=ArrayList<P>()
        for(i in 0..m.vertices-24) {
            if(kotlin.math.abs(coord(i+2,1)-coord(i,1)-.606f)>.0001f ||
                kotlin.math.abs(coord(i+1,2)-coord(i,2)-.107f)>.0001f ||
                coord(i+4,0)-coord(i,0) !in .079f.. .261f) continue
            blocks.add(P(coord(i,0),coord(i,1),coord(i,2)))
        }
        assertEquals(500,blocks.size)
        for(side in blocks.groupBy { it.x>0 }.values) {
            val rows=side.groupBy { it.y }.toSortedMap()
            assertEquals(5,rows.size)
            for((a,b) in rows.keys.zipWithNext()) assertTrue(b-a>.61f)
            for(row in rows.values) {
                assertEquals(50,row.size)
                for((a,b) in row.zipWithNext()) assertTrue(b.z-a.z>.115f)
            }
        }
        println("seatGaps>=19mm backClearance>=5mm diffuserBlocks=${blocks.size} horizontalGap>8mm")
    }
}
