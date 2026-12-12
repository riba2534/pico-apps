package com.riba2534.lanternlanes.game

import kotlin.math.*

data class Rotation(val x: Double=0.0, val y: Double=0.0, val z: Double=0.0, val w: Double=1.0) {
    operator fun times(q: Rotation) = Rotation(
        w*q.x+x*q.w+y*q.z-z*q.y, w*q.y-x*q.z+y*q.w+z*q.x,
        w*q.z+x*q.y-y*q.x+z*q.w, w*q.w-x*q.x-y*q.y-z*q.z
    )
    fun inverse() = Rotation(-x,-y,-z,w)
    fun yaw() = atan2(2*(w*y+x*z),1-2*(x*x+y*y))
    fun matrix() = doubleArrayOf(
        1-2*(y*y+z*z),2*(x*y-w*z),2*(x*z+w*y),
        2*(x*y+w*z),1-2*(x*x+z*z),2*(y*z-w*x),
        2*(x*z-w*y),2*(y*z+w*x),1-2*(x*x+y*y)
    )
    companion object {
        fun x(a: Double) = Rotation(x=sin(a/2),w=cos(a/2))
        fun y(a: Double) = Rotation(y=sin(a/2),w=cos(a/2))
    }
}

data class Hand(val x: Double,val y: Double,val z: Double,val q: Rotation=Rotation()) {
    fun valid() = x.isFinite() && y.isFinite() && z.isFinite() &&
        q.x*q.x+q.y*q.y+q.z*q.z+q.w*q.w in .96..1.04
}

/** 锚点只取一次水平朝向。跟踪空间和比赛空间互逆，眼睛的实际高度不被写回。 */
data class Anchor(val x: Double,val z: Double,val yaw: Double,val eye: Double) {
    val q = Rotation.y(yaw)
    private val c = cos(yaw)
    private val s = sin(yaw)
    val rootX = x-1.1*s
    val rootZ = z-1.1*c

    fun local(hand: Hand) = Hand(
        c*(hand.x-x)-s*(hand.z-z),hand.y,1.1+s*(hand.x-x)+c*(hand.z-z),q.inverse()*hand.q
    )
}

data class Shot(
    val x: Double, val speed: Double, val lateral: Double, val spin: Double,
    val height: Double=.108, val vertical: Double=0.0, val z: Double=.60,
    val assist: Boolean=false, val start: Rotation=Rotation()
) {
    companion object {
        fun aim(target: Double, hook: Double=0.0) =
            Shot(0.0,7.1,target.coerceIn(-.72,.72)*7.1/19.5,hook.coerceIn(-1.0,1.0)*6,assist=true)
    }
}

/** 最近 115 毫秒的最小二乘速度。四元数相邻差处理符号翻转与跨 ±π 的转腕。 */
class Swing {
    private val poses = arrayOfNulls<Hand>(24)
    private val times = DoubleArray(24)
    private var count = 0
    private var next = 0
    fun clear() { count=0; next=0 }

    fun add(t: Double,h: Hand) {
        if (!t.isFinite() || !h.valid()) { clear(); return }
        if (count>0) {
            val dt=t-times[(next+23)%24]
            if (dt<=0) return
            if (dt>.09) clear()
        }
        poses[next]=h
        times[next]=t
        next=(next+1)%24
        count=min(24,count+1)
    }

    fun release(seated: Boolean): Shot? {
        if (count<3) return null
        val end=(next+23)%24
        val last=poses[end]!!
        var n=0
        var st=0.0; var stt=0.0; var span=0.0
        var sx=0.0; var sy=0.0; var sz=0.0
        var tx=0.0; var ty=0.0; var tz=0.0; var turn=0.0
        var newer=last
        var tailForward: Double?=null
        for (j in 0 until count) {
            val i=(end-j+24)%24
            val t=times[i]-times[end]
            if (t<-.115) break
            val h=poses[i]!!
            if (tailForward==null && t<=-.025) tailForward=(h.z-last.z)/-t
            if (abs(h.x-newer.x)+abs(h.z-newer.z)+abs(h.y-newer.y)>.41) return null
            val d=newer.q*h.q.inverse()
            turn+=2*atan2(d.z*(if(d.w<0) -1 else 1),abs(d.w))
            newer=h
            st+=t; stt+=t*t; span=-t
            sx+=h.x; sy+=h.y; sz+=h.z
            tx+=t*h.x; ty+=t*h.y; tz+=t*h.z
            n++
        }
        if (n<3 || span<.032) return null
        val denom=stt*n-st*st
        val vx=(tx*n-sx*st)/denom
        val vy=(ty*n-sy*st)/denom
        val forward=-(tz*n-sz*st)/denom
        if (forward<.065 || forward>7 || abs(vx)>5 || abs(vy)>6) return null
        // 长窗口决定速度，末段只作方向检查，避免前摆后已经停住或回拉仍投出。
        if ((tailForward?:return null)<max(.03,forward*.07)) return null
        val assist=seated || forward<.85
        val speed=if (assist) 5.9+min(2.3,forward*2) else (3.1+2.05*forward).coerceAtMost(10.0)
        val x=last.x.coerceIn(-.48,.48)
        // 压缩横向误差，保留方向和持球位置；不会吸附目标或修改分数。
        val side=speed*((vx/forward*.095).coerceIn(-.16,.16)-x*.032)
        return Shot(x,speed,side,(turn/span).coerceIn(-11.0,11.0),last.y.coerceIn(.108,1.65),
            vy.coerceIn(-2.5,1.2),last.z.coerceIn(-.1,1.52),assist,last.q)
    }
}
