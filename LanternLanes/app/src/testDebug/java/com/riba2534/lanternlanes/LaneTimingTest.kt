package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.Phase
import org.junit.Assert.*
import org.junit.Test

class LaneTimingTest {
    private val reports=mutableListOf<String>()
    private val timing=LaneTiming { reports+=it }

    @Test fun phaseBoundaryReportsOriginalIntervalsAndSeparateRuntime() {
        timing.frame(1.417,.417,.03125,.001,Phase.ROLL)
        timing.frame(1.428,.011,.03125,.003,Phase.ROLL)
        timing.frame(1.441,.013,.03125,.002,Phase.ROLL)
        assertTrue(reports.isEmpty())
        timing.frame(1.45,.009,.02,.001,Phase.SWEEP)
        val line=reports.single()
        assertTrue(line.startsWith("phase=ROLL frames=3 "))
        assertTrue(line.contains("medianMs=13.0 p95Ms=417.0 p99Ms=417.0 maxGapMs=417.0"))
        assertTrue(line.contains("over13ms=1 runtimeDeltaSum=0.09375 updateMeanMs=2.0 submitted=unknown"))
        timing.frame(1.46,.01,.01,.001,Phase.READY)
        assertTrue(reports.last().startsWith("phase=SWEEP frames=1 "))
    }

    @Test fun interruptionDiscardsPartialWindow() {
        timing.frame(1.0,.05,.05,.005,Phase.ROLL)
        timing.reset()
        timing.frame(21.0,.01,.01,.003,Phase.READY)
        timing.frame(21.01,.01,.01,.003,Phase.ROLL)
        assertTrue(reports.single().startsWith("phase=READY frames=1 "))
        assertTrue(reports.single().contains("maxGapMs=10.0 over13ms=0"))
    }

    @Test fun fiveSecondsOrFullBufferEndsWindow() {
        repeat(40) { timing.frame((it+1)/8.0,.125,.01,.001,Phase.READY) }
        assertTrue(reports.single().startsWith("phase=READY frames=40 wallSec=5.0 "))
        repeat(2048) { timing.frame(5+(it+1)/1024.0,1.0/1024,.01,.001,Phase.READY) }
        assertTrue(reports.last().startsWith("phase=READY frames=2048 wallSec=2.0 "))
        assertEquals(2,reports.size)
    }
}
