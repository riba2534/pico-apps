package com.riba2534.neonharbor

import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import kotlin.math.*

internal fun HMDTrackingData.usable(): Boolean {
    val pose = hmdPose ?: return false
    val p = pose.position
    val q = pose.rotation
    val norm = q.x*q.x + q.y*q.y + q.z*q.z + q.w*q.w
    return norm in .9f..1.1f && p.x.isFinite() && p.y.isFinite() && p.z.isFinite() &&
        (abs(p.x)+abs(p.y)+abs(p.z) >= .0001f || abs(q.x)+abs(q.y)+abs(q.z) >= .0001f)
}

internal fun ControllerPose?.present(): Boolean {
    val p = this?.position ?: return false
    return p.x.isFinite() && p.y.isFinite() && p.z.isFinite() && abs(p.x)+abs(p.y)+abs(p.z) > .0001f
}

internal class Head : HeadMotion() {
    val origin = ViewOrigin()
    fun read(data: HMDTrackingData?, w: Walk): Boolean {
        val pose = data?.hmdPose ?: return lost()
        val p = pose.position
        val q = pose.rotation
        val horizontal = 2f * (q.x * q.z + q.w * q.y)
        val front = 1f - 2f * (q.x * q.x + q.y * q.y)
        val vertical = 2f * (q.w * q.x - q.y * q.z)
        return origin.track(this, w, p.x, p.y, p.z, horizontal, vertical, front)
    }

    fun located(w: Walk, x: Float, y: Float, z: Float, h: Float, v: Float, f: Float): Boolean {
        val next = if (hypot(h, f) > .09f) atan2(h, f) else yaw
        return sample(x,y,z,next,v,w)
    }
}

internal fun Finger.read(pose: ControllerPose?, origin: ViewOrigin) {
    val p = pose?.position
    if (p == null || abs(p.x)+abs(p.y)+abs(p.z) < .0001f) sample(0f,0f,0f)
    else origin.finger(this,p.x,p.y,p.z)
}
