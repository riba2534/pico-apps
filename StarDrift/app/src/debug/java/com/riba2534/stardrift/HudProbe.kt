package com.riba2534.stardrift

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.riba2534.stardrift.game.Mode
import com.riba2534.stardrift.game.Phase

/** Cold-launch-only controls. The release variant has no intent parsing or frozen data. */
internal object HudProbe {
    const val ENABLED = true
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUV"
    private val ticks = CharArray(128)
    private var mask = 0
    private var layout = "rows"
    val original get() = layout == "original"

    fun launch(intent: Intent) {
        layout = when (intent.getStringExtra("stardrift_hud")) {
            "original" -> "original"
            "frozen" -> "frozen"
            else -> "rows"
        }
    }

    // One character per ECS callback. A log boundary is the last character of each block.
    fun begin() { mask = 0 }
    fun hit(bit: Int) { mask = mask or bit }
    fun record(index: Int) { ticks[index] = ALPHABET[mask] }
    fun appendTo(out: StringBuilder, count: Int) {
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
