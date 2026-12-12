package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 重放实测入口使用的双手入队、按键时点、校准、逐段消费和得分逻辑。 */
class SamplePathTest {
    private class Trial(val hz: Int, val left: Boolean, val back: Boolean = false, mode: Mode = Mode.STANDARD) {
        val game = Match(mode,Level.BEGINNER,Control.TRACKED,67)
        val grip = Grip().apply {
            select(this@Trial.left)
            calibrate(Pose(V(sign*.22,.91,1.60)))
        }
        val path = SamplePath(grip)
        val step = (1e9/hz).roundToLong()
        val hits = mutableListOf<Hit>()
        val n = V(.0,.97,-5.45).unit()
        val hold = Q.angle(BACK,.52*grip.sign)
        val q = Q.facing(n)*hold*(if (back) Q.angle(UP,PI) else ID)
        val world = stageOrigin(Pose(V(-.17,1.61,.36),Q.angle(UP,.62)),false)
        val free = Pose(V(-.12*grip.sign,.935,1.52))
        var velocity = .0
        var now = 2_000_000_000L
        init {
            game.readyBall = V(.12*grip.sign,1.0,1.52)
            game.onSound = {h,_,_ ->
                hits.add(h)
                if (h==Hit.NEAR) velocity = -game.ball.v.z
            }
        }
        fun wrist(center: V) = Pose(center-q.rotate(UP*.122),q*hold.inverse())
        fun stroke(i: Int) = wrist(V(.12*grip.sign,.985,1.52)-n*.027+
            V(.0,-1.58,-2.96)*(i.toDouble()/hz-.43056).coerceIn(-.1,.1))
        fun arc(i: Int): Pose {
            val z = listOf(89,58,25,9,20,50,89)[(i-36).coerceIn(0,6)]*.001
            return wrist(V(.12*grip.sign,.999+(z-.027)*1.58/2.96,1.52+z))
        }
        fun send(hand: Pose?, other: Pose? = free) {
            val hit = hand?.let(world::transform)
            val toss = other?.let(world::transform)
            if (left) path.offer(hit,toss,now) else path.offer(toss,hit,now)
        }
        fun draw(press: SamplePath.Serve? = null) {
            path.drain(now,world,game,true,press)
        }
        fun warm(hand: Pose = stroke(0)) {
            repeat(hz/3+1) { now+=step; send(hand); draw() }
            assertTrue(path.tracked)
        }
        fun serve() = SamplePath.Serve(automaticAt=now)
        fun legal() {
            assertEquals(listOf(Hit.NEAR,Hit.TABLE,Hit.TABLE,Hit.FAR),hits)
            assertEquals(0,game.trials)
            assertEquals(1,game.streak)
            assertEquals(Phase.LIVE,game.phase)
        }
    }

    private fun drive(hz: Int,left: Boolean,back: Boolean,skip: (Int)->Boolean): Trial {
        return Trial(hz,left,back).apply {
            warm()
            for (i in 1..(hz*1.38).roundToInt()) {
                now += step
                if (!skip(i)) send(stroke(i))
                draw(if (i==1) serve() else null)
            }
        }
    }

    @Test fun cleanServeFromEitherFaceAndBothHands() {
        for (hz in listOf(30,60,90)) for (left in listOf(false,true)) for (back in listOf(false,true)) {
            drive(hz,left,back){false}.legal()
        }
    }

    @Test fun missingOneToThreeSamplesRightBeforeContact() {
        for (left in listOf(false,true)) for (back in listOf(false,true)) {
            val ref = drive(90,left,back){false}
            for (count in 1..3) {
                val test = drive(90,left,back){it in 39-count..38}
                assertEquals(ref.velocity,test.velocity,1e-4)
                test.legal()
            }
        }
    }

    @Test fun missingWindowAcrossContactKeepsVelocityAndReturn() {
        for (hz in listOf(30,60,90)) for (left in listOf(false,true)) for (back in listOf(false,true)) {
            val ref = drive(hz,left,back){false}
            val test = drive(hz,left,back){it.toDouble()/hz in .390.. .442}
            assertEquals(ref.velocity,test.velocity,1e-4)
            test.legal()
        }
    }

