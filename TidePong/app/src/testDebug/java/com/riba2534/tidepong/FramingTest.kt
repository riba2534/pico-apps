package com.riba2534.tidepong

import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class FramingTest {
    private val position = V(.42,1.24,-.26)

    @Test fun onlyNamedPairsEnableFraming() {
        for (lens in Framing.entries) {
            assertEquals(lens,Framing.select(lens.view,lens.name.lowercase()))
            for (off in listOf(null,"","unknown",lens.name," "+lens.name.lowercase()))
                assertNull(Framing.select(lens.view,off))
            for (scene in Framing.entries.map { it.view }.distinct()) {
                if (scene!=lens.view) assertNull(Framing.select(scene,lens.name.lowercase()))
            }
        }
    }

    @Test fun eyeAndTargetSurviveArbitraryInitialPitchYawAndRoll() {
        for (x in listOf(-PI/2,-.55,.0,.48,PI/2)) for (y in listOf(-2.91,.0,1.4))
            for (z in listOf(-.31,.0,.21)) for (lens in Framing.entries) {
                val head = Pose(position,Q.angle(UP,y)*Q.angle(RIGHT,x)*Q.angle(BACK,z))
                val local = lens.align(head).local(head)
                assertTrue((local.p-lens.eye).length()<1e-9)
                val direction = (lens.target-lens.eye).unit()
                assertTrue((local.q.normal()+direction).length()<1e-9)
                assertEquals(.0,local.q.rotate(RIGHT).y,1e-9)
                assertTrue(local.q.rotate(UP).y>.0)
            }
    }

    @Test fun oneRigidTransformPreservesBothEyesAndLaterHeadMotion() {
        val start = Pose(position,Q.angle(UP,-.8)*Q.angle(RIGHT,.57))
        val delta = Pose(V(.17,-.06,-.12),Q.angle(UP,.44)*Q.angle(BACK,.13))
        for (lens in Framing.entries) {
            val stage = lens.align(start)
            val head = stage.local(start.transform(delta))
            val motion = stage.local(start).local(head)
            assertTrue((motion.p-delta.p).length()<1e-9)
            assertEquals(1.0,abs(motion.q.dot(delta.q)),1e-9)
            val left = head.transform(Pose(RIGHT*(-.032)))
            val right = head.transform(Pose(RIGHT*.032))
            assertEquals(.064,(right.p-left.p).length(),1e-9)
        }
    }

    @Test fun defaultAndTimingKeepTheirOriginalAnchors() {
        val head = Pose(position,Q.angle(UP,1.1)*Q.angle(RIGHT,.41)*Q.angle(BACK,.1))
        try {
            for (seat in listOf(false,true)) {
                Variant.reset()
                assertEquals(stageOrigin(head,seat),Variant.origin(head,seat))
                for (scene in listOf("serve","return","match")) {
                    Variant.configure(scene,null)
                    val original = Variant.origin(head,seat)
                    val at = if (scene=="return") V(.64,1.064,-1.61) else V(.0,1.51,1.93)
                    assertTrue((original.local(head).p-at).length()<1e-9)
                    assertEquals(UP,original.q.rotate(UP))
                    Variant.configure(scene,"net")
                    assertEquals(original,Variant.origin(head,seat))
                }
            }
        } finally {
            Variant.reset()
        }
    }
}
