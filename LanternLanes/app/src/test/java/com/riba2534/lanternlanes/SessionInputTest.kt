package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import org.junit.Assert.*
import org.junit.Test

/** 和 Session 一样按回调顺序先缓存位姿与按钮，再按应用更新频率消费。 */
class SessionInputTest {
    private class Input(val side: Int) {
        val g=Game()
        val queue=GripStream()
        val pad=Pad(side,queue)
        val a=Anchor(.0,.0,.0,1.45)
        var shots=0
        fun update(t: Double) {
            pad.drain(t)
            if (pad.pause) {
                g.pause(!g.paused)
                return
            }
            val ready=g.stage==Phase.READY
            if (queue.drain(g,a,t)!=null) shots++
            if(ready && pad.aim) g.assist(side)
        }
        fun sample(i: Int,z: Double,pressed: Boolean,divisor: Int=1) {
            val t=1+i/90.0
            pad.sample(Hand(.0,.73,z-1.1),t)
            pad.button(if (pressed) 1 else 0,.0,t)
            if (i%divisor==0) update(t)
        }
        fun start(divisor: Int=1) {
            for(i in 0..18) sample(i,.96-i*.02,true,divisor)
            assertEquals(Phase.HELD,g.stage)
        }
        fun unscored() {
            repeat(720) { g.tick(1.0/90) }
            assertNull(g.shot)
            assertEquals(0,shots)
            assertFalse(g.match.card.assisted)
            assertTrue(g.match.card.current.isEmpty())
            assertEquals(Phase.READY,g.stage)
        }
    }

    @Test fun staleAssistDoesNotCrossFocusOrResume() {
        for(side in 0..1) with(Input(side)) {
            start()
            pad.button(3,.0,1.202)
            g.pause(true)
            pad.clear()
            queue.discard()
            pad.sample(Hand(.0,.73,-.50),3.202)
            pad.button(4,.0,3.202)
            update(3.202)
            assertTrue(pad.pause && !pad.aim && !g.paused)
            unscored()
            pad.button(0,.0,3.21)
            pad.button(2,.0,3.22)
            update(3.22)
            assertTrue(pad.aim && g.shot!!.assist)
            assertEquals(7.1,g.shot!!.speed,.0)
        }
    }

    @Test fun assistEdgeExpiresOnDisconnectOrLongGap() {
        for(side in 0..1) for(lost in listOf(false,true)) with(Input(side)) {
            val h=Hand(.0,.73,-.5)
            pad.sample(h,1.0)
            pad.button(2,.0,1.0)
            if(lost) pad.sample(null,1.005)
            val t=if(lost) 1.01 else 3.0
            pad.sample(h,t)
            pad.button(0,.0,t)
            update(t)
            assertFalse(pad.aim)
            unscored()
        }
    }

    @Test fun sixMissingPosesCannotCreateAnAssistedThrow() {
        for(side in 0..1) with(Input(side)) {
            start()
            for(i in 19..24) {
                val t=1+i/90.0
                pad.button(if(i<24) 1 else 0,.0,t)
                update(t)
            }
            unscored()
        }
    }

    @Test fun stoppedOrReversedLastThreePosesCancel() {
        for(side in 0..1) for(reverse in listOf(false,true)) with(Input(side)) {
            start()
            for(i in 19..21) sample(i,.60+if(reverse) (i-18)*.02 else .0,i<21)
            unscored()
        }
    }

    @Test fun releaseAtNineteenAndRegripAtTwentyOneAreOrdered() {
        for(side in 0..1) for(divisor in listOf(1,3)) for(regrip in listOf(false,true))
            for(follow in listOf(-.02,.0,.02)) with(Input(side)) {
            start(divisor)
            sample(19,.58,false,divisor)
            sample(20,.58+follow,false,divisor)
            sample(21,.58+2*follow,regrip,divisor)
            assertEquals(Phase.ROLL,g.stage)
            assertEquals(1,shots)
            assertEquals(6.79,g.shot!!.speed,1e-8)
            assertEquals(.58,g.shot!!.z,1e-8)
            repeat(720) { g.tick(1.0/90) }
            assertEquals(listOf(6),g.match.card.current)
            assertFalse(g.match.card.assisted)
            assertEquals(Phase.READY,g.stage)
            println("手 $side 更新 ${90/divisor} Hz 第 19 帧松握 随摆 $follow 第 21 帧重握 $regrip 实投一次 6 瓶")
        }
    }
}
