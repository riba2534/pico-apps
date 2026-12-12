package com.riba2534.tidepong

import kotlin.math.*

private const val LOSS_NS = 115_000_000L

fun Pose.usable() = p.finite() && q.dot(q) in .85..1.15 &&
    !(p.norm2()<1e-8 && abs(q.w)>.99999)

/** 只跟随标定时的水平朝向。平时不会移动观察者、地平线或球桌。 */
fun stageOrigin(head: Pose, seat: Boolean): Pose {
    val forward = head.q.normal()
    val yaw = Q.angle(UP,atan2(forward.x,forward.z))
    val height = if (seat) 1.29 else head.p.y.takeIf { it in 1.30..2.08 } ?: 1.58
    return Pose(head.p-yaw.rotate(V(0.0,height,if (seat) 1.84 else 1.93)),yaw)
}

class Grip {
    var left = false
        private set
    private var correction = ID
    private var home = V(.18,1.02,1.49)
    private var prior: Pose? = null
    private var stable = .0
    private var shift = .0
    val settled get() = stable >= .125
    val sign get() = if (left) -1 else 1

    fun select(useLeft: Boolean) {
        left = useLeft
        correction = Q.angle(BACK,.48*sign)
        home = V(sign*.18,1.02,1.49)
        clear()
    }

    fun calibrate(raw: Pose) {
        correction = raw.q.inverse()*Q.angle(BACK,.52*sign)
        home = raw.p+(raw.q*correction).rotate(UP*.122)
        clear()
    }

    fun clear() {
        prior = null
        stable = .0
        shift = .0
    }

    /** 不在失追前后的采样间推算速度，重获后收集连续稳定的样本。 */
    fun sample(raw: Pose?, age: Double, dt: Double, seated: Boolean, incoming: V?): Pose? {
        if (raw==null || !raw.usable() || age !in 0.0..LOSS_NS*1e-9 || dt !in 0.0..0.5) {
            clear()
            return null
        }
        val old = prior
        prior = raw
        if (old!=null) {
            val displacement = (old.p-raw.p).length()
            val angle = 2*acos(abs(old.q.dot(raw.q)).coerceAtMost(1.0))
            if (displacement > min(.60,16*dt+.065) || angle>min(2.75,48*dt+.32) ||
                (!settled && (displacement>.035+dt || angle>.08+dt*5))) {
                stable = .0
                shift = .0
                return null
            }
            stable += min(.04,dt)
        }
        val q = (raw.q*correction).unit()
        var center = raw.p+q.rotate(UP*.122)
        if (seated) {
            val local = center-home
            val target = incoming?.x?.coerceIn(-.29,.29) ?: .10*sign
            shift += (target-shift).coerceIn(-dt*.83,dt*.83)
            center = V(shift+1.36*local.x,1.0+local.y,1.48+local.z*1.32)
        }
        return Pose(center,q)
    }
}

/**
 * 手柄回调与画面更新不同频。只有相邻的实测样本能构成一段挥拍，渲染重复读取
 * 同一姿态时不推进球。按入队时间逐段喂给固定步长模拟，不在传感器线程算物理。
 */
internal class SamplePath(private val grip: Grip) {
    private data class Hands(val left: Pose?, val right: Pose?, val at: Long, val discontinuity: Boolean)
    private val queue = ArrayDeque<Hands>(128)
    private var last = Long.MIN_VALUE
    var fit: Pose? = null
        private set
    private var other: Pose? = null
    var tracked = false
        private set

    @Synchronized fun offer(left: Pose?, right: Pose?, at: Long) {
        if (queue.isNotEmpty() && at <= queue.last().at) return
        val overflow = queue.size == 128
        if (overflow) queue.clear()
        queue.addLast(Hands(left,right,at,overflow))
    }

    @Synchronized private fun next(now: Long): Hands? =
        if (queue.isNotEmpty() && queue.first().at <= now) queue.removeFirst() else null

    @Synchronized fun discard() = queue.clear()

