package com.riba2534.neonharbor

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector4

/** Production always uses the unmodified tracking frame. */
internal class ViewOrigin {
    fun mount(): Entity? = null
    fun bind(@Suppress("UNUSED_PARAMETER") shaders: Collection<ShaderGraphMaterial>) = Unit
    fun clear() = Unit
    val boardDirty get() = false
    fun board(x: Float, y: Float, z: Float, radius: Float) = Vector4(x,y,z,radius)
    fun track(head: Head, w: Walk, x: Float, y: Float, z: Float, h: Float, v: Float, f: Float) =
        head.located(w, x, y, z, h, v, f)
    fun finger(hand: Finger, x: Float, y: Float, z: Float) = hand.sample(x,y,z)
}
