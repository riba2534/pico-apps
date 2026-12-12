package com.riba2534.neonharbor

import android.util.Log
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import com.pico.spatial.core.ecs.Entity
import kotlin.math.*

/** A draw receipt proves Compose ran and the right entity was enabled.
 * The final compositor and crop must still be checked on the captured PNG. */
internal class FrameProbe {
    var observe: ((Long) -> Boolean)? = null
    private class Request(val mark: Int, val panel: Panel, val session: Session, val game: Shift) {
        var warm = 0
        var frames = 0
        var attempts = 0
    }
    private class Draw(val panel: Panel) {
        @Volatile var pixels: String? = null
    }
    private var pending: Request? = null
    private val request = mutableStateOf<Draw?>(null)

    fun arm(mark: Int, panel: Panel, session: Session, game: Shift) {
        pending = Request(mark,panel,session,game)
    }

    fun reset() {
        observe?.invoke(0L)
        observe = null
        pending = null
        if (request.value != null) request.value = null
    }

    fun tick(now: Long) {
        observe?.let { if (!it(now)) observe = null }
    }

    fun Modifier.observePanel(panel: Panel) = drawWithContent {
        val current = request.value
        drawContent()
        if (current != null && current.panel == panel && current.pixels == null) {
            current.pixels = "${size.width.roundToInt()}x${size.height.roundToInt()}"
        }
    }

    fun positioned(panel: Panel?, tip: Entity?, map: Entity?, head: Head, pose: PanelPlacement) {
        val job = pending ?: return
        val entity = if (panel == Panel.MAP) map else tip
        val other = if (panel == Panel.MAP) tip else map
        if (++job.attempts > 200) {
            Log.w(TAG,"board timeout mark=${job.mark} warm=${job.warm} frames=${job.frames}")
            reset()
            return
        }
        // Read the actual entity back after placement. The same panel may have
        // already been enabled and painted at startup, with a different caption.
        if (job.panel != panel || entity?.enabledInHierarchy != true || other?.enabledInHierarchy != false ||
            head.anchor || job.session.text != job.game.tip() ||
            !matches(entity,pose,panel == Panel.TIP,job.session.pixelsPerMetre)) {
            job.warm = 0
            job.frames = 0
            request.value = null
            return
        }
        if (job.warm < 2) {
            if (++job.warm == 2) request.value = Draw(panel)
            return
        }
        val pixels = request.value?.pixels ?: return
        if (++job.frames < 6) return
        val pitch = asin(head.pitchY.coerceIn(-1f,1f))
        val angle = pose.angle-head.yaw
        val yaw = atan2(sin(angle),cos(angle))
        val p = entity.pose.position
        val ahead = -(p.x-head.x)*sin(head.yaw)-(p.z-head.z)*cos(head.yaw)
        val side = (p.x-head.x)*cos(head.yaw)-(p.z-head.z)*sin(head.yaw)
        Log.i(TAG,"board mark=${job.mark} panel=$panel draw=$pixels frames=${job.frames} " +
            "pitch=$pitch yaw=$yaw depth=${pose.depth} slope=${pose.slope} " +
            "warm=${job.warm} ahead=$ahead side=$side up=${p.y-head.y}")
        // Keep the checked draw stable until another command, focus event or reset.
        pending = null
    }

    private fun matches(entity: Entity, pose: PanelPlacement, dock: Boolean, ppm: Float): Boolean {
        val transform = entity.pose
        val p = transform.position
        val q = transform.quaternion
        val s = transform.scaleVector
        val unit = ppm * PanelPlacement.width(dock) * pose.depth / 960f
        val dot = q.y*sin(pose.angle/2) + q.w*cos(pose.angle/2)
        return abs(p.x-pose.x)+abs(p.y-pose.y)+abs(p.z-pose.z) < .002f &&
            abs(dot) > .99999f && abs(s.x-unit)+abs(s.y-unit)+abs(s.z-unit) < .003f
    }
}
