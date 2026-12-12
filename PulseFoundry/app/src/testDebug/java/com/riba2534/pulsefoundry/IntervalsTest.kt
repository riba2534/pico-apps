package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test

class IntervalsTest {
    @Test fun intervalsAreNotClampedToFrameBudget() {
        val log=Intervals({ true })
        log.add(1L,.01f)
        val line=log.add(7_100_000_001L,7.1f)!!
        assertTrue(line.contains("maxNs=7100000000"))
        assertTrue(line.contains("submitted=unknown"))
    }

    @Test fun intervalsExcludeCountInPauseAndCaptureRawPairs() {
        val raw=ArrayList<String>()
        var enabled=false
        val stats=Intervals({enabled}) { phase,base,gaps,runtime,n ->
            raw.add("$phase $base "+(0 until n).joinToString { "${gaps[it]}/${runtime[it]}" })
        }
        stats.add(100L,.01f,"HOME")
        enabled=true
        stats.add(1000000000L,.01f,"COUNTIN")
        stats.add(1010000000L,.01f,"COUNTIN")
        stats.add(1020000000L,.02f,"REPLAY")
        stats.add(1031000000L,.011f,"REPLAY")
        stats.add(1362000000L,.1f,"REPLAY")
        val line=stats.boundary()!!
        assertTrue(line.contains("over13ms=1 n=2"))
        assertTrue(line.contains("p50Ns=11000000 p95Ns=331000000 p99Ns=331000000"))
        stats.add(7362000000L,.02f,"REPLAY")
        stats.add(7376000000L,.014f,"REPLAY")
        stats.add(7386000000L,.01f,"FINISHED")
        assertEquals(listOf("COUNTIN 1000000000 10000000/0.01",
            "REPLAY 1020000000 11000000/0.011, 331000000/0.1",
            "REPLAY 7362000000 14000000/0.014"),raw)
        println("synthetic intervals=$raw")
    }

    @Test fun closedUntilEnabledAndNoSamplesLeakAcrossWindows() {
        var enabled=false
        val frames=mutableListOf<List<Long>>()
        val stats=Intervals({enabled}) { _,_,samples,_,n -> frames+=samples.take(n) }
        repeat(1200) { assertNull(stats.add(it*20_000_000L,.02f,"HOME")) }
        assertTrue(frames.isEmpty())
        enabled=true
        stats.add(25_000_000_000L,.01f,"HOME")
        stats.add(25_010_000_000L,.01f,"HOME")
        enabled=false
        stats.add(45_010_000_000L,20f,"HOME")
        assertNull(stats.boundary())
        assertEquals(listOf(listOf(10_000_000L)),frames)
    }
}
