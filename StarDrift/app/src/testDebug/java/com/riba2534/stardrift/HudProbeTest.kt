package com.riba2534.stardrift

import androidx.compose.runtime.snapshots.Snapshot
import com.riba2534.stardrift.game.Mode
import com.riba2534.stardrift.game.Phase
import org.junit.Assert.*
import org.junit.Test

class HudProbeTest {
    @Test fun markersStayAlignedAndDoNotCarryBetweenUpdates() {
        repeat(128) { index ->
            HudProbe.begin()
            for (bit in listOf(1, 2, 4, 8, 16)) {
                if (index and bit != 0) repeat(2) { HudProbe.hit(bit) }
            }
            HudProbe.record(index)
        }
        val line = StringBuilder()
        HudProbe.appendTo(line, 128)
        assertEquals(" layout=rows marks=" + "0123456789ABCDEFGHIJKLMNOPQRSTUV".repeat(4), line.toString())
    }

    @Test fun previousSnapshotStaysConsistentAndFrozenTextLeavesTheRaceLive() {
        val h = HudState()
        h.mode = Mode.DEMO
        h.phase = Phase.RACING
        h.speedKmh = 80
        h.raceTime = 3.21f
        h.chargeLevel = 1
        val frozen = HudProbe.freeze(h)
        val previous = Snapshot.takeSnapshot()
        try {
            Snapshot.withMutableSnapshot {
                h.speedKmh = 104
                h.raceTime = 3.31f
                h.chargeLevel = 2
            }
            previous.enter {
                assertEquals(80, h.speedKmh)
                assertEquals(1, h.chargeLevel)
                assertEquals(3.21f, h.raceTime, 0f)
            }
        } finally {
            previous.dispose()
        }
        assertEquals(104, h.speedKmh)
        assertEquals(2, h.chargeLevel)
        assertEquals(3.31f, h.raceTime, 0f)
        assertEquals(80, frozen.speedKmh)
        assertEquals(1, frozen.chargeLevel)
        assertEquals(3.21f, frozen.raceTime, 0f)
    }
}
