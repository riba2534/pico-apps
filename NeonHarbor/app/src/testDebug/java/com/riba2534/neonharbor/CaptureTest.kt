package com.riba2534.neonharbor

import org.junit.Assert.*
import org.junit.Test

class CaptureTest {
    @Test fun liveReplayRequiresExpectedEntranceAndUsesBothStairs() {
        val w = Walk(Harbor.parse(java.io.File("src/main/assets/walls.txt").readText()))
        assertFalse(circuit(w, "under"))
        for (position in listOf(-13.1f, -9f, -6f, -3.55f)) {
            w.porterZ = position
            assertTrue(w.place(stops[5]))
            assertFalse(circuit(w, "descend"))
            for (action in listOf("under","climb","cross","descend")) {
                assertTrue(action, circuit(w, action))
                assertEquals(action == "climb" || action == "cross", w.upper)
            }
            assertEquals(3.86f, w.z, .001f)
        }
    }

    @Test fun capturePreservesOrderStallsAndExactDuration() {
        val log = mutableListOf<String>()
        val window = Capture { log.add(it) }
        var now = 10L
        assertTrue(window.tick(now))
        val times = mutableListOf<Long>()
        do {
            assertTrue(log.isEmpty())
            val gap = if (times.size == 17) 247_600_000L else 11_000_000L
            times.add(gap)
            now += gap
        } while (window.tick(now))
        assertTrue(now - 10 in 30_000_000_000L..30_010_999_999L)
        assertEquals(times, log.dropLast(1).flatMap { it.substringAfter("data=").split(",").map(String::toLong) })
        assertTrue(log.last().contains("maxNs=247600000 overBudget=1"))
    }

    @Test fun invalidStampDoesNotYieldPartialNumbers() {
        val log = mutableListOf<String>()
        val w = Capture { log.add(it) }
        assertTrue(w.tick(5L))
        assertTrue(w.tick(19L))
        assertFalse(w.tick(0))
        assertEquals(listOf("window aborted startNs=5 n=1"), log)
    }
}
