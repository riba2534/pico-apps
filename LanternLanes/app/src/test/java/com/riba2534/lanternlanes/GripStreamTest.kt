package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class GripStreamTest {
    private val a=Anchor(0.0,1.1,.0,1.43)

    private fun hand(t: Double)=Hand(.072,.73,1.01-1.31*t,Rotation(z=sin(.7*t),w=cos(.7*t)))

    /** 旧实现的反例，每次游戏更新只采最后的位姿。 */
    @Test fun oncePerFrameLosesTheLowRateSwing() {
        for(hz in 15..17) for(side in 0..1) {
            val g=Game()
            for(i in 0..5) {
                val t=i.toDouble()/hz
                g.grip(side,hand(floor(t*90)/90),t,i<5,i==0)
            }
            assertNull(g.shot)
            assertEquals(Phase.READY,g.stage)
        }
        println("旧采样反例 15、16、17 Hz 每帧仅取最后一点，左右手 6 次全部取消")
    }

    @Test fun ninetyHzPosesSurviveSlowUpdates() {
        for(hz in listOf(15,16,17,18,30,90)) {
            var count=0
            for(side in 0..1) for(seated in listOf(false,true))
                for(jitter in listOf(false,true)) for(stall in 0..2) {
                    val stream=GripStream()
                    val g=Game()
                    g.seated=seated
                    var next=.004
                    var release: Double?=null
                    fun frame(t: Double) {
                        if(stall==1 && t in 0.19..0.31 || stall==2 && t in 0.29..0.399) return
                        val at=stream.drain(g,a,t)
                        if(at!=null) {
                            assertNull(release)
                            release=at
                        }
                    }
                    for(i in 0..51) {
                        val t=i/90.0+if(jitter) .0013*sin(i*1.7) else .0
                        while(next<t) {
                            frame(next)
                            next+=1.0/hz
                        }
                        // 松手后立即反向并大幅换位，不能污染这一次出球。
                        stream.pose(side,if(i<=27) hand(t) else Hand(-.32,.93,1.23),t)
                        stream.button(side,i<27,t+.00001)
                    }
                    val last=.30+if(jitter) .0013*sin(27*1.7) else 0.0
                    assertNotNull("$hz $side $jitter $stall",g.shot)
                    val shot=g.shot!!
                    assertEquals(last+.00001,release!!,1e-9)
                    assertEquals(hand(last).z,shot.z,1e-9)
                    assertEquals(1.4,shot.spin,1e-7)
                    assertEquals(if(seated) 8.2 else 5.7855,shot.speed,1e-7)
                    assertEquals(seated,shot.assist)
                    count++
                }
            println("90 Hz 姿态 → $hz Hz 更新，左右手、坐姿、抖动、松手前后停顿 $count 组，速度和旋转一致")
        }
    }

    private fun held(g: Game,stream: GripStream) {
        for(i in 0..10) {
            stream.pose(0,hand(i*.01),i*.01)
            stream.button(0,true,i*.01)
        }
        stream.drain(g,a,.10)
        assertEquals(Phase.HELD,g.stage)
    }

    @Test fun entireSwingBetweenUpdatesKeepsItsReleaseEdge() {
        for(side in 0..1) {
            val stream=GripStream()
            val g=Game()
            stream.button(side,true,.0)
            for(i in 1..7) stream.pose(side,hand(i/90.0),i/90.0)
            stream.button(side,false,.08)
            stream.pose(side,Hand(.47,.4,-.14),.09)
            stream.button(side,true,.10)
            assertEquals(.08,stream.drain(g,a,.13)!!,.0)
            assertEquals(5.7855,g.shot!!.speed,1e-7)
            assertEquals(hand(7/90.0).z,g.shot!!.z,1e-9)
            assertEquals(Phase.ROLL,g.stage)
            assertEquals(side,g.gripHand)
        }
    }

    @Test fun lostJumpStaleOrOverflowRequiresNewPress() {
        for(problem in 0..6) {
            val stream=GripStream()
            val g=Game()
            held(g,stream)
            when(problem) {
                0 -> stream.pose(0,null,.11)
                1 -> stream.pose(0,Hand(.7,.9,.12),.11)
                2 -> stream.pose(0,hand(.205),.205)
                3 -> stream.button(0,false,.16)
                4 -> stream.button(0,false,.101)
                5 -> repeat(180) {
                    stream.pose(0,hand(.11+it*.001),.11+it*.001)
                    stream.button(0,true,.11+it*.001)
                }
                else -> stream.button(0,true,.29)
            }
            stream.drain(g,a,.30)
            assertNull(g.shot)
            assertEquals(Phase.READY,g.stage)
            for(i in 31..43) stream.pose(0,hand(i*.01),i*.01)
            stream.button(0,false,.431)
            stream.drain(g,a,.45)
            assertNull(g.shot)
        }
    }

    @Test fun cannotTransferAStrokeOrRetainItAcrossPause() {
        val stream=GripStream()
        val g=Game()
        held(g,stream)
        stream.pose(1,hand(.11),.11)
        stream.button(1,true,.11)
        stream.pose(0,null,.115)
        for(i in 12..21) stream.pose(1,hand(i*.01),i*.01)
        stream.button(1,false,.211)
        stream.drain(g,a,.22)
        assertNull(g.shot)
        assertEquals(Phase.READY,g.stage)
        stream.button(0,false,.222)
        for(i in 23..34) {
            stream.pose(0,hand(i*.01),i*.01)
            stream.button(0,true,i*.01)
        }
        stream.drain(g,a,.34)
        assertEquals(Phase.HELD,g.stage)
        stream.button(0,false,.341)
        stream.discard()
        g.pause(true)
        g.pause(false)
        stream.drain(g,a,.41)
        assertNull(g.shot)
        assertEquals(Phase.READY,g.stage)
    }
}
