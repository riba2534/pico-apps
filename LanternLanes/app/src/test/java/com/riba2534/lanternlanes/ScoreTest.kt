package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import org.junit.Assert.*
import org.junit.Test

class ScoreTest {
    private fun Sheet.play(vararg rolls: Int) { rolls.forEach { record(it,false) } }

    @Test fun perfect() {
        val s=Sheet()
        repeat(12) { s.play(10) }
        assertEquals((1..10).map { it*30 },s.cumulative())
        assertEquals("XXX",s.symbols(9))
        assertTrue(s.done)
    }

    @Test fun noMarks() {
        val s=Sheet()
        repeat(10) { s.play(9,0) }
        assertEquals(90,s.score)
        assertTrue(s.done)
        assertThrows(IllegalArgumentException::class.java) { s.play(1) }
    }

    @Test fun spares() {
        val s=Sheet()
        repeat(10) { s.play(5,5) }
        assertEquals(135,s.score)
        assertFalse(s.done)
        s.play(5)
        assertEquals(150,s.score)
        assertEquals("5/5",s.symbols(9))
    }

    @Test fun unresolvedStrikesShowPending() {
        val s=Sheet()
        s.play(10,10)
        assertNull(s.cumulative().first())
        s.play(7)
        assertEquals(27,s.score)
        s.play(3,4)
        assertEquals(61,s.score)
    }

    @Test fun tenthStrikeAndSpare() {
        val s=Sheet()
        repeat(9) { s.play(0,0) }
        s.play(10,7)
        assertFalse(s.fresh)
        assertThrows(IllegalArgumentException::class.java) { s.play(4) }
        s.play(3)
        assertEquals(20,s.score)
        assertEquals("X7/",s.symbols(9))
    }

    @Test fun tenthSpareResetsPinsForBonus() {
        val s=Sheet()
        repeat(9) { s.play(9,0) }
        s.play(0,10)
        assertTrue(s.fresh)
        s.play(10)
        assertEquals("–/X",s.symbols(9))
        assertEquals(101,s.score)
    }

    @Test fun completeMixedGame() {
        val s=Sheet()
        s.play(10,7,3,9,0,10,0,8,8,2,0,6,10,10,10,8,1)
        assertEquals(listOf(20,39,48,66,74,84,90,120,148,167),s.cumulative())
    }

    @Test fun lastFrameBonusStaysWithPlayer() {
        val m=Match(Mode.DUO)
        repeat(18) { m.settle(0,false,false) }
        m.settle(0,false,false)
        m.settle(0,false,false)
        assertEquals(0,m.player)
        m.settle(0,false,false)
        assertEquals(1,m.player)
        repeat(3) { m.settle(0,true,false) }
        assertTrue(m.over)
        assertEquals(listOf(300,300),m.cards.map { it.score })
        assertEquals(listOf(false,true),m.cards.map { it.assisted })
    }

    @Test fun zeroThenTenIsSpare() {
        val m=Match(Mode.DUO)
        m.settle(FULL,false,true)
        assertEquals(0,m.player)
        m.settle(0,false,false)
        assertEquals("补中",m.verdict)
        assertEquals(1,m.player)
    }

    @Test fun scoresDoNotMix() {
        val m=Match(Mode.SOLO)
        m.settle(0,true,false)
        m.settle(0,false,false)
        assertTrue(m.card.assisted)
        assertFalse(Match(Mode.SOLO).card.assisted)
    }
}
