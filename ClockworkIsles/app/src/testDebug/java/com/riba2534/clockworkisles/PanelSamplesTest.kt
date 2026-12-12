package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

class PanelSamplesTest {
    @Test fun atlasRequiresExplicitChoiceAndExitRestoresNative() {
        assertTrue(PREPARE_INK)
        val state = InkState()
        assertEquals("native",state.current())
        for (mode in listOf("atlas","lines")) {
            assertTrue(state.choose(mode))
            assertTrue(state.enabled)
            assertTrue(state.choose(DEFAULT_LABELS))
            assertEquals("native",state.current())
        }
    }

    @Test fun invalidSelectionsCannotSwitchDisplayAndFallbackIsReported() {
        val ink = InkState()
        assertTrue(ink.choose("native"))
        assertFalse(ink.choose("other"))
        assertEquals("native",ink.current())
        assertTrue(ink.choose("lines"))
        assertEquals("fallback",ink.current())
        ink.available = true
        assertEquals("unmounted",ink.current())
        ink.mount=InkMount(ink.withAction).apply { visible=true }
        assertEquals("lines",ink.current())
        assertTrue(ink.choose("atlas"))
        ink.mount=InkMount(ink.withAction).apply { visible=true }
        assertEquals("atlas",ink.current())
    }
    @Test fun diagnosticFlagsSeparateTitleNoteActionSceneAndDrawCount() {
        val g = Assembly(Ledger(BenchTest.designs))
        val packets = mutableListOf<String>()
        val stats = PanelSamples { packets.add(it) }
        var h = Hud.snapshot(g)
        val now = System.nanoTime()-1000000L
        repeat(16) { i ->
            if (i==1) h=h.copy(note=Fit.FULL.feedback)
            if (i==3) h=h.copy(title="下一件")
            if (i==4) h=h.copy(complete=true)
            if (i==5) g.center()
            stats.observe("play",now+i,g,h,i/2,i==1,"atlas")
        }
        val rows=packets.single().split(" ").drop(1).map { it.split("/") }
        assertEquals(16,rows.size)
        assertEquals(listOf(15,18,0,1,4,8),rows.take(6).map { it[1].toInt() })
        assertEquals("1",rows[2][2])
        assertEquals((now+15).toString(),rows.last()[0])
        assertEquals("atlas",rows.last()[4])
    }
}
