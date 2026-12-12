package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

class AssistGuideTest {
    private val slots = arrayOfNulls<String>(2)
    private val book = Ledger(BenchTest.designs)
    private val game = Assembly(book,save={ slots[book.generation.toInt() and 1] = it })
    private val panel = FolioState()
    private val dt = 1f/90

    private fun saved() = Ledger.restore(BenchTest.designs,*slots).page.past
    private fun frame(hand: Hand? = null): Hud {
        game.tick(dt,null,hand)
        panel.sync(game,false)
        assertEquals(Hud.snapshot(game),panel.frame)
        return panel.frame
    }
    private fun waitForTray() {
        repeat(180) {
            if (!game.busy) return
            frame()
        }
        fail("return timed out")
    }
    private fun placeBase() {
        val mid = game.pieces[0].bounds.mid
        fun at(base: Pose) = Hand(Pose(base.at(mid)+FRONT*.047f),trigger=true)
        frame(at(game.home(0)).copy(press=Hand.TAKE))
        assertEquals(0,game.held)
        repeat(40) { frame(at(game.target(0))) }
        frame(at(game.target(0)).copy(trigger=false))
        waitForTray()
        assertEquals(listOf(0),saved())
        assertFalse(game.page.assisted)
    }

    private fun failedTry() {
        placeBase()
        game.select()
        assertEquals(1,game.pick)
        game.trySelected()
        waitForTray()
        assertEquals(1,game.pick)
        assertEquals(-1,game.held)
        assertEquals(listOf(0),saved())
    }

    @Test fun followingTheDisplayedRotationKeepsBaseAndSavesSpring() {
        failedTry()
        val note = panel.note
        val hand = ControllerFixture.feed(Input(),1,Pose(FRONT*.45f),0f,true)
        assertFalse(hand.ui)
        if ("A / X" in note) frame(hand)
        assertEquals("按提示操作后存档有误，原提示为「$note」",listOf(0),saved())
        assertTrue(note.contains("「转 45°」") && note.contains("「试装」"))
        assertTrue(panel.helper.contains("四方簧台"))
        repeat(3) {
            game.turnPiece()
            frame()
            assertEquals(it+1,game.turns)
            assertFalse(panel.note.contains("A / X"))
            assertTrue(panel.note.contains("「试装」"))
            game.trySelected()
            waitForTray()
            if (it<2) assertEquals(listOf(0),saved())
        }
        assertEquals(listOf(0,1),game.page.past)
        assertEquals(listOf(0,1),saved())
        assertEquals(2L,book.generation)
        assertTrue(Ledger.restore(BenchTest.designs,*slots).page.assisted)
        game.undo()
        assertEquals(listOf(0),saved())
        game.redo()
        assertEquals(listOf(0,1),saved())
    }

    @Test fun overPanelIsIgnoredAndEmptyHandOffPanelStillUndoes() {
        failedTry()
        val pointing = Pose(panelPose.at(FRONT*.4f),panelPose.q)
        val over = ControllerFixture.feed(Input(),1,pointing,0f,true)
        assertTrue(over.ui)
        frame(over)
        assertEquals(0,game.turns)
        assertEquals(listOf(0),saved())
        assertFalse("面板上按键无效，仍提示了按键",panel.note.contains("A / X"))
        game.cancel()
        frame(ControllerFixture.feed(Input(),1,Pose(FRONT*.45f),0f,true))
        assertEquals(emptyList<Int>(),saved())
        assertEquals(listOf(0),game.page.future)
    }

    @Test fun instructionsWaitUntilSelectionIsUsableAndFollowTheNewPiece() {
        placeBase()
        assertTrue(panel.helper.contains("「换件」"))
        assertNotNull(panel.assistNote)
        game.select()
        frame()
        assertNull(panel.assistNote)
        assertTrue(panel.note.contains("「试装」"))
        game.trySelected()
        var returning = false
        repeat(180) {
            frame()
            if (game.busy) {
                assertFalse(panel.note.contains("「转 45°」") || panel.note.contains("A / X"))
                if (game.returning>=0) {
                    returning = true
                    assertTrue(panel.note.contains("退回"))
                }
            }
        }
        assertTrue(returning)
        assertTrue(panel.note.contains("「转 45°」"))
        game.select()
        frame()
        assertTrue(panel.helper.contains("合瓣莲托"))
        assertFalse(panel.note.contains("朝向不对"))
        game.trySelected()
        waitForTray()
        assertEquals(Fit.BLOCK.feedback,panel.note)
        assertEquals(listOf(0),saved())
    }

    @Test fun failedHandReleaseAsksForAnotherGrabAndOnlyHeldPieceOffersButtons() {
        placeBase()
        fun at(pose: Pose) = Hand(Pose(pose.at(game.pieces[1].bounds.mid)+FRONT*.047f),trigger=true)
        frame(at(game.home(1)).copy(press=Hand.TAKE))
        val end = at(game.target(1))
        repeat(25) { frame(end) }
        assertEquals(Fit.TURN,game.verdict)
        assertTrue(panel.note.contains("A / X"))
        frame(end.copy(trigger=false))
        assertEquals(1,game.returning)
        assertTrue(panel.note.contains("退回"))
        waitForTray()
        assertTrue(panel.note.contains("抓"))
        assertFalse(panel.note.contains("A / X") || panel.note.contains("「转 45°」"))
        assertEquals(listOf(0),saved())
    }
}
