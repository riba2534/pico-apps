package com.riba2534.pulsefoundry

import kotlin.math.*

/** The contact path shared by live strokes, accessible strikes and the recorded-input player. */
class Session(val take: Take, val pads: List<Pad>, val mix: Mix, val onHit: (Strike)->Unit={}) {
    private val sticks=Array(2) { Stick(it,pads) }
    val lastContact=LongArray(5) { -RATE.toLong()*2 }
    val power=FloatArray(5)
    private val taps=arrayOfNulls<Strike>(2)
    private val history=arrayOfNulls<Strike>(32)
    private var historyIndex=0
    var lastHit: Strike?=null
        private set
    @Volatile var running=true
        private set

    @Synchronized fun pause() {
        running=false
        for (i in sticks.indices) lose(i)
    }

    fun resume() { running=true }

    fun lose(hand: Int) {
        sticks[hand].lost()
        taps[hand]=null
    }

    internal fun sweep(hand: Int, pose: Pose, ns: Long, frame: Long): Strike? =
        if(running) sticks[hand].feed(pose,ns,frame) else null

    fun pose(hand: Int, pose: Pose, ns: Long, frame: Long): Strike? =
        sweep(hand,pose,ns,frame)?.also(::commit)

    internal fun commit(hit: Strike) {
        strike(hit)
        onHit(hit)
    }

    private fun strike(hit: Strike) {
        lastContact[hit.pad]=hit.frame
        power[hit.pad]=hit.force
        lastHit=hit
        history[historyIndex++ and 31]=hit
        mix.strike(hit,(pads[hit.pad].center.x*1.3f).coerceIn(-.8f,.8f))
        take.judge(hit)
    }

    @Synchronized fun assist(pad: Int, frame: Long) {
        if(!running) return
        take.assisted=true
        val hand=if(pads[pad].center.x<0) 0 else 1
        val p=pads[pad]
        val top=p.target()
        val at=top+p.normal*p.surface(top)
        val grip=top+P(0f,.13f,.24f)
        val virtual=Stick(hand,pads)
        virtual.feed(Pose(grip,at+p.normal*.068f),1_000_000L,frame)
        val hit=virtual.feed(Pose(grip,at-p.normal*.018f),38_000_000L,frame) ?: return
        taps[hand]=hit
        strike(hit)
    }

    fun display(hand: Int, frame: Long): Pose? {
        val tap=taps[hand]
        if(tap!=null && frame-tap.frame<160*MS) {
            val age=(frame-tap.frame).toFloat()/(160*MS)
            val p=pads[tap.pad]
            val point=p.target()
            val lift=.118f*sin(age*PI.toFloat()*.5f)
            return Pose(point+P(0f,.13f,.24f),point+p.normal*(p.surface(point)+lift))
        }
        return sticks[hand].shown
    }

    fun cues(frame: Long, show: (Int,P)->Unit) {
        if(take.chart.bars==0) return
        val head=frame+take.setup.visualMs*MS
        val horizon=(take.chart.beat*1.65).roundToLong()
        take.visible(head,head+horizon) { note ->
            val p=pads[note.pad]
            val progress=((note.frame-head).toFloat()/horizon).coerceIn(0f,1f)
            // Keep the trail close to its own drum and below the distant runway.
            val travel=when(p.id) {
                0 -> .129f
                2 -> .154f
                4 -> .096f
                else -> .235f
            }
            // Keep the inboard edge clear of the raised bell, even just before contact.
            val landing=if(p.cymbal) .032f else .015f
            val rise=travel*take.setup.scale+.015f-landing
            show(note.pad,p.target()+P(0f,landing+rise*progress,0f))
        }
    }

    fun recent(frame: Long): List<Strike> = history.filterNotNull().filter { frame-it.frame in 0L..2L*RATE }

    fun advance(head: Long) = advance(head,0L)

    fun advance(head: Long, now: Long) {
        if(!running) return
        // Only irreversible timeouts wait for input. Cues, playback and progress use head.
        val confirmed=if(head>=take.chart.length) head else minOf(
            sticks[0].confirmedThrough(head,now),sticks[1].confirmedThrough(head,now))
        take.advance(confirmed)
    }
}
