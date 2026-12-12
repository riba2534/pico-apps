package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test

class StrokeTest {
    private fun clear(bat: Pose, side: Int) {
        val end = bat.p-bat.q.rotate(UP)*.182
        assertTrue(bat.p.y-.080>HEIGHT)
        assertTrue(end.y-.022>HEIGHT)
        assertTrue(bat.p.z*side-.080>.0245)
        assertTrue(end.z*side-.022>.0245)
    }

    @Test fun automaticStrokesClearTheTableAndNetAtPhysicsRate() {
        for (level in Level.entries) for (mode in Mode.entries) {
            val g = Match(mode,level,Control.PANEL,67)
            for (i in 1..360*35) {
                if (g.phase==Phase.READY || (g.phase==Phase.LIVE && g.lastHit==PLAYER && !g.armed))
                    g.choose(0)
                g.frame(STEP,Pose(ZERO))
                clear(g.player,PLAYER)
                clear(g.opponent.pose,CPU)
                if (g.phase==Phase.FINISHED) break
            }
            assertTrue(g.longest>0)
        }
    }

    @Test fun trackedInputIsNeverRepositionedByTheAutomaticStrokeLimit() {
        val g = Match(Mode.SHORT,Level.BEGINNER,Control.TRACKED)
        val hand = Pose(V(.31,.697,.012),Q.angle(RIGHT,.58))
        g.sync(hand)
        g.frame(1.0/60,hand)
        assertEquals(hand,g.player)
    }

    @Test fun briefClearanceDoesNotFlashTheBladeOpaque() {
        val thin = bladeOpacity(1f,true,.011)
        assertTrue(thin in .2f.. .35f)
        val opening = bladeOpacity(thin,false,.011)
        assertTrue(opening>thin && opening<.5f)
        assertEquals(thin,bladeOpacity(opening,true,.011))
        assertEquals(1f,bladeOpacity(thin,false,.1))
    }
}
