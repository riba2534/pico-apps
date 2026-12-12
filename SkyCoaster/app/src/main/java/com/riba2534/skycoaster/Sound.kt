package com.riba2534.skycoaster

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.riba2534.skycoaster.model.*
import com.riba2534.skycoaster.render.Fjord
import kotlin.math.*

/** Mono stems spatialised from the listener's current world-space right vector. */
class Sound(context: Context) {
    // Only this queue touches live streams. In particular the mixer may call into
    // AudioFlinger, so never run stop/autoPause/autoResume on the Spatial update thread.
    private val thread=HandlerThread("SkyCoaster mixer").apply { start() }
    private val worker=Handler(thread.looper)
    private val pool=SoundPool.Builder().setMaxStreams(16).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build()
    private val samples=listOf("wind","wheel","lift","brake","surge","joint","latch","chime","welcome")
    private val ids=HashMap<String,Int>()
    private val streams=IntArray(5)
    @Volatile private var loaded=0
    @Volatile private var paused=false
    @Volatile private var closed=false
    private var timer=0.0

    init {
        pool.setOnLoadCompleteListener { _,_,status -> if(status==0) loaded++ }
        for(name in samples) context.assets.openFd("$name.wav").use { ids[name]=pool.load(it,1) }
    }
    private fun control(name: String,operation: ()->Unit) {
        worker.post {
            if(closed) return@post
            val begin=if(BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
            operation()
            if(BuildConfig.DEBUG) Log.i("Sky47","mixer=$name workUS=${(SystemClock.elapsedRealtimeNanos()-begin)/1000}")
        }
    }
    // Focus/lifecycle callbacks may race the scene update. Keep each flag change and
    // its queue insertion in order, without holding this lock on the mixer thread.
    @Synchronized fun pause() {
        if(!paused && !closed) { paused=true; control("pause",pool::autoPause) }
    }
    @Synchronized fun resume() {
        if(paused && !closed) { paused=false; control("resume",pool::autoResume) }
    }
    fun stop() = control("reset") {
        for(i in streams.indices) {
            if(streams[i]!=0) pool.stop(streams[i])
            streams[i]=0
        }
    }
    fun cue(name: String,volume: Double=.55,rate: Double=1.0,pan: Double=.0) {
        if(paused || closed) return
        worker.post {
            if(!paused && !closed) pool.play(ids.getValue(name),(volume*(1-pan)).toFloat(),
                (volume*(1+pan)).toFloat(),2,0,rate.toFloat())
        }
    }
    private fun mix(index: Int,volume: Double,rate: Double,pan: Double) {
        val id=streams[index]
        if(volume<.001) {
            if(id!=0) pool.stop(id)
            streams[index]=0
            return
        }
        val left=(volume*(1-pan)).toFloat()
        val right=(volume*(1+pan)).toFloat()
        if(id==0) streams[index]=pool.play(ids.getValue(samples[index]),left,right,3,-1,rate.toFloat())
        else {
            pool.setVolume(id,left,right)
            if(index!=4) pool.setRate(id,rate.toFloat())
        }
    }
    fun update(ride: Ride,f: Frame,right: V,dt: Double): Boolean {
        timer-=dt
        if(timer>0 || loaded<samples.size || paused || closed) return false
        timer=.052
        val speed=ride.renderedSpeed
        val braking=ride.braking
        // Copy the two mutable values. Frame and V are immutable model snapshots.
        worker.removeCallbacksAndMessages(mixToken)
        return worker.postAtTime({
            if(!paused && !closed) updateStreams(speed,braking,f,right)
        },mixToken,SystemClock.uptimeMillis())
    }
    private val mixToken=Any()
    private fun updateStreams(v: Double,braking: Boolean,f: Frame,right: V) {
        val tunnel=f.mark in 516.0..593.0
        val forward=(right dot f.f)*.33
        val stream=Fjord.falls-f.p
        val water=.48/(1+.0017*(stream dot stream))
        mix(0,(.052+v*.018)*(if(tunnel) .32 else 1.0),.76+v*.035,forward)
        mix(1,(if(tunnel) .68 else .35)*min(1.0,v/5),.57+v*.047,-forward)
        mix(2,if(f.mark in 11.0..136.0) .32 else .0,(v/6.7).coerceIn(.5,1.9),-forward)
        mix(3,if(braking) .42*smooth((v-4)/5) else .0,.71+v*.04,forward)
        mix(4,water,1.0,(right dot stream.unit())*.85)
    }
    @Synchronized fun release() {
        if(closed) return
        closed=true
        worker.removeCallbacksAndMessages(null)
        worker.post {
            pool.setOnLoadCompleteListener(null)
            pool.release()
            thread.quitSafely()
        }
    }
}
