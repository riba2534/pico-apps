package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

internal object Fixture {
    val assets=File("src/main/assets")
    val archive by lazy { Archive(File(assets,"studio.pf").inputStream()) }
    val pads get()=archive.pads
    val bank by lazy { Bank() }
    fun game(pick: Selection=Selection(), setup: Setup=Setup()): Session {
        val t=Take(Chart(pick,setup.single),setup)
        return Session(t,setup.layout(pads),Mix(t.chart,bank))
    }
}

class ContactTest {
    private val pads=Fixture.pads
    private val snare=pads[1]
    private val stick=Stick(0,pads)
    private fun pose(pad: Pad, h: Float, x: Float=0f): Pose {
        val tip=pad.center+pad.normal*h+P(x,0f,0f)
        return Pose(tip+P(0f,.1f,.23f),tip)
    }
    private fun feed(ms: Long,h: Float,x: Float=0f, pad: Pad=snare) =
        stick.feed(pose(pad,h,x),ms*1_000_000,ms*MS)

    @Test fun packetTopologyFiniteAndBounded() {
        val parts=Fixture.archive.meshes
        assertEquals(5,pads.size)
        assertEquals(parts.size,parts.map{it.name}.toSet().size)
        for(m in parts) {
            val buf=ByteBuffer.wrap(m.data).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(m.offset)
            repeat(m.vertices) {
                val x=buf.float
                val y=buf.float
                val z=buf.float
                assertTrue(x in m.lo.x..m.hi.x && y in m.lo.y..m.hi.y && z in m.lo.z..m.hi.z)
                repeat(3) { assertTrue(buf.float.isFinite()) }
                repeat(6) { assertTrue(buf.float in 0f..1f) }
            }
            repeat(m.indices) { assertTrue(buf.int in 0 until m.vertices) }
        }
        println("geometry vertices=${parts.sumOf { it.vertices }} triangles=${parts.sumOf { it.indices/3 }}")
    }

    @Test fun modelAndPadsShareRadius() {
        for(pad in pads) {
            val m=Fixture.archive.meshes.single { it.name=="face${pad.id}" }
            assertEquals(pad.radius,m.hi.x,1e-5f)
            assertEquals(-pad.radius,m.lo.x,1e-5f)
            assertTrue(abs(m.lo.y)<.01f)
        }
        val atlas=ByteBuffer.wrap(File(Fixture.assets,"surfaces.png").readBytes()).order(ByteOrder.BIG_ENDIAN)
        assertEquals(2048,atlas.getInt(16))
        assertEquals(2048,atlas.getInt(20))
    }

    @Test fun tiltedLocalPlane() {
        for(pad in pads) {
            stick.lost()
            feed(2,.10f,.082f,pad)
            assertEquals(pad.id,feed(33,-.034f,.082f,pad)?.pad)
            assertTrue(pad.distance(stick.shown!!.tip)>.008f)
        }
    }

    @Test fun interpolatesSweptCrossingAcrossFrameDrop() {
        feed(1,.109f)
        val hit=feed(101,-.091f)!!
        assertTrue(abs(hit.frame-51*MS)<=1)
        println("sweep start=1ms stop=101ms hit=${hit.frame}f")
    }

    @Test fun firstPoseBelowSurfaceDoesNotHit() {
        assertNull(feed(1,-.05f))
        assertNull(feed(10,-.09f))
        assertNull(feed(22,.02f))
        assertNull(feed(32,0f))
    }

    @Test fun overtravelStopsDisplayedGripAndTipOnly() {
        feed(1,.065f)
        val low=snare.center-snare.normal*.12f
        val hit=stick.feed(Pose(low,low+P(.045f,0f,0f)),48_000_000L,2304L)
        assertNotNull(hit)
        val draw=stick.shown!!
        assertTrue(snare.distance(draw.grip)>.008f)
        assertTrue(snare.distance(draw.tip)>.008f)
        assertNull(stick.feed(Pose(low,low),59_000_000L,2832L))
    }

    @Test fun debounceWhilePressed() {
        feed(1,.1f)
        assertNotNull(feed(30,-.14f))
        for(i in 1..50) {
            assertNull(feed(30L+i*10,if(i%2==0) .015f else -.006f))
            assertTrue(snare.distance(stick.shown!!.tip)>.008f)
        }
    }

    @Test fun rollsNeedLiftAndReset() {
        for(i in 0..29) {
            val t=1L+i*54
            assertNull(feed(t,.062f))
            assertNotNull(feed(t+20,-.003f))
        }
    }

    @Test fun tangentialRubAndOutsideMiss() {
        feed(1,.082f,snare.radius+.011f)
        assertNull(feed(30,0f,snare.radius+.011f))
        feed(60,.031f)
        assertNull(feed(80,.031f,.052f))
    }

    @Test fun glancingRimReducesForce() {
        feed(1,.08f)
        val solid=feed(41,-.02f)!!
        feed(81,.08f,snare.radius+.001f)
        val edge=feed(121,-.02f,snare.radius+.001f)!!
        assertTrue(edge.edge && edge.force<solid.force)
    }

    @Test fun velocityProducesDynamics() {
        feed(1,.064f)
        val fast=feed(20,-.022f)!!
        feed(70,.064f)
        val light=feed(199,-.022f)!!
        assertTrue(fast.force>light.force*2)
    }

    @Test fun crossedDrumsNeedNoOldLaneReset() {
        feed(1,.08f)
        assertEquals(1,feed(31,0f)!!.pad)
        feed(92,.1f,pad=pads[3])
        assertEquals(3,feed(119,-.06f,pad=pads[3])!!.pad)
        println("cross lanes=1,3 times=31,119")
    }

    @Test fun otherHandSameInstant() {
        val right=Stick(1,pads)
        feed(1,.07f)
        right.feed(pose(snare,.07f),1_000_000L,MS.toLong())
        val l=feed(38,-.01f)!!
        val r=right.feed(pose(snare,-.01f),38_000_000L,38L*MS)!!
        assertEquals(l.frame,r.frame)
        assertNotEquals(l.hand,r.hand)
    }

    @Test fun resetOnRelocalizationAndStalePose() {
        feed(1,.05f)
        assertNull(feed(250,-.12f))
        feed(280,.1f)
        stick.lost()
        assertNull(feed(306,-.02f))
        feed(350,.05f)
        assertNull(feed(355,-.55f))
        assertNull(feed(370,Float.NaN))
        assertNull(stick.shown)
    }

    @Test fun translationMirrorAndCompactScale() {
        val setup=Setup(P(.08f,.05f,.06f),.8f,true)
        val mapped=setup.layout(pads)
        assertTrue(mapped.first().center.x>mapped.last().center.x)
        assertEquals(snare.radius*.8f,mapped[1].radius,1e-6f)
        assertTrue(mapped[1].center.y>snare.center.y)
        assertTrue(mapped[1].center.z>snare.center.z)
    }
}
