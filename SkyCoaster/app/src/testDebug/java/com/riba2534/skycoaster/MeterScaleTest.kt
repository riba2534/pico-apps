package com.riba2534.skycoaster

import org.junit.Assert.*
import org.junit.Test

class MeterScaleTest {
    private fun slot(w: Int=1114,h: Int=122,em: Float=30f,ratio: Float=.0005f)=
        CaptionLayout(w,h,-251f,0f,236,em) { it*ratio }

    @Test fun attachmentCanHaveNoModelBounds() {
        val scale=MeterScale()
        val current=scale.resolve(slot())!!
        assertEquals("ok",scale.status)
        assertEquals(-.1255f,current.x,.00001f)
        assertEquals(.118f,current.width,.00001f)
        assertEquals(.015f,current.em,.00001f)
        assertEquals("empty,0x0,0,0",MeterScale.box(0f,0f,0f,0f))
        assertTrue(MeterScale.box(.557f,.061f,.02f,0f).startsWith("center,"))
        assertTrue(MeterScale.box(.557f,.18f,0f,0f).startsWith("ratio,"))
        assertTrue(MeterScale.box(.3f,.033f,0f,0f).startsWith("width,"))
    }

    @Test fun lateFirstLayoutAndDelayedConversion() {
        val scale=MeterScale()
        var ratio=0f
        val measurement=CaptionLayout(1114,122,0f,0f,236,30f) { it*ratio }
        repeat(11) { assertNull(scale.resolve(null)) }
        assertNull(scale.resolve(slot(h=0)))
        assertEquals("layout",scale.status)
        repeat(11) { assertNull(scale.resolve(measurement)) }
        assertEquals("empty",scale.status)
        ratio=.0005f
        assertNotNull(scale.resolve(measurement))
        assertEquals("ok",scale.status)
        assertEquals(24,scale.attempts)
    }

    @Test fun rejectBrokenScaleProjectionAndFont() {
        val scale=MeterScale()
        for((bad,why) in listOf(slot(ratio=Float.NaN) to "invalid",slot(ratio=-1f) to "invalid",
            slot(ratio=.0001f) to "width",slot(h=600) to "ratio",slot(em=0f) to "slot")) {
            assertNull(scale.resolve(bad))
            assertEquals(why,scale.status)
        }
        assertNotNull(scale.resolve(slot()))
        assertEquals("ok",scale.status)
    }

    @Test fun oversizedGlyphsAreNotAnUploadFailure() {
        val stream=MotionStream(FloatArray(MotionStream.GLYPHS.length) { .5f })
        val bounds=MeterScale().resolve(slot())!!
        val error=runCatching { stream.draw(bounds,24,46) { error("unexpected upload") } }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals(0,stream.writes)
    }
}
