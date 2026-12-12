package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import kotlin.math.sqrt

/** 仅用于固定头显取证。位置及角度是球馆坐标系下的双眼中点、偏航和俯仰。 */
internal enum class PhotoView(
    val x: Double, val y: Double, val z: Double, val yaw: Double, val pitch: Double
) {
    MAIN(.0,1.45,1.1,.0,-14.0),
    RELEASE(.0,1.45,1.1,.0,-19.0),
    ROLL(-.51,.40,-16.26,-14.0,-7.0),
    FIRST(-.32,.43,-17.56,-11.0,-10.0),
    CHAIN(-.32,.43,-17.56,-11.0,-10.0),
    PIT(.04,.54,-19.31,2.0,-33.0),
    SWEEP(-.32,.43,-17.56,-11.0,-8.0),
    GUTTER(.14,.24,-15.43,-26.0,-10.0),
    RETURN(.27,.46,.14,-85.0,9.0),
    LEFT(.17,1.10,.418,-46.0,-19.0),
    RIGHT(1.40,1.08,.39,44.0,-20.0),
    CONTROLS(.0,1.45,1.1,37.0,-3.6),
    RESULT(.0,1.45,1.1,.0,.0),
    RESET(.0,1.45,1.1,.0,-14.0);

    val look=Rotation.y(Math.toRadians(yaw))*Rotation.x(Math.toRadians(pitch))

    fun prepare(g: Game) {
        when(this) {
            RESULT -> Rehearsal.finish(g)
            MAIN, LEFT, RIGHT, CONTROLS, RESET -> g.restart(Mode.SOLO)
            else -> Rehearsal.freeze(g,Rehearsal.Stop.valueOf(name))
        }
    }

    /** 仅在接收命令时取一次姿态。世界变换乘以约定的取景姿态等于当前真实眼位。 */
    fun place(head: Hand): Pair<Hand,Hand> {
        require(head.valid())
        val q=head.q
        val n=sqrt(q.x*q.x+q.y*q.y+q.z*q.z+q.w*q.w)
        val orientation=Rotation(q.x/n,q.y/n,q.z/n,q.w/n)*look.inverse()
        val offset=orientation*Rotation(x,y,z,.0)*orientation.inverse()
        val origin=Hand(head.x-offset.x,head.y-offset.y,head.z-offset.z,orientation)
        val board=when(this) {
            RESULT -> Hand(.0,1.45,-.52)
            MAIN, RELEASE, CONTROLS, RESET ->
                Hand(-1.14,1.33,-.41,Rotation.y(.62)*Rotation.x(-.055))
            else -> {
                // 特写时将控制台放在镜头背后，避免遮挡或停用承载调试入口的实体。
                val p=look*Rotation(.0,.0,2.0,.0)*look.inverse()
                Hand(x+p.x,y+p.y,z+p.z,look)
            }
        }
        val p=orientation*Rotation(board.x,board.y,board.z,.0)*orientation.inverse()
        return origin to Hand(origin.x+p.x,origin.y+p.y,origin.z+p.z,orientation*board.q)
    }
}
