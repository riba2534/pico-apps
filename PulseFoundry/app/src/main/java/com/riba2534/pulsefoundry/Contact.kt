package com.riba2534.pulsefoundry

import kotlin.math.*

data class P(val x: Float, val y: Float, val z: Float) {
    operator fun plus(p: P) = P(x+p.x,y+p.y,z+p.z)
    operator fun minus(p: P) = P(x-p.x,y-p.y,z-p.z)
    operator fun times(k: Float) = P(x*k,y*k,z*k)
    infix fun dot(p: P) = x*p.x+y*p.y+z*p.z
    fun norm2() = this dot this
    fun finite() = x.isFinite() && y.isFinite() && z.isFinite()
    fun yaw(a: Float) = P(x*cos(a)+z*sin(a),y,z*cos(a)-x*sin(a))
    companion object { val ZERO = P(0f,0f,0f) }
}

data class Pose(val grip: P, val tip: P)
data class Pad(val id: Int, val center: P, val radius: Float, val pitch: Float) {
    val normal = P(0f,cos(pitch),sin(pitch))
    val cymbal = id==0 || id==4
    fun distance(p: P) = ((p-center) dot normal)
    fun radial2(p: P): Float {
        val h = distance(p)
        return ((p-center).norm2()-h*h).coerceAtLeast(0f)
    }
    fun surface(p: P): Float {
        val r = sqrt(radial2(p))
        // The tip samples the curved bell and the raised rim against the local plane.
        return .009f + if (cymbal) {
            when {
                r < .018f -> .055f
                r < .065f -> .010f + (.065f-r)*.47f
                else -> max(0f, (radius-r)*.082f)
            }
        } else if (r>radius-.004f) .006f else 0f
    }
    fun target() = center + P(if (cymbal) .077f else 0f,0f,0f)
}

data class Setup(
    val shift: P = P.ZERO, val scale: Float = 1f, val left: Boolean = false,
    val single: Boolean = false, val quiet: Boolean = false, val lowFlash: Boolean = false,
    val delayMs: Int = 0, val visualMs: Int = 0
) {
    fun place(p: P) = P(if(left) -p.x else p.x,p.y+.49f,p.z)*scale + shift + P(0f,-.49f,0f)
    fun layout(source: List<Pad>) = source.map { it.copy(center=place(it.center),radius=it.radius*scale) }
}

data class Strike(val hand: Int, val pad: Int, val frame: Long, val force: Float, val edge: Boolean)

internal const val SWEEP_NS=190_000_000L

/** Feed every tracking sample, including samples that arrive between two scene updates. */
class Stick(val hand: Int, private val pads: List<Pad>) {
    private val raised = BooleanArray(pads.size)
    private var lastNs = 0L
    private var tracked = false
    private var lastFrame = 0L
    private var contactNs = -1_000_000_000L
    private var last = P.ZERO
    private var held = -1
    private var struck = -1
    private var redirected = -1
    private var impact = P.ZERO
    private var liftFrom = 0f
    private var bounce = 0f
    var shown: Pose? = null
        private set

    // Until the next packet, the tip can still cross the skin just after lastFrame.
    // A lost or expired sample cannot be the beginning of another sweep.
    fun confirmedThrough(head: Long, nowNs: Long): Long {
        if(!tracked) return head
        val expired=if(nowNs==0L) head-lastFrame>SWEEP_NS*RATE/1_000_000_000L
            else nowNs-lastNs>SWEEP_NS
        return if(expired) head else minOf(lastFrame,head)
    }

    fun lost() {
        // End interpolation immediately. The last valid timestamp still dates this stroke.
        tracked = false
        raised.fill(false)
        shown = null
        held = -1
    }

    private fun clearSide(pad: Pad, p: P): Boolean {
        val border=(pad.radius+.012f).pow(2)
        return pad.radial2(p)>border && (p.x-pad.center.x).pow(2)+(p.z-pad.center.z).pow(2)>border
    }

    // Without an upstroke, a change of drum needs two distinct legs: a lateral
    // transfer above the new face, then a stroke aimed more along its normal
    // than along the transfer. A straight descent cannot satisfy both.
    private fun turnedTo(pad: Pad, move: P, drop: Float): Boolean {
        if(pad.radial2(last)>pad.radius*pad.radius || !clearSide(pads[struck],last)) return false
        val transfer=last-impact
        val normal=transfer dot pad.normal
        val length2=transfer.norm2()
        if(length2-normal*normal<=normal*normal) return false
        val continued=move dot transfer
        return continued<=0f || continued*continued<drop*drop*length2
    }

