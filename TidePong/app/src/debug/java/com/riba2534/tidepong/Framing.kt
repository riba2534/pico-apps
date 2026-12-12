package com.riba2534.tidepong

import kotlin.math.atan2
import kotlin.math.hypot

/** 仅限显式取景。眼点和目标均以球台为原点，单位为米。 */
internal enum class Framing(val view: String, val eye: V, val target: V) {
    LOBBY("", V(.0,1.58,1.93), V(.0,1.60,.33)),
    TABLE("match", V(.06,1.69,2.77), V(.0,1.015,-.05)),
    SERVE("serve", V(-.285,1.565,2.41), V(.135,1.025,1.32)),
    LANDING("return", V(.93,1.315,-1.91), V(.43,.882,-.81)),
    // 近景给取图投影与头部中心之间的视差留出余量。保留双目共用的场馆变换。
    NET("cloth", V(-1.27,1.065,.554), V(-.79,.85,.0)),
    BAT("cloth", V(1.102,1.15,.795), V(.93,.931,.192)),
    DOWN("serve", V(.607,1.965,1.745), V(.175,.925,1.42)),
    LOW("cloth", V(1.25,.555,1.59), V(.53,.355,.84)),
    SIDE("match", V(-2.16,1.12,.53), V(.0,.905,.0)),
    ROOF("roof", V(-2.29,1.38,2.14), V(.49,1.86,-.10)),
    RESULT("match", V(.0,1.51,1.93), V(.0,1.53,.33));

    // 眼睛沿局部 -Z 看，以球馆竖直方向为上。一次刚体变换同时对齐双眼。
    fun align(head: Pose): Pose {
        val back = eye-target
        val yaw = Q.angle(UP, atan2(back.x,back.z))
        val pitch = Q.angle(RIGHT, -atan2(back.y,hypot(back.x,back.z)))
        val world = (head.q.unit()*(yaw*pitch).inverse()).unit()
        return Pose(head.p-world.rotate(eye),world)
    }

    companion object {
        fun select(view: String, shot: String?) = if (shot.isNullOrEmpty()) null
            else entries.singleOrNull { it.view==view && it.name.lowercase()==shot }
    }
}
