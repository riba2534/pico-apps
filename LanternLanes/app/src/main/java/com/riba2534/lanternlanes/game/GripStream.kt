package com.riba2534.lanternlanes.game

import kotlin.math.abs

/**
 * 按追踪与按键回调到达的单调时钟排序，保留两只手的每个有效样本和松握边沿。
 * 回调只写固定缓冲，比赛只在更新线程推进。松手事件引用当时最后的姿态，
 * 不伪造一个更新帧的静止样本，也不把随后的随摆放进速度估计。
 */
internal class GripStream {
    private class State {
        var pressed=false
        var armed=false
        var started=false
        var action=Double.NEGATIVE_INFINITY
        var start=Double.NEGATIVE_INFINITY
        var time=Double.NEGATIVE_INFINITY
        var pose: Hand?=null
    }

    private val hands=Array(2) { State() }
    private val times=DoubleArray(128)
    private val edges=DoubleArray(128)
    private val sides=IntArray(128)
    private val types=IntArray(128)
    private val poses=arrayOfNulls<Hand>(128)
    private var size=0
    private var overflow=false

    private fun add(side: Int,type: Int,stamp: Double) {
        if (size==poses.size) { overflow=true; return }
        val state=hands[side]
        sides[size]=side
        types[size]=type
        edges[size]=stamp
        times[size]=state.time
        poses[size]=state.pose
        size++
    }

    private fun lost(side: Int,t: Double) {
        val s=hands[side]
        if (s.started) add(side,CANCEL,t)
        s.armed=false
        s.started=false
        s.pose=null
    }

    @Synchronized fun button(side: Int,pressed: Boolean,t: Double) {
        val s=hands[side]
        if (!t.isFinite() || t<s.action) { lost(side,t); return }
        if (s.pressed && t-s.action>.17) lost(side,t)
        s.action=t
        if (s.pressed==pressed) return
        s.pressed=pressed
        val recent=s.pose!=null && t-s.time in 0.0..0.045
        if (pressed) {
            s.start=t
            s.armed=true
            s.started=recent
            if (recent) add(side,DOWN,t)
        } else {
            if (s.started) add(side,if(recent) UP else CANCEL,t)
            s.armed=false
            s.started=false
        }
    }

    @Synchronized fun pose(side: Int,h: Hand?,t: Double) {
        val s=hands[side]
        val previous=s.pose
        if (h==null || !h.valid() || !t.isFinite() || t<s.time ||
            s.armed && !s.started && t-s.start>.12 ||
            s.started && (t-s.time>.06 || t-s.action>.17 || previous==null ||
                abs(h.x-previous.x)+abs(h.y-previous.y)+abs(h.z-previous.z)>.41)) {
            lost(side,t)
            return
        }
        s.pose=h
        s.time=t
        if (!s.armed) return
        add(side,if(s.started) MOVE else DOWN,t)
        s.started=true
    }

    /** 校准、失焦或暂停之后，必须重新按下握把。 */
    @Synchronized fun discard() {
        for (s in hands) { s.armed=false; s.started=false; s.pose=null }
        size=0
        overflow=false
    }

    @Synchronized fun drain(g: Game,a: Anchor,now: Double,assisted: Boolean=false): Double? {
        for (side in hands.indices) {
            val s=hands[side]
            val stamp=if(s.started) s.time else s.start
            if (s.armed && (now-s.action>.17 || now-stamp>.12)) lost(side,now)
        }
        if (overflow) {
            discard()
            g.cancel()
            return null
        }
        var released: Double?=null
        for (i in 0 until size) {
            val side=sides[i]
            val type=types[i]
            val up=type==UP
            if (type==CANCEL || up && now-edges[i]>.17) {
                if (g.gripHand==side) g.cancel()
                continue
            }
            val held=g.stage==Phase.HELD && g.gripHand==side
            if (!held && type!=DOWN) continue
            val pose=poses[i]?:continue
            g.grip(side,a.local(pose),times[i],!up,type==DOWN,assisted)
            if (up && g.stage==Phase.ROLL) released=edges[i]
        }
        size=0
        return released
    }

    private companion object {
        const val DOWN=0
        const val MOVE=1
        const val UP=2
        const val CANCEL=3
    }
}
