package com.riba2534.clockworkisles

import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingData
import kotlin.math.abs
import kotlin.math.atan2

val panelPose = Pose(V(0f,.607f,-.35f),axis(RIGHT,.25f),.89f)

fun Pose.valid() = p.valid() && q.dot(q) in .5f..1.5f &&
    !(p.dot(p)<1e-7 && abs(q.w)>.99999f)

class ButtonEdges {
    var pending = 0
        private set
    private var previous = 0
    var trigger = false
        private set
    private var waitRelease = false
    fun accept(t: Boolean, a: Boolean, b: Boolean, thumb: Boolean) {
        val bits = (if (t) Hand.TAKE else 0) or (if (a) Hand.A else 0) or
            (if (b) Hand.B else 0) or (if (thumb) Hand.STICK else 0)
        if (bits==0) waitRelease = false
        if (!waitRelease) pending = pending or (bits and previous.inv())
        trigger = t && !waitRelease
        previous = bits
    }
    fun drain() = pending.also { pending=0 }
    fun reset() {
        previous=0
        pending=0
        trigger=false
        waitRelease=true
    }
}

fun localPose(world: Pose, frame: Pose) = Pose(frame.local(world.p),frame.q.inverse()*world.q)
fun anchor(head: Pose, offset: V): Pose {
    val forward = head.q*FRONT
    val orientation = yaw(atan2(forward.x,forward.z))
    return Pose(head.p+orientation*offset,orientation)
}

class Input {
    @Volatile var head: Pose? = null
        private set
    private val poses = arrayOfNulls<Pose>(2)
    private val actions = arrayOfNulls<ControllerAction>(2)
    private val buttons = Array(2) { ButtonEdges() }
    private var poseTime = 0L
    private var actionTime = 0L
    @Volatile var overPanel = false

    fun track(data: HMDTrackingData) {
        val p = data.hmdPose.position
        val q = data.hmdPose.rotation
        val sample = Pose(V(p.x,p.y,p.z),Q(q.x,q.y,q.z,q.w))
        if (sample.valid()) head = sample.copy(q=sample.q.unit())
    }

    @Synchronized fun update(data: ControllerTrackingData) {
        fun read(raw: ControllerPose?): Pose? {
            if (raw==null) return null
            val p = raw.position
            val q = raw.rotation
            val sample = Pose(V(p.x,p.y,p.z),Q(q.x,q.y,q.z,q.w))
            return if (sample.valid()) sample.copy(q=sample.q.unit()) else null
        }
        poses[0] = read(data.left)
        poses[1] = read(data.right)
        poseTime = java.lang.System.nanoTime()
    }

    @Synchronized fun update(data: ControllerActionData) {
        actionTime = java.lang.System.nanoTime()
        for (i in 0..1) {
            val a = if (i==0) data.left else data.right
            actions[i] = a
            val edge = buttons[i]
            val held = a.triggerPressed || a.triggerValue>=(if (edge.trigger) .34f else .58f)
            edge.accept(held, a.aButtonPressed || a.xButtonPressed, a.bButtonPressed || a.yButtonPressed, a.thumbstickPressed)
        }
    }

    @Synchronized fun reset() {
        for (b in buttons) b.reset()
        actionTime = 0L
    }

    @Synchronized fun hand(i: Int, now: Long, world: Pose, panel: Pose): Hand? {
        val tracked = poses[i]
        val a = actions[i]
        if (tracked==null || a==null || now-poseTime>350_000_000L || now-actionTime>350_000_000L) {
            buttons[i].reset()
            return null
        }
        val relative = localPose(tracked,world)
        val panelRay = localPose(relative,panel)
        val dir = panelRay.q*FRONT
        val k = if (dir.z>.001f) panelRay.p.z/dir.z else -1f
        val p = panelRay.p-dir*k
        val ui = overPanel || (k in 0f..2f && abs(p.x)<.468f && abs(p.y)<.177f)
        val b = buttons[i]
        return Hand(relative,b.trigger,a.gripPressed || a.gripValue>.53f,
            a.thumbstickValue.x,a.thumbstickValue.y,b.drain(),ui,
            if (ui && !overPanel) k*panel.scale-.047f else 0f)
    }
}

/** Monotonic wall time for the game. Only the simulation limits its own step. */
internal class FrameClock {
    private var last = 0L
    var elapsedNs = 0L
        private set

    fun begin(now: Long): Float {
        val elapsed = now-last
        elapsedNs = if (last!=0L && elapsed>0L) elapsed else 0L
        last = now
        return elapsedNs/1e6f*.001f
    }
}
