package com.riba2534.neonharbor

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import kotlin.math.*

internal class ViewOrigin {
    private var parent: Entity? = null
    private var materials: Collection<ShaderGraphMaterial>? = null
    private var tilt: ReviewTilt? = null
    var boardDirty = false
        private set
    private var px = 0f
    private var py = 0f
    private var pz = 0f
    private var pitch = 0f
    private var yaw = 0f
    private var last = 0L

    fun mount(): Entity? = Entity().also { parent = it }
    fun bind(shaders: Collection<ShaderGraphMaterial>) { materials = shaders }

    // Attachments inherit the same pivot as the city. Send the transformed
    // centre so both the mirror and each eye can use their own stage ray.
    fun board(x: Float, y: Float, z: Float, radius: Float): Vector4 {
        boardDirty = false
        val t = tilt ?: return Vector4(x,y,z,radius)
        t.stage(x,y,z)
        return Vector4(t.x,t.y,t.z,radius)
    }

    fun align(head: Head, target: Float): Float? {
        if (last == 0L || System.nanoTime()-last > TRACKING_LIMIT_NS || materials == null) return null
        val t = ReviewTilt(px,py,pz,yaw,pitch-target)
        val tx = parent?.pose ?: return null
        t.rotate(px,py,pz,false)
        tx.setPosition(Vector3(px-t.x,py-t.y,pz-t.z))
        tx.setQuaternion(Quat(t.qx,0f,t.qz,t.qw))
        val q = Vector4(-t.qx,0f,-t.qz,t.qw)
        materials?.forEach { it.setParameter("basis", q) }
        tilt = t
        boardDirty = true
        head.anchor = true
        return t.angle
    }

    fun clear() {
        if (tilt == null) return
        tilt = null
        boardDirty = true
        parent?.pose?.setPosition(Vector3(0f,0f,0f))
        parent?.pose?.setQuaternion(Quat(0f,0f,0f,1f))
        materials?.forEach { it.setParameter("basis", Vector4(0f,0f,0f,1f)) }
    }

    fun track(head: Head, w: Walk, x: Float, y: Float, z: Float, h: Float, v: Float, f: Float): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return head.lost()
        px = x
        py = y
        pz = z
        pitch = atan2(v, hypot(h,f))
        if (hypot(h,f) > .09f) yaw = atan2(h,f)
        last = System.nanoTime()
        val t = tilt ?: return head.located(w,x,y,z,h,v,f)
        t.rotate(-h,v,-f,true)
        val horizontal = -t.x
        val vertical = t.y
        val front = -t.z
        t.local(x,y,z)
        return head.located(w,t.x,t.y,t.z,horizontal,vertical,front)
    }

    fun finger(hand: Finger, x: Float, y: Float, z: Float) {
        val t = tilt ?: return hand.sample(x,y,z)
        t.local(x,y,z)
        hand.sample(t.x,t.y,t.z)
    }
}
