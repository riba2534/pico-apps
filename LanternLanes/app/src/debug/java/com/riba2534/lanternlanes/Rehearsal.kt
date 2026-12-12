package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*

/** 调试源码集专用，所有球的实际落点和碰撞结果都由游戏计算。 */
internal object Rehearsal {
    enum class Stop(val title: String) {
        RELEASE("出手"), ROLL("近瓶"), FIRST("第一撞"), CHAIN("连倒"), PIT("落瓶"),
        SWEEP("扫瓶"), RETURN("回球"), GUTTER("球沟")
    }

    fun bowl(g: Game, gutter: Boolean=false, side: Int=1) {
        val seated=g.seated
        g.seated=false
        val stream=GripStream()
        val anchor=Anchor(.0,.0,.0,1.45)
        for(i in 0..12) {
            val d=(12-i)/90.0*(7.1-3.1)/2.05
            val x=if (gutter) .35-d*.65 else .072-d*.072*.032/.095
            stream.pose(side,Hand(x,.73,.60+d-1.1),i/90.0)
            stream.button(side,i<12,i/90.0)
            if(i%6==0) stream.drain(g,anchor,i/90.0,assisted=true)
        }
        g.seated=seated
    }

    fun finish(g: Game) {
        g.restart(Mode.SOLO)
        repeat(12) {
            if (g.stage!=Phase.READY) return
            bowl(g,side=g.match.frame%2)
            for (step in 1..900) {
                g.tick(1.0/90)
                if (g.stage==Phase.READY || g.stage==Phase.DONE) break
            }
        }
    }

    fun freeze(g: Game, stop: Stop) {
        g.restart(Mode.SOLO)
        bowl(g,stop==Stop.GUTTER)
        var chain=-1
        for(frame in 1..720) {
            g.tick(1.0/90)
            if (chain<0 && g.lane.pinContacts>=3) chain=frame
            if (when(stop) {
                    Stop.RELEASE -> frame>=9
                    Stop.ROLL -> g.lane.z<= -17.96
                    Stop.FIRST -> g.lane.ballContacts>0
                    Stop.CHAIN -> chain>=0 && frame>=chain+4
                    Stop.PIT -> g.lane.y<= -.17
                    Stop.SWEEP -> g.stage==Phase.SWEEP && g.timer>=.45
                    Stop.RETURN -> g.stage==Phase.SWEEP && g.timer>=1.05
                    Stop.GUTTER -> g.lane.gutter && g.lane.z<= -16.5
                }) break
        }
        g.lane.impact=.0
        g.pause(true)
    }
}

/** 固定容量，采样时不排序、不格式化、不写日志。段尾按原始时间顺序输出。 */
internal class Capture {
    private val samples=LongArray(8192*4)
    private val stages=IntArray(8192)
    var count=0
        private set
    private var first=0L
    var wall=0L
        private set

    private fun ns(t: Double)=(t*1e9).toLong()

    fun frame(t: Double,dt: Double,sdk: Double,cpu: Double,stage: Phase): Boolean {
        if (count==stages.size) return true
        val i=count*4
        if (count==0) first=ns(t-dt)
        wall=ns(t)-first
        samples[i]=ns(t)
        samples[i+1]=ns(dt)
        samples[i+2]=ns(sdk)
        samples[i+3]=ns(cpu)
        stages[count++]=stage.ordinal
        return wall>=30_000_000_000L || count==stages.size
    }

    fun export(write: (String)->Unit) {
        write("begin t0Ns=$first samples=$count spanNs=$wall submitted=unknown")
        for (start in 0 until count step 32) {
            val end=minOf(count,start+32)
            write(buildString {
                append("offset=").append(start)
                for (i in start until end) {
                    append(' ').append(stages[i])
                    for (j in 0..3) append(',').append(samples[i*4+j])
                }
            })
        }
        write("end t0Ns=$first samples=$count")
    }
}