    private fun lost() {
        tracked = false
        fit = null
        other = null
        last = Long.MIN_VALUE
        grip.clear()
    }

    fun clear() {
        discard()
        lost()
    }

    class Serve(private var manualAt: Long = Long.MAX_VALUE, private var automaticAt: Long = Long.MAX_VALUE) {
        fun through(at: Long, game: Match, other: Pose?, enabled: Boolean) {
            if (at<manualAt && at<automaticAt) return
            val handFirst = manualAt<=automaticAt
            val button = automaticAt<=at
            if (manualAt<=at) manualAt = Long.MAX_VALUE
            if (button) automaticAt = Long.MAX_VALUE
            if (!enabled || game.phase!=Phase.READY || game.serveSide!=PLAYER) return
            if (handFirst && other!=null) game.toss(other.p+UP*.065)
            else if (button) game.toss()
        }
    }

    fun drain(now: Long, world: Pose, game: Match, playing: Boolean, serve: Serve? = null) {
        while (true) {
            val sample = next(now) ?: break
            val elapsed = if (last==Long.MIN_VALUE) 0L else sample.at-last
            if (last!=Long.MIN_VALUE && elapsed<=0) continue
            if (sample.discontinuity || elapsed>LOSS_NS) lost()
            val dt = if (last==Long.MIN_VALUE) .0 else elapsed*1e-9
            last = sample.at
            val hand = if (grip.left) sample.left else sample.right
            fit = hand?.let(world::local)
            other = (if (grip.left) sample.right else sample.left)?.let(world::local)
            val incoming = if (game.lastHit==CPU && game.phase==Phase.LIVE) game.ball.p else null
            val face = grip.sample(fit,.0,dt,game.control==Control.SEATED,incoming)
            val continuous = tracked
            tracked = face!=null && grip.settled
            // 在按下对应的那一段开始抛球，合帧时既不推迟到队尾，也不提前到队首。
            serve?.through(sample.at,game,other,playing && tracked)
            if (!tracked) {
                if (continuous) game.sync(null)
                if (!playing && face!=null) game.sync(face)
            } else if (!playing || !continuous) {
                game.sync(face)
            } else {
                game.frame(dt,requireNotNull(face))
            }
        }
        if (last==Long.MIN_VALUE) return
        if (now-last>LOSS_NS) {
            lost()
            game.sync(null)
        } else serve?.through(now,game,other,playing && tracked)
    }
}

/** 每个键单独保留首次按下的时刻。回调写下一批，画面线程读本批。 */
class Edges {
    private var held = 0
    private var pending = 0
    private val times = LongArray(Int.SIZE_BITS)
    private val captured = LongArray(Int.SIZE_BITS)
    var current = 0
        private set
    @Synchronized fun offer(mask: Int, time: Long = 0L) {
        var down = mask and (held or pending).inv()
        pending = pending or down
        while (down!=0) {
            times[down.countTrailingZeroBits()] = time
            down = down and (down-1)
        }
        held = mask
    }
    @Synchronized fun drain(until: Long = Long.MAX_VALUE): Int {
        // 画面线程读时钟后才到达的输入，与对应的姿态一起留在下一帧。
        current = 0
        var bits = pending
        while (bits!=0) {
            val i = bits.countTrailingZeroBits()
            if (times[i]<=until) {
                current = current or (1 shl i)
                captured[i] = times[i]
            }
            bits = bits and (bits-1)
        }
        pending = pending and current.inv()
        return current
    }
    fun at(key: Int): Long =
        if (current and key==0) Long.MAX_VALUE else captured[key.countTrailingZeroBits()]

    internal fun serve(otherTrigger: Int, play: Int): SamplePath.Serve? =
        if (current and (otherTrigger or play)==0) null else SamplePath.Serve(at(otherTrigger),at(play))

    /** 切换场景时清除已取出和待取出的边沿，保持按住状态，松开后再按才生效。 */
    @Synchronized fun discard() {
        current = 0
        pending = 0
    }
}
