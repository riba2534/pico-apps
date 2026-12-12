package com.riba2534.neonharbor

/** Debug-only raw monotonic samples. No string work or logging during a window. */
internal class Capture(private val publish: (String) -> Unit) {
    private val gaps = LongArray(8192)
    private var count = 0
    private var origin = 0L
    private var last = 0L

    fun tick(now: Long): Boolean {
        if (now <= last || count == gaps.size) {
            publish("window aborted startNs=$origin n=$count")
            return false
        }
        if (origin == 0L) origin = now
        else gaps[count++] = now - last
        last = now
        if (now - origin < 30_000_000_000L) return true
        for (i in 0 until count step 90) {
            publish(buildString {
                append("rawNs start=").append(origin).append(" index=").append(i).append(" data=")
                for (j in i until minOf(count, i + 90)) {
                    if (j > i) append(',')
                    append(gaps[j])
                }
            })
        }
        gaps.sort(0, count)
        fun percentile(p: Int) = gaps[(count * p + 99) / 100 - 1]
        val median = (gaps[(count - 1) / 2] + gaps[count / 2]) * .5
        val long = (0 until count).count { gaps[it] > 11_111_111L }
        publish("window complete startNs=$origin endNs=$now n=$count medianNs=$median " +
            "p95Ns=${percentile(95)} p99Ns=${percentile(99)} maxNs=${gaps[count-1]} overBudget=$long")
        return false
    }
}
