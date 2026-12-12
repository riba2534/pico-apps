package com.riba2534.skycoaster

import com.riba2534.skycoaster.model.Mode
import com.riba2534.skycoaster.model.Phase
import com.riba2534.skycoaster.model.Ride
import com.riba2534.skycoaster.model.Track
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

class MotionStreamTest {
    private val slot=CaptionSlot(-.07f,.0f,.154f,.016f)
    private fun stream()=MotionStream(FloatArray(MotionStream.GLYPHS.length) { .50f })

    @Test fun reuseWriteAndRetire() {
        var uploads=0
        val s=stream()
        val data=ByteBuffer.allocate(MotionStream.COUNT*MotionStream.STRIDE).order(ByteOrder.nativeOrder())
        fun send(): Boolean { uploads++; data.clear(); return s.write(data) }
        s.draw(slot,24,12,::send)
        repeat(12) { s.draw(slot,24,12,::send) }
        assertEquals(1,uploads)
        s.draw(slot,24,46,::send)
        assertEquals(2,s.writes)
        val f=data.asFloatBuffer()
        for(i in 0 until MotionStream.COUNT) {
            assertTrue(f[i*8] in -.18f.. .04f)
            assertEquals(.003f,f[i*8+2],.000001f)
            assertTrue(f[i*8+6] in 0f..1f)
            assertTrue(f[i*8+7] in 0f.. .5f)
        }
        s.draw(slot,9,9,::send)
        assertTrue(data.array().drop(6*4*MotionStream.STRIDE).all { it==0.toByte() })
        s.clear(::send)
        s.clear(::send)
        assertEquals(4,uploads)
        assertEquals(1,s.clears)
        assertTrue(data.array().all { it==0.toByte() })
        s.draw(slot,9,9,::send)
        assertEquals(5,uploads)
        assertTrue(data.array().any { it!=0.toByte() })
    }

    @Test fun allDigitsAndBoundaries() {
        val s=MotionStream(FloatArray(MotionStream.GLYPHS.length) { i ->
            when(MotionStream.GLYPHS[i]) {
                ' ' -> .25f
                'm' -> .88f
                else -> .38f+i*.014f
            }
        })
        assertEquals(8,MotionStream.QUADS)
        val data=ByteBuffer.allocate(MotionStream.COUNT*MotionStream.STRIDE).order(ByteOrder.nativeOrder())
        val f=data.asFloatBuffer()
        for(k in 0..94) for(h in 0..99) {
            s.draw(slot,k,h) { s.write(data) }
            val run=StringBuilder()
            var edge=slot.x-slot.width*.5f-slot.em*.25f
            val n=6+(if(k>=10) 1 else 0)+(if(h>=10) 1 else 0)
            for(i in 0 until n) {
                val p=i*32
                val end=f[p+16]
                assertTrue(end>edge)
                for(j in 0..3) {
                    val v=p+j*8
                    assertEquals(if(j<2) edge else end,f[v],.0000001f)
                    if(i>0 && j<2) {
                        val previousRight=p-32+(3-j)*8
                        assertEquals(f[previousRight].toBits(),f[v].toBits())
                    }
                    assertEquals(.003f,f[v+2],0f)
                    assertEquals(f[if(j==0 || j==3) 1 else 9],f[v+1],0f)
                }
                val l=f[p+6]*MotionStream.W
                val r=f[p+16+6]*MotionStream.W
                val v=(f[p+7]+f[p+8+7])*.5f*MotionStream.H
                if(i==0 || i==n-1) {
                    assertEquals(992f,l,0f)
                    assertEquals(l,r,0f)
                    assertEquals(64f,v,0f)
                } else {
                    val face=s.faces.single { kotlin.math.abs(it.u-(l+r)*.5f)<.001f && it.v==v }
                    assertEquals(face.span,r-l,.0001f)
                    run.append(face.text)
                }
                edge=end
            }
            assertEquals(slot.x+slot.width*.5f+slot.em*.25f,edge,.0000001f)
            assertEquals("$k km/h   ·   $h m",run.toString())
            for(j in n*32 until f.capacity()) assertEquals(0f,f[j],0f)
        }
        assertEquals(9500,s.writes)
        val dst=ByteBuffer.allocate(4*MotionStream.COUNT)
        assertTrue(MotionStream.paintWhite(dst))
        assertTrue(dst.array().all { it.toInt()==-1 })
        assertEquals("0123456789km/h· ",MotionStream.GLYPHS)
    }

    @Test fun renderedRangeOverBothLoops() {
        val track=Track()
        for(mode in Mode.entries) {
            val ride=Ride(track)
            val stream=stream()
            if(mode==Mode.THRILL) ride.toggleMode()
            ride.start()
            var lo=100; var hi=0
            var bottom=100; var top=0
            var frames=0
            while(ride.moving && frames++<180*90) {
                val speed=(ride.renderedSpeed*3.6).roundToInt()
                val height=track.frame(ride.renderDistance).p.y.roundToInt()
                stream.draw(slot,speed,height) { true }
                lo=minOf(lo,speed); hi=maxOf(hi,speed)
                bottom=minOf(bottom,height); top=maxOf(top,height)
                ride.tick(1.0/90,true,true,false)
            }
            assertEquals(Phase.RESULT,ride.phase)
            assertEquals(0,lo)
            assertEquals(if(mode==Mode.CALM) 58 else 91,hi)
            assertEquals(2,bottom)
            assertEquals(55,top)
        }
    }

    @Test fun refuseInvalidReadingsAndUploadFailure() {
        val s=stream()
        for((v,h) in listOf(95 to 12,-1 to 12,24 to -1,24 to 100))
            assertTrue(runCatching { s.draw(slot,v,h) { true } }.isFailure)
        for(p in listOf(slot.copy(x=Float.NaN),slot.copy(em=0f),slot.copy(width=.02f)))
            assertTrue(runCatching { s.draw(p,24,12) { true } }.isFailure)
        assertTrue(runCatching { s.draw(slot,24,12) { false } }.isFailure)
        assertEquals(0,s.writes)
        s.draw(slot,24,12) { true }
        assertEquals(1,s.writes)
        assertTrue(runCatching { MotionStream(FloatArray(15)) }.isFailure)
        assertTrue(runCatching { MotionStream(FloatArray(16) { 1.1f }) }.isFailure)
        assertTrue(runCatching { MotionStream(FloatArray(16) { if(it>=10) .9f else .5f }) }.isFailure)
    }
}
