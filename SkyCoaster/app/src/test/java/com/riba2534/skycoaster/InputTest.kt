package com.riba2534.skycoaster

import com.riba2534.skycoaster.model.*
import com.riba2534.skycoaster.model.Command.*
import com.riba2534.skycoaster.model.Edges.Companion.ACTION
import com.riba2534.skycoaster.model.Edges.Companion.CENTER as STICK
import com.riba2534.skycoaster.model.Edges.Companion.PAUSE as STOP
import com.riba2534.skycoaster.model.Edges.Companion.PHOTO as TRIGGER
import org.junit.Assert.*
import org.junit.Test

class InputTest {
    private val track=Track()

    private inner class Session {
        val ride=Ride(track)
        var now=1_000_000_000L
        val events=mutableListOf<Command>()
        var padRequired=false
        val input=RideInput(ride) { command,pad ->
            events.add(command)
            when(command) {
                FREEZE -> ride.pause("应用失焦")
                PAUSE -> ride.pause("已暂停")
                GO -> {
                    padRequired=pad
                    if(ride.phase==Phase.PAUSED) ride.resume() else ride.start()
                }
                SHOT -> ride.shoot()
                RESET -> ride.station()
                CHALLENGE -> ride.toggleChallenge()
                MODE -> ride.toggleMode()
                SHADE -> ride.vignette=!ride.vignette
                CENTER -> Unit
            }
        }
        init { buttons() }
        fun buttons(left: Int=0,right: Int=0) = input.offer(left,right,++now)
        fun frame(delta: Double=.01,trigger: Boolean=true,lost: Boolean=false) {
            events.clear()
            input.dispatch(now,trigger,delta,lost)
            ride.tick(delta,true,true,lost)
            now+=10_000_000
        }
        fun atRing() {
            ride.toggleChallenge()
            ride.start()
            while(ride.gap>.08 && ride.moving && ride.elapsed<60) ride.tick(.01,true,true,false)
            assertTrue(ride.ready)
        }
    }

    @Test fun panelPauseWinsInBothOrdersAndBothHands() {
        for(left in listOf(false,true)) for(panelFirst in listOf(false,true)) with(Session()) {
            atRing()
            val pos=ride.renderDistance
            fun press() = if(left) buttons(left=ACTION) else buttons(right=ACTION)
            if(panelFirst) input.post(PAUSE)
            press()
            if(!panelFirst) input.post(PAUSE)
            frame()
            assertEquals("left=$left panelFirst=$panelFirst events=$events",Phase.PAUSED,ride.phase)
            assertEquals(listOf(PAUSE),events)
            repeat(10) { press(); frame(); assertTrue(events.isEmpty()) }
            assertEquals(pos,ride.renderDistance,0.0)
            assertEquals(0,ride.score)
            buttons(); press(); frame()
            assertEquals(listOf(GO),events)
            assertTrue(padRequired)
            assertEquals(Phase.MOVING,ride.phase)
            assertEquals(pos,ride.renderDistance,0.0)
            press(); frame()
            assertTrue(events.isEmpty())
            buttons(); press(); frame()
            assertEquals(listOf(SHOT),events)
            assertEquals(150,ride.score)
        }
    }

    @Test fun queuedShotAndResumeCannotBeatPauseOrFreeze() {
        for(stop in listOf(PAUSE,FREEZE)) for(first in listOf(false,true)) with(Session()) {
            atRing()
            if(first) input.post(stop)
            input.post(SHOT)
            input.post(GO)
            buttons(left=TRIGGER,right=ACTION)
            if(!first) input.post(stop)
            frame()
            assertEquals(listOf(stop),events)
            assertEquals(Phase.PAUSED,ride.phase)
            assertEquals(0,ride.score)
            buttons(left=TRIGGER,right=ACTION); frame()
            assertTrue(events.isEmpty())
            input.post(GO); frame()
            assertEquals(listOf(GO),events)
            assertFalse(padRequired)
            assertEquals(Phase.MOVING,ride.phase)
        }
    }

    @Test fun handChangeIsAnEdgeButAPreviouslyHeldButtonIsNot() = with(Session()) {
        atRing()
        buttons(left=ACTION); frame()
        assertEquals(150,ride.score)
        buttons(left=ACTION,right=STOP or STICK); frame()
        assertEquals(listOf(CENTER,PAUSE),events)
        repeat(4) { buttons(left=ACTION); frame(); assertTrue(events.isEmpty()) }
        buttons(right=ACTION); frame()
        assertEquals(listOf(GO),events)
        buttons(left=ACTION,right=ACTION); frame()
        assertEquals(listOf(SHOT),events)
        buttons(left=TRIGGER); frame(trigger=false)
        assertTrue(events.isEmpty())
        buttons(right=TRIGGER); frame()
        assertEquals(listOf(SHOT),events)
        buttons(left=STICK); frame()
        assertEquals(listOf(CENTER),events)
        buttons(right=STICK); frame()
        assertEquals(listOf(CENTER),events)
    }

