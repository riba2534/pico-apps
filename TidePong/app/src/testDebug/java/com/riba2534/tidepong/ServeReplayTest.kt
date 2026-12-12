package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test

class ServeReplayTest {
    @Test fun tenServesStayTrackedThroughEveryReturnToReady() {
        for (hz in listOf(30,60,72,90,120)) {
            val grip = Grip().apply { select(false) }
            val game = Match(Mode.TARGET,Level.BEGINNER,Control.TRACKED,67)
            val dt = 1.0/hz
            var start = .0
            var serves = 0
            for (frame in 0..hz*30) {
                if (game.phase==Phase.FINISHED) break
                val raw = Variant.serveGrip(game,start,dt)
                val face = grip.sample(raw,.0,dt,false,null)
                if (serves==0 && !grip.settled) continue
                assertTrue("hz=$hz frame=$frame serve=$serves",grip.settled && face!=null)
                if (game.phase==Phase.READY) {
                    if (serves==0) game.sync(face)
                    start = game.time
                    game.toss()
                    serves++
                }
                game.frame(dt,requireNotNull(face))
                val bat = game.player
                val butt = bat.p-bat.q.rotate(UP)*.182
                assertTrue(bat.p.y-.080>HEIGHT)
                assertTrue(butt.z-.022>END || butt.y-.022>HEIGHT)
                if (game.phase==Phase.TOSS && game.time-start<.25) {
                    assertFalse(paddleOccludes(Framing.SERVE.eye,bat,game.ball.p))
                }
            }
            assertEquals(10,serves)
            assertEquals(10,game.trials)
            assertEquals(Phase.FINISHED,game.phase)
            assertTrue(game.longest>0)
        }
    }
}
