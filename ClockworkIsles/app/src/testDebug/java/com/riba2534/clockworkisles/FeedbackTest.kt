package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

class FeedbackTest {
    @Test fun fitMessagesAdvanceWithoutRevisitingFixedGeometry() {
        for (hz in listOf(24,60,72,90,120)) {
            val show = Showcase(BenchTest.designs) {}
            show.start("play")
            val game = show.game
            var messages = 0
            var wins = 0
            val panel = FolioState()
            val demo = FolioState()
            var previous = Hud.snapshot(game)
            panel.sync(game,false)
            demo.sync(game,true)
            repeat(hz*15) {
                val mark = game.mark
                val scene = game.sceneMark
                val transform = game.transformRevision
                val held = game.held
                val tray = game.onTray.copyOf()
                val mask = game.page.mask
                val verdict = game.verdict
                show.advance(1f/hz)
                val next = Hud.snapshot(game)
                assertEquals(mark!=game.mark,panel.sync(game,false))
                assertEquals(next,panel.frame)
                demo.sync(game,true)
                assertEquals(next.copy(title="演示 · "+next.title.substringBefore(" · 手柄")),demo.frame)
                if (next!=previous) assertNotEquals(mark,game.mark)
                if (held>=0 && game.held==held && verdict!=game.verdict) {
                    assertEquals(game.verdict!!.feedback,next.note)
                    assertEquals(scene,game.sceneMark)
                    assertEquals(transform,game.transformRevision)
                    assertArrayEquals(tray,game.onTray)
                    assertEquals(mask,game.page.mask)
                    assertNotEquals(mark,game.mark)
                    messages++
                }
                if (mask!=game.page.mask || !tray.contentEquals(game.onTray) || previous.complete!=next.complete)
                    assertNotEquals(scene,game.sceneMark)
                if (next.complete && !previous.complete) wins++
                previous = next
            }
            assertTrue(messages>=10)
            assertTrue(wins>=3)
        }
    }
}
