package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test

/** A spring starts at +45°. Grip keeps button turns but discards wrist rotation. */
class GripGuideTest {
    private val game = Assembly(Ledger(BenchTest.designs).apply { page.commit(0) })
    private val input = Input()
    private val part = game.pieces[1]
    private val q = axis(RIGHT,-.30f)
    private val tray = Pose(game.home(1).at(part.bounds.mid)+q*FRONT*.385f,q)
    private val wrist = yaw(-STEP)*q
    private val end = Pose(game.target(1).at(part.bounds.mid)+wrist*FRONT*.385f,wrist)

    private fun frame(pose: Pose, grip: Boolean, button: Boolean=false, down: Boolean=true, side: Int=1) {
        val h = ControllerFixture.send(input,side,pose,if (down) .8f else 0f,button,panelPose,grip)
        game.tick(1f/90,if (side==0) h else null,if (side==1) h else null)
    }

    private fun carry(grip: Boolean, side: Int=1) {
        frame(tray,false,side=side)
        assertEquals(1,game.held)
        val note = Hud.snapshot(game).note
        assertTrue(note.contains("托盘上的朝向"))
        assertTrue(note.indexOf("先捏住握把") in 0 until note.indexOf("再按 A / X"))
        for (i in 1..40) frame(tray.mix(end,i/40f),grip,side=side)
        repeat(6) { frame(end,grip,side=side) }
    }

    private fun release(grip: Boolean, expected: List<Int>, side: Int=1) {
        frame(end,grip,down=false,side=side)
        repeat(80) { game.tick(1f/90,null,null) }
        assertEquals(expected,Ledger.restore(BenchTest.designs,game.book.encode()).page.past)
    }

    @Test fun wristOnlyKeepsTheCorrectedAngle() {
        carry(false)
        assertEquals(Fit.READY,game.verdict)
        release(false,listOf(0,1))
    }

    @Test fun grippingAfterAlignmentReturnsToTheTrayHeading() {
        carry(false)
        assertEquals(Fit.READY,game.verdict)
        repeat(6) { frame(end,true) }
        assertEquals(Fit.TURN,game.verdict)
        assertTrue(Hud.snapshot(game).note.contains("松开握把"))
        release(true,listOf(0))
    }

    @Test fun gripFirstThenLeftXAdvancesOneStepPerPress() {
        carry(true,0)
        assertEquals(Fit.TURN,game.verdict)
        for (i in 1..3) {
            repeat(4) { frame(end,true,button=true,side=0) }
            frame(end,true,side=0)
            assertEquals(if (i==3) Fit.READY else Fit.TURN,game.verdict)
        }
        release(true,listOf(0,1),0)
    }

    @Test fun earlierRightAButtonStepsSurviveGrip() {
        carry(false)
        repeat(3) {
            frame(end,false,button=true)
            frame(end,false)
        }
        assertEquals(Fit.TURN,game.verdict)
        repeat(6) { frame(end,true) }
        assertEquals(Fit.READY,game.verdict)
        release(true,listOf(0,1))
    }
}
