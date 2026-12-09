package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.oil.Viewpoint
import kotlin.math.hypot

/**
 * Curated scenic landmark navigator for X-key cycling & L3/R3 smart position reset.
 */
class LandmarkNavigator {
    var activeViewpointId: String = ""
        private set

    fun syncTo(viewpoints: List<Viewpoint>, id: String? = null) {
        activeViewpointId = when {
            id != null && viewpoints.any { it.id == id } -> id
            viewpoints.isNotEmpty() -> viewpoints.first().id
            else -> ""
        }
    }

    /** Advances to the next curated landmark in [viewpoints], wrapping back to index 0. */
    fun cycleNext(viewpoints: List<Viewpoint>): Pair<Int, Viewpoint>? {
        if (viewpoints.isEmpty()) return null
        val curIdx = viewpoints.indexOfFirst { it.id == activeViewpointId }
        val nextIdx = if (curIdx < 0) 0 else (curIdx + 1) % viewpoints.size
        val vp = viewpoints[nextIdx]
        activeViewpointId = vp.id
        return nextIdx to vp
    }

    /**
     * Smart L3/R3 reset: if the user wandered > 1.2m away from the active landmark, return there;
     * if already standing at it (or active is unknown), reset cleanly to the scene's origin viewpoint.
     */
    fun targetForReset(viewpoints: List<Viewpoint>, currentFeet: Vec3): Viewpoint? {
        if (viewpoints.isEmpty()) return null
        val current = viewpoints.firstOrNull { it.id == activeViewpointId }
        val target = if (current != null && hypot(currentFeet.x - current.x, currentFeet.z - current.z) > 1.2f) {
            current
        } else {
            viewpoints.first()
        }
        activeViewpointId = target.id
        return target
    }
}
