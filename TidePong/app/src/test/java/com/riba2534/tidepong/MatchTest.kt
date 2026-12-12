package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class MatchTest {
    private val off = Pose(V(1.23,1.18,1.41))

    @Test fun serviceChangesEveryTwoAndEveryOneAtDeuce() {
        for (target in listOf(5,11)) {
            val s = Score(target)
            repeat(target-1) { round ->
                val server = if (round%2==0) PLAYER else CPU
                assertEquals(server,s.server)
                s.award(PLAYER)
                assertEquals(server,s.server)
                s.award(CPU)
            }
            assertTrue(s.deuce)
            repeat(3) {
                assertEquals(PLAYER,s.server)
                s.award(PLAYER)
                assertFalse(s.over)
                assertEquals(CPU,s.server)
                s.award(CPU)
            }
            s.award(CPU)
            s.award(CPU)
            assertTrue(s.over)
            val before = s.player
            s.award(PLAYER)
            assertEquals(before,s.player)
        }
    }

    private fun runGame(hz: Int, mode: Mode, seed: Long, low: Boolean = false): String {
        val g = Match(mode,Level.BEGINNER,Control.PANEL,seed)
        val history = StringBuilder()
        var final = 0
        var last = 0
        var serves = 0
        g.onFinish = { final++ }
        for (frame in 0..hz*180) {
            when {
                g.phase==Phase.READY && g.serveSide==PLAYER -> {
                    serves++
                    g.choose(if (mode==Mode.TARGET) if (g.target.x>0) 1 else -1 else 0)
                }
                g.phase==Phase.READY && g.serveSide==CPU && (last%3!=1) -> g.choose(0)
                g.phase==Phase.LIVE && g.lastHit==PLAYER && (last%3!=1) -> g.choose(0)
            }
            g.frame(if (low && frame%21==0) .16 else 1.0/hz,off)
            assertTrue(g.ball.v.finite() && g.ball.p.finite())
            if (g.trials>last) {
                last = g.trials
                history.append("${g.score.player}-${g.score.cpu}@${g.serveSide} ")
            }
            if (g.phase==Phase.FINISHED) break
        }
        assertTrue("unfinished: $history",g.phase==Phase.FINISHED)
        assertEquals(1,final)
        assertTrue(serves>0)
        if (mode.goal>0) {
            assertTrue(g.score.player>0 && g.score.cpu>0)
            assertTrue(g.longest>=2)
        } else {
            assertEquals(10,g.trials)
            assertTrue(g.marks>0)
        }
        return "$history longest=${g.longest} target=${g.marks}"
    }

    @Test fun e2eWholeGameSameScoreAtSevenRatesAndStalls() {
        for (mode in listOf(Mode.SHORT,Mode.STANDARD,Mode.TARGET)) {
            val baseline = runGame(90,mode,67)
            println("$mode 90Hz $baseline")
            for (hz in listOf(24,30,45,60,72,120)) {
                val score = runGame(hz,mode,67)
                assertEquals("hz=$hz",baseline,score)
            }
            assertEquals(baseline,runGame(30,mode,67,true))
        }
    }

    @Test fun missedServeCostsExactlyOneAndNextServerChanges() {
        val g = Match(Mode.SHORT,Level.CLUB,Control.TRACKED,1)
        repeat(2) { i ->
            g.toss()
            repeat(40) { g.frame(.055,off) }
            assertEquals(i+1,g.score.cpu)
            assertEquals(Phase.READY,g.phase)
        }
        assertEquals(CPU,g.serveSide)
    }

    @Test fun twoRealSamplesPerStrokeAndBackhandDriveSameServeAtVariableRates() {
        val n = V(.0,.97,-5.45).unit()
        val contact = V(.12,.985,1.52)-n*.027
        for (hz in listOf(16,24,30,45,72,90,120)) for (reverse in listOf(true,false)) {
            val g = Match(Mode.SHORT,Level.CLUB,Control.TRACKED,47)
            val hits = mutableListOf<Hit>()
            g.onSound = { h,_,_ -> hits.add(h) }
            val rot = Q.facing(n)*if (reverse) Q.angle(UP,Math.PI) else ID
            fun stroke(t: Double) = Pose(contact+V(.0,-1.58,-2.96)*(t-.43056).coerceIn(-.10,.10),rot)
            g.sync(stroke(.0))
            g.toss()
            repeat(hz) { g.frame(1.0/hz,stroke((it+1.0)/hz)) }
            assertEquals("hz=$hz reverse=$reverse $hits",
                listOf(Hit.NEAR,Hit.TABLE,Hit.TABLE),hits.take(3))
            assertEquals(1,g.streak)
        }
    }

    @Test fun aiDependsOnPositionAndReactionDelay() {
        val near = Ball(V(.0,.943,-.25),V(.0,-1.3,-3.3))
        val outside = Ball(V(.65,.943,-.25),V(.0,-1.3,-3.3))
        fun chase(b: Ball,l: Level): List<V> {
            val s = Striker(CPU)
            s.receive(b,.0,l,java.util.Random(1),.0,false)
            return List(160){ s.update((it+1)*STEP).p }
        }
        val easy = chase(near,Level.BEGINNER)
        val hard = chase(near,Level.EXPERT)
        assertEquals(easy.first(),easy[60])
        assertNotEquals(hard.first(),hard[60])
        assertTrue(easy.distinct().size>10)
        assertEquals(1,chase(outside,Level.BEGINNER).distinct().size)
        assertTrue(chase(outside,Level.EXPERT).distinct().size>5)
    }

    @Test fun opponentErrorsDependOnSeedAndLevel() {
        fun result(seed: Long,l: Level): List<V> {
            val g = Match(Mode.SHORT,l,Control.PANEL,seed)
            val shots = mutableListOf<V>()
            g.onSound = { h,_,_ -> if (h==Hit.FAR) shots += g.ball.v }
            repeat(4000) {
                if (g.phase==Phase.READY || g.lastHit==PLAYER) g.choose(0)
                g.frame(.01,off)
            }
            return shots
        }
        val a = result(3,Level.CLUB)
        assertTrue(a.size>2)
        assertEquals(a,result(3,Level.CLUB))
        assertNotEquals(a,result(4,Level.CLUB))
        assertNotEquals(a,result(3,Level.EXPERT))
    }

    @Test fun panelDoesNotAutomaticallyPlayUnrequestedReturn() {
        val g = Match(Mode.SHORT,Level.BEGINNER,Control.PANEL,67,CPU)
        var ours = 0
        g.onSound = { h,_,_ -> if (h==Hit.NEAR) ours++ }
        repeat(32) { g.frame(.1,off) }
        assertEquals(0,ours)
        assertEquals(1,g.score.cpu)
    }

    @Test fun netServeClearingBothHalvesIsReplayedWithoutChangingScore() {
        val g = Match(Mode.SHORT,Level.BEGINNER,Control.PANEL,4)
        g.choose(0)
        repeat(215) { g.frame(STEP,off) }
        assertFalse(g.needHome)
        g.ball.reset(V(.0,.933,.036),V(.0,-.25,-4.0))
        repeat(250) { g.frame(STEP,off) }
        assertEquals("擦网重发",g.message)
        assertEquals(0,g.trials)
        assertEquals(PLAYER,g.serveSide)
    }

    @Test fun doubleHitIsFaultAndNextBallDoesNotCarryContactState() {
        val g = Match(Mode.SHORT,Level.CLUB,Control.PANEL,45)
        g.choose(0)
        repeat(171) { g.frame(STEP,off) }
        val pose = g.player
        val n = pose.q.normal()
        g.ball.reset(pose.p-n*.04,n*7.0)
        repeat(6) { g.frame(STEP,off) }
        assertTrue(g.message.contains("连击"))
        assertEquals(1,g.score.cpu)
        repeat(25) { g.frame(.06,off) }
        assertEquals(0,g.lastHit)
        assertEquals(Phase.READY,g.phase)
    }

    @Test fun rallyHasNoScoreCeilingAndNoInvisibleReset() {
        val g = Match(Mode.RALLY,Level.CLUB,Control.PANEL,5)
        repeat(2400) {
            if (g.phase==Phase.READY || g.lastHit==PLAYER) g.choose(0)
            g.frame(1.0/90,off)
        }
        assertTrue(g.longest>20)
        assertFalse(g.score.over)
        assertEquals(0,g.score.cpu+g.score.player)
    }

    @Test fun largeGapsAreExplicitAndInputResetDoesNotSweepFromOldPose() {
        val g = Match(Mode.SHORT,Level.CLUB,Control.TRACKED,8)
        g.toss()
        assertThrows(IllegalArgumentException::class.java) { g.frame(.51,off) }
        g.sync(Pose(V(.12,1.0,1.83)))
        g.sync(null)
        g.frame(.012,Pose(V(.12,1.0,1.25)))
        assertEquals(Phase.TOSS,g.phase)
        assertTrue(abs(g.ball.v.z)<.001)
    }
}
