package com.riba2534.lanternlanes

import android.content.Context
import android.util.Log
import com.riba2534.lanternlanes.game.*
import kotlin.math.max

internal fun createSession(context: Context): Session = DebugSession(context)

internal interface FrameObserver {
    val playing: Boolean
    fun before()
    fun after(start: Double, dt: Double, runtime: Double, cost: Double, phase: Phase)
    fun stop()
}

/** 取景和计时只接在调试版的比赛循环上。真实输入与比赛更新沿用 Session。 */
internal class DebugSession(context: Context) : Session(context) {
    var observer: FrameObserver?=null
    var alternateView=false
    private val timing=LaneTiming { Log.i("LanternTiming",it) }
    // 取景、合成和计时直接创建新的比赛。即使失焦中止回放，也不能把它们写入个人榜。
    private var playerMatch=game.match

    override val playerTurn get()=observer?.playing!=true
    override val acceptsInput get()=!alternateView && playerTurn

    override fun recenter() {
        observer?.stop()
        super.recenter()
        alternateView=false
    }

    override fun lifecycle(active: Boolean,focus: Boolean) {
        if (!active || !focus) {
            observer?.stop()
            timing.reset()
        }
        super.lifecycle(active,focus)
    }

    override fun toggle() {
        observer?.stop()
        super.toggle()
    }

    override fun restart(mode: Mode) {
        observer?.stop()
        super.restart(mode)
        playerMatch=game.match
        if (alternateView) recenter()
    }

    override fun save() {
        if (game.match===playerMatch) super.save()
    }

    override fun advance(scene: World,now: Double,dt: Double,released: Double?,runtimeDt: Double) {
        observer?.before()
        val phase=game.stage
        super.advance(scene,now,dt,released,runtimeDt)
        if (game.paused || dt<=0.0) {
            timing.reset()
            return
        }
        val cost=seconds()-now
        val current=observer
        if (current?.playing==true) {
            current.after(now,dt,runtimeDt,cost,phase)
            timing.reset()
        } else timing.frame(now,dt,runtimeDt,cost,phase)
    }
}

/** 分段统计更新起点间隔和应用耗时，独立计时的原始样本由 Capture 保存。 */
internal class LaneTiming(private val write: (String)->Unit) {
    private var start=0.0
    private var maximum=.0
    private var cpu=.0
    private var raw=.0
    private var frames=0
    private var late=0
    private var previousPhase: Phase?=null
    private val intervals=DoubleArray(2048)

    fun reset() { frames=0 }

    fun frame(now: Double,dt: Double,runtimeDt: Double,cost: Double,phase: Phase) {
        if (phase!=previousPhase && frames>0) flush(now-dt)
        previousPhase=phase
        if (frames==0) {
            start=now-dt
            maximum=.0; cpu=.0; raw=.0; late=0
        }
        intervals[frames]=dt*1000
        frames++
        maximum=max(maximum,dt)
        raw+=runtimeDt
        cpu+=cost
        if(dt>.013) late++
        if (now-start>=5 || frames==intervals.size) flush(now)
    }

    private fun flush(end: Double) {
        intervals.sort(0,frames)
        write("phase=$previousPhase frames=$frames wallSec=${end-start} "+
            "medianMs=${intervals[frames/2]} p95Ms=${intervals[frames*95/100]} "+
            "p99Ms=${intervals[frames*99/100]} maxGapMs=${maximum*1000} "+
            "over13ms=$late runtimeDeltaSum=$raw updateMeanMs=${cpu*1000/frames} submitted=unknown")
        frames=0
    }
}
