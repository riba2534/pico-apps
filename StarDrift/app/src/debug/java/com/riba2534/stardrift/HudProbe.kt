package com.riba2534.stardrift

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.riba2534.stardrift.game.Mode
import com.riba2534.stardrift.game.Phase
import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Race
import com.riba2534.stardrift.game.RootPose
import com.riba2534.stardrift.game.Vec3
import com.riba2534.stardrift.game.ViewMode
import java.util.concurrent.atomic.AtomicInteger

internal fun Modifier.measuredSurface(): Modifier = drawWithContent { drawContent(); HudProbe.drawn() }

/** Cold-launch-only controls. The release variant has no intent parsing or frozen data. */
internal object HudProbe {
    const val ENABLED = true
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUV"
    private val ticks = CharArray(128)
    private var mask = 0
    private var layout = "atlas"
    val original get() = layout == "original"
    val atlas get() = layout == "atlas"
    private var frame = "natural"
    val inspect get() = frame != "natural"
    private val draws = AtomicInteger()
    private val writes = CharArray(128)
    private var changes = 0
    private val intervals = LongArray(ticks.size)
    private var samples = 0
    private var logTimer = 0f

    fun resetTelemetry() {
        samples = 0
        logTimer = 0f
    }

    /** Raw monotonic ECS update intervals, never clamped or presented as display submissions. */
    fun sample(frameIndex: Int, elapsed: Long, dt: Float, race: Race, view: ViewMode): String? {
        record(samples)
        intervals[samples++] = elapsed
        logTimer -= dt
        if (logTimer > 0f && samples < intervals.size) return null
        logTimer = 1f
        val k = race.player
        val row = StringBuilder(1450)
        row.append("n=").append(frameIndex).append(" phase=").append(race.phase).append(" mode=").append(race.mode)
            .append(" paused=").append(race.paused).append(" view=").append(view)
            .append(" time=").append(race.raceTime).append(" s=").append(k.s).append(" d=").append(k.d)
            .append(" v=").append(k.v).append(" lap=").append(race.playerLapDisplay())
            .append(" steer=").append(race.driving.steer).append(" drift=").append(k.drifting)
            .append(" charge=").append(k.chargeLevel).append(" firstTurbo=").append(race.firstTurbo)
            .append(" walls=").append(k.wallContacts).append(" order=").append(race.finishOrder)
        appendTo(row, samples)
        row.append(" ns=")
        for (i in 0 until samples) row.append(intervals[i]).append(',')
        samples = 0
        return row.toString()
    }

    /** Verify the widest combinations on the headset using its actual fonts and attachment density. */
    @Composable
    fun CheckPanelMetrics() {
        val measure = rememberTextMeasurer()
        val text = PicoTheme.typography.bodyLarge.copy(fontSize = 29.sp, lineHeight = 37.sp)
        val stat = PicoTheme.typography.titleLarge.copy(fontSize = 36.sp, lineHeight = 42.sp)
        val speed = PicoTheme.typography.headlineLarge.copy(fontSize = 48.sp, lineHeight = 52.sp)
        val tip = PicoTheme.typography.titleLarge.copy(fontSize = 34.sp, lineHeight = 44.sp)
        val button = PicoTheme.typography.titleLarge.copy(fontSize = 28.sp, lineHeight = 34.sp)
        LaunchedEffect(measure) {
            fun width(value: String, style: androidx.compose.ui.text.TextStyle = text) =
                measure.measure(value, style, softWrap = false).size.width
            val top = width("255 km/h", speed) + 2 * width("888:88.88", stat) +
                maxOf(2 * maxOf(width("3/3", stat), width("名次")), width("首弯练习", stat))
            val gauges = width("氮气集气模拟驾驶座舱") + 80 + 94 + 252 + 9 * 14
            val input = width("转向油门握把3 档") + 216 + 118 + 62 + 7 * 18
            val message = maxOf(width("前方右弯  ·  保持油门，等转向提示", tip),
                width("第 3 段 88888.88 秒  +88888.88", tip))
            val menu = maxOf(width("右扳机加速  ·  左扳机制动或倒车  ·  横推任意摇杆转向"),
                width("末圈分段（秒）  88888.88  /  88888.88  /  88888.88"))
            val buttons = listOf("三圈正赛（A）", "首弯练习（X）", "模拟驾驶回放", "静态车库").map { width(it, button) }
            android.util.Log.i("StarDriftScene", "HUD widths=[$top,$gauges,$input,$message]/1000 " +
                "menu=$menu/992 buttonText=$buttons buttonWidths=[252,252,240,186]")
        }
    }

    fun launch(intent: Intent) {
        layout = when (intent.getStringExtra("stardrift_hud")) {
            "original" -> "original"
            "frozen" -> "frozen"
            "rows" -> "rows"
            else -> "atlas"
        }
        frame = frameName(intent.getStringExtra("stardrift_frame"))
        draws.set(0)
    }

    fun frameName(value: String?) = when (value) {
        "inspect", "centered" -> value
        else -> "natural"
    }

    // Raise the inspection sightline by six degrees, keeping the entire dashboard and car together.
    fun panelRotation(initial: Quat, centered: Boolean = frame == "centered"): Quat =
        if (centered) initial * Quat.axisAngle(Vec3(1f, 0f, 0f), -0.105f) else initial

    // Rigid rotation about the recenter point. Never read or overwrite live head tracking here.
    fun inspection(pose: RootPose, eye: Vec3, yaw: Float, initial: Quat, centered: Boolean = frame == "centered"): RootPose {
        val tilt = panelRotation(initial, centered) * Quat.axisAngle(Vec3(1f, 0f, 0f), 0.205f) * Quat.axisAngle(Vec3.UP, -yaw)
        return RootPose(eye + tilt.rotate(pose.position - eye), tilt * pose.rotation, pose.scale)
    }

    // One character per ECS callback. A log boundary is the last character of each block.
    fun begin() { mask = 0; changes = 0 }
    fun hit(bit: Int) { mask = mask or bit }
    fun wrote(bit: Int) { changes = changes or bit }
    fun drawn() { draws.incrementAndGet() }
    fun record(index: Int) {
        ticks[index] = ALPHABET[mask]
        writes[index] = ALPHABET[changes or if (draws.getAndSet(0) > 0) 2 else 0]
    }
    fun appendTo(out: StringBuilder, count: Int) {
        out.append(" frame=").append(frame).append(" writes=").append(writes, 0, count)
        out.append(" layout=").append(layout).append(" marks=").append(ticks, 0, count)
    }

    @Composable
    fun text(h: HudState): HudState {
        if (layout != "frozen" || h.mode != Mode.DEMO || h.phase != Phase.RACING || h.paused) return h
        return remember { freeze(h) }
    }

    /** Freeze only strings and numeric labels. Bars, inputs, 3D scene and timing stay live. */
    internal fun freeze(h: HudState) = HudState().also {
        it.phase = h.phase
        it.mode = h.mode
        it.speedKmh = h.speedKmh
        it.countdown = h.countdown
        it.lap = h.lap
        it.totalLaps = h.totalLaps
        it.place = h.place
        it.raceTime = h.raceTime
        it.bestLap = h.bestLap
        it.wheelMode = h.wheelMode
        it.view = h.view
        it.drifting = h.drifting
        it.chargeLevel = h.chargeLevel
        it.banner = h.banner
        it.tip = h.tip
    }
}
