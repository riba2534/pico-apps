package com.riba2534.clockworkisles

/** Debug-only summaries of valid, uncapped game update intervals. */
internal class UpdateStats {
    private val milliseconds = FloatArray(256)
    private var samples = 0
    private var total = 0L
    private var sdk = 0f

    fun sample(elapsedNs: Long, sdkSeconds: Float): String? {
        if (elapsedNs<=0L) return null
        total += elapsedNs
        sdk += sdkSeconds
        milliseconds[samples++] = elapsedNs/1e6f
        if (samples!=milliseconds.size) return null
        milliseconds.sort()
        val message = "updates=$samples wallHz=" + (samples*1e9/total).toFloat() +
            " sdkDeltaSumSec=$sdk p50ms=${milliseconds[127]} p95ms=${milliseconds[243]} maxMs=${milliseconds.last()}"
        samples = 0
        total = 0
        sdk = 0f
        return message
    }
}
