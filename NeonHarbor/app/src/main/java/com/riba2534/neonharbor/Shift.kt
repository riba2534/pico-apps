package com.riba2534.neonharbor

import kotlin.math.*

/** The button panel, recorded inputs and both controllers enter the same state machine. */
class Shift(val walk: Walk) {
    var restored = 0
        private set
    var time = 0f
        private set
    var paused = false
        private set
    var train = -19f
        private set
    var cart = -6.3f
        private set
    var pressed = -1
        private set
    var travel = 0f
        private set
    var message = "面馆外有四座失联的声标"
        private set
    private var feedback = 4f
    private var cartDirection = -1
    private var elapsed = 0L
    private var lastStamp = Long.MIN_VALUE
    private var lockUntil = 0L
    private var dialUntil = 0L
    @Volatile private var interrupted = true

    fun interruptClock() { interrupted = true }

    /** Account for foreground time before processing this frame's clicks. The
     * sample window and the animation's clamped integration step are independent. */
    fun stamp(now: Long, playing: Boolean) {
        if (!interrupted && playing && !paused && now > lastStamp) elapsed += now - lastStamp
        lastStamp = now
        interrupted = !playing
    }
    var channel = 0
        private set
    var dial = 0f
        private set
    val atRadio get() = !walk.upper && hypot(walk.x + 2.449f, walk.z + 5.994f) <= 1.28f

    fun onDial(x: Float, y: Float, z: Float) = atRadio && Cap.dial(x,y,z)

    fun tune(): Boolean {
        if (!atRadio || paused || elapsed < dialUntil) return false
        channel = (channel + 1) % 3
        dialUntil = elapsed + 320_000_000L
        tell(when (channel) {
            1 -> "二频  ·  灯塔晚钟"
            2 -> "三频  ·  码头和弦"
            else -> "一频  ·  船队报时"
        })
        return true
    }
    val target get() = bells.getOrNull(restored)
    val done get() = restored == bells.size

    fun tip(): String {
        if (paused) return "已暂停"
        if (feedback > 0f) return message
        if (atRadio) return "电台  ·  触碰大旋钮或扣扳机换台"
        val b = target ?: return "船队已归港  ·  随时可以再走一夜"
        val distance = hypot(walk.x - b.x, walk.z - b.z)
        val angle = atan2(walk.x - b.x, walk.z - b.z) - walk.yaw
        val where = when {
            b.upper && !walk.upper -> "两侧楼梯上桥"
            !b.upper && walk.upper -> "下桥"
            distance < 1.48f -> "触碰红钮或扣扳机"
            cos(angle) > .84f -> "前方"
            cos(angle) < -.84f -> "身后"
            sin(angle) > 0 -> "左边"
            else -> "右边"
        }
        return "${restored + 1}/4  ${b.title}  $where  ${distance.roundToInt()}米"
    }

    fun reset() {
        restored = 0
        time = 0f
        train = -19f
        cart = -6.3f
        walk.porterZ = cart
        cartDirection = -1
        lockUntil = 0L
        dialUntil = 0L
        channel = 0
        dial = 0f
        pressed = -1
        travel = 0f
        paused = false
        walk.place(stops[0])
        tell("第一站在面馆门外的鱼市")
    }

    fun pause(value: Boolean) {
        paused = value
        walk.brake()
    }

    fun tell(text: String) {
        message = text
        feedback = 2.45f
    }

    fun update(dt: Float) {
        if (paused || !dt.isFinite()) return
        val t = dt.coerceIn(0f, .046f)
        time += t
        feedback -= t
        // Standalone model replays can drive the same timer via update alone.
        if (lastStamp == Long.MIN_VALUE) elapsed += (dt.coerceAtLeast(0f) * 1e9).roundToLong()
        if (dial != channel.toFloat()) {
            dial += (channel - dial).coerceIn(-t * 8f, t * 8f)
        }
        train += t * if (restored >= 2) 7.8f else 3.8f
        if (train > 42f) train -= 84f
        val next = cart + t * .68f * cartDirection
        if (next < -13.4f || next > -3.55f || (!walk.upper && hypot(walk.x - CART_X, walk.z - next) < 1.18f &&
                abs(next - walk.z) < abs(cart - walk.z))) {
            cartDirection = -cartDirection
        } else cart = next
        walk.porterZ = cart
        val left = lockUntil - elapsed
        travel = if (left > 0) sin(left * (PI.toFloat() / 420_000_000f)) * .073f else 0f
    }

    /** A fingertip must enter the actual cap, including height and deck. */
    fun touch(x: Float, y: Float, z: Float): Int {
        for (i in bells.indices) {
            val b = bells[i]
            if (walk.upper != b.upper || abs(x-b.x) > .17f || abs(z-b.z) > .17f) continue
            val height = y - (if (b.upper) 3.4f else 0f) + (if (i == pressed) travel else 0f)
            if (Cap.contact(hypot(x-b.x,z-b.z),height)) return i
        }
        return -1
    }

    fun closest(): Int {
        for (i in bells.indices) {
            val b = bells[i]
            if (walk.upper == b.upper && hypot(b.x - walk.x, b.z - walk.z) <= 1.48f) return i
        }
        return -1
    }

