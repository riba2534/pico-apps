package com.riba2534.clockworkisles

import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.*
import org.junit.Test

class PrimaryCommandTest {
    private class Bench(val level: Int=1) {
        val slots = arrayOfNulls<String>(2)
        val ledger = Ledger(BenchTest.designs).also { it.level=level }
        val game = Assembly(ledger,{ slots[(ledger.generation%2).toInt()]=it })
        val hud = FolioState()
        val queue = ConcurrentLinkedQueue<(Assembly)->Unit>()
        init {
            while (!game.page.done) game.page.commit(game.next)
            game.center()
            draw()
        }
        fun draw() { hud.sync(game,false) }
        fun press(label: String) {
            val command = hud.primary!!
            assertEquals(label,command.label)
            queue.offer(command)
        }
        fun flush() {
            while (true) (queue.poll() ?: break).invoke(game)
            draw()
        }
        fun saved() = Ledger.restore(BenchTest.designs,*slots)
        fun previous(): Ledger {
            val damaged = slots.copyOf()
            damaged[(ledger.generation%2).toInt()]="corrupt"
            return Ledger.restore(BenchTest.designs,*damaged)
        }
    }

    @Test fun redoThenHintDoesNotWriteShelfOrChangeEitherHistory() {
        for (level in titles.indices) for (sequence in listOf("redo","hintRedo","redoHint")) {
            val b = Bench(level)
            b.game.undo()
            b.draw()
            if (sequence=="hintRedo") b.press("提示")
            b.queue.offer { it.redo() }
            if (sequence=="redoHint") b.press("提示")
            b.flush()
            assertTrue(b.game.solved)
            assertEquals(2L,b.ledger.generation)
            assertTrue(b.saved().page.done)
            assertFalse(b.saved().page.displayed)
            assertEquals(1,b.previous().page.future.size)
            assertFalse(b.previous().page.displayed)
            b.game.restart()
            assertFalse(b.saved().page.displayed)
            assertFalse(b.previous().page.displayed)
            assertEquals(1,b.saved().page.record)
        }
    }

    @Test fun explicitDisplayAfterRefreshIsDurableAndIdempotent() {
        val b = Bench()
        b.game.undo()
        b.draw()
        b.queue.offer { it.redo() }
        b.flush()
        repeat(2) { b.press("放上展架") }
        b.flush()
        assertFalse(b.hud.primary!!.enabled)
        b.press("已上架")
        b.flush()
        assertEquals(3L,b.ledger.generation)
        assertTrue(b.saved().page.displayed)
        assertFalse(b.previous().page.displayed)
        b.game.restart()
        assertTrue(b.saved().page.displayed)
        assertTrue(b.previous().page.displayed)
        assertTrue(b.saved().page.past.isEmpty())
    }

    @Test fun shelvedStatusSurvivesReloadButCannotActAfterUndoOrSwitch() {
        for (level in titles.indices) {
            val b = Bench(level)
            assertTrue(b.hud.primary!!.enabled)
            b.press("放上展架")
            b.flush()
            val g = Assembly(b.saved())
            val status = PrimaryCommand(g)
            assertEquals("已上架",status.label)
            assertFalse(status.enabled)
            status(g)
            assertEquals(1L,g.book.generation)
            g.undo()
            status(g)
            assertEquals(-1,g.hint)
            assertEquals("提示",PrimaryCommand(g).label)
            assertTrue(PrimaryCommand(g).enabled)
            g.redo()
            assertEquals("已上架",PrimaryCommand(g).label)
            g.restart()
            assertEquals("提示",PrimaryCommand(g).label)
            g.suggest()
            assertEquals("收起提示",PrimaryCommand(g).label)
            g.change((level+1)%titles.size)
            status(g)
            assertFalse(g.page.displayed)
            assertEquals(-1,g.hint)
            assertEquals(5L,g.book.generation)
        }
    }

    @Test fun undoCannotTurnDisplayIntoHintOrReviveAnEarlierHint() {
        val b = Bench()
        b.queue.offer { it.undo() }
        b.press("放上展架")
        b.flush()
        assertEquals(-1,b.game.hint)
        assertFalse(b.saved().page.displayed)
        b.queue.offer { it.redo() }
        b.queue.offer { it.undo() }
        b.press("提示")
        b.flush()
        assertEquals(-1,b.game.hint)
        repeat(2) { b.press("提示") }
        b.flush()
        assertEquals(b.game.next,b.game.hint)
        repeat(2) { b.press("收起提示") }
        b.flush()
        assertEquals(-1,b.game.hint)
        assertEquals(3L,b.ledger.generation)
    }

    @Test fun identicalLabelsCannotCrossModelsOwnersOrRestarts() {
        for (complete in listOf(false,true)) {
            val b = Bench()
            val other = Bench()
            for (entry in listOf(b,other)) {
                val page = entry.ledger.pages[0]
                repeat(if (complete) 4 else 3) { page.commit(it) }
                if (!complete) entry.game.undo()
                entry.draw()
            }
            val label = if (complete) "放上展架" else "提示"
            val old = b.hud.primary!!
            old(other.game)
            assertFalse(other.game.page.displayed)
            assertEquals(-1,other.game.hint)
            b.queue.offer { it.change(0) }
            b.press(label)
            b.flush()
            assertEquals(0,b.saved().level)
            assertEquals(-1,b.game.hint)
            assertTrue(b.saved().pages.none { it.displayed })
            b.game.change(1)
            old(b.game)
            assertFalse(b.game.page.displayed)
            assertEquals(-1,b.game.hint)
            b.game.restart()
            old(b.game)
            assertEquals(-1,b.game.hint)
        }
    }

    @Test fun singleHintQueuedDuringFinalApproachCannotDisplayAfterLanding() {
        val b = Bench()
        val g = b.game
        g.undo()
        g.select()
        val piece = g.pieces[g.pick]
        while (!piece.fits(yaw(STEP*g.turns)*g.home(g.pick).q)) {
            g.turnPiece()
            assertNotEquals(0,g.turns)
        }
        g.trySelected()
        repeat(7) { g.tick(.1f,null,null) }
        assertTrue(g.page.done && g.busy)
        g.tick(.1f,null,null)
        b.draw()
        b.press("提示")
        g.tick(.05f,null,null)
        assertTrue(g.solved)
        b.draw()
        b.flush()
        assertFalse(b.saved().page.displayed)
        b.press("放上展架")
        b.flush()
        assertTrue(b.saved().page.displayed)
    }

    @Test fun pauseSplitAndInspectionDoNotAcceptHiddenPrimaryActions() {
        val b = Bench()
        val g = b.game
        g.pause(true)
        g.primaryAction()
        assertFalse(g.page.displayed)
        g.pause(false)
        g.explode()
        g.primaryAction()
        assertFalse(g.page.displayed)
        g.center()
        g.primaryAction()
        g.restart()
        g.review()
        val generation = g.book.generation
        g.primaryAction()
        assertEquals(generation,g.book.generation)
        assertEquals(-1,g.hint)
    }
}
