package com.riba2534.neonharbor

import androidx.compose.ui.Modifier
import com.pico.spatial.core.ecs.Entity

/** No raw timing samples, frame callbacks or drawing observers in production. */
@Suppress("UNUSED_PARAMETER")
internal class FrameProbe {
    fun reset() = Unit
    fun tick(now: Long) = Unit
    fun Modifier.observePanel(panel: Panel) = this
    fun positioned(panel: Panel?, tip: Entity?, map: Entity?, head: Head, pose: PanelPlacement) = Unit
}
