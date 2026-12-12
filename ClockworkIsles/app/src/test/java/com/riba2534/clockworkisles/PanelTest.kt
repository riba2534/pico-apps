package com.riba2534.clockworkisles

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Replay the low seated origin using controller packets and the production folio transform. */
class PanelTest {
    companion object {
        private val designs by lazy {
            val assets = File("src/main/assets")
            plans(File(assets,"parts.tsv").readText(),loadMeshes(File(assets,"models.bin").inputStream()))
        }
    }
    private val input = Input()
    private val tower = Assembly(Ledger(designs).apply {
        level=2
        repeat(6) { page.commit(it) }
    })
    private val hand = V(0f,.18f,.35f)
    private val top = V(0f,.3604f,0f)
    private val dt = 1f/90
    private fun aim(point: V): Pose {
        val d = (point-hand).unit()
        val a = (FRONT*-1f).cross(d)
        return Pose(hand,Q(a.x,a.y,a.z,1-d.z).unit())
    }
    private fun send(pose: Pose, trigger: Float=.82f, x: Boolean=false, panel: Pose=panelPose): Hand {
        val sample = ControllerFixture.send(input,0,pose,trigger,x,panel)
        tower.tick(dt,sample,null)
        return sample
    }

    private fun take() {
        val a = aim(tower.home(6).at(tower.pieces[6].bounds.mid))
        send(a)
        assertEquals(6,tower.held)
        send(a,x=true)
        assertEquals(6,tower.held)
    }

    @Test fun remoteFinialInFrontOfPanelRemainsHeldAndCanBeReleased() {
        take()
        val target = tower.target(6)
        assertEquals(Fit.READY,tower.checkFit(6,target.copy(q=yaw(STEP)*tower.home(6).q)))
        val b = aim(top)
        val projected = localPose(b,panelPose)
        val forward = projected.q*FRONT
        val hit = projected.p-forward*(projected.p.z/forward.z)
        assertEquals(-.06784f,hit.y,.0001f)
        assertTrue(send(b).ui)
        assertEquals("distant panel cancelled a valid target",6,tower.held)
        assertEquals(Fit.READY,tower.verdict)
        repeat(32) { send(b) }
        send(b,.1f)
        repeat(20) { tower.tick(dt,null,null) }
        assertTrue(tower.solved)
        assertEquals(127,tower.page.mask)
        assertEquals(1,tower.page.record)
        tower.undo()
        take()
        val a = aim(tower.home(6).at(tower.pieces[6].bounds.mid))
        for (frame in 1..90) {
            send(a.mix(b,frame/90f))
            assertEquals("lost during sweep at frame $frame",6,tower.held)
        }
        send(b,.1f)
        repeat(20) { tower.tick(dt,null,null) }
        assertTrue(tower.solved)
    }

    @Test fun nearerPanelStillCancelsWithoutCommitting() {
        take()
        val frame = Pose(hand.mix(top,.44f))
        assertTrue(send(aim(top),panel=frame).ui)
        assertEquals(-1,tower.held)
        assertEquals(63,tower.page.mask)
        assertEquals(tower.home(6),tower.location(6))
    }

    @Test fun pointingAtMenuAwayFromSocketCancelsAndMenuXDoesNotUndo() {
        take()
        val menu = aim(panelPose.at(RIGHT*.29f))
        assertTrue(send(menu).ui)
        assertEquals(-1,tower.held)
        assertTrue(send(menu,.1f,x=true).ui)
        assertEquals(63,tower.page.mask)
        assertFalse(tower.solved)
    }

    @Test fun explicitCaptureOverridesTheFarPanelException() {
        take()
        input.overPanel=true
        assertTrue(send(aim(top)).ui)
        assertEquals(-1,tower.held)
        assertEquals(63,tower.page.mask)
    }

    @Test fun directGripAtTheSocketKeepsNormalNearHandPath() {
        val start = tower.home(6).at(tower.pieces[6].bounds.mid)
        send(Pose(start+FRONT*.047f))
        assertEquals(6,tower.held)
        val q = tower.home(6).q.inverse()
        val b = Pose(top+q*FRONT*.047f,q)
        repeat(24) { send(b) }
        send(b,.1f)
        repeat(20) { tower.tick(dt,null,null) }
        assertTrue(tower.solved)
    }
}
