package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test

class ReentryTest {
    private val anchor=Anchor(P(0f,1.35f,0f),0f)
    private val free=Selection(Mode.FREE)

    private fun send(game: Session, input: Input, hand: Int, ms: Int, tip: P?, start: Long=0) {
        val grip=tip?.let { anchor.world(it+P(0f,0f,.277f)) }
        val ns=1_000_000_000L+ms*1_000_000L
        val packet=TrackingPacket.data(if(hand==0) grip else null,if(hand==1) grip else null,0f,ns)
        input.offer(packet,anchor,ns,start+ms*MS,game)
        game.advance(start+ms*MS,ns)
    }

    @Test fun intermittentNullAndMissingPacketPreserveTheSameCombo() {
        for(gap in listOf("none","omitted","null","repeated")) {
            val game=Fixture.game(Selection(hard=true))
            val input=Input()
            val start=game.take.chart.notes.first { it.pad==0 }.frame-45*MS
            for(ms in 0..140 step 10) {
                if(gap=="omitted" && ms==70) continue
                val lost=(gap=="null" && ms==70) || (gap=="repeated" && ms in 60..90)
                send(game,input,0,ms,if(lost) null else P(-.303f,-.225f-ms*.002f,-.421f),start)
                if(lost) assertNull(game.display(0,start+ms*MS))
            }
            val hits=game.recent(start+140*MS)
            assertEquals(gap,listOf(0),hits.map { it.pad })
            assertEquals(2161L,hits.single().frame-start)
            assertEquals(1,game.take.combo)
            assertEquals(0,game.take.count[Verdict.EXTRA.ordinal])
            println("reentry gap=$gap contactFrame=2161 hat=1 snare=0 combo=1")
        }
    }

    @Test fun mirroredAndSoloSweepGrid() {
        for(gap in listOf("continuous","null","omitted")) {
            var runs=0
            for(left in listOf(false,true)) for(single in listOf(false,true)) for(hand in 0..1) {
                if(single && hand!=(if(left) 0 else 1)) continue
                for(x in 299..305) for(z in 417..425) {
                    val game=Fixture.game(free,Setup(left=left,single=single))
                    val input=Input()
                    for(ms in 0..140 step 10) {
                        if(ms==70 && gap=="omitted") continue
                        val p=P((if(left) x else -x)*.001f,-.225f-ms*.002f,-z*.001f)
                        send(game,input,hand,ms,if(ms==70 && gap=="null") null else p)
                    }
                    assertEquals("gap=$gap left=$left hand=$hand x=$x z=$z",1,game.take.count[5])
                    assertEquals(0,game.lastHit?.pad)
                    assertEquals(hand,game.lastHit?.hand)
                    runs++
                }
            }
            assertEquals(378,runs)
            println("reentry grid=$gap runs=$runs extra=0")
        }
    }

    @Test fun tiltedRimProjectionIsNotHorizontalSeparation() {
        for(left in listOf(false,true)) for(gap in 60..110 step 10) {
            val game=Fixture.game(free,Setup(left=left,single=true))
            val input=Input()
            val x=if(left) .315f else -.315f
            for(ms in 0..140 step 10) {
                val p=P(x,-.225f-ms*.002f,-.370f)
                send(game,input,if(left) 0 else 1,ms,if(ms==gap) null else p)
            }
            assertEquals("left=$left gap=$gap",listOf(0),game.recent(140L*MS).map { it.pad })
        }
        println("tilted rim x=±315 z=-370 gapsMs=60..110 runs=12 extra=0")
    }

    @Test fun recoverBelowContactThenLiftAndStrikeAgain() {
        val g=Fixture.game(free)
        val input=Input()
        fun move(ms: Int,y: Float?)=send(g,input,0,ms,y?.let { P(-.303f,it,-.421f) })
        move(0,-.225f)
        move(45,-.345f)
        move(55,null)
        move(65,-.365f)
        move(100,-.505f)
        assertEquals(1,g.take.count[5])
        move(145,-.225f)
        move(190,-.345f)
        assertEquals(listOf(0,0),g.recent(190L*MS).map { it.pad })
    }

    @Test fun firstRecoveredPositionCanAlreadyBeClearOverALowerDrum() {
        val g=Fixture.game(free)
        val input=Input()
        send(g,input,0,0,P(-.303f,-.225f,-.421f))
        send(g,input,0,45,P(-.303f,-.345f,-.421f))
        send(g,input,0,55,null)
        val drum=g.pads[1]
        send(g,input,0,120,drum.target()+drum.normal*.075f)
        assertEquals(1,g.take.count[5])
        send(g,input,0,160,drum.target()-drum.normal*.02f)
        assertEquals(listOf(0,1),g.recent(160L*MS).map { it.pad })
    }

    @Test fun expiredSweepAlsoNeedsSeparation() {
        val g=Fixture.game(free)
        val input=Input()
        send(g,input,0,0,P(-.303f,-.225f,-.421f))
        send(g,input,0,45,P(-.303f,-.345f,-.421f))
        send(g,input,0,250,P(-.303f,-.365f,-.421f))
        send(g,input,0,300,P(-.303f,-.505f,-.421f))
        assertEquals(1,g.take.count[5])
    }

