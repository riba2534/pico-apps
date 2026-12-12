package com.riba2534.neonharbor

import org.junit.Assert.*
import org.junit.Test

class PanelTimeTest {
    private val t = 1_000_000_000L
    private val panel = Panel.MAP
    private fun active(mask: Int) = PanelPress().apply {
        headSample(t,true)
        handSample(t,mask)
        beforeQueue(t,true,mask,mask)
    }

    @Test fun lateReleaseAndDelayedDownDoNotBecomeFreshOnDelivery() {
        for (mask in 0..3) {
            val p = active(mask)
            p.begin(panel,t)
            for (i in 1..9) {
                val now = t+i*11_111_111L
                p.handSample(now,mask)
                p.beforeQueue(now,true,mask,mask)
            }
            assertFalse(p.end(panel,t+105_000_000))
            val now = t+111_111_110
            p.headSample(now,true)
            p.beforeQueue(now,true,mask,mask)
            assertFalse(p.current(p.ticket(panel,now),now))
            p.begin(panel,now,6) // A pointer event that occurred during the gap.
            assertFalse(p.end(panel,now))
            p.begin(panel,now)
            assertTrue(p.end(panel,now))
            assertTrue(p.current(p.ticket(panel,now),now))
        }
    }

    @Test fun aRecoveredSampleCannotHideAGapBeforeOrAfterQueueing() {
        for (hz in listOf(60,72,90,120)) for (mask in 0..3) for (queued in listOf(false,true))
            for (lost in listOf(0,1,2,3)) {
                val p = active(mask)
                p.begin(panel,t)
                val ticket = if (queued) {
                    assertTrue(p.end(panel,t))
                    p.ticket(panel,t)
                } else -1L
                val now = t+1_000_000_000L/hz
                if (lost==0) p.headSample(t+1,false)
                else p.handSample(t+1,mask and lost.inv())
                p.headSample(now,true)
                p.handSample(now,mask)
                val sides = p.beforeQueue(now,true,mask,mask)
                assertEquals(if (lost==0) 3 else mask and lost,sides)
                val valid = lost!=0 && mask and lost==0
                assertEquals(valid,if (queued) p.current(ticket,now) else p.end(panel,now))
                p.begin(panel,now)
                assertTrue(p.end(panel,now))
                assertTrue(p.current(p.ticket(panel,now),now))
            }
    }

    @Test fun aHandThatOnlyAppearedBetweenUpdatesCannotTimeOutSilently() {
        for (mask in 1..3) {
            val p = active(0)
            p.begin(panel,t)
            p.handSample(t+1,mask)
            assertTrue(p.end(panel,t+2))
            val queued = p.ticket(panel,t+2)
            val now = t+TRACKING_LIMIT_NS+2
            p.headSample(t+3,true)
            p.headSample(now,true)
            assertEquals(mask,p.beforeQueue(now,true,0,0))
            assertFalse(p.current(queued,now))
            p.begin(panel,now)
            assertTrue(p.end(panel,now))
            assertTrue(p.current(p.ticket(panel,now),now))
        }
    }

    @Test fun sourceAgeIsInclusiveEvenWhenNoUpdateSeesTheTimeout() {
        for (mask in 0..3) for (head in listOf(false,true)) for (extra in 0L..1L) {
            val p = active(mask)
            p.begin(panel,t)
            val now = t + TRACKING_LIMIT_NS + extra
            if (head) p.handSample(t+1,mask) else p.headSample(t+1,true)
            val valid = extra==0L || (!head && mask==0)
            assertEquals(valid,p.end(panel,now))
            val ticket = p.ticket(panel,now)
            p.headSample(now,true)
            p.handSample(now,mask)
            p.beforeQueue(now,true,mask,mask)
            assertEquals(valid,p.current(ticket,now))
        }
    }
}
