package com.riba2534.pulsefoundry

import kotlin.math.*

/** Rigid transforms for the debug stills. Neither world scale nor the runtime view is changed. */
internal data class Orientation(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(b: Orientation) = Orientation(
        w*b.x+x*b.w+y*b.z-z*b.y, w*b.y-x*b.z+y*b.w+z*b.x,
        w*b.z+x*b.y-y*b.x+z*b.w, w*b.w-x*b.x-y*b.y-z*b.z)

    fun apply(p: P): P {
        val a=2*(y*p.z-z*p.y)
        val b=2*(z*p.x-x*p.z)
        val c=2*(x*p.y-y*p.x)
        return P(p.x+w*a+y*c-z*b, p.y+w*b+z*a-x*c, p.z+w*c+x*b-y*a)
    }

    fun inverse()=Orientation(-x,-y,-z,w)

    companion object {
        fun direction(yaw: Float, pitch: Float): Orientation {
            val h=yaw*PI.toFloat()/360f
            val v=pitch*PI.toFloat()/360f
            return Orientation(cos(h)*sin(v),sin(h)*cos(v),-sin(h)*sin(v),cos(h)*cos(v))
        }
    }
}

internal data class CapturePose(val at: P, val rotation: Orientation) {
    fun point(p: P)=at+rotation.apply(p)

    // The virtual camera, expressed in the drum room, must coincide with
    // the measured initial eye. All later head motion stays relative to it.
    fun room(camera: CapturePose): CapturePose {
        val r=rotation*camera.rotation.inverse()
        return CapturePose(at-r.apply(camera.at),r)
    }

    fun panel(offset: P)=CapturePose(point(offset),rotation)

    companion object {
        val desk=P(0f,.317f,-1.18f)
        val meter=P(0f,.334f,-1.14f)
        val views=mapOf(
            "seat" to CapturePose(P(0f,.12f,.38f),Orientation.direction(0f,-24f)),
            "whole" to CapturePose(P(.53f,.20f,.88f),Orientation.direction(21f,-25f)),
            "skin" to CapturePose(P(-.115f,-.244f,-.016f),Orientation.direction(6f,-34f)),
            "brass" to CapturePose(P(.334f,-.087f,-.185f),Orientation.direction(-11f,-25f))
        )

        fun initial(at: P, q: Orientation): CapturePose? {
            val n=sqrt(q.x*q.x+q.y*q.y+q.z*q.z+q.w*q.w)
            if(!at.finite() || n !in .95f..1.05f) return null
            return CapturePose(at,Orientation(q.x/n,q.y/n,q.z/n,q.w/n))
        }
    }
}
