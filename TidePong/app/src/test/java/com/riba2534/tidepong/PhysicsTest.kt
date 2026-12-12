package com.riba2534.tidepong

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PhysicsTest {
    private val center = V(.0,1.18,.63)
    private val still = Pose(center)
    private val bat = Swing(still,still,1.0)

    @Test fun crossesEntireMovingBladeInOneSlowFrame() {
        val ball = Ball(center, ZERO)
        val hits = mutableListOf<Hit>()
        ball.onImpact = { h,_ -> hits += h }
        val stroke = Swing(Pose(center+BACK*.34),Pose(center-BACK*.34),.055)
        ball.step(.055,stroke)
        assertEquals(listOf(Hit.NEAR),hits)
        assertTrue(ball.v.z < -18 && ball.p.z<center.z)
    }

    @Test fun fastBallDoesNotTunnelAtAnyUpdateRate() {
        for (hz in listOf(10,24,30,45,60,72,90,120,144)) {
            val ball = Ball(center-BACK*.14,BACK*22.0)
            repeat(max(1,hz/24)) { ball.step(1.0/hz,bat) }
            assertTrue("hz=$hz",ball.v.z<0 && ball.p.z<center.z)
        }
    }

    @Test fun rimAndThicknessParticipateButAirDoesNot() {
        fun contacts(offset: Double): Boolean {
            val b = Ball(center+RIGHT*offset+BACK*.08,BACK*(-4.0))
            var count = 0
            b.onImpact = { _,_ -> count++ }
            b.step(.033,bat)
            return count==1
        }
        assertTrue(contacts(.096))
        assertFalse(contacts(.102))
        val b = Ball(center+BACK*.031,BACK*(-1.0))
        b.step(.005,bat)
        assertTrue(b.v.z>0)
    }

    @Test fun angularVelocityAddsOffCentrePace() {
        val q1 = Q.angle(UP,-.43)
        val q2 = Q.angle(UP,.43)
        val stroke = Swing(Pose(center,q1),Pose(center,q2),.04)
        val b = Ball(center+V(.062,.0,-.03))
        b.step(.04,stroke)
        assertTrue(b.v.z < -1.4)
        assertTrue(stroke.velocity(RIGHT*.062).z < -1.3)
    }

    @Test fun oppositeBrushesProduceOppositeSpinAndLift() {
        fun hit(dy: Double): Ball {
            val b = Ball(center-BACK*.05,BACK*4.0)
            b.step(.011,Swing(Pose(center-UP*dy),Pose(center+UP*dy),.011))
            return b
        }
        val up = hit(.021)
        val down = hit(-.021)
        assertTrue(up.spin.x< -80 && down.spin.x>80)
        assertTrue(up.v.y>down.v.y)
        up.v = BACK*(-6.0)
        down.v = up.v
        up.fly(.04)
        down.fly(.04)
        assertTrue(up.v.y<down.v.y)
    }

    @Test fun backhandFaceIsAlsoActive() {
        val b = Ball(center+BACK*.063,BACK*(-6.0))
        val back = Pose(center,Q.angle(UP,PI))
        b.step(.017,Swing(back,back,.017))
        assertTrue(b.v.z>4.5)
    }

    @Test fun netCordDeflectsWhereClearanceAndMeshDiffer() {
        fun send(height: Double): Pair<Ball,Hit?> {
            val b = Ball(V(.0,height,.045),V(.0,.0,-5.0))
            var hit: Hit? = null
            b.onImpact = { h,_ -> hit=h }
            b.step(.016)
            return b to hit
        }
        assertEquals(null,send(.94).second)
        val (grazing,hit) = send(.932)
        assertEquals(Hit.NET,hit)
        assertTrue(grazing.v.z<0 && grazing.v.y>0)
        val (mesh,meshHit) = send(.87)
        assertEquals(Hit.NET,meshHit)
        assertTrue(mesh.v.z>0 && mesh.v.length()<1)
    }

    @Test fun tableEdgeTopAndVerticalSideAreDifferent() {
        var hit: Hit? = null
        val b = Ball(V(WIDTH+.012,.821,.6),UP*(-5.0))
        b.onImpact = { h,_ -> hit=h }
        b.step(.017)
        assertEquals(Hit.TABLE,hit)
        assertTrue(b.v.x>0)
        b.reset(V(WIDTH+.063,.747,.6),RIGHT*(-6.0))
        b.step(.012)
        assertEquals(Hit.SIDE,hit)
        assertTrue(b.v.x>0)
    }

    @Test fun postHasFiniteReach() {
        val b = Ball(V(.90,.85,.064),BACK*(-6.0))
        var hit: Hit? = null
        b.onImpact = { h,_ -> hit=h }
        b.step(.02)
        assertEquals(Hit.POST,hit)
    }

    @Test fun reboundDependsOnSpin() {
        fun rebound(speed: Double): Double {
            val b = Ball(V(.0,.795,.63), V(.0,-2.2,-3.0), RIGHT*speed)
            b.step(.012)
            return b.v.z
        }
        assertTrue(rebound(-220.0)<rebound(180.0))
    }

    @Test fun noContactChatterOrEnergyBlowup() {
        val b = Ball(center-BACK*.03,BACK*8.0)
        var count = 0
        b.onImpact = { h,_ -> if (h==Hit.NEAR) count++ }
        repeat(20) { b.step(.001,bat) }
        assertEquals(1,count)
        assertTrue(b.spin.length()<=630 && b.v.length()<=23)
    }

    @Test fun quaternionSignDoesNotCreateAnArtificialSwing() {
        val inverted = Pose(center,Q(w= -1.0))
        val s = Swing(still,inverted,.001)
        assertEquals(ZERO,s.omega)
        assertEquals(BACK,s.at(.0005).q.normal())
    }
}
