package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

class UpdateStatsTest {
    @Test fun onlyValidIntervalsCountAndLongStallsRemainUncapped() {
        val stats = UpdateStats()
        assertNull(stats.sample(0L,4f))
        assertNull(stats.sample(800000000L,.25f))
        repeat(254) { assertNull(stats.sample(10000000L,0f)) }
        assertNull(stats.sample(-1L,.25f))
        val hz = (256e9/3350000000L).toFloat()
        assertEquals("updates=256 wallHz=$hz sdkDeltaSumSec=0.5 p50ms=10.0 p95ms=10.0 maxMs=800.0",
            stats.sample(10000000L,.25f))
        repeat(255) { assertNull(stats.sample(12500000L,.015625f)) }
        assertEquals("updates=256 wallHz=80.0 sdkDeltaSumSec=4.0 p50ms=12.5 p95ms=12.5 maxMs=12.5",
            stats.sample(12500000L,.015625f))
    }
}
