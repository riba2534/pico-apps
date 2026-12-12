package com.riba2534.abyssalgarden.render

import com.pico.spatial.core.ecs.Entity
import com.riba2534.abyssalgarden.garden.Vec3

/** Only the debug source set implements this temporary diagnostic. */
interface FrameStudy {
    val running: Boolean
    fun distant(part: AbymPayload): Boolean
    fun track(asset: String, entity: Entity, cell: Boolean = false, far: Boolean = false): CellDisplay
    fun begin(rangeOnly: Boolean, forward: Vec3)
    fun finishTick(startNs: Long, eye: Vec3, forward: Vec3)
    fun cancel()
}
