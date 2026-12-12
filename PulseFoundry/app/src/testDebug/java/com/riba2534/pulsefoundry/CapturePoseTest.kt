package com.riba2534.pulsefoundry

import com.pico.spatial.core.ecs.Entity
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*

class CapturePoseTest {
    private val origin=P(.27f,1.32f,-.19f)
    private val roll=Orientation(0f,0f,sin(.041f),cos(.041f))
    private val eye=CapturePose(origin,Orientation.direction(-4.17f,18.35f)*roll)
    private val seat=CapturePose.views.getValue("seat")

    private fun cameraPoint(from: CapturePose, room: CapturePose, point: P)=
        from.rotation.inverse().apply(room.point(point)-from.at)

    private fun inside(v: P,focal: Float=1440f) =
        v.z<-.015f && abs(focal*v.x/v.z)<1280 && abs(focal*v.y/v.z)<720

    private fun close(a: P,b: P) {
        assertTrue("$a != $b",(a-b).norm2()<1e-11f)
    }

    @Test fun originalUpwardAngleMissesKitAndCorrectedPoseFramesEveryHead() {
        val original=CapturePose(origin,Orientation.direction(0f,0f))
        val corrected=eye.room(seat)
        val old=Fixture.pads.count { inside(cameraPoint(eye,original,it.center)) }
        val now=Fixture.pads.count { inside(cameraPoint(eye,corrected,it.center)) }
        assertEquals(0,old)
        assertEquals(5,now)
        for(pad in Fixture.pads) for(i in 0..63) {
            val angle=i*2*PI/64
            val edge=P(cos(angle).toFloat(),0f,sin(angle).toFloat())*pad.radius
            val point=pad.center+Orientation.direction(0f,pad.pitch*180f/PI.toFloat()).apply(edge)
            assertTrue(inside(cameraPoint(eye,corrected,point),1560f))
        }
        println("camera originalHeads=$old correctedHeads=$now rimSamples=320 focal=1560")
    }

    @Test fun oneInitialEyeForAllViewsAndNoHeadLock() {
        for(tilt in listOf(-30f,0f,18.35f,42f)) for(yaw in listOf(-170f,0f,67f)) {
            val first=CapturePose(origin,Orientation.direction(yaw,tilt)*roll)
            for(view in CapturePose.views.values) {
                val room=first.room(view)
                close(first.at,room.point(view.at))
                for(p in Fixture.pads) {
                    close(view.rotation.inverse().apply(p.center-view.at),cameraPoint(first,room,p.center))
                }
                val shifted=first.copy(at=first.at+first.rotation.apply(P(.07f,0f,0f)))
                val point=Fixture.pads[1].center
                close(P(-.07f,0f,0f),cameraPoint(shifted,room,point)-cameraPoint(first,room,point))
            }
        }
        println("camera initialPoses=12 views=4 parallaxMm=70")
    }

    @Test fun closeUpsAndPanelsFitTheSameFrame() {
        for((name,lane) in listOf("skin" to 1,"brass" to 4)) {
            val center=cameraPoint(eye,eye.room(CapturePose.views.getValue(name)),Fixture.pads[lane].center)
            assertTrue(inside(center))
            assertTrue(abs(center.x/center.z)<.06f && abs(center.y/center.z)<.08f)
        }
        for(offset in listOf(CapturePose.desk,CapturePose.meter)) {
            val panel=eye.panel(offset)
            for(x in listOf(-.23f,.23f)) for(y in listOf(-.16f,.16f)) {
                val p=cameraPoint(eye,panel,P(x,y,0f))
                assertTrue(inside(p,1560f))
                assertTrue(720f+1440f*p.y/p.z<540f)
            }
        }
    }

    @Test fun sampledChordAndScoreHaveVisibleSticksAndCues() {
        val game=Fixture.game(Selection(song=2,hard=true))
        val replay=Showcase(true)
        val room=eye.room(seat)
        for((frame,score) in listOf(104448L to 410,397848L to 3575)) {
            replay.tick(game,frame)
            game.advance(frame)
            assertEquals(score,game.take.points)
            var cues=0
            game.cues(frame) { _,point ->
                assertTrue(inside(cameraPoint(eye,room,point),1560f))
                cues++
            }
            assertTrue(cues>=2)
            for(i in 0..1) {
                val pose=game.display(i,frame)!!
                for(p in listOf(pose.grip,pose.tip)) assertTrue(inside(cameraPoint(eye,room,p),1560f))
            }
            println("camera frame=$frame score=$score combo=${game.take.combo} sticks=2 cues=$cues")
        }
    }

    @Test fun invalidReadingsCannotSetAnEye() {
        val unit=Orientation.direction(0f,0f)
        assertNull(CapturePose.initial(P(Float.NaN,0f,0f),unit))
        assertNull(CapturePose.initial(origin,Orientation(0f,0f,0f,0f)))
        assertNull(CapturePose.initial(origin,unit.copy(x=Float.NaN)))
        assertEquals(unit,CapturePose.initial(origin,unit.copy(w=.98f))?.rotation)
    }

    @Test fun privateStageHandlesAndManualCameraAreUnchanged() {
        for((field,type) in mapOf("room" to Room::class.java,"control" to Entity::class.java,"meter" to Entity::class.java)) {
            assertEquals(type,Studio::class.java.getDeclaredField(field).type)
        }
        assertEquals(P.ZERO,camera(0))
        assertEquals(P(.46f,.11f,.73f),camera(1))
        assertEquals(P(-.118f,-.31f,-.048f),camera(2))
        assertEquals(P(.343f,-.142f,-.245f),camera(3))
        assertEquals(P(-.8f,.21f,-1.48f),camera(4))
    }

    @Test fun exportProjectionForOfflineChecks() {
        val lines=CapturePose.views.map { (name,lens) ->
            val p=lens.at
            val q=lens.rotation
            "$name ${p.x} ${p.y} ${p.z} ${q.x} ${q.y} ${q.z} ${q.w}"
        }
        assertEquals(4,lines.size)
        System.getenv("PULSE_EVIDENCE")?.let {
            File(it,"camera-lenses.txt").writeText(lines.joinToString("\n")+"\n")
        }
    }
}
