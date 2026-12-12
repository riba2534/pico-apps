package com.riba2534.skycoaster

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
        for(i in 0 until 40) {
            assertTrue(f[i*8] in -.18f.. .04f)
            assertEquals(.003f,f[i*8+2],.000001f)
            assertTrue(f[i*8+6] in 0f..1f)
            assertTrue(f[i*8+7] in 0f.. .5f)
        }
        s.draw(slot,9,9,::send)
        assertTrue(data.array().drop(32*32).all { it==0.toByte() })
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
        val s=stream()
        for(k in 0..94) for(h in 0..99) s.draw(slot,k,h) { true }
        assertEquals(9500,s.writes)
        val dst=ByteBuffer.allocate(4*MotionStream.COUNT)
        assertTrue(MotionStream.paintWhite(dst))
        assertTrue(dst.array().all { it.toInt()==-1 })
        assertEquals("0123456789km/h· ",MotionStream.GLYPHS)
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
    }
}
