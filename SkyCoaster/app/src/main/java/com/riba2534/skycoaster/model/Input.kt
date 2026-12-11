package com.riba2534.skycoaster.model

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
    }
}
