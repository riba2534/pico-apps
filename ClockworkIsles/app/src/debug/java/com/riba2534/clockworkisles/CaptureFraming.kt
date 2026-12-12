package com.riba2534.clockworkisles

import kotlin.math.asin
import kotlin.math.atan2

/** One placement around the tracked eye. Never drive the camera or follow later head motion. */
internal class CaptureFraming {
    private data class Shot(val focus: V, val range: Float, val down: Float)
    private var pending: Shot? = null
    val waiting get() = pending!=null
    var stamp = ""
        private set

    fun request(mode: String, capture: Boolean) {
        stamp = ""
        pending = if (!capture) null else when (mode) {
            "desk" -> Shot(UP*.24f,1.30f,.50f)
            "wrong","retry","pause","restart" -> Shot(ZERO,.97f,.615f)
            "half","turn","undo","restore" -> Shot(UP*.097f,.46f,.49f)
            "finish" -> Shot(V(.016f,.105f,.006f),.415f,.32f)
            "bloom" -> Shot(UP*.085f,.425f,.61f)
            "coast" -> Shot(UP*.189f,.57f,.615f)
            "panel","hint","clearHint","reward" -> Shot(panelPose.p,.61f,-.25f)
            else -> null
        }
    }

    fun place(head: Pose, view: V): Pose {
        val shot = pending ?: return anchor(head,view)
        pending = null
        val pitch = asin((-(head.q*FRONT).y).coerceIn(-1f,1f))
        val roll = atan2((head.q*RIGHT).y,(head.q*UP).y)
        // Empirical centre of the 16:9 recording relative to the reported head pose.
        // The optical axis looks along -Z. Transform the focus first, not the viewer.
        val centre = V(.018f+.093f*shot.range,-.088f+.01f*shot.range,-.224f-shot.range)
        val orientation = head.q * axis(RIGHT,shot.down)
        stamp = " framed=true pitchRad=$pitch downRad=${shot.down} rollRad=$roll rangeM=${shot.range}"
        return Pose(head.at(centre)-orientation*shot.focus,orientation)
    }
}