    /** -1 ignored, 0 error, 1..4 number of stations now online. */
    fun strike(index: Int = closest()): Int {
        if (paused || elapsed < lockUntil || done) return -1
        if (index !in bells.indices || index != closest()) {
            tell("走到声标旁，靠近红色圆钮")
            return 0
        }
        pressed = index
        lockUntil = elapsed + 420_000_000L
        if (index != restored) {
            tell("频率不合，先去${target?.title}")
            return 0
        }
        restored++
        tell(when (restored) {
            1 -> "鱼市灯亮了，去高架下听第二声"
            2 -> "夜班列车提速了，去岸边呼叫船队"
            3 -> "航标收到回信，上桥敲响最后一声"
            else -> "四声相合，灯塔引船归港"
        })
        return restored
    }

    fun visitNext() {
        val b = target ?: return
        val stop = Stop(b.title, b.x - .86f, b.z + .36f, b.upper, -1.174f)
        if (walk.place(stop)) feedback = 0f
    }
}

/** The utility block has no opening in its east wall. A whole batch can be skipped
 * only when all four ground-plane corners are hidden behind the same solid facade.
 * Keep a margin at both edges for the eye separation and late head movement. */
fun occludedByWarehouse(w: Walk, minX: Float, minZ: Float, maxX: Float, maxZ: Float, top: Float): Boolean {
    if (w.upper || w.x < 8.5f || maxX >= 7.62f || top >= 14.9f) return false
    val near = (8.03f - w.x) / (maxX - w.x)
    val far = (8.03f - w.x) / (minX - w.x)
    val low = min(w.z + (minZ - w.z) * near, w.z + (minZ - w.z) * far)
    val high = max(w.z + (maxZ - w.z) * near, w.z + (maxZ - w.z) * far)
    return low > -8.18f && high < -2.64f
}

object Key {
    const val PANEL = 1
    const val BLINK = 2
    const val HOME = 4
    const val PAUSE = 8
    const val RIGHT = 16
    const val LEFT = 32
}

/** Preserve taps between render updates. A stale stream must return to neutral to re-arm. */
class Input {
    private var last = 0L
    private var previous = 0
    private var taps = 0
    private var armed = false
    private var x = 0f
    private var y = 0f
    private var r = 0f
    var side = 0f
        private set
    var forward = 0f
        private set
    var turn = 0f
        private set
    var live = false
        private set

    @Synchronized fun clear() {
        armed = false
        live = false
        taps = 0
        previous = 0
        side = 0f
        forward = 0f
        turn = 0f
    }

    @Synchronized fun push(now: Long, buttons: Int, sx: Float, sy: Float, rx: Float) {
        if (now - last > TRACKING_LIMIT_NS) clear()
        if (!sx.isFinite() || !sy.isFinite() || !rx.isFinite()) {
            clear()
            return
        }
        last = now
        if (buttons == 0 && hypot(sx, sy) < .19f && abs(rx) < .25f) armed = true
        if (!armed) return
        taps = taps or (buttons and previous.inv())
        previous = buttons
        x = sx.coerceIn(-1f, 1f)
        y = sy.coerceIn(-1f, 1f)
        r = rx.coerceIn(-1f, 1f)
    }

    @Synchronized fun fresh(now: Long) = last > 0L && now - last <= TRACKING_LIMIT_NS

    @Synchronized fun take(now: Long): Int {
        if (!armed || now - last > TRACKING_LIMIT_NS) {
            clear()
            return 0
        }
        live = true
        side = x
        forward = y
        turn = r
        val value = taps
        taps = 0
        return value
    }
}

/** Real intervals between System.update calls, independent of the simulation clamp. */
class Intervals {
    private val intervals = LongArray(450)
    private var last = 0L
    var count = 0
        private set
    fun mark(now: Long): Float {
        val gap = if (last == 0L) 0L else now - last
        last = now
        if (count < intervals.size && gap > 0L) intervals[count++] = gap
        return gap * 1e-9f
    }
    fun reset() { last = 0L; count = 0 }
    fun summary(): String? {
        if (count < intervals.size) return null
        intervals.sort()
        val hz = 1e9 * count / intervals.sum()
        val over = intervals.count { it > 11_111_111L }
        val median = (intervals[224] + intervals[225]) * .5e-6
        val peak = intervals.last() * 1e-6
        val p95 = intervals[ceil(count * .95).toInt() - 1] * 1e-6
        val p99 = intervals[ceil(count * .99).toInt() - 1] * 1e-6
        count = 0
        return "app update n=450 Hz=$hz medianMs=$median p95ms=$p95 p99ms=$p99 over11.11ms=$over maxMs=$peak"
    }
}

/** One conservative test per batch for the whole stereo pair. Never cull on steep pitch. */
class Sector(val cx: Float, val cz: Float, val radius: Float, val detailRange: Int) {
    var detailed = true
        private set
    fun visible(w: Walk, pitchY: Float): Boolean {
        val dx = cx - w.x
        val dz = cz - w.z
        val distance = hypot(dx, dz)
        if (detailRange > 0) {
            detailed = distance - radius < detailRange + if (detailed) 2f else 0f
            if (!detailed) return false
        }
        if (distance <= radius + 2.2f || abs(pitchY) > .39f) return true
        val forward = -sin(w.yaw) * dx - cos(w.yaw) * dz
        return forward + radius + 1.4f >= -.36f * distance
    }
}
