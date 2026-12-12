package com.riba2534.skycoaster

import com.riba2534.skycoaster.model.*
import org.junit.Assert.*
import org.junit.Test

class ShutterTest {
    @Test fun edgesDoNotWaitForMeterTick() {
        for(fast in listOf(false,true)) {
            val r=Ride(Track())
            val shutter=Shutter()
            assertFalse(shutter.changed(r))
            if(fast) r.toggleMode()
            r.toggleChallenge()
            r.start()
            var label=""
            var ticks=0
            var updates=0
            var openings=0
            var hit=false
            while(r.moving && ticks<18000) {
                if(r.next==1 && r.canCapture) {
                    assertTrue(r.shoot()>0)
                    hit=true
                }
                r.tick(1.0/90,true,true,false)
                val edge=shutter.changed(r)
                if(edge || ticks%10==0) {
                    if(label!="现在拍摄" && r.canCapture) openings++
                    label=shutter.label(r)
                    updates++
                }
                assertEquals(r.canCapture,label=="现在拍摄")
                assertFalse(shutter.changed(r))
                if(hit) { assertTrue(label.startsWith("捕获")); hit=false }
                ticks++
            }
            assertEquals(Phase.RESULT,r.phase)
            assertEquals(12,openings)
            assertEquals(1,r.hits)
            assertTrue(updates<ticks/8)
        }
    }

    @Test fun earlyShotOnlyReopensWhenItCanScore() {
        val r=Ride(Track())
        val shutter=Shutter()
        r.toggleChallenge()
        r.start()
        while(r.gap>r.window+.15) r.tick(.01,true,true,false)
        assertEquals(0,r.shoot())
        repeat(40) { r.tick(.01,true,true,false) }
        assertTrue(r.ready)
        assertFalse(r.canCapture)
        assertEquals("稍早了",shutter.label(r))
        repeat(10) { r.tick(.01,true,true,false) }
        assertEquals("现在拍摄",shutter.label(r))
        assertTrue(r.shoot()>0)
        assertFalse(r.canCapture)
    }
}
