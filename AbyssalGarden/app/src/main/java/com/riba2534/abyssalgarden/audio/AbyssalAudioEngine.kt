package com.riba2534.abyssalgarden.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streams real-time stereo underwater audio from [AbyssalSoundSynthesizer] to Android's
 * low-latency [AudioTrack] on a dedicated background thread, with true hardware pause/flush
 * and non-blocking shutdown.
 */
class AbyssalAudioEngine(
    private val sampleRate: Int = 24000,
) {
    private val synth = AbyssalSoundSynthesizer(sampleRate = sampleRate)
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    @Volatile private var activeTrack: AudioTrack? = null
    private var thread: Thread? = null

    fun setMuted(muted: Boolean) {
        synth.targetMuted = muted
    }

    fun updateMotion(
        swimSpeed: Float,
        depthY: Float,
        verticalVel: Float = 0f,
        boost01: Float = 0f,
    ) {
        synth.targetSpeed = swimSpeed
        synth.targetDepthY = depthY
        synth.targetVerticalVel = verticalVel
        synth.targetBoost01 = boost01
    }

    fun updateProximityAudio(
        leviathanProx01: Float,
        leviathanPan: Float,
        ventProx01: Float,
        ventPan: Float,
        jellyProx01: Float,
        jellyPan: Float,
    ) {
        synth.targetLeviathanProx01 = leviathanProx01
        synth.targetLeviathanPan = leviathanPan
        synth.targetVentProx01 = ventProx01
        synth.targetVentPan = ventPan
        synth.targetJellyProx01 = jellyProx01
        synth.targetJellyPan = jellyPan
    }

    fun triggerSonar(pan: Float = 0f, highPitch: Boolean = true) {
        synth.triggerSonar(pan = pan, highPitch = highPitch)
    }

    fun playNote(high: Boolean, pan: Float) = synth.playNote(high, pan)

    fun triggerEcho(pan: Float = 0f, isManta: Boolean = false) {
        synth.triggerEcho(pan = pan, isManta = isManta)
    }

    fun triggerLeviathanCall(pan: Float = 0f, isSonarResponse: Boolean = false) {
        synth.triggerLeviathanCall(pan = pan, isSonarResponse = isSonarResponse)
    }

    fun triggerBoostSurge() {
        synth.triggerBoostSurge()
    }

    fun triggerReefBump(strength01: Float) {
        synth.triggerReefBump(strength01)
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        paused.set(false)
        val t = Thread({ runAudioLoop() }, "AbyssalAudioThread").apply {
            priority = Thread.NORM_PRIORITY + 1
            isDaemon = true
        }
        thread = t
        t.start()
    }

    fun pause() {
        if (paused.compareAndSet(false, true)) {
            runCatching {
                activeTrack?.pause()
                activeTrack?.flush()
            }
        }
    }

    fun resume() {
        if (paused.compareAndSet(true, false)) {
            runCatching {
                if (running.get()) {
                    activeTrack?.play()
                }
            }
        }
    }

    fun release() {
        running.set(false)
        paused.set(false)
        // Unblock any AudioTrack.write() immediately before joining the audio thread
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        }
        thread?.interrupt()
        thread?.join(350)
        thread = null
        activeTrack = null
    }

    private fun runAudioLoop() {
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufBytes <= 0) {
            Log.w(TAG, "AudioTrack unsupported buffer size=$minBufBytes; audio disabled")
            running.set(false)
            return
        }
        val frameChunk = 512
        val bufBytes = maxOf(minBufBytes * 2, frameChunk * 4 * 2)
        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(bufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            activeTrack = track
            if (!paused.get()) {
                track.play()
            }
            var trackPaused = paused.get()
            val pcm = ShortArray(frameChunk * 2)
            while (running.get()) {
                val wantPause = paused.get()
                if (wantPause) {
                    if (!trackPaused) {
                        runCatching {
                            track.pause()
                            track.flush()
                        }
                        trackPaused = true
                    }
                    try {
                        Thread.sleep(50)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                } else if (trackPaused) {
                    runCatching { track.play() }
                    trackPaused = false
                }
                synth.renderStereoPcm16(pcm, frameChunk)
                val written = track.write(pcm, 0, pcm.size)
                if (written < 0) {
                    Log.w(TAG, "AudioTrack write error=$written")
                    try {
                        Thread.sleep(50)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Audio loop stopped: ${e.message}")
        } finally {
            activeTrack = null
            runCatching {
                track?.stop()
                track?.release()
            }
            running.set(false)
        }
    }

    companion object {
        private const val TAG = "AbyssalAudio"
    }
}
