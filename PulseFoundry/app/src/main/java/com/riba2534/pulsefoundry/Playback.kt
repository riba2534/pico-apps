package com.riba2534.pulsefoundry

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log

/** Dedicated writer, one stream for accompaniment, clicks and live drums. */
class Playback(val mix: Mix, private val muted: Boolean) {
    private val signal=Object()
    private val head=Head()
    private var track: AudioTrack?=null
    @Volatile private var stopped=false
    private val paused get()=head.frozen
    @Volatile var error=false
        private set
    fun frame(): Long = synchronized(signal) {
        val t=track
        if(t==null || paused || stopped) head.value else head.update(t.playbackHeadPosition)
    }

    fun start() {
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            try { stream() }
            catch(e: Exception) {
                if (!stopped) {
                    Log.e("PulseFoundry","Audio output interrupted",e)
                    error=true
                }
            } finally {
                synchronized(signal) {
                    track?.release()
                    track=null
                }
            }
        },"Studio PCM").start()
    }

    private fun stream() {
        val mask=AudioFormat.CHANNEL_OUT_STEREO
        val encoding=AudioFormat.ENCODING_PCM_16BIT
        val minimum=AudioTrack.getMinBufferSize(RATE,mask,encoding)
        val t=AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(mask).setEncoding(encoding).build())
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(3840,minimum)).build()
        synchronized(signal) {
            track=t
            if (stopped) return
            if (muted) t.setVolume(0f)
            if (!paused) t.play()
        }
        val buf=ShortArray(384)
        var offset=buf.size
        while(!stopped) {
            synchronized(signal) { while(paused && !stopped) signal.wait() }
            if(stopped) break
            if(offset==buf.size) {
                mix.fill(buf)
                offset=0
            }
            val n=t.write(buf,offset,buf.size-offset,AudioTrack.WRITE_BLOCKING)
            if(n<0 && !stopped && !paused) error("PCM write failed $n")
            if(n>0) offset+=n
        }
    }

    fun pause() = synchronized(signal) {
        if(!paused && !stopped) {
            track?.pause()
            head.freeze(track?.playbackHeadPosition)
        }
    }

    fun resume() = synchronized(signal) {
        if(paused && !stopped) {
            head.resume()
            track?.play()
            signal.notifyAll()
        }
    }

    fun close() = synchronized(signal) {
        if(!stopped) {
            stopped=true
            track?.let {
                it.pause()
                Variant.closed(it,head,mix)
                it.flush()
            }
            signal.notifyAll()
        }
    }
}
