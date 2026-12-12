package com.riba2534.stardrift

import android.content.Intent
import androidx.compose.ui.Modifier
import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Race
import com.riba2534.stardrift.game.RootPose
import com.riba2534.stardrift.game.Vec3
import com.riba2534.stardrift.game.ViewMode

internal fun Modifier.measuredSurface(): Modifier = this

/** Compile out all instrumentation and alternate layouts in the shipping build. */
@Suppress("UNUSED_PARAMETER")
internal object HudProbe {
    const val ENABLED = false
    const val original = false
    const val atlas = true
    const val inspect = false
    fun panelRotation(initial: Quat) = initial
    fun inspection(pose: RootPose, eye: Vec3, yaw: Float, initial: Quat) = pose
    fun wrote(bit: Int) = Unit
    fun launch(intent: Intent) = Unit
    fun begin() = Unit
    fun hit(bit: Int) = Unit
    fun resetTelemetry() = Unit
    fun sample(frameIndex: Int, elapsed: Long, dt: Float, race: Race, view: ViewMode): String? = null
    fun CheckPanelMetrics() = Unit
    fun text(h: HudState) = h
}
