package com.riba2534.crimsonloong.core

import com.riba2534.crimsonloong.BuildConfig

/** Monotonic ECS callback intervals, independent of SDK simulation deltas and display submissions. */
class UpdateWindow {
    private companion object { const val CAPACITY = 160 }
    private val samples = if (BuildConfig.DEBUG) LongArray(CAPACITY) else null
    private var previous = 0L
    private var count = 0
    private var total = 0L
    var fps = 0f
        private set

    fun reset() {
        previous = 0L
        count = 0
        total = 0L
        fps = 0f
    }

    fun tick(nowNs: Long, emit: ((String) -> Unit)? = null): Float {
        val diff = nowNs - previous
        val first = previous == 0L
        previous = nowNs
        if (first || diff <= 0L) return 0f
        if (BuildConfig.DEBUG) samples?.set(count, diff)
        count++
        total += diff
        if (total >= 1_000_000_000L || count == CAPACITY) {
            fps = count * 1_000_000_000f / total
            if (BuildConfig.DEBUG && emit != null && samples != null) {
                val raw = buildString {
                    for (i in 0 until count) {
                        if (i > 0) append(',')
                        append(samples[i])
                    }
                }
                emit("endNs=$nowNs n=$count ns=$raw")
            }
            count = 0
            total = 0L
        }
        return diff / 1_000_000_000f
    }
}
