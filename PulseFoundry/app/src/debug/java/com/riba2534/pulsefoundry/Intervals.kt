package com.riba2534.pulsefoundry

/** Unclipped update intervals. This metric cannot measure compositor submissions. */
internal class Intervals(
    private val enabled: ()->Boolean,
    private val capture: ((String,Long,LongArray,FloatArray,Int)->Unit)?=null
) {
    private var previous=0L
    private var n=0
    private var total=0L
    private var longest=0L
    private var late=0
    private var runtime=0.0
    private val samples=LongArray(512)
    private val delta=FloatArray(512)
    private var phase=""
    fun add(now: Long, dt: Float, segment: String="PLAY"): String? {
        val current=if(enabled()) segment else ""
        if(current!=phase) {
            val line=flush()
            phase=current
            previous=now
            return line
        }
        if(current.isEmpty()) return null
        val gap=now-previous
        previous=now
        if(gap==now || gap<=0) return null
        delta[n]=dt
        samples[n++]=gap
        total+=gap
        longest=maxOf(longest,gap)
        if(gap>13_000_000L) late++
        runtime+=dt
        if(total<5_000_000_000L && n<samples.size) return null
        return flush()
    }

    // Deliberate focus transitions need a boundary even if no update runs while paused.
    fun boundary(): String? {
        val line=flush()
        phase=""
        previous=0L
        return line
    }

    private fun flush(): String? {
        if(n==0) return null
        val start=previous-total
        capture?.invoke(phase,start,samples,delta,n)
        samples.sort(0,n)
        fun rank(p: Int)=samples[(n*p-1)/100]
        val line="phase=$phase startNs=$start endNs=$previous ecsHz=${n*1e9/total} runtimeDeltaSum=$runtime " +
            "p50Ns=${rank(50)} p95Ns=${rank(95)} p99Ns=${rank(99)} maxNs=$longest over13ms=$late n=$n submitted=unknown"
        total=0L
        longest=0L
        late=0
        n=0
        runtime=0.0
        return line
    }
}
