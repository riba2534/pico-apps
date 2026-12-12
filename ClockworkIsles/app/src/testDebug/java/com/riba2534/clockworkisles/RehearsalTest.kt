package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

class RehearsalTest {
    @Test fun posesReplayThroughTriggerEdgesAndCompleteEveryModel() {
        for (hz in listOf(30,72,90,120)) for (level in titles.indices) {
            val game = Assembly(Ledger(BenchTest.designs).apply { this.level=level })
            val replay = Rehearsal(game)
            repeat(15*hz) { replay.update(1f/hz) }
            assertTrue("hz=$hz level=$level history=${game.page.past}",game.solved)
        }
    }

    @Test fun halfShotHoldsAtFourAndDoesNotComplete() {
        val game = Assembly(Ledger(BenchTest.designs).apply { level=1 })
        val replay = Rehearsal(game,4)
        repeat(1200) { replay.update(1f/90) }
        assertEquals(4,game.page.past.size)
        assertFalse(game.solved)
    }
}
