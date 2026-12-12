package com.riba2534.pulsefoundry

import kotlin.math.*

/** Deterministic instrument bank. No encoded stems, external sound files or platform MIDI. */
class Bank {
    private val waves = arrayOfNulls<FloatArray>(300)
    init {
        for (id in 0..8) waves[id]=render(id)
        for (song in album.indices) for(e in Chart(Selection(song=song)).backing) {
            if(waves[e.sound]==null) waves[e.sound]=render(e.sound)
        }
    }
    operator fun get(sound: Int) = checkNotNull(waves[sound])

    private fun render(id: Int): FloatArray {
        val duration=when(id) {
            0 -> .24
            1 -> .47
            2,3 -> .82
            4 -> 1.45
            5 -> .52
            6,7 -> .065
            8 -> .14
            in 10..99 -> .42
            in 100..199 -> 1.75
            else -> .61
        }
        val midi=if(id<100) id-10 else id%100
        val freq=440*2.0.pow((midi-69)/12.0)
        val n=(RATE*duration).toInt()
        var seed=id+78
        var prev=0.0
        return FloatArray(n) { i ->
            seed=1664525*seed+1013904223
            val noise=seed/2147483648.0
            val hiss=(noise-prev)*.5
            prev=noise
            val t=i.toDouble()/RATE
            val a=2*PI*t
            val phase=a*freq
            val v=when(id) {
                0,4 -> {
                    val f=if (id==0) 518.0 else 364.0
                    val metal=sin(a*f*2.14)+sin(a*f*4.27)+sin(a*f*5.39)+sin(a*f*8.76)+sin(a*f*12.03)
                    (hiss*.68+.075*metal)*exp(-t*if(id==0) 24.0 else 3.9)
                }
                1 -> .48*sin(a*181+2.5*(1-exp(-90*t)))*exp(-24*t)+
                     (.50*noise+.36*hiss)*exp(-13*t)+.16*sin(a*348)*exp(-38*t)
                2,3 -> {
                    val f=if(id==2) 141.0 else 92.0
                    val p=a*f+5*(1-exp(-41*t))
                    (.71*sin(p)+.23*sin(p*1.58)*exp(-8*t))*exp(-7*t)+noise*.31*exp(-133*t)
                }
                5 -> sin(49*a+11*(1-exp(-44*t)))*exp(-9*t)+.22*noise*exp(-244*t)
                6,7 -> .68*sin(a*if(id==6) 960 else 1520)*exp(-70*t)
                8 -> (sin(a*793)+.37*noise)*exp(-41*t)
                in 10..99 -> (sin(phase)+.24*sin(phase*2)+.15*sin(phase*3))*exp(-6*t)
                in 100..199 -> (sin(phase*2)+.39*sin(phase*2.011)+.21*sin(phase*4))*
                    (1-exp(-22*t))*exp(-2.14*t)
                else -> sin(phase*2+1.8*sin(phase*4.01)*exp(-12*t))*exp(-6*t)
            }
            (v*min(1.0,(n-i)/600.0)*min(1.0,i/24.0)).toFloat()
        }
    }
}

/** Fixed-size stereo voice pool. Every event can start part-way through a write. */
class Mix(val chart: Chart, private val bank: Bank) {
    private class Voice {
        var wave=EMPTY
        var index=0
        var left=0f
        var right=0f
        companion object { val EMPTY=FloatArray(0) }
    }
    private val voices=Array(36) { Voice() }
    private val bus=FloatArray(2048)
    private var event=0
    var written=0L
        private set
    private fun play(id: Int, gain: Float, pan: Float, delay: Int=0) {
        val group=if (id<5 || id==8) 0..13 else 14..35
        var slot=voices[group.first]
        for(i in group) {
            val v=voices[i]
            if(v.index>=v.wave.size) { slot=v; break }
            if(v.wave.size-v.index < slot.wave.size-slot.index) slot=v
        }
        slot.wave=bank[id]
        slot.index= -delay
        slot.left=gain*min(1f,1-pan)
        slot.right=gain*min(1f,1+pan)
    }

    @Synchronized fun strike(hit: Strike, pan: Float) {
        play(hit.pad,.22f+.69f*hit.force,pan)
        if(hit.edge) play(8,hit.force*.38f,pan)
    }

    @Synchronized fun fill(dst: ShortArray) {
        val frames=dst.size/2
        require(dst.size%2==0 && dst.size<=bus.size)
        bus.fill(0f,0,dst.size)
        while(event<chart.backing.size && chart.backing[event].frame<written+frames) {
            val e=chart.backing[event++]
            play(e.sound,e.gain,e.pan,(e.frame-written).toInt())
        }
        for(v in voices) {
            if(v.index>=v.wave.size) continue
            val offset=max(0,-v.index)
            var src=max(v.index,0)
            val limit=min(frames,offset+v.wave.size-src)
            for(i in offset until limit) {
                val s=v.wave[src++]
                bus[i*2]+=s*v.left
                bus[i*2+1]+=s*v.right
            }
            v.index=src
        }
        for(i in dst.indices) {
            val s=bus[i]
            dst[i]=(s*27500f/(1f+.58f*abs(s))).toInt().coerceIn(-32767,32767).toShort()
        }
        written+=frames
    }
}

/** Monotonic playback frames, including 32-bit rollover. Pause freezes the last presentation. */
class Head {
    private var base=0L
    private var last=0L
    @Volatile var frozen=false
        private set
    var value=0L
        private set

    fun freeze(raw: Int?) {
        if(raw!=null) update(raw)
        frozen=true
    }

    fun resume() { frozen=false }

    fun update(raw: Int): Long {
        if(frozen) return value
        val now=raw.toLong() and 0xffffffffL
        if(last-now>0x80000000L) base+=0x100000000L
        last=now
        value=max(value,base+now)
        return value
    }
}
