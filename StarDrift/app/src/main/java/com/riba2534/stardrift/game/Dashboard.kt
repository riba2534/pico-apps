package com.riba2534.stardrift.game

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.sqrt

/** All four rows belong to one race update, including the two halves of the steering indicator. */
internal data class Dashboard(
    val speed: String, val boosting: Boolean, val lap: String, val place: String,
    val time: String, val best: String, val mode: Mode, val controls: String, val view: String,
    val nitro: Int, val gauge: Float, val charge: Float, val gear: String,
    val steer: Float, val throttle: Float, val grip: Boolean, val message: String,
) {
    companion object {
        const val DEFAULT = "左摇杆按下暂停  ·  B 切视角"

        fun read(r: Race, input: DriveInput, live: DriveInput, wheel: Boolean, view: ViewMode, banner: String): Dashboard {
            val k = r.player
            val countdown = r.phase == Phase.COUNTDOWN
            val demo = r.mode == Mode.DEMO
            val drive = if (demo) r.driving else live
            val text = if (!countdown && banner.isNotEmpty()) banner else r.sectorNotice.ifEmpty { r.hint(input) }
            return Dashboard(
                if (countdown) "起跑  ${ceil(r.countdown).toInt()}" else "${(abs(k.v) * 3.6f).toInt()} km/h",
                k.boosting, "${r.playerLapDisplay()}/${r.totalLaps}", "${k.place}/4",
                clock(r.raceTime), if (r.bestLap == Float.MAX_VALUE || r.bestLap <= 0f) "--" else clock(r.bestLap),
                r.mode, if (demo) "模拟驾驶" else if (wheel) "方向盘" else "摇杆",
                when (view) { ViewMode.CHASE -> "追尾"; ViewMode.COCKPIT -> "座舱"; ViewMode.OVERVIEW -> "沙盘" },
                k.nitroCount, k.nitroGauge, (k.driftTime / 2.6f).coerceIn(0f, 1f) * 2.6f,
                if (k.drifting) "${k.chargeLevel} 档" else "", drive.steer, drive.throttle, drive.drift,
                text.ifEmpty { DEFAULT },
            )
        }

        fun clock(t: Float): String {
            val ticks = round(t * 100f).toLong()
            val minutes = ticks / 6000
            if (minutes > 999) return "%dh%02dm".format(Locale.ROOT, minutes / 60, minutes % 60)
            val seconds = ticks / 100 % 60
            val fraction = ticks % 100
            return buildString(9) {
                append(minutes).append(':')
                if (seconds < 10) append('0')
                append(seconds).append('.')
                if (fraction < 10) append('0')
                append(fraction)
            }
        }
    }
}

/** Fixed advances prevent the timer, fastest lap and adjacent labels moving when a digit changes. */
internal enum class Face(val size: Int, val color: Long, chars: String) {
    WHITE(48, 0xffffffff, "0123456789km/h起跑"),
    GOLD(48, 0xffffc960, "0123456789km/h起跑"),
    VALUE(36, 0xff6deeff, "0123456789:./-hm首弯练习"),
    LABEL(29, 0xffbcd0f3, "0123档圈数名次用时最快单人氮气集模拟驾驶方向盘摇杆追尾座舱沙转油门握把"),
    NOTICE(34, 0xffffc960,
        "0123456789+-.·km/hABX，模拟驾驶回放左摇杆按下暂停切视角右扳机加速左右推摇杆转向小喷成功继续驶过练习终点" +
            "已集气档松握把喷射保持等第一格亮起扣到前方弯油门提示至少四成或使用氮气入时横任意捏住侧面开后再" +
            "双手倾斜出发最后一圈名完赛获得段秒"),
    ;

    val alphabet = chars.toSet().joinToString("")
    fun width(c: Char): Int = when {
        c == ' ' -> size / 3
        c.code > 255 -> size + 1
        c in ".:·" -> size / 3
        c == '/' -> size * 2 / 5
        c == 'm' -> size * 9 / 10
        else -> size * 13 / 20
    }
}

internal object DialAtlas {
    const val CELL = 64
    const val COLUMNS = 32
    const val WIDTH = CELL * COLUMNS
    const val HEIGHT = 1024
    const val NAVY = 0xff0a1229
    val bars = longArrayOf(0xff374468, 0xff6deeff, 0xffffc960, 0xffff81ea, 0xff95fca9)
    private val starts = IntArray(Face.entries.size)
    val cells: Int

    init {
        var next = 1 + bars.size
        for (face in Face.entries) {
            starts[face.ordinal] = next
            next += face.alphabet.length
        }
        cells = next
        check(cells * CELL <= COLUMNS * HEIGHT / 2)
    }

    fun index(face: Face, ch: Char): Int {
        val i = face.alphabet.indexOf(ch)
        require(i >= 0) { "Unsupported dashboard character" }
        return starts[face.ordinal] + i
    }
}

/** One dynamic position/normal/UV stream. A separate, immutable stream supplies white tint. */
internal class DialStream {
    companion object {
        const val QUADS = 128
        const val VERTICES = QUADS * 4
        const val STRIDE = 32
        const val BYTES = VERTICES * STRIDE
        const val COLOR_STRIDE = 4

        /** Four normalized unsigned bytes, including opaque alpha. All bits set in either byte order. */
        fun writeWhite(dst: ByteBuffer): Boolean {
            if (dst.remaining() < VERTICES * COLOR_STRIDE) return false
            repeat(VERTICES) { dst.putInt(-1) }
            return true
        }
    }

