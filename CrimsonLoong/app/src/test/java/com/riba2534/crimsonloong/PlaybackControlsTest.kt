package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import org.junit.Assert.*
import org.junit.Test

class PlaybackControlsTest {
    private var now = 0L
    private var lastRead = 0L
    private val controls = PlaybackControls { now }
    private val frame = controls.frame

    private fun sample(a: Boolean = false, x: Boolean = false, pull: Float = 0f,
                       grip: Boolean = false, thunder: Boolean = false, step: Long = 16) {
        now += step
        controls.edges.onSnapshot(DualControllerSnapshot(
            left = ControllerHandSnapshot(primaryPressed = x, triggerPressed = thunder),
            right = ControllerHandSnapshot(primaryPressed = a, gripPressed = grip, triggerValue = pull),
            timestampMs = now,
        ))
    }

    private fun read(lost: Boolean = false, blocked: Boolean = false) {
        controls.read((now - lastRead) * .001f, false, blocked, trackingLost = lost)
        lastRead = now
    }

    @Test fun panelSeekDiscardsUnconsumedActionsWithoutReleasingButtons() {
        sample()
        sample(x = true, pull = 1f, thunder = true)
        controls.edges.discardPending()
        controls.resetEffects()
        repeat(4) {
            sample(x = true, pull = 1f, thunder = true)
            read()
            assertFalse(frame.nextChapter || frame.thunderFired || frame.timedOut)
            assertEquals(0f, frame.roarFiredPower, 0f)
        }
        sample()
        read()
        sample(x = true, pull = 1f, thunder = true)
        read()
        assertTrue(frame.nextChapter && frame.thunderFired && frame.roarFiredPower > 0f)
    }

    @Test fun emptyInputDoesNotGenerateAnyControllerCommands() {
        repeat(10) {
            now += 16
            read()
            assertTrue(frame.timedOut)
            assertFalse(frame.togglePlay || frame.nextChapter || frame.recenter || frame.togglePanel)
        }
    }

    @Test fun oneTogglePerPressDuringTrialPauseAndResume() {
        for (length in listOf(2, 4, 10)) {
            var playing = false
            var actions = 0
            repeat(2) { press ->
                sample()
                read()
                repeat(length) {
                    sample(a = true)
                    read()
                    if (frame.togglePlay) {
                        actions++
                        controls.resetEffects()
                        playing = !playing
                    }
                }
                assertEquals("A held for $length frames", press + 1, actions)
                assertEquals(press == 0, playing)
            }
        }
    }

    @Test fun heldChapterAdvancesOnceThenReleaseAllowsNextIncludingWrap() {
        var chapter = StoryChapter.FINALE
        for (length in listOf(2, 4, 10)) {
            val expected = chapter.next()
            sample()
            read()
            repeat(length) {
                sample(x = true)
                read()
                if (frame.nextChapter) {
                    chapter = StoryChapter.activeAt(chapter.startTimeSec).next()
                    controls.resetEffects()
                }
            }
            assertEquals("X held for $length frames", expected, chapter)
        }
    }

    @Test fun veryShortPressBetweenFramesSurvivesPreviousActionCleanup() {
        sample(a = true)
        read()
        assertTrue(frame.togglePlay)
        // The input thread delivers X while the scene thread is still handling A.
        sample(x = true, step = 1)
        sample(step = 1)
        controls.resetEffects()
        read()
        assertTrue(frame.nextChapter)
        read()
        assertFalse(frame.nextChapter)
        sample(a = true, step = 1)
        sample(step = 1)
        read()
        assertTrue(frame.togglePlay)
        read()
        assertFalse(frame.togglePlay)
    }

    @Test fun trackingLossSuppressesAttemptedResumeUntilRelease() {
        sample()
        read()
        sample(a = true, x = true)
        read(lost = true)
        assertFalse(frame.togglePlay || frame.nextChapter)
        assertTrue(frame.timedOut)
        controls.resetEffects()
        repeat(10) {
            sample(a = true, x = true)
            read()
            assertFalse(frame.togglePlay || frame.nextChapter)
        }
        sample(x = true)
        sample(a = true, x = true)
        read()
        assertTrue(frame.togglePlay)
        assertFalse(frame.nextChapter)
        controls.resetEffects()
        sample(a = true)
        sample(a = true, x = true)
        read()
        assertTrue(frame.nextChapter)
        assertFalse(frame.togglePlay)
    }

    @Test fun timeoutAndFocusReturnNeedFreshRelease() {
        sample()
        read()
        now += DragonInputProcessor.DISCONNECT_TIMEOUT_MS + 1
        read()
        assertTrue(frame.timedOut)
        sample(a = true)
        read()
        assertFalse(frame.togglePlay)
        controls.edges.reset()
        repeat(4) {
            sample(x = true)
            read()
            assertFalse(frame.nextChapter)
        }
        sample()
        sample(x = true)
        read()
        assertTrue(frame.nextChapter)
    }

    @Test fun newPullDuringCooldownCanChargeAndReleaseOnEachActualBeat() {
        for (delay in listOf(10, 300, 950, 1300)) playThreeBeats(delay)
    }

    private fun playThreeBeats(delay: Int) {
        val trial = PearlTrial().apply { start() }
        sample()
        read()
        var fires = 0
        for (beat in listOf(59.25f, 63f, 66.75f)) {
            for (ms in 10 until 3750 step 10) {
                sample(pull = if (ms >= delay) 1f else 0f, grip = true, step = 10)
                read()
                assertEquals(0f, frame.roarFiredPower, 0f)
                val time = beat - (3750 - ms) * .001f
                trial.update(time, true, frame.roarChargeLevel, 0f, false, 0f)
                if (ms == delay + 400) assertTrue("charge before beat $beat after $delay ms", frame.roarChargeLevel >= .4f)
            }
            sample(grip = true, thunder = true, step = 10)
            read()
            if (frame.roarFiredPower > 0f) fires++
            assertTrue(trial.update(beat, frame.pearlHeld, frame.roarChargeLevel,
                frame.roarFiredPower, frame.thunderFired, 0f))
        }
        assertEquals(3, fires)
        assertEquals(300, trial.points)
        assertEquals(PearlEnding.HARMONY, trial.ending)
    }

    @Test fun cooldownReleaseAndUiBlockCannotFireLater() {
        repeat(50) { sample(pull = 1f, grip = true); read() }
        sample(grip = true)
        read()
        assertTrue(frame.roarFiredPower > 0f)
        repeat(40) { sample(pull = 1f, grip = true); read() }
        sample(grip = true)
        read()
        assertEquals(0f, frame.roarFiredPower, 0f)
        repeat(100) {
            sample(pull = 1f, grip = true)
            read(blocked = it == 0)
            assertEquals(0f, frame.roarFiredPower, 0f)
            assertEquals(0f, frame.roarChargeLevel, 0f)
        }
        sample(grip = true)
        read()
        assertEquals(0f, frame.roarFiredPower, 0f)
    }
}
