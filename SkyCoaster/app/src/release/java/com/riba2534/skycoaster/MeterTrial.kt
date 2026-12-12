package com.riba2534.skycoaster

import androidx.compose.runtime.Composable
import com.pico.spatial.core.ecs.Entity
import com.riba2534.skycoaster.model.SeatReference

/** Type surface for compile-time discarded debug branches. No renderer or launch flag in release. */
@Suppress("UNUSED_PARAMETER")
internal class MeterTrial {
    companion object { var requested=false }
    val moved get()=false
    @Composable fun MeterTrace(e: Engine) = Unit
    fun attach(add: (Entity)->Unit) = Unit
    @Composable fun Caption(engine: Engine,native: @Composable ()->Unit) = native()
    fun sync(strip: Entity?,seat: SeatReference,panel: Panel,moving: Boolean) = Unit
    fun report()=""
}
