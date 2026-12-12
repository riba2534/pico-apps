package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class TrackingTest {
    private val hand = Pose(V(.24,.91,1.58),Q.angle(RIGHT,.19))

    @Test fun noOriginSentinelOrInvalidQuaternion() {
        assertFalse(Pose(ZERO).usable())
        assertFalse(Pose(V(.0,Double.NaN,.1)).usable())
        assertFalse(Pose(hand.p,Q(w=0.0)).usable())
        assertTrue(hand.usable())
    }

    @Test fun lossOrTeleportRequiresContinuousStableFrames() {
        val g = Grip()
        repeat(14) { g.sample(hand,.0,.011,false,null) }
        assertTrue(g.settled)
        assertNull(g.sample(hand,.12,.011,false,null))
        assertFalse(g.settled)
        g.sample(hand,.0,.011,false,null)
        assertFalse(g.settled)
        repeat(15) { g.sample(hand,.0,.011,false,null) }
        assertTrue(g.settled)
        assertNull(g.sample(Pose(hand.p+BACK),.0,.011,false,null))
        assertFalse(g.settled)
        assertNull(g.sample(null,.0,.011,false,null))
    }

    @Test fun gripCalibrationKeepsRealWristRotationAndMirrorsHold() {
        for (left in listOf(false,true)) {
            val g = Grip()
            g.select(left)
            g.calibrate(hand)
            val p = g.sample(hand,.0,.012,false,null)!!
            assertEquals(.122,(p.p-hand.p).length(),1e-7)
            assertEquals(1.0,p.q.normal().z,1e-7)
            assertEquals(left,p.p.x>hand.p.x)
            val q = Q.angle(UP,.1)*hand.q
            val shifted = g.sample(Pose(hand.p,q),.0,.013,false,null)!!
            assertTrue(shifted.q.normal().x>.09)
        }
    }

    @Test fun seatedModeReturnsToReachWithoutShiftingView() {
        val g = Grip()
        g.calibrate(hand)
        var p: Pose? = null
        repeat(90) { p = g.sample(hand,.0,.011,true,V(-.42,1.0,.9)) }
        assertEquals(-.29,p!!.p.x,1e-7)
        repeat(60) { p = g.sample(hand,.0,.011,true,null) }
        assertEquals(.10,p!!.p.x,1e-7)
        assertEquals(1.48,p!!.p.z,1e-7)
    }

    @Test fun anchoringPreservesEyeHeightYawAndRoomScale() {
        val eye = Pose(V(-1.38,1.73,.62),Q.angle(UP,.83)*Q.angle(RIGHT,-.38))
        val origin = stageOrigin(eye,false)
        assertEquals(.0,origin.p.y,1e-8)
        assertEquals(.0,origin.q.normal().y,1e-8)
        assertEquals(1.93,origin.local(eye).p.z,1e-8)
        assertTrue((origin.local(origin.transform(hand)).p-hand.p).length()<1e-6)
        val seated = stageOrigin(eye,true)
        assertEquals(1.29,seated.local(eye).p.y,1e-7)
    }

    @Test fun buttonEdgesSurviveQuickReleaseAndDiscard() {
        val e = Edges()
        e.offer(1)
        e.offer(0)
        e.offer(4)
        assertEquals(5,e.drain())
        e.offer(4)
        assertEquals(0,e.drain())
        e.offer(0)
        e.offer(5)
        e.discard()
        assertEquals(0,e.drain())
    }
}
