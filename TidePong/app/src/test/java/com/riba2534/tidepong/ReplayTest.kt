package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*

/** 与正式输入相同的 Grip → Match → Ball 判定链路。 */
class ReplayTest {
    private val parked = Pose(V(.8,1.1,1.56))
    @Test fun fromNineAllThroughThirteenEleven() {
        val s = Score(11)
        repeat(9) { s.award(PLAYER); s.award(CPU) }
        assertEquals(CPU,s.server)
        val results = listOf(10 to 9,10 to 10,11 to 10,11 to 11,12 to 11,13 to 11)
        val service = listOf(CPU,PLAYER,CPU,PLAYER,CPU,PLAYER)
        for ((i,result) in results.withIndex()) {
            s.award(if (i==1 || i==3) CPU else PLAYER)
            assertEquals(result,s.player to s.cpu)
            assertEquals(i==5,s.over)
            if (!s.over) assertEquals(service[i],s.server)
        }
    }

    @Test fun highSpeedAndTrailingBackEdgeAtThreeFrameRates() {
        for (hz in listOf(30,60,90)) {
            for (rim in listOf(false,true)) {
                val origin = V(.0,1.18,.9)
                val b = Ball(origin)
                var contact = 0
                b.onImpact = { h,_ -> if (h==Hit.NEAR) contact++ }
                val rotation = Q.angle(UP,if (rim) PI else .0)
                fun position(t: Double) = Pose(origin+V(if (rim) .096 else .0,.0,.214-t*13),rotation)
                repeat(hz/15) { j ->
                    b.step(1.0/hz,Swing(position(j.toDouble()/hz),position((j+1.0)/hz),1.0/hz))
                }
                assertEquals("hz=$hz rim=$rim",1,contact)
                if (rim) assertTrue(b.v.x<0) else assertTrue(b.v.z< -16)
            }
        }
    }

    @Test fun focusLossFreezesThrowAndFirstReacquiredPoseCannotSwipe() {
        for (hz in listOf(30,60,90)) {
            val step = 1.0/hz
            val g = Match(Mode.SHORT,Level.BEGINNER,Control.TRACKED,6)
            val grip = Grip()
            val raw = Pose(V(.12,1.0,1.78))
            grip.calibrate(raw)
            repeat(hz) { grip.sample(raw,.0,step,false,null) }
            assertTrue(grip.settled)
            g.toss()
            repeat(hz/3) { g.frame(step,grip.sample(raw,.0,step,false,null)!!) }
            g.hold(true)
            val position = g.ball.p
            val elapsed = g.time
            grip.clear()
            repeat(3*hz) { g.frame(step,parked) }
            assertEquals(position,g.ball.p)
            assertEquals(elapsed,g.time,1e-8)
            val new = Pose(V(.12,1.0,1.26))
            repeat(hz/3) { grip.sample(new,.0,step,false,null) }
            assertTrue(grip.settled)
            g.hold(false)
            g.frame(step,grip.sample(new,.0,step,false,null)!!)
            assertEquals(Phase.TOSS,g.phase)
            assertEquals(position.z,g.ball.p.z,.0001)
            repeat(hz) { g.frame(step,parked) }
            assertEquals(1,g.trials)
            assertEquals(1,g.score.cpu)
        }
    }

    @Test fun rallyClippingNetRemainsInPlay() {
        val g = Match(Mode.SHORT,Level.BEGINNER,Control.PANEL,67)
        val hits = mutableListOf<Hit>()
        g.onSound = { h,_,_ -> hits += h }
        g.choose(0)
        repeat(400) { g.frame(STEP,parked) }
        assertEquals(CPU,g.lastHit)
        assertTrue(hits.contains(Hit.FAR))
        g.ball.reset(V(.0,.933,-.036),V(.0,-.25,4.0))
        repeat(360) {
            if (!g.received) g.frame(STEP,parked)
        }
        assertTrue(Hit.NET in hits)
        assertTrue(g.received)
        assertEquals(Phase.LIVE,g.phase)
        assertEquals(0,g.trials)
    }

    @Test fun onlyActualSwingCanServeInTrackedMode() {
        for (left in listOf(false,true)) {
            val grip = Grip()
            grip.select(left)
            val game = Match(Mode.SHORT,Level.CLUB,Control.TRACKED,67)
            val eye = Pose(V(-.3,1.67,.5),Q.angle(UP,.74))
            val origin = stageOrigin(eye,false)
            game.readyBall = V(.12*grip.sign,1.0,1.52)
            fun gripAt(t: Double): Pose {
                val n = V(.0,.97,-5.45).unit()
                val q = Q.facing(n)*Q.angle(BACK,.65*grip.sign)
                val center = V(game.readyBall.x,.985,1.52)-n*.027 + V(.0,-1.58,-2.96)*(t-.43056).coerceIn(-.1,.1)
                val raw = Pose(center-q.rotate(UP*.122),q*Q.angle(BACK,-.48*grip.sign))
                val unprojected = origin.local(origin.transform(raw))
                return requireNotNull(grip.sample(unprojected,.0,1.0/90,false,null))
            }
            repeat(20) { game.sync(gripAt(.0)) }
            game.choose(1)
            assertEquals(Phase.READY,game.phase)
            game.toss()
            repeat(90) { game.frame(1.0/90,gripAt((it+1.0)/90)) }
            assertEquals(1,game.streak)
            assertTrue(grip.settled)
        }
    }

    @Test fun writeRuntimePosesForAssetInspection() {
        val g = Match(Mode.SHORT,Level.BEGINNER,Control.PANEL,67)
        val samples = listOf(38,75,94,99,102,117,145,155)
        val lines = mutableListOf<String>()
        fun encode(a: Pose) = "${a.p.x} ${a.p.y} ${a.p.z} ${a.q.x} ${a.q.y} ${a.q.z} ${a.q.w}"
        g.choose(0)
        repeat(156) { frame ->
            if (g.lastHit==PLAYER && !g.armed) g.choose(0)
            g.frame(1.0/90,parked)
            if (frame+1 in samples) {
                val other = g.opponent.pose
                val opponent = Pose(other.p,other.q*Q.angle(UP,PI))
                val covered = paddleOccludes(V(.0,1.51,1.93),g.player,g.ball.p)
                if (frame+1==155) assertTrue(covered)
                if (frame+1==99) assertFalse(covered)
                lines += "${frame+1} ${encode(g.player)} ${encode(opponent)} ${encode(Pose(g.ball.p,g.ball.rotation))} ${if (covered) 1 else 0}"
            }
        }
        assertEquals(samples.size,lines.size)
        assertTrue(g.longest>=2)
        val report = File("build/reports/tide/replay.txt")
        requireNotNull(report.parentFile).mkdirs()
        report.writeText(lines.joinToString("\n"))
    }
}