    fun feed(pose: Pose, ns: Long, frame: Long): Strike? {
        val p = pose.tip
        if (!p.finite() || !pose.grip.finite()) {
            lost()
            return null
        }
        if (tracked && ns <= lastNs) return null
        val dt = (ns-lastNs)*1e-9f
        val move = p-last
        val expired = ns<=lastNs || ns-lastNs>SWEEP_NS
        val fresh = !tracked || expired || move.norm2()>(.10f+dt*14f).pow(2)
        if (expired) contactNs = -1_000_000_000L
        if (fresh) lost()
        // Short gaps and continuous tracking share the same re-arm rule. Only
        // an expired trajectory can restart at a separated pose without a lift.
        if(struck>=0) {
            liftFrom=min(liftFrom,p.y)
            val prior=pads[struck]
            val border=(prior.radius+.012f).pow(2)
            val clear=prior.radial2(p)>border ||
                prior.distance(p)>prior.surface(p)+.019f
            if(clear && (p.y-liftFrom>.019f || (expired && clearSide(prior,p)))) struck=-1
        }
        var best = 2f
        var contactPoint = impact
        var winner = -1
        var speed = 0f
        var edge = false
        for (pad in pads) {
            val i = pad.id
            val end = pad.distance(p)
            if (!fresh && i!=struck && raised[i]) {
                val start = pad.distance(last)
                val drop = start-end
                val descending=drop>.105f*dt
                // The turn can be many tracking samples before the actual contact.
                if(descending && struck>=0 && redirected!=i &&
                    start>pad.surface(last)+.019f && turnedTo(pad,move,drop)) redirected=i
                if (descending && start >= .008f && end <= .066f && (struck<0 || redirected==i)) {
                    // Refine the swept sphere/plane intersection at the radial contact point.
                    var t = ((start-.009f)/drop).coerceIn(0f,1f)
                    repeat(3) { t = (start-pad.surface(last+move*t.coerceIn(0f,1f)))/drop }
                    if (t in 0f..1f && t<best) {
                        val point=last+move*t
                        val radius = sqrt(pad.radial2(point))
                        if (radius <= pad.radius+.008f) {
                            best=t
                            winner=i
                            contactPoint=point
                            speed=drop/dt
                            edge=radius>pad.radius*.88f
                        }
                    }
                }
            }
            if (end>pad.surface(p)+.019f) raised[i]=true
            else if (end<.006f) raised[i]=false
        }
        var hit: Strike? = null
        if (winner>=0) {
            val time = lastNs+((ns-lastNs)*best.toDouble()).toLong()
            raised[winner]=false
            held=winner
            struck=winner
            redirected=-1
            impact=contactPoint
            liftFrom=p.y
            if (time-contactNs>=28_000_000L) {
                contactNs=time
                bounce=(sqrt(speed/3.9f)*if(edge) .74f else 1f).coerceIn(.10f,1f)
                hit=Strike(hand,winner,lastFrame+((frame-lastFrame)*best.toDouble()).roundToLong(),bounce,edge)
            }
        }
        // Preserve the physical sweep separately from the displayed rebound.
        if (held<0) {
            held=pads.indexOfFirst { pad ->
                pad.radial2(p)<pad.radius*pad.radius && pad.distance(p) in -.15f..pad.surface(p)
            }
        }
        var draw = p
        if (held>=0) {
            val pad=pads[held]
            val gap = pad.distance(p)-pad.surface(p)
            val age = (ns-contactNs)*1e-9f
            val lift = if (age in 0f..0.085f) .034f*bounce*sin(age*PI.toFloat()/.085f) else 0f
            if (pad.radial2(p)>(pad.radius+.012f).pow(2) || gap>.045f) held=-1
            else if (gap<lift) draw=p+pad.normal*(lift-gap)
        }
        // A low wrist could still put the shaft through the skin after the tip was stopped.
        // Clip its display segment against the disc, leaving sensor motion unchanged.
        var grip=pose.grip
        if(held>=0) {
            val pad=pads[held]
            val under=.009f-pad.distance(grip)
            if(under>0 && pad.radial2(grip)<(pad.radius+.277f).pow(2)) grip+=pad.normal*under
        }
        shown=if (draw===p && grip===pose.grip) pose else Pose(grip,draw)
        last=p
        lastNs=ns
        tracked=true
        lastFrame=frame
        return hit
    }
}
