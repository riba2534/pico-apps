package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

class ShowcaseTest {
    @Test fun completeCaptureRouteWithFailedReleaseRetryPauseUndoRestoreAndDisplay() {
        for (rate in listOf(24,60,72,90,120)) {
            val messages = mutableListOf<String>()
            val showcase = Showcase(BenchTest.designs) { messages.add(it) }
            for (mode in listOf("desk","wrong","retry","pause","half","turn","undo","restore",
                    "finish","restart","bloom","coast")) {
                showcase.start(mode)
                val before = messages.size
                repeat(rate*15) { frame ->
                    if (before==messages.size) showcase.advance(if (frame%113==107) .26f else 1f/rate)
                }
                assertEquals("$mode at $rate, history ${showcase.game.page.past} ${showcase.game.status}",
                    before+1,messages.size)
                assertTrue(messages.last().startsWith("mode=$mode ready"))
                assertEquals("",showcase.phase)
                if (mode=="wrong") assertEquals(0,showcase.game.page.record)
                if (mode=="finish") assertTrue(showcase.game.page.displayed)
                if (mode=="restart") assertEquals(1,showcase.game.page.record)
            }
        }
    }

    @Test fun timingHoldsSameViewAcrossIdleInteractionAndSolved() {
        val messages = mutableListOf<String>()
        val show = Showcase(BenchTest.designs) { messages.add(it) }
        val view = show.view
        for (mode in listOf("idle","play","solved")) {
            show.start(mode)
            assertEquals(view,show.view)
            var held = false
            repeat(1400) {
                show.advance(1f/90)
                held = held || show.game.held>=0
            }
            assertEquals(mode,show.phase)
            assertTrue(messages.last().startsWith("mode=$mode ready"))
            if (mode=="play") assertTrue(held)
        }
        assertTrue(show.game.solved)
    }

    @Test fun rawNanosecondsRemainContiguousAcrossPacketBoundariesWithoutClamping() {
        val packets = mutableListOf<String>()
        val sink = Trace { packets.add(it) }
        var now = 1000000000L
        sink.sample("idle",now,.01f)
        repeat(37) { i ->
            now+=if (i==17) 800000000L else 11111111L
            sink.sample("idle",now,if (i==17) .23f else .01f)
        }
        sink.sample("",now+13000000000L,.1f)
        assertEquals(3,packets.size)
        assertTrue(packets[0].startsWith("phase=idle seq=0 startNs=1000000000 "))
        assertTrue(packets[1].startsWith("phase=idle seq=16 "))
        assertTrue(packets[1].contains("800000000/0.23"))
        assertTrue(packets[2].startsWith("phase=idle seq=32 "))
        assertEquals(37,packets.sumOf { it.count { c -> c=='/' } })
    }
}
