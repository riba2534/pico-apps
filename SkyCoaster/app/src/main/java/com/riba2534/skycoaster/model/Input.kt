package com.riba2534.skycoaster.model

enum class Command { GO, PAUSE, RESET, CENTER, MODE, CHALLENGE, SHADE, SHOT, FREEZE }

/** One snapshot per scene update. Run game callbacks only after releasing the input lock. */
class RideInput(private val ride: Ride, private val send: (Command, Boolean) -> Unit) {
    private val buttons = Edges()
    private val queued = ArrayList<Command>()

    fun post(command: Command) = synchronized(buttons) { queued.add(command) }
    fun lostFocus() = synchronized(buttons) {
        buttons.clear()
        queued.clear()
        queued.add(Command.FREEZE)
    }
    fun clearButtons() = buttons.clear()

    // Keep both four-bit masks distinct until rising edges have been detected.
    fun offer(left: Int, right: Int, now: Long) = buttons.offer((left shl 4) or right, now)

    fun dispatch(now: Long, triggerAllowed: Boolean, delta: Double, lostPad: Boolean) {
        val panel: List<Command>
        val bits: Int
        synchronized(buttons) {
            panel = if (queued.isEmpty()) emptyList() else queued.toList().also { queued.clear() }
            val edges = buttons.consume(now)
            bits = edges or (edges ushr 4)
        }
        if (bits and Edges.CENTER != 0 || Command.CENTER in panel) send(Command.CENTER, false)
        // A stop consumes the entire action batch but never forgets which keys are held.
        if (Command.FREEZE in panel) return send(Command.FREEZE, false)
        if (bits and Edges.PAUSE != 0 || Command.PAUSE in panel) return send(Command.PAUSE, false)
        if (ride.moving && (lostPad || !delta.isFinite() || delta > Ride.MAX_GAP)) return
        if (Command.RESET in panel) return send(Command.RESET, false)
        for (c in panel) {
            if (c == Command.MODE || c == Command.CHALLENGE || c == Command.SHADE) send(c, false)
        }
        when {
            Command.GO in panel -> send(Command.GO, false)
            Command.SHOT in panel -> send(Command.SHOT, false)
            bits and Edges.ACTION != 0 -> send(if (ride.moving) Command.SHOT else Command.GO, true)
            bits and Edges.PHOTO != 0 && ride.phase == Phase.MOVING && triggerAllowed ->
                send(Command.SHOT, false)
        }
    }
}

/** Callback pulses may be shorter than one display interval. A reconnect starts disarmed. */
class Edges {
    private var held = -1
    private var pending = 0
    private var stamp = 0L
    @Synchronized fun offer(bits: Int, now: Long) {
        if (now-stamp < TIMEOUT) pending = pending or (bits and held.inv())
        else pending = 0
        held = bits
        stamp = now
    }
    @Synchronized fun consume(now: Long): Int {
        val out = if (now-stamp < TIMEOUT) pending else 0
        pending = 0
        return out
    }
    @Synchronized fun clear() { held = -1; pending = 0; stamp = 0 }
    companion object {
        const val TIMEOUT = 450_000_000L
        const val ACTION = 1
        const val PAUSE = 2
        const val CENTER = 4
        const val PHOTO = 8
        fun mask(action: Boolean, pause: Boolean, center: Boolean, photo: Boolean): Int =
            (if (action) ACTION else 0) or (if (pause) PAUSE else 0) or
                (if (center) CENTER else 0) or (if (photo) PHOTO else 0)
    }
}