    private val vertices = FloatArray(BYTES / 4)
    private val boardEnd: Int
    private var cursor = 0
    private var last: Dashboard? = null

    init {
        // Rounded board with an opaque navy backing. The text and tracks sit in front of it.
        fun inset(y: Float): Float = 30f - sqrt(900f - (30f - y) * (30f - y))
        for (i in 0 until 8) {
            val y = i * 3.75f
            val a = inset(y)
            val b = inset(y + 3.75f)
            quad(a, y, 1080f - a, y + 3.75f, 0, 0f, b)
            quad(b, 310f - y - 3.75f, 1080f - b, 310f - y, 0, 0f, a)
        }
        quad(0f, 30f, 1080f, 280f, 0, 0f)
        label("氮气", 40, 144)
        label("集气", 330, 144)
        label("转向", 40, 206)
        label("油门", 370, 206)
        label("握把", 584, 206)
        label("用时", 715, 83, true)
        label("最快圈", 941, 83, true)
        boardEnd = cursor
    }

    fun update(frame: Dashboard, upload: () -> Boolean): Boolean {
        if (last == frame) return false
        cursor = boardEnd
        text(frame.speed, if (frame.boosting) Face.GOLD else Face.WHITE, 40, 61)
        if (frame.mode == Mode.PRACTICE) stat("单人", "首弯练习", 430) else {
            stat("圈数", frame.lap, 360)
            stat("名次", frame.place, 505)
        }
        text(frame.time, Face.VALUE, 715, 42, true)
        text(frame.best, Face.VALUE, 941, 42, true)
        meter(114, 144, 40, if (frame.nitro > 0) 1f else 0f, 1)
        meter(168, 144, 40, if (frame.nitro > 1) 1f else 0f, 1)
        meter(222, 144, 94, frame.gauge, 1)
        meter(404, 144, 84, frame.charge / 0.7f, 1)
        meter(502, 144, 84, (frame.charge - 0.7f) / (1.6f - 0.7f), 2)
        meter(600, 144, 84, (frame.charge - 1.6f) / (2.6f - 1.6f), 3)
        label(frame.controls, 698, 144)
        label(frame.view, 834, 144)
        meter(118, 206, 108, -frame.steer, 1, true)
        meter(244, 206, 108, frame.steer, 1)
        meter(448, 206, 118, frame.throttle, 4)
        meter(662, 206, 62, if (frame.grip) 1f else 0f, 2)
        label(frame.gear, 742, 206)
        text(frame.message, Face.NOTICE, 40, 266)
        vertices.fill(0f, cursor)
        check(upload())
        last = frame
        return true
    }

    fun write(dst: ByteBuffer): Boolean {
        dst.order(ByteOrder.nativeOrder()).asFloatBuffer().put(vertices)
        return true
    }

    private fun label(value: String, x: Int, y: Int, center: Boolean = false) = text(value, Face.LABEL, x, y, center)

    private fun stat(name: String, value: String, x: Int) {
        text(value, Face.VALUE, x, 42, true)
        label(name, x, 83, true)
    }

    private fun text(value: String, face: Face, x: Int, y: Int, center: Boolean = false) {
        var left = if (center) x - value.sumOf { face.width(it) } / 2 else x
        val h = face.size + 6
        for (ch in value) {
            val width = face.width(ch)
            require(left >= 32 && left + width <= 1048)
            if (ch != ' ') {
                quad(left.toFloat(), y - h * 0.5f, (left + width).toFloat(), y + h * 0.5f,
                    DialAtlas.index(face, ch), 0.002f)
            }
            left += width
        }
    }

    private fun meter(x: Int, y: Int, w: Int, portion: Float, color: Int, reversed: Boolean = false) {
        val width = w * portion.coerceIn(0f, 1f)
        val start = x + if (reversed) w - width else 0f
        if (width < w) quad(x.toFloat(), y - 9f, x + w.toFloat(), y + 9f, 1, 0.001f)
        if (width > 0f) quad(start, y - 9f, start + width, y + 9f, color + 1, 0.002f)
    }

    private fun quad(l: Float, t: Float, r: Float, b: Float, tile: Int, z: Float, inset: Float = -1f) {
        val cx = (tile % DialAtlas.COLUMNS + 0.5f) * DialAtlas.CELL
        val cy = (tile / DialAtlas.COLUMNS + 0.5f) * DialAtlas.CELL
        val bar = tile in 1..DialAtlas.bars.size
        val u = if (bar) 28f else (r - l) * 0.5f
        val v = if (bar) 9f else (b - t) * 0.5f
        fun point(x: Float, y: Float, du: Float, dv: Float) {
            vertices[cursor++] = (x - 540f) / 1080f
            vertices[cursor++] = (155f - y) / 1080f
            vertices[cursor++] = z
            vertices[cursor++] = 0f
            vertices[cursor++] = 0f
            vertices[cursor++] = 1f
            vertices[cursor++] = (cx + if (tile == 0) 0f else du) / DialAtlas.WIDTH
            vertices[cursor++] = (cy + if (tile == 0) 0f else dv) / DialAtlas.HEIGHT
        }
        point(l, t, -u, -v)
        point(if (inset < 0) l else inset, b, -u, v)
        point(if (inset < 0) r else 1080f - inset, b, u, v)
        point(r, t, u, -v)
    }
}
