package com.riba2534.tidepong

import kotlin.math.*

/** 球台坐标系为右手系，米、秒、弧度。玩家在 +Z 侧。 */
data class V(val x: Double, val y: Double, val z: Double) {
    operator fun plus(v: V) = V(x + v.x, y + v.y, z + v.z)
    operator fun minus(v: V) = V(x - v.x, y - v.y, z - v.z)
    operator fun times(s: Double) = V(x * s, y * s, z * s)
    fun dot(v: V) = x * v.x + y * v.y + z * v.z
    fun cross(v: V) = V(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x)
    fun norm2() = dot(this)
    fun length() = sqrt(norm2())
    fun unit() = this * (1 / max(1e-12, length()))
    fun limit(cap: Double) = if (norm2() <= cap * cap) this else unit() * cap
    fun finite() = x.isFinite() && y.isFinite() && z.isFinite()
}

val ZERO = V(0.0, 0.0, 0.0)
val RIGHT = V(1.0, 0.0, 0.0)
val UP = V(0.0, 1.0, 0.0)
val BACK = V(0.0, 0.0, 1.0)

data class Q(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0, val w: Double = 1.0) {
    operator fun times(q: Q) = Q(
        w*q.x + x*q.w + y*q.z - z*q.y, w*q.y - x*q.z + y*q.w + z*q.x,
        w*q.z + x*q.y - y*q.x + z*q.w, w*q.w - x*q.x - y*q.y - z*q.z,
    )
    fun inverse() = Q(-x,-y,-z,w)
    fun dot(q: Q) = x*q.x + y*q.y + z*q.z + w*q.w
    fun unit(): Q {
        val f = 1 / sqrt(dot(this))
        return Q(f*x, f*y, f*z, f*w)
    }
    fun rotate(v: V): V {
        val a = V(x,y,z)
        val b = a.cross(v) * 2.0
        return v + b * w + a.cross(b)
    }
    fun normal() = V(2*(x*z+w*y), 2*(y*z-w*x), 1-2*(x*x+y*y))
    fun slerp(q: Q, f: Double): Q {
        if (this == q || f <= 0) return this
        if (f >= 1) return q
        val d = dot(q)
        val t = acos(abs(d).coerceAtMost(1.0))
        val a = if (t < .001) 1-f else sin((1-f)*t)/sin(t)
        val b = (if (t < .001) f else sin(f*t)/sin(t)) * if (d < 0) -1 else 1
        return Q(x*a+q.x*b,y*a+q.y*b,z*a+q.z*b,w*a+q.w*b).unit()
    }
    fun rotationVector(): V {
        val v = V(x,y,z)
        val mag = v.length()
        return if (mag < 1e-10) ZERO else v * (atan2(mag,abs(w))*2/mag * if (w < 0) -1 else 1)
    }
    companion object {
        fun angle(axis: V, radians: Double): Q {
            val v = axis * sin(radians*.5)
            return Q(v.x,v.y,v.z,cos(radians*.5))
        }
        fun facing(n: V): Q {
            val a = if (n.z < 0) n * -1.0 else n
            return Q(-a.y,a.x,0.0,1+a.z).unit()
        }
    }
}
val ID = Q()

data class Pose(val p: V, val q: Q = ID) {
    fun blend(other: Pose, t: Double) = when {
        this == other || t <= 0 -> this
        t >= 1 -> other
        else -> Pose(p + (other.p-p)*t, q.slerp(other.q,t))
    }
    fun local(other: Pose) = Pose(q.inverse().rotate(other.p-p),q.inverse()*other.q)
    fun transform(other: Pose) = Pose(p+q.rotate(other.p),q*other.q)
}

/** 共用头部中心的视线，左右眼同时淡化；球和拍子的几何及碰撞都不移动。 */
fun paddleOccludes(eye: V, bat: Pose, ball: V): Boolean {
    val ray = ball-eye
    val n = bat.q.normal()
    val denom = n.dot(ray)
    if (abs(denom)<1e-7) return false
    val t = n.dot(bat.p-eye)/denom
    if (t !in .0..1.0) return false
    val onFace = eye+ray*t-bat.p
    val radius = BLADE+RADIUS
    if (onFace.norm2()<=radius*radius) return true
    val local = bat.q.inverse().rotate(onFace)
    return local.y in -.191..-.056 && abs(local.x)<.033
}

/** 遮球时立即透出球体，擦边离开用约 90 ms 恢复，避免一帧明暗来回切换。 */
fun bladeOpacity(previous: Float, occluded: Boolean, seconds: Double): Float =
    if (occluded) .28f else min(1f,previous+8f*seconds.toFloat())
