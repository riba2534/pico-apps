package com.riba2534.neonharbor

internal enum class Panel { MAP, TIP, HIDDEN }

/** A press belongs to one physical panel pose. The scene may have had to
 * move that pose after a press but before Compose delivers the click. */
internal class PanelPress {
    @Volatile var held = false
        private set
    private var revision = 0L
    private var atPress = 0L
    private var owner: Panel? = null
    private var lastUpdate = 0L
    private var continuous = false
    private var validSince = 0L
    private var activeHands = 0
    private var interruptedHands = 0
    var headTime = 0L
        private set
    var handTime = 0L
        private set

    @Synchronized fun interrupt(mask: Int) {
        interruptedHands = interruptedHands or mask
        continuous = false
        invalidate()
    }

    // Called under the same lock as publication of the poses. A bad sample
    // followed by a good one before the next scene update still breaks a press.
    @Synchronized fun headSample(now: Long, usable: Boolean) {
        if (!usable || (headTime != 0L && now-headTime !in 0L..TRACKING_LIMIT_NS)) interrupt(3)
        headTime = if (usable) now else 0L
    }

    @Synchronized fun handSample(now: Long, mask: Int) {
        val remaining = if (now-handTime in 0L..TRACKING_LIMIT_NS) mask else 0
        val lost = activeHands and remaining.inv()
        if (lost != 0) interrupt(lost)
        handTime = now
        activeHands = mask
    }

    private fun fresh(now: Long) = headTime != 0L && now-headTime in 0L..TRACKING_LIMIT_NS &&
        (activeHands == 0 || now-handTime in 0L..TRACKING_LIMIT_NS)

    // A rendering stall is separate from a tracking gap. In particular a
    // continuous stream of samples can bridge up to 250 ms between updates.
    @Synchronized fun beforeQueue(now: Long, tracked: Boolean, previous: Int, present: Int): Int {
        // A hand can first appear, then time out, entirely between two updates.
        if (activeHands != 0 && now-handTime > TRACKING_LIMIT_NS) {
            interrupt(activeHands)
            activeHands = 0
        }
        val ready = tracked && fresh(now) && (previous and present) == previous &&
            (lastUpdate == 0L || now-lastUpdate in 0L..250_000_000L)
        if (!ready) invalidate()
        if (!continuous && ready) validSince = now
        continuous = ready
        lastUpdate = now
        val lost = interruptedHands
        interruptedHands = 0
        return lost
    }

    @Synchronized fun invalidate() {
        revision++
        held = false
    }

    // Compose timestamps are uptime milliseconds. Only convert elapsed time,
    // never compare their absolute value with the scene's nanosecond clock.
    private fun eligible(now: Long, ageMs: Long) = continuous && fresh(now) &&
        ageMs in 0L..((now-validSince) / 1_000_000L)

    @Synchronized fun begin(panel: Panel, now: Long, ageMs: Long = 0L) {
        owner = panel
        held = eligible(now,ageMs)
        atPress = if (held) revision else -1
    }

    @Synchronized fun end(panel: Panel, now: Long, ageMs: Long = 0L): Boolean {
        if (owner != panel) return false
        if (!held || !eligible(now,ageMs)) atPress = -1
        held = false
        return revision == atPress
    }

    @Synchronized fun cancel(panel: Panel) {
        if (owner == panel && held) {
            held = false
            atPress = -1
        }
    }

    @Synchronized fun ticket(panel: Panel, now: Long): Long {
        if (!continuous || !fresh(now)) return -1
        // Semantics and keyboard activation need no preceding pointer press.
        if (owner == null) return revision
        val valid = owner == panel && atPress == revision
        owner = null
        held = false
        return if (valid) atPress else -1
    }

    @Synchronized fun current(ticket: Long, now: Long) = continuous && revision == ticket && fresh(now)
}

/** Resolve only after queued commands and controller edges have both been applied. */
internal class Navigation {
    var requested = Panel.TIP
    var canHide = false
        private set
    private var interrupted = true
    private var previous = Panel.TIP
    private var lastPaused = false

    fun interrupt() { interrupted = true }

    /** Per-hand disconnects are handled by Controllers. Only global transitions brake both. */
    fun resolve(paused: Boolean, hands: Int, fresh: Boolean): Boolean {
        canHide = !paused && hands == 3 && fresh && !interrupted
        if (!canHide && requested == Panel.HIDDEN) requested = Panel.TIP
        val brake = interrupted || previous != requested || lastPaused != paused
        previous = requested
        lastPaused = paused
        interrupted = false
        return brake
    }
}
