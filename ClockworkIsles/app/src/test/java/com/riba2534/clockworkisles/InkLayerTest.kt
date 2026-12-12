package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

class InkLayerTest {
    private val atlas = GlyphBook(BenchTest.designs)
    private val box = InkBox(0f,0f,.85f,.036f)
    private val mesh = InkMesh(atlas)

    private fun mount(action: Boolean) = InkMount(action).also { slot ->
        repeat(if (action) 3 else 2) { slot.measure(it,box) }
    }

    @Test fun measuredSlotsCannotHideNativeTextByDefault() {
        val state = InkState()
        assertFalse(state.enabled)
        state.available=true
        state.mount=mount(state.withAction)
        assertNull(state.forFrame(Hud()))
    }

    @Test fun measuredHomeNeverDrawsOverOtherLayers() {
        for (action in listOf(false,true)) {
            val state = InkState().apply {
                available=true
                enabled=true
                withAction=action
                mount=mount(action)
            }
            val game = Assembly(Ledger(BenchTest.designs))
            repeat(2) { game.page.commit(game.next) }
            val home = Hud.snapshot(game)
            assertSame(state.mount,state.forFrame(home))
            game.explode()
            val split = Hud.snapshot(game)
            assertTrue(split.note.contains("可以转台"))
            assertNull(state.forFrame(split))
            // A late layout callback must not reactivate a non-home frame.
            state.mount=mount(action)
            assertNull(state.forFrame(split))
            game.explode()
            assertSame(state.mount,state.forFrame(Hud.snapshot(game)))
            game.pause(true)
            assertNull(state.forFrame(Hud.snapshot(game)))
            game.pause(false)
            while (!game.page.done) game.page.commit(game.next)
            game.display()
            game.restart()
            game.review()
            assertNull(state.forFrame(Hud.snapshot(game)))
            game.review()
            assertSame(state.mount,state.forFrame(Hud.snapshot(game)))
            state.withAction=!action
            assertNull(state.forFrame(home))
            state.mount=mount(!action)
            state.enabled=false
            assertNull(state.forFrame(home))
            state.enabled=true
            state.available=false
            assertNull(state.forFrame(home))
        }
    }

    @Test fun coverActualHintsSplitInspectionPauseAndHelperStrings() {
        fun verify(hud: Hud) {
            for (action in listOf(null,box)) {
                val layout = InkLayout(box,box,action)
                mesh.update(hud,layout)
                mesh.update(hud.copy(note=hud.helper),layout)
                hud.assistNote?.let { mesh.update(hud.copy(note=it),layout) }
                mesh.update(hud.copy(title="演示 · "+hud.title.substringBefore(" · 手柄")),layout)
            }
        }
        verify(Hud())
        for (level in titles.indices) {
            val g = Assembly(Ledger(BenchTest.designs).apply { this.level=level })
            fun read() = verify(Hud.snapshot(g))
            read()
            g.explode()
            read()
            g.pause(true)
            read()
            g.pause(false)
            for (part in g.pieces) {
                g.select()
                repeat(8) {
                    read()
                    g.turnPiece()
                }
                g.cancel()
                g.suggest()
                read()
                g.suggest()
                g.page.commit(g.next,true)
                g.center()
                read()
                if (g.page.past.size>=2) {
                    g.explode()
                    assertTrue(g.split)
                    read()
                    g.explode()
                    read()
                }
            }
            g.display()
            read()
            g.restart()
            read()
            g.review()
            read()
            g.explode()
            read()
            g.review()
            read()
        }
        assertTrue(atlas.index('以',false)>=0)
        assertTrue(atlas.height<=2048)
    }

    @Test fun repeatedModeChangesNeverAdoptAStaleButtonBox() {
        val state = InkState().apply { available=true }
        val frame = Hud(titles[1],Fit.FAR.feedback)
        for (enabled in listOf(true,false,true)) for (action in listOf(true,false,true)) {
            state.enabled=enabled
            state.withAction=action
            state.mount=mount(!action)
            assertNull(state.forFrame(frame))
            state.mount=mount(action)
            assertEquals(enabled,state.forFrame(frame)!=null)
            assertNull(state.forFrame(frame.copy(stopped=true)))
            assertNull(state.forFrame(frame.copy(inspecting=true)))
            assertNull(state.forFrame(frame.copy(split=true)))
        }
    }
}