    @Test fun fullCallbackArcSurvivesMergedFrames() {
        for (left in listOf(false,true)) for (back in listOf(false,true)) {
            var reference = .0
            for (stride in listOf(1,4,6,3)) with(Trial(90,left,back)) {
                warm(arc(0))
                val press = SamplePath.Serve(automaticAt=now+step)
                for (i in 1..135) {
                    now += step
                    send(arc(i))
                    val render = if (stride==3) i%3==0 else i !in 37 until 36+stride
                    val first = if (stride==3) 3 else 1
                    if (render) draw(if (i==first) press else null)
                }
                legal()
                if (stride==1) reference = velocity
                assertEquals(reference,velocity,1e-7)
            }
        }
    }

    @Test fun longGapNullAndOppositeHandAreNotStrikes() {
        for (left in listOf(false,true)) for (how in listOf("invalid","no-callback","batched")) {
            with(Trial(90,left)) {
                warm()
                for (i in 1..31) {
                    now += step
                    send(stroke(i),null)
                    draw(if (i==1) serve() else null)
                }
                assertEquals(Phase.TOSS,game.phase)
                val before = game.time
                val ball = game.ball.p
                repeat(33) {
                    now += step
                    if (how=="invalid") send(null,stroke(31+it))
                    if (how!="batched") draw()
                }
                now += step
                send(stroke(55))
                draw()
                assertFalse(path.tracked)
                assertEquals(before,game.time,.0)
                assertEquals(ball,game.ball.p)
                assertEquals(0,game.trials)
                repeat(14) { now+=step; send(stroke(55)); draw() }
                assertTrue(path.tracked)
                assertTrue(hits.isEmpty())
                assertEquals(0,game.score.cpu)
            }
        }
    }

    @Test fun sameSampleNeverSettlesOrMovesBallTwice() {
        val t = Trial(90,false)
        with(t) {
            send(stroke(0))
            repeat(70) { now+=1_000_000; draw() }
            assertFalse(path.tracked)
            warm()
            now += step
            send(stroke(1))
            draw(serve())
            val start = game.time
            repeat(20) { now+=1_000_000; draw() }
            assertEquals(start,game.time,.0)
            assertTrue(path.tracked)
            path.clear()
            repeat(140) { now+=step; send(stroke(it)) }
            draw()
            assertFalse(path.tracked)
            assertEquals(start,game.time,.0)
            assertTrue(hits.isEmpty())
        }
    }

    @Test fun releaseDoesNotReplayPressAndOtherHandSelectsOrigin() {
        for (left in listOf(false,true)) with(Trial(90,left)) {
            warm()
            val input = Edges()
            repeat(5) {
                now += step
                send(stroke(0))
                input.offer(if (it==3) 1 else 0,now)
            }
            assertEquals(1,input.drain())
            assertEquals(now-step,input.at(1))
            draw(input.serve(1,2))
            assertEquals(0,input.drain())
            assertEquals(Phase.TOSS,game.phase)
            assertEquals(free.p.x,game.ball.p.x,1e-6)
            assertTrue(game.ball.p.y in 1.03..1.05)
        }
    }

    @Test fun invalidSampleInsideOneUpdateBreaksSweepUntilStable() {
        for (left in listOf(false,true)) with(Trial(90,left)) {
            warm()
            for (i in 1..38) {
                now += step
                send(stroke(i))
                draw(if (i==1) serve() else null)
            }
            val frozen = game.time
            now += step/2
            send(null)
            now += step/2
            send(stroke(39))
            draw()
            assertFalse(path.tracked)
            // 拍子已经在球前。重新定位不可在断点两侧连线击球。
            repeat(13) { now+=step; send(stroke(55)); draw() }
            assertTrue(path.tracked)
            assertEquals(frozen,game.time,.0)
            assertTrue(hits.isEmpty())
        }
    }

