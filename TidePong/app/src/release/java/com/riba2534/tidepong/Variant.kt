package com.riba2534.tidepong

class LaunchActivity : GameActivity()

internal class SessionEvents {
    fun onRender(session: Session, busy: Boolean, now: Long, seconds: Double, delta: Float) = Unit
    fun onIdle() = Unit
}

internal object Variant {
    fun reset() = Unit
    fun input(session: Session, real: Pose?, dt: Double) = real
    fun origin(head: Pose, seated: Boolean) = stageOrigin(head,seated)
    fun start(session: Session) = Unit
    fun frame(session: Session) = Unit
}
