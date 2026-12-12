package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class RehearsalTest {
    @Test fun assistanceFlagChangesRecordOnly() {
        for(gutter in listOf(false,true)) for(side in 0..1) {
            val live=Game()
            val demo=Game()
            for(i in 0..12) {
                val d=(12-i)/90.0*(7.1-3.1)/2.05
                val x=if(gutter) .35-d*.65 else .072-d*.072*.032/.095
                live.grip(side,Hand(x,.73,.60+d),i/90.0,i<12,i==0)
            }
            Rehearsal.bowl(demo,gutter,side)
            assertEquals(live.shot!!.copy(assist=true),demo.shot)
            repeat(720) {
                live.tick(1.0/90)
                demo.tick(1.0/90)
                assertEquals(live.lane.x,demo.lane.x,.0)
                assertEquals(live.lane.z,demo.lane.z,.0)
                assertEquals(live.lane.remaining,demo.lane.remaining)
                assertEquals(live.stage,demo.stage)
            }
            assertEquals(live.match.card.symbols(0),demo.match.card.symbols(0))
            assertTrue(demo.match.card.assisted && !live.match.card.assisted)
        }
    }

    @Test fun actualDebugFreezeFrames() {
        val g=Game()
        for (stop in Rehearsal.Stop.entries) {
            Rehearsal.freeze(g,stop)
            assertTrue(g.paused && g.shot!!.assist)
            val time=g.lane.elapsed
            g.tick(1.0)
            assertEquals(time,g.lane.elapsed,0.0)
            val valid=when(stop) {
                Rehearsal.Stop.RELEASE -> g.lane.y>.5
                Rehearsal.Stop.ROLL -> g.lane.ballContacts==0
                Rehearsal.Stop.FIRST -> g.lane.ballContacts>0 && g.lane.pinContacts==0
                Rehearsal.Stop.CHAIN -> g.lane.pinContacts>=3
                Rehearsal.Stop.PIT -> g.lane.z< -20.23
                Rehearsal.Stop.SWEEP -> g.stage==Phase.SWEEP && g.timer<.50
                Rehearsal.Stop.RETURN -> g.stage==Phase.SWEEP && g.timer>=1.05
                Rehearsal.Stop.GUTTER -> g.lane.gutter && g.lane.ballContacts==0
            }
            assertTrue(stop.title,valid)
            println("${stop.title} ${g.lane.elapsed} 秒，球瓶 ${g.lane.ballContacts}，瓶间 ${g.lane.pinContacts}")
        }
    }

    @Test fun actualDebugBowlReplaysAndRestarts() {
        val g=Game()
        repeat(12) {
            Rehearsal.bowl(g,side=g.match.frame%2)
            repeat(650) { g.tick(1.0/90) }
        }
        assertTrue(g.match.over && g.match.card.assisted)
        assertEquals(300,g.match.points)
        g.restart()
        assertTrue(g.match.frame==1 && !g.match.card.assisted && g.match.points==0)
        Rehearsal.finish(g)
        assertTrue(g.stage==Phase.DONE && g.match.card.assisted && g.match.points==300)
    }

    @Test fun rawTimingPreservesLongIntervalAndOrder() {
        val capture=Capture()
        val g=Game()
        var t=42.0
        var frame=0
        while(true) {
            val dt=if(frame==144) .417 else 1.0/90
            if (t>=47 && g.stage==Phase.READY) Rehearsal.bowl(g)
            val phase=g.stage
            g.tick(dt)
            t+=dt
            frame++
            if(capture.frame(t,dt,.011,.001,phase)) break
        }
        val lines=mutableListOf<String>()
        capture.export { lines+=it }
        assertTrue(lines.all { it.length<3500 })
        val samples=lines.filter { it.startsWith("offset=") }.flatMap { it.split(" ").drop(1) }
        assertEquals(frame,samples.size)
        assertEquals("417000000",samples[144].split(",")[2])
        assertTrue(capture.wall>=30_000_000_000L)
        val log=File("build/reports/lanes-test/timing.log")
        log.parentFile?.mkdirs()
        log.writeText(lines.joinToString("\n") { "LanternSamples: $it" })
        println("离线模拟原始计时格式 ${samples.size} 帧，保留 417 ms 长间隔")
    }
}
