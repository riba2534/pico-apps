package com.riba2534.oilpaint3d.interaction

/** A button belongs to the panel that was actually drawn, even if ECS consumes it later. */
internal class StudioPanel private constructor(
    val paused: Boolean,
    val expanded: Boolean,
    private val phase: Any,
) {
    constructor() : this(false, true, Any())

    val canCollapse get() = expanded && !paused

    fun pressPause(shown: StudioPanel): StudioPanel {
        // A fold from the same frame must not swallow Pause. Repeated clicks on
        // the same button, including a stale Continue, cannot toggle twice.
        if (shown.phase !== phase) return this
        return StudioPanel(!paused, true, Any())
    }

    fun setExpanded(shown: StudioPanel, expand: Boolean): StudioPanel {
        if (paused || shown !== this || expand == expanded) return this
        return StudioPanel(false, expand, phase)
    }

    fun interrupted() = StudioPanel(paused, expanded, Any())

    fun showMain(loading: Boolean) = !loading && expanded
    fun showReopen(loading: Boolean, connected: Boolean) = !loading && !expanded && !connected
}
