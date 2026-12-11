package com.riba2534.oilpaint3d.oil

import kotlin.math.*

/** Shared metre coordinates for the tilted linen, stretcher, raised paint and controller ray. */
class CanvasFrame(cabin: Vec3) {
    val yaw = Quat.fromYaw(YAW)
    val pose = yaw * Quat.axisAngle(Vec3.RIGHT, -atan2(.11f, .994f))
    val right = pose.rotate(Vec3.RIGHT)
    val up = pose.rotate(Vec3.UP)
    val normal = pose.rotate(-Vec3.FORWARD)
    val center = cabin + BASE + yaw.rotate(Vec3(0f, 1.84f, .04f))
    val northWindow = cabin + Vec3(-.25f, 1.45f, -2.54f)
    val gold = point(.348f, -.376f, .056f)
    val undo = point(-.348f, -.376f, .056f)
    val station = center + yaw.rotate(Vec3(-.052f, 0f, 1.51f))

    fun point(x: Float, y: Float, depth: Float = 0f) = center + right * x + up * y + normal * depth
    fun local(p: Vec3): Vec3 = pose.conjugate().rotate(p - center)

    fun hit(origin: Vec3, forward: Vec3): Vec2? {
        if (!origin.isFinite() || !forward.isFinite() || forward.lengthSq() < .01f) return null
        val dir = forward.normalized()
        val approach = -dir.dot(normal)
        if (approach < .2f) return null
        val d = (origin - center).dot(normal) / approach
        if (d !in 0f..1.82f) return null
        val p = local(origin + dir * d)
        return if (abs(p.x) <= WIDTH / 2 && abs(p.y) <= HEIGHT / 2) Vec2(p.x, p.y) else null
    }

    fun aimedAt(target: Vec3, origin: Vec3, direction: Vec3): Boolean {
        val v = target - origin
        val ray = direction.normalized()
        val distance = v.dot(ray)
        return distance in 0f..1.82f && ray.dot(normal) < -.18f &&
            (v - ray * distance).lengthSq() <= .065f * .065f
    }

    companion object {
        val BASE = Vec3(-1.35f, .03f, -1.48f)
        const val YAW = .92f
        const val WIDTH = .82f
        const val HEIGHT = .62f
        const val BACK = -.018f
        const val THICKNESS = .026f
    }
}
