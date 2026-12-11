package com.riba2534.skycoaster.model

import kotlin.math.*

data class V(val x: Double, val y: Double, val z: Double) {
    operator fun plus(b: V) = V(x + b.x, y + b.y, z + b.z)
    operator fun minus(b: V) = V(x - b.x, y - b.y, z - b.z)
    operator fun times(k: Double) = V(x * k, y * k, z * k)
    operator fun times(k: Int) = this * k.toDouble()
    operator fun unaryMinus() = this * -1.0
    infix fun dot(b: V) = x*b.x + y*b.y + z*b.z
    infix fun cross(b: V) = V(y*b.z - z*b.y, z*b.x - x*b.z, x*b.y - y*b.x)
    fun length() = sqrt(this dot this)
    fun unit() = this * (1.0 / length().coerceAtLeast(1e-10))
    fun mix(b: V, t: Double) = this + (b - this) * t
}

val X = V(1.0, 0.0, 0.0)
val Y = V(0.0, 1.0, 0.0)
val Z = V(0.0, 0.0, 1.0)
val O = V(0.0, 0.0, 0.0)

data class Q(val x: Double, val y: Double, val z: Double, val w: Double) {
    operator fun times(b: Q) = Q(
        w*b.x + x*b.w + y*b.z - z*b.y, w*b.y - x*b.z + y*b.w + z*b.x,
        w*b.z + x*b.y - y*b.x + z*b.w, w*b.w - x*b.x - y*b.y - z*b.z
    )
    operator fun times(p: V): V {
        val axis = V(x,y,z)
        return p + (axis cross (p*w + (axis cross p))) * 2.0
    }
    fun inverse() = Q(-x,-y,-z,w)
}

fun turn(axis: V, a: Double) = (axis * sin(a/2)).let { Q(it.x,it.y,it.z,cos(a/2)) }

/** Inverse virtual seat motion only. Device-space head translations are untouched. */
class SeatMap(frame: Frame,mode: Mode,heading: Q,anchor: V) {
    val rotation=heading*frame.attitude(mode.tilt,mode.roll).inverse()
    val eye=frame.at(.0,Track.EYE)
    val translation=anchor-rotation*eye
}

/** A one-shot seat reference. No current HMD attitude participates after recentering.
 * Inspection tilts the whole reference, including both attachments, around the same eye.
 */
class SeatReference(val origin: V,val heading: Q) {
    val ticket=origin+heading*V(-.417,.121,-1.38)
    val ticketRotation=heading*turn(Y,.299)*turn(X,.086)
    val meter=origin+heading*V(.47,-.26,-1.42)
    val meterRotation=heading*turn(Y,-.30)*turn(X,-.18)

    companion object {
        fun capture(origin: V,look: V,inspect: Q): SeatReference? {
            if(hypot(look.x,look.z)<=.12) return null
            return SeatReference(origin,turn(Y,atan2(-look.x,-look.z))*inspect)
        }
    }
}

fun smooth(t: Double) = t.coerceIn(0.0, 1.0).let { it*it*it*(10 + it*(6*it - 15)) }

class Frame(val p: V, val f: V, val bank: Double, val mark: Double) {
    val yaw = atan2(-f.x, -f.z)
    val pitch = asin(f.y.coerceIn(-1.0, 1.0))
    fun attitude(tilt: Double = 1.0, roll: Double = 1.0) =
        turn(Y,yaw) * turn(X,pitch*tilt) * turn(Z,bank*roll)
    val r = (f cross Y).unit().let { it*cos(bank) - (f cross it)*sin(bank) }
    val u = r cross f
    fun at(x: Double, y: Double, forward: Double = 0.0) = p + r*x + u*y + f*forward
}

/**
 * Plan marks are not metres travelled. Two mirrored tangent-continuous turns integrate
 * a raised-cosine curvature ramp. A sin^4 traverse and quintic hills meet at zero
 * curvature. Reparameterise the complete 3D survey by chord length for all consumers.
 */
class Track {
    companion object {
        const val END = 1040
        const val GAUGE = .68 // half rail spacing, metres
        const val RAIL = .073
        const val AXLE = .79
        const val EYE = 1.56
        const val BORE = 516
        const val EXIT = 593
        private const val N = END * 4
        private val hills = arrayOf(
            0 to 10.0, 14 to 10.0, 136 to 55.0, 245 to 6.0, 367 to 21.0,
            487 to 10.0, 592 to 5.5, 677 to 2.25, 756 to 2.25,
            866 to 17.0, 962 to 10.0, END to 10.0
        )
        private fun height(m: Double): Double {
            val j = hills.indexOfFirst { it.first >= m }.coerceAtLeast(1)
            val (a, y) = hills[j-1]
            val (b, h) = hills[j]
            return y + (h-y) * smooth((m-a)/(b-a))
        }

        private fun heading(t: Double): Double {
            val ramp = 43.0
            val k = PI / (200-ramp)
            fun entry(u: Double) = .5*k*(u - ramp/PI * sin(PI*u/ramp))
            return when {
                t < ramp -> entry(t)
                t > 200-ramp -> PI - entry(200-t)
                else -> k*(t-ramp/2)
            }
        }
    }

    private val points = Array(N+1) { O }
    private val tangent = Array(N+1) { O }
    private val cant = DoubleArray(N+1)
    private val arc = DoubleArray(N+1)
    val length get() = arc.last()
    val rings = intArrayOf(40, 110, 172, 268, 360, 468, 555, 638, 715, 791, 857, 939)
    val targets: DoubleArray

    init {
        var base = O
        for (i in 0..N) {
            val m = i*.25
            val t = m-.125
            val angle = when {
                t < 245 -> 0.0
                t < 445 -> heading(t-245)
                t < 765 -> PI
                t < 965 -> PI+heading(t-765)
                else -> 2*PI
            }
            if (i > 0) base += V(sin(angle),0.0,-cos(angle))*.25
            val cross = if (m in 445.0..765.0) 32*sin((m-445)*PI/320).pow(4) else 0.0
            points[i] = base + V(cross, height(m), 0.0)
            if (i > 0) arc[i] = arc[i-1] + (points[i]-points[i-1]).length()
        }
        check((points[0]-points[N]).length() < 1e-7)
        for (i in 0..N) tangent[i] = (points[(i+1)%N]-points[(i+N-1)%N]).unit()
        for (i in 0..N) {
            val a = tangent[(i+N-32)%N]
            val b = tangent[(i+32)%N]
            // Signed curvature estimated over a bogie train; no Frenet sign flip on straights.
            cant[i] = (atan2((a cross b).y,a dot b)*1.4).coerceIn(-.42,.42)
        }
        targets = DoubleArray(rings.size) { distance(rings[it]) }
    }

    fun distance(mark: Int) = arc[mark*4]

    private fun index(s: Double): Int {
        var low = 0
        var high = N
        while (high-low > 1) {
            val mid = (low+high)/2
            if (arc[mid] <= s) low = mid else high = mid
        }
        return low
    }
    fun grade(s: Double): Double {
        val i = index(s)
        return tangent[i].y + (tangent[i+1].y-tangent[i].y)*(s-arc[i])/(arc[i+1]-arc[i])
    }
    fun frame(distance: Double): Frame {
        val s = if (distance in 0.0..length) distance else ((distance%length)+length)%length
        val i = index(s)
        val t = (s-arc[i])/(arc[i+1]-arc[i])
        return Frame(points[i].mix(points[i+1],t), tangent[i].mix(tangent[i+1],t).unit(),
            cant[i]+(cant[i+1]-cant[i])*t, (i+t)*.25)
    }
}
