package com.riba2534.iphoneduo.content

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.riba2534.iphoneduo.model.Pose
import com.riba2534.iphoneduo.model.TableSurface
import com.riba2534.iphoneduo.model.nearestTable
import com.riba2534.iphoneduo.render.point
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal const val DESK_PERMISSION = "com.picovr.permission.SPATIAL_DATA"

private fun PlaneAnchor.table(): TableSurface? {
    if (semantics != SemanticLabelType.TABLE || planeOrientation != PlaneOrientation.HORIZONTAL_UPWARD) return null
    return TableSurface(transform.position.point(), boundingBoxSize.x, boundingBoxSize.y)
}

internal suspend fun hasSpatialPermission(context: Context): Boolean = withTimeoutOrNull(18_000L) {
    while (context.checkSelfPermission(DESK_PERMISSION) != PackageManager.PERMISSION_GRANTED) delay(250L)
    true
} ?: false

internal suspend fun detectDesk(head: Pose): TableSurface? {
    val updates = Channel<PlaneAnchor>(Channel.BUFFERED)
    val listener = PlaneTrackingManager.subscribeAnchorUpdate { update ->
        if (update.event != AnchorUpdate.Event.REMOVED) updates.trySend(update.anchor)
    }
    try {
        PlaneTrackingManager.start()
        return withTimeoutOrNull(7_000L) {
            val known = PlaneTrackingManager.loadAllAnchors().mapNotNull { it.table() }
            val ready = nearestTable(head, known)
            if (ready != null) return@withTimeoutOrNull ready
            for (anchor in updates) {
                val surface = anchor.table() ?: continue
                if (nearestTable(head, listOf(surface)) != null) return@withTimeoutOrNull surface
            }
            null
        }
    } finally {
        listener.cancel()
        updates.close()
        PlaneTrackingManager.stop()
        Log.i("DuoExhibit", "Desk scan ended")
    }
}
