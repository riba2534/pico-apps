package com.riba2534.neonharbor

import kotlin.math.*

/** A side that is missing cannot earn a neutral sample via the other controller. */
internal class Controllers {
    private val left = Input()
    private val right = Input()
    private var mask = 0
    val side get() = left.side
    val forward get() = left.forward
    val turn get() = right.turn
    val live get() = left.live || right.live
    val walking get() = left.live

    @Synchronized fun clear(sides: Int = 3) {
        if (sides and 1 != 0) left.clear()
        if (sides and 2 != 0) right.clear()
    }

    @Synchronized fun push(now: Long, leftKeys: Int, rightKeys: Int,
                           lx: Float, ly: Float, rx: Float, ry: Float) {
        if (mask and 1 != 0) left.push(now, leftKeys, lx, ly, 0f)
        if (mask and 2 != 0) right.push(now, rightKeys, rx, ry, rx)
    }

    @Synchronized fun take(now: Long, connected: Int): Int {
        if ((connected xor mask) and 1 != 0) left.clear()
        if ((connected xor mask) and 2 != 0) right.clear()
        mask = connected
        val l = if (mask and 1 != 0) left.take(now) else 0
        val r = if (mask and 2 != 0) right.take(now) else 0
        return l or r
    }

    @Synchronized fun fresh(now: Long) = mask == 3 && left.fresh(now) && right.fresh(now)
}

/** A tracking discontinuity changes the horizontal reference only. Recalibration
 * is reserved for the first valid pose, an explicit recenter or a posture switch. */
internal open class HeadMotion {
    var x = 0f
        private set
    var y = 1.61f
        private set
    var z = 0f
        private set
    var yaw = 0f
        private set
    var pitchY = 0f
        private set
    private var baseline = 1.61f
    private var calibrate = true
    var anchor = true
    private var blockedX = 0f
    private var blockedZ = 0f
    private var lastX = 0f
    private var lastZ = 0f
    private var lastYaw = 0f

    fun recenter() {
        calibrate = true
        anchor = true
    }

    fun lost(): Boolean {
        anchor = true
        return false
    }

    private fun allowed(delta: Float, blocked: Float) = when {
        delta < 0 && blocked > 0 -> min(0f, delta + blocked)
        delta > 0 && blocked < 0 -> max(0f, delta + blocked)
        else -> delta
    }

    fun sample(px: Float, py: Float, pz: Float, next: Float, pitch: Float, w: Walk): Boolean {
        if (!px.isFinite() || !py.isFinite() || !pz.isFinite() ||
            !next.isFinite() || !pitch.isFinite()) return lost()
        val dx = px - x
        val dz = pz - z
        val explicit = calibrate
        if (calibrate) {
            baseline = py
            calibrate = false
        }
        val jump = hypot(dx, dz) > .62f
        val rebase = anchor || jump || abs(py - y) > .6f
        // A snap pivots around the current eye. Preserve the unconsumed physical
        // offset in the rotated frame so opposite snaps cancel even against a wall.
        if (explicit || jump || w.x != lastX || w.z != lastZ) {
            blockedX = 0f
            blockedZ = 0f
        } else if (w.yaw != lastYaw) {
            val a = w.yaw - lastYaw
            val oldX = blockedX
            blockedX = oldX * cos(a) + blockedZ * sin(a)
            blockedZ = blockedZ * cos(a) - oldX * sin(a)
        }
        if (!rebase) {
            val a = w.yaw - yaw
            val sx = cos(a) * dx + sin(a) * dz
            val sz = -sin(a) * dx + cos(a) * dz
            val ox = w.x
            val oz = w.z
            // Pay back clipped motion before moving away from the collision surface.
            val mx = allowed(sx, blockedX)
            val mz = allowed(sz, blockedZ)
            if (mx != 0f || mz != 0f) w.move(mx,mz)
            blockedX += sx - (w.x-ox)
            blockedZ += sz - (w.z-oz)
            w.yaw += atan2(sin(next - yaw), cos(next - yaw))
        }
        anchor = false
        lastX = w.x
        lastZ = w.z
        lastYaw = w.yaw
        x = px
        y = py
        z = pz
        yaw = next
        pitchY = pitch
        return true
    }
    val vertical get() = abs(pitchY) > .98f

    fun blink(game: Shift): Boolean {
        if (vertical) {
            game.tell("请放平视线再瞬移")
            return false
        }
        if (game.walk.blink()) return true
        game.tell("前方有障碍")
        return false
    }

    fun height(w: Walk) = (w.eye + y - baseline).coerceIn(w.floor + .34f, w.floor + 2.11f)
}
