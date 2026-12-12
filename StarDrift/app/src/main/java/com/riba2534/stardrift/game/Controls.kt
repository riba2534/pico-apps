package com.riba2534.stardrift.game

import kotlin.math.abs
import kotlin.math.sign

data class Buttons(val down: Int = 0, val x: Float = 0f, val y: Float = 0f, val trigger: Float = 0f)
data class HandFrame(val buttons: Buttons, val pressed: Int, val lost: Boolean)

/** Separate per-hand edge accumulation. Hot-plug and focus changes require a neutral sample. */
class HandLatch {
    private var held = Buttons()
    private var edges = 0
    private var time = -1L
    private var armed = false
    private var lost = false
    private var linked = false

    @Synchronized fun push(value: Buttons, now: Long) {
        if (!value.x.isFinite() || !value.y.isFinite() || !value.trigger.isFinite()) {
            disconnect()
            return
        }
        if (time >= 0 && now - time > STALE_MS) disconnect()
        time = now
        if (!armed) {
            armed = value.down == 0 && value.trigger < 0.05f && abs(value.x) < 0.14f && abs(value.y) < 0.14f
            return
        }
        edges = edges or (value.down and held.down.inv())
        held = value
    }

    @Synchronized fun take(now: Long, tracked: Boolean): HandFrame {
        if (!tracked || time < 0 || now - time > STALE_MS) disconnect()
        if (tracked && armed) linked = true
        val frame = HandFrame(held, edges, lost)
        edges = 0
        lost = false
        return frame
    }

    @Synchronized fun reset() {
        disconnect()
        lost = false
    }

    private fun disconnect() {
        lost = lost || linked
        linked = false
        armed = false
        held = Buttons()
        edges = 0
        time = -1L
    }

    companion object {
        const val PRIMARY = 1
        const val SECONDARY = 2
        const val STICK = 4
        const val GRIP = 8
        const val STALE_MS = 350L
        fun mask(primary: Boolean, secondary: Boolean, stick: Boolean, grip: Boolean) =
            (if (primary) PRIMARY else 0) or (if (secondary) SECONDARY else 0) or
                (if (stick) STICK else 0) or (if (grip) GRIP else 0)

        fun deadzone(v: Float): Float {
            if (!v.isFinite() || abs(v) <= 0.12f) return 0f
            return sign(v) * ((abs(v).coerceAtMost(1f) - 0.12f) / 0.88f)
        }
    }
}