    @Test fun focusLossAndReconnectDoNotReplayHeldKeys() = with(Session()) {
        atRing()
        input.post(SHOT)
        buttons(right=ACTION)
        input.lostFocus()
        buttons(); buttons(right=ACTION)
        frame()
        assertEquals(listOf(FREEZE),events)
        assertEquals(Phase.PAUSED,ride.phase)
        input.clearButtons()
        repeat(4) { buttons(right=ACTION); frame(); assertTrue(events.isEmpty()) }
        buttons(); buttons(right=ACTION); frame()
        assertEquals(listOf(GO),events)
        assertEquals(0,ride.score)
    }

    @Test fun pauseOnControllerBeatsPanelAndKeepsCenter() = with(Session()) {
        atRing()
        input.post(SHOT)
        input.post(CENTER)
        buttons(left=STOP,right=ACTION)
        frame()
        assertEquals(listOf(CENTER,PAUSE),events)
        assertEquals(0,ride.score)
        buttons(); buttons(left=ACTION)
        input.post(RESET)
        frame()
        assertEquals(listOf(RESET),events)
        assertEquals(Phase.PLATFORM,ride.phase)
    }

    @Test fun interruptionCannotShootBeforeAutoPause() {
        for(lost in listOf(false,true)) with(Session()) {
            atRing()
            buttons(right=ACTION)
            frame(if(lost) .01 else .301,lost=lost)
            assertEquals(Phase.PAUSED,ride.phase)
            assertEquals(0,ride.score)
            buttons(right=ACTION); frame()
            assertTrue(events.isEmpty())
            input.post(GO); frame()
            assertEquals(Phase.MOVING,ride.phase)
        }
    }

    @Test fun panelPauseAfterHeldShotAndFreshOtherHand() = with(Session()) {
        atRing()
        buttons(right=ACTION); frame()
        val score=ride.score
        val pos=ride.renderDistance
        input.post(PAUSE)
        repeat(10) {
            buttons(right=ACTION); frame()
            assertEquals(Phase.PAUSED,ride.phase)
            assertEquals(pos,ride.renderDistance,0.0)
            assertEquals(score,ride.score)
        }
        buttons(left=ACTION,right=ACTION); frame()
        assertEquals(listOf(GO),events)
        assertEquals(Phase.MOVING,ride.phase)
    }

    @Test fun forcedPauseWinsOverOrdinaryPauseAndStart() = with(Session()) {
        input.post(GO); frame()
        assertEquals(Phase.LOCKING,ride.phase)
        input.lostFocus()
        input.post(PAUSE)
        input.post(GO)
        buttons(); buttons(right=STOP or ACTION)
        frame()
        assertEquals(listOf(FREEZE),events)
        assertEquals(Phase.PAUSED,ride.phase)
        assertEquals("应用失焦",ride.reason)
        input.post(GO)
        buttons(left=ACTION); frame()
        assertEquals(listOf(GO),events)
        assertFalse(padRequired)
        assertEquals(Phase.LOCKING,ride.phase)
    }

    @Test fun twoToursWithPanelOnlyAndLongResume() = with(Session()) {
        repeat(2) {
            input.post(GO); frame()
            while(ride.s<4.7 && ride.moving) frame(1.0/90)
            assertEquals(Phase.MOVING,ride.phase)
            val s=ride.s
            val pos=ride.renderDistance
            val time=ride.elapsed
            assertTrue(s>0)
            frame(.301)
            assertEquals(Phase.PAUSED,ride.phase)
            input.post(GO); frame(5.0)
            assertEquals(Phase.MOVING,ride.phase)
            assertEquals(s,ride.s,0.0)
            assertEquals(pos,ride.renderDistance,0.0)
            assertEquals(time,ride.elapsed,0.0)
            repeat(12500) { frame() }
            assertEquals(Phase.RESULT,ride.phase)
            assertEquals(track.length,ride.s,.000001)
            println("tour=$it before=$s resumeDelta=0 finish=${ride.s}")
            input.post(RESET); frame()
            assertEquals(Phase.PLATFORM,ride.phase)
            assertEquals(0.0,ride.s,0.0)
        }
    }
}
