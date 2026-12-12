package com.riba2534.tidepong

import kotlin.math.*

const val RADIUS = .020
const val BLADE = .079
const val HALF = .007
const val WIDTH = .7625
const val END = 1.37
const val HEIGHT = .76
const val NET = .9125
const val STEP = 1.0 / 360
private const val SKIN = .000005
const val RUBBER = .84

enum class Hit { NEAR, FAR, TABLE, SIDE, NET, POST, FLOOR }

/** 刚体扫掠。以两次实测拍心和单位四元数为端点，角速度沿最短弧。 */
class Swing(val start: Pose, val end: Pose, val seconds: Double) {
    val linear = (end.p-start.p)*(1/seconds)
    val omega = if (start.q == end.q) ZERO else (end.q * start.q.inverse()).rotationVector()*(1/seconds)
    val turnBound = omega.length() * sqrt(BLADE*BLADE+HALF*HALF)
    fun at(t: Double) = start.blend(end,t/seconds)
    fun velocity(arm: V) = linear + omega.cross(arm)
}

private class Contact {
    var time = 0.0
    var n = UP
    var speed = ZERO
    var kind = Hit.TABLE
    var push = 0.0

    fun offer(t: Double, normal: V, velocity: V, label: Hit, gap: Double) {
        if (t >= time) return
        time = t
        n = normal
        speed = velocity
        kind = label
        push = max(.0,-gap) + SKIN*2
    }
}

/** 动力学独立于裁判。薄壳球 I=2mr²/3，故切向完全黏着冲量为相对滑速的 2/5。 */
class Ball(var p: V = ZERO, var v: V = ZERO, var spin: V = ZERO) {
    var rotation = ID
    private val contact = Contact()
    private var lastNear = -1.0
    private var lastFar = -1.0
    private var clock = 0.0
    var onImpact: (Hit, Double) -> Unit = { _, _ -> }

    fun reset(at: V, speed: V) {
        p = at
        v = speed
        spin = ZERO
        rotation = ID
        lastNear = -1.0
        lastFar = -1.0
        clock = .0
    }

    fun fly(dt: Double) {
        val drag = .086 * v.length()
        v = v*(1-drag*dt) + spin.cross(v)*(.00165*dt) - UP*(9.81*dt)
        spin = spin*(1-.28*dt)
    }

    /**
     * 逐步逼近球心到有限厚圆柱的最近距离。步幅取间隙除以相对速度上界，
     * 即使端点两次均在拍外、拍面旋转或只有边沿掠过，也检查中间轨迹。
     */
    private fun bat(s: Swing, offset: Double, dt: Double, label: Hit) {
        val relative = v-s.linear
        val from = p-(s.start.p+s.linear*offset)
        val closest = (-from.dot(relative)/max(1e-12,relative.norm2())).coerceIn(0.0,dt)
        if ((from+relative*closest).norm2() > .0101) return
        val bound = relative.length()+s.turnBound
        if (bound < 1e-8) return
        var t = .0
        repeat(64) {
            if (t > dt || t >= contact.time) return
            val normal = s.start.q.slerp(s.end.q,(offset+t)/s.seconds).normal()
            val delta = from+relative*t
            val axial = delta.dot(normal)
            val radial = delta-normal*axial
            val length = radial.length()
            val arm = normal*axial.coerceIn(-HALF,HALF) + radial*min(1.0,BLADE/max(1e-12,length))
            val diff = delta-arm
            val dist = diff.length()
            val gap = dist-RADIUS
            if (gap <= SKIN) {
                val n = if (dist > 1e-10) diff*(1/dist) else normal*(if (axial >= 0) 1.0 else -1.0)
                val speed = s.velocity(arm)
                if ((v-speed).dot(n) < -.0001) contact.offer(t,n,speed,label,gap)
                return
            }
            t += gap/bound
        }
    }

    /** 矩形实体表面与圆角的连续球扫掠。侧面接触独立于合法台沿。 */
    private fun box(x: Double, lo: Double, hi: Double, z: Double, kind: Hit, dt: Double, cx: Double = 0.0) {
        if (abs(p.z) > z+RADIUS+abs(v.z)*dt || abs(p.x-cx) > x+RADIUS+abs(v.x)*dt ||
            p.y > hi+RADIUS+abs(v.y)*dt || p.y < lo-RADIUS-abs(v.y)*dt) return
        var t = .0
        repeat(20) {
            if (t > dt || t >= contact.time) return
            val b = p+v*t
            val d = V(b.x-(b.x.coerceIn(cx-x,cx+x)), b.y-b.y.coerceIn(lo,hi), b.z-b.z.coerceIn(-z,z))
            val length = d.length()
            val n = if (length < 1e-10) UP else d*(1/length)
            val rate = -n.dot(v)
            if (rate <= 1e-7) return
            if (length <= RADIUS+SKIN) {
                val label = if (kind == Hit.TABLE && n.y < .01) Hit.SIDE else kind
                contact.offer(t,n,ZERO,label,length-RADIUS)
                return
            }
            t += (length-RADIUS)/rate
        }
    }

    fun step(dt: Double, near: Swing? = null, far: Swing? = null, offset: Double = .0) {
        fly(dt)
        var left = dt
        var elapsed = .0
        var count = 0
        while (left > 1e-9 && count++ < 8) {
            contact.time = left+1e-10
            if (near != null && clock+elapsed-lastNear > .028) bat(near,offset+elapsed,left,Hit.NEAR)
            if (far != null && clock+elapsed-lastFar > .028) bat(far,offset+elapsed,left,Hit.FAR)
            box(WIDTH,.73,HEIGHT,END,Hit.TABLE,left)
            box(.889,HEIGHT,NET,.0015,Hit.NET,left)
            if (abs(p.x) > .81) {
                box(.014,HEIGHT,.921,.014,Hit.POST,left,if (p.x>0) .9 else -.9)
            }
            if (v.y<0 && p.y+left*v.y<=RADIUS) {
                contact.offer(max(.0,(RADIUS-p.y)/v.y),UP,ZERO,Hit.FLOOR,p.y-RADIUS)
            }
            val travel = min(left,contact.time)
            p += v*travel
            if (contact.time > left) break
            elapsed += travel
            left -= travel
            val n = contact.n
            p += n*contact.push
            if (contact.kind == Hit.NEAR) lastNear = clock+elapsed
            if (contact.kind == Hit.FAR) lastFar = clock+elapsed
            val power = when (contact.kind) {
                Hit.NEAR, Hit.FAR -> bounce(n,contact.speed,RUBBER,.79)
                Hit.TABLE -> bounce(n,ZERO,.89,.155)
                Hit.NET -> {
                    val speed = bounce(n,ZERO,.24,.42)
                    v = v*(if (n.y>.45) .83 else .57)
                    spin *= .52
                    speed
                }
                Hit.FLOOR -> bounce(n,ZERO,.46,.31)
                else -> bounce(n,ZERO,.48,.22)
            }
            onImpact(contact.kind,power)
        }
        clock += dt
        val omega = spin.length()
        if (omega>.01) rotation = (Q.angle(spin*(1/omega),omega*dt)*rotation).unit()
    }

    private fun bounce(n: V, surface: V, restitution: Double, friction: Double): Double {
        val u = v-surface-spin.cross(n)*RADIUS
        val approach = max(0.0,-u.dot(n))
        val impulse = approach*(1+restitution)
        val shear = ((u+n*approach)*(-.4)).limit(friction*impulse)
        v = (v+n*impulse+shear).limit(23.0)
        spin = (spin-n.cross(shear)*(1.5/RADIUS)).limit(630.0)
        return approach
    }
}