    @Test fun earlierGripOrPlayingHandTriggerCannotAdvanceAutomaticToss() {
        for (left in listOf(false,true)) for (merge in listOf(false,true)) {
            val playing = if (left) 8 else 16
            for (noise in listOf(0,32,playing)) with(Trial(90,left)) {
                warm()
                val edges = Edges()
                for (i in -4..126) {
                    now += step
                    send(stroke(i))
                    edges.offer((if (i<8) noise else 0) or (if (i in 1..5) 1 else 0),now)
                    if (merge && i<1) continue
                    edges.drain()
                    draw(edges.serve(if (left) 16 else 8,1))
                    if (i==1) assertEquals(1.023,game.ball.p.y,.002)
                }
                legal()
            }
        }
    }

    @Test fun independentServeButtonsKeepTheirOwnTimes() {
        for (handFirst in listOf(false,true)) for (missing in listOf(false,true)) with(Trial(90,false)) {
            warm()
            val edges = Edges()
            repeat(6) { i ->
                now += step
                send(stroke(0),if (missing) null else free)
                val key = when (i) {
                    0 -> if (handFirst) 8 else 1
                    5 -> if (handFirst) 1 else 8
                    else -> 0
                }
                edges.offer(key,now)
            }
            edges.drain()
            draw(edges.serve(8,1))
            assertEquals(Phase.TOSS,game.phase)
            assertEquals(if (handFirst && !missing) free.p.x else game.readyBall.x,game.ball.p.x,1e-7)
            assertEquals(if (handFirst && missing) 1.023 else 1.117,game.ball.p.y,.002)
        }
    }

    @Test fun latePressWaitsForItsPoseUnlessSceneHasChanged() {
        val keys = Edges()
        keys.offer(32,10)
        keys.offer(33,20)
        assertEquals(32,keys.drain(15))
        assertEquals(1,keys.drain(20))
        assertEquals(20L,keys.at(1))
        keys.offer(0,21)
        keys.offer(1,22)
        keys.discard()
        assertEquals(0,keys.current)
        assertEquals(0,keys.drain(22))
    }

    @Test fun resultConsumesBothPendingAndCapturedPressUntilRelease() {
        for (left in listOf(false,true)) for (mode in listOf(Mode.TARGET,Mode.SHORT,Mode.STANDARD)) {
            for (merge in listOf(false,true)) with(Trial(90,left,mode=mode)) {
                val away = Pose(V(grip.sign*.48,.92,1.5))
                warm(away)
                val edges = Edges()
                game.onFinish = edges::discard
                fun stepGame(press: Boolean, render: Boolean = true) {
                    now += step
                    send(away)
                    edges.offer(if (press) 1 else 0,now)
                    if (render) {
                        edges.drain()
                        draw(edges.serve(if (left) 16 else 8,1))
                    }
                }
                if (mode==Mode.TARGET) repeat(9) {
                    stepGame(true)
                    repeat(190) { stepGame(false) }
                }
                val end = when (mode) {
                    Mode.TARGET -> 65
                    Mode.SHORT -> 1116
                    else -> 2697
                }
                val press = if (merge) end-(if (mode==Mode.TARGET) 3 else 2) else end
                val renderAt = if (merge && mode==Mode.TARGET) 66 else end
                for (i in 1..renderAt) {
                    if (i==press) assertEquals(if (mode==Mode.STANDARD) Phase.LIVE else Phase.TOSS,game.phase)
                    val serving = game.phase==Phase.READY && game.serveSide==PLAYER
                    stepGame(serving || i>=press,i !in press until renderAt)
                }
                assertEquals(Phase.FINISHED,game.phase)
                assertEquals(if (mode==Mode.TARGET) 10 else mode.goal,game.trials)
                assertEquals(0,edges.current)
                edges.offer(1,now+step)
                assertEquals(0,edges.drain())
                edges.offer(0,now+2*step)
                edges.offer(1,now+3*step)
                assertEquals(1,edges.drain())
            }
        }
    }
}
