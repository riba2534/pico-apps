package com.riba2534.oilpaint3d

import com.riba2534.oilpaint3d.interaction.StudioPanel
import org.junit.Assert.*
import org.junit.Test

class StudioPanelTest {
    private fun checkResume(panel: StudioPanel) {
        assertTrue(panel.paused)
        assertTrue(panel.expanded)
        assertTrue(panel.showMain(loading = false))
        assertFalse(panel.canCollapse)
        for (connected in listOf(false, true)) {
            assertFalse(panel.showReopen(loading = false, connected))
        }
        assertFalse(panel.pressPause(panel).paused)
    }

    @Test fun pauseThenQueuedCollapseKeepsContinueWithoutAnotherControllerFrame() {
        val shown = StudioPanel()
        val paused = shown.pressPause(shown)
        checkResume(paused.setExpanded(shown, false))
        checkResume(paused.setExpanded(paused, false))
    }

    @Test fun pauseWinsIfThePanelWasFoldedFirstInTheSameFrame() {
        val shown = StudioPanel()
        val collapsed = shown.setExpanded(shown, false)
        assertFalse(collapsed.expanded)
        checkResume(collapsed.pressPause(shown))
    }

    @Test fun repeatedClicksUseTheDisplayedActionAndIgnoreCallbacksFromOlderPanels() {
        val playing = StudioPanel()
        val paused = playing.pressPause(playing)
        assertSame(paused, paused.pressPause(playing))
        val resumed = paused.pressPause(paused)
        assertFalse(resumed.paused)
        assertTrue(resumed.expanded)
        assertSame(resumed, resumed.pressPause(paused))
        assertSame(resumed, resumed.pressPause(playing))
        assertSame(resumed, resumed.setExpanded(playing, false))
        val pausedAgain = resumed.pressPause(resumed)
        assertSame(pausedAgain, pausedAgain.pressPause(paused))
        checkResume(pausedAgain)
    }

    @Test fun focusAndLifecycleInterruptionsInvalidateOldButtonsWithoutUnpausing() {
        val playing = StudioPanel()
        val paused = playing.pressPause(playing)
        val refocused = paused.interrupted().interrupted()
        assertSame(refocused, refocused.pressPause(paused))
        assertSame(refocused, refocused.setExpanded(playing, false))
        assertFalse(refocused.showMain(loading = true))
        assertFalse(refocused.showReopen(loading = true, connected = false))
        checkResume(refocused)
        val newStage = StudioPanel()
        assertSame(newStage, newStage.pressPause(paused))
    }

    @Test fun normalYAndHandOnlyReopenStillWorkAfterResumeAndDisconnect() {
        val shown = StudioPanel()
        val paused = shown.pressPause(shown)
        val running = paused.pressPause(paused)
        assertTrue(running.canCollapse)
        val hidden = running.setExpanded(running, false)
        assertFalse(hidden.showMain(loading = false))
        assertFalse(hidden.showReopen(loading = false, connected = true))
        assertTrue(hidden.showReopen(loading = false, connected = false))
        assertFalse(hidden.showReopen(loading = true, connected = false))
        assertSame(hidden, hidden.setExpanded(running, false))
        val open = hidden.setExpanded(hidden, true)
        assertTrue(open.showMain(loading = false))
        assertSame(open, open.setExpanded(running, false))
        assertSame(open, open.setExpanded(hidden, true))
        assertFalse(open.setExpanded(open, false).expanded)
    }
}