    @Test fun panelVisibilityDoesNotChangeTheInputSource() {
        val game=Fixture.game(free)
        assertFalse(game.take.usingPanel(false))
        assertFalse(game.take.usingPanel(true))
        assertFalse(game.take.assisted)
        game.assist(1,1000L*MS)
        assertTrue(game.take.usingPanel(true))
        assertFalse(game.take.usingPanel(false))
        assertTrue(game.take.assisted)
        assertFalse(Fixture.game(free).take.usingPanel(true))
    }

    @Test fun slantedHatStrokeKeepsTheFirstComboAfterNullPose() {
        for(left in listOf(false,true)) for(hand in 0..1) for(gap in listOf("full","skip","null")) {
            val game=Fixture.game(Selection(song=0,hard=true),Setup(left=left))
            val input=Input()
            val start=game.take.chart.notes.first { it.pad==0 }.frame-45*MS
            for(k in 0..14) {
                if(k==7 && gap=="skip") continue
                val x=(-321+4*k)/1000f
                val tip=P(if(left) -x else x,(-225-20*k)/1000f,-.421f)
                send(game,input,hand,k*10,if(k==7 && gap=="null") null else tip,start)
            }
            val hits=game.recent(start+140*MS)
            assertEquals("left=$left hand=$hand gap=$gap",listOf(0),hits.map { it.pad })
            assertEquals(2161L,hits.single().frame-start)
            assertEquals(1,game.take.combo)
            assertEquals(0,game.take.count[Verdict.EXTRA.ordinal])
        }
        println("diagonal direct layouts=2 hands=2 full/skip/null frame=2161 combo=1 extra=0")
    }

    @Test fun slantedDescentIsIndependentOfGapPositionAndSlope() {
        // Every line passes through x=-303 mm at k=4.5. Include tangential
        // passes where lateral speed equals or exceeds the downward speed.
        val gaps=listOf(IntRange.EMPTY)+(6..12).map { it..it }+listOf(6..10,8..11)
        var runs=0
        for(left in listOf(false,true)) for(single in listOf(false,true)) for(hand in 0..1) {
            if(single && hand!=(if(left) 0 else 1)) continue
            for(dx in 0..34) for(gap in gaps) {
                val game=Fixture.game(free,Setup(left=left,single=single))
                val input=Input()
                for(k in 0..14) {
                    val x=(-303+dx*(k-4.5f))/1000f
                    val p=P(if(left) -x else x,(-225-20*k)/1000f,-.421f)
                    send(game,input,hand,k*10,if(k in gap) null else p)
                }
                val log="left=$left single=$single hand=$hand dx=$dx gap=$gap"
                assertEquals(log,listOf(0),game.recent(140L*MS).map { it.pad })
                assertEquals(hand,game.lastHit?.hand)
                runs++
            }
        }
        assertEquals(2100,runs)
        println("diagonal dxMm=0..34 dyMm=-20 gaps=none/6..12/6:10/8:11 runs=$runs extra=0")
    }

    @Test fun independentTransferWorksWithAndWithoutTrackingGap() {
        for(left in listOf(false,true)) for(missing in listOf(false,true)) for(steps in listOf(1,4,12)) {
            val game=Fixture.game(free,Setup(left=left,single=true))
            val input=Input()
            val hand=if(left) 0 else 1
            val x=if(left) .303f else -.303f
            val drum=game.pads[1]
            val start=P(x,-.345f,-.421f)
            val raised=drum.target()+drum.normal*.075f
            send(game,input,hand,0,P(x,-.225f,-.421f))
            send(game,input,hand,45,start)
            for(i in 1..5) {
                val p=if(missing && i<5) null else start+(raised-start)*(i/5f)
                send(game,input,hand,45+15*i,p)
            }
            assertEquals(1,game.take.count[Verdict.FREE.ordinal])
            for(i in 1..steps) {
                send(game,input,hand,120+48*i/steps,raised-drum.normal*(.095f*i/steps))
            }
            assertEquals("left=$left missing=$missing steps=$steps",listOf(0,1),game.recent(168L*MS).map { it.pad })
        }
        println("transfer clear to lower pad continuous/gap approachSteps=1/4/12 runs=12 hits=2")
    }

    @Test fun expiredTrackingRestartsOnlyAfterSeparation() {
        for(left in listOf(false,true)) for(missing in listOf(false,true)) {
            val hand=if(left) 0 else 1
            val game=Fixture.game(free,Setup(left=left,single=true))
            val input=Input()
            val x=if(left) .303f else -.303f
            send(game,input,hand,0,P(x,-.225f,-.421f))
            send(game,input,hand,45,P(x,-.345f,-.421f))
            if(missing) for(ms in 55..275 step 10) send(game,input,hand,ms,null)
            // After an expired trajectory, a clearly separated pose may start a new stroke.
            val other=if(left) .26f else -.26f
            send(game,input,hand,280,P(other,-.41f,-.421f))
            assertEquals(1,game.take.count[Verdict.FREE.ordinal])
            send(game,input,hand,320,P(other,-.51f,-.421f))
            send(game,input,hand,360,P(other,-.41f,-.421f))
            send(game,input,hand,400,P(other,-.51f,-.421f))
            assertEquals(listOf(0,1,1),game.recent(400L*MS).map { it.pad })
        }
        println("expired gapMs=235 repeatedNull/omitted separated=true rehit=true")
    }
}
