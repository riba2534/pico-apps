package com.riba2534.neonharbor

import kotlin.math.*

internal object ReviewPlan {
    private val allowed = setOf("open","hide","close","visit","ring","seat","pause","home",
        "reset","left","right","blink","tune","trace","under","climb","cross","descend","inspect","backstep")

    fun key(cmd: String?, mark: Int): String? {
        if (cmd == null || mark <= 0) return null
        if (cmd in allowed) return cmd
        return cmd.toIntOrNull()?.let { stops.getOrNull(it)?.title }
    }

    // One named step through the same collision path as a short teleport.
    // Only the seated chart capture needs space for the narrow desktop crop.
    fun backstep(w: Walk): Boolean {
        val radio = stops[12]
        if (!w.seated || w.upper || hypot(w.x-radio.x,w.z-radio.z) > .015f ||
            abs(w.yaw-radio.yaw) > .02f) return false
        return w.move(sin(w.yaw)*.22f,cos(w.yaw)*.22f,blink=true)
    }

    // Inspection uses the same pitch response and
    // placement as a player looking up. The original prop close-ups stay separate.
    fun boardPitch(key: String, seated: Boolean): Float? = when (key) {
        "电台" -> if (seated) .21f else .09f
        "open" -> if (seated) .35f else null
        "天桥" -> if (seated) .09f else null
        else -> null
    }

    fun fixedPanel(key: String, w: Walk, panel: Panel?): Boolean {
        val radio = stops[12]
        if (w.seated || w.upper || hypot(w.x-radio.x,w.z-radio.z) > .015f ||
            abs(w.yaw-radio.yaw) > .02f) return false
        return (key == "open" && panel == Panel.TIP) || (key == "close" && panel == Panel.MAP)
    }

    // Only explicit debug view changes request a one-time elevation adjustment.
    fun pitch(key: String, seated: Boolean): Float? = when (key) {
        "汤碗" -> if (seated) -.212f else -.63f
        "电台" -> if (seated) -.105f else -.54f
        "生鱼","花茶","修理" -> if (seated) -.11f else -.34f
        "visit" -> if (seated) -.07f else -.40f
        "天桥","东廊","climb","cross" -> -.17f
        "沿岸","灯塔","航道","under" -> .13f
        "reset","descend" -> -.06f
        else -> if (stops.any { it.title == key }) -.075f else null
    }
}
