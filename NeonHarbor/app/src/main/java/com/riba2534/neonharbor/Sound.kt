package com.riba2534.neonharbor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.*

/** One stereo stream. Only the synthesizer thread owns the AudioTrack and oscillators. */
internal class Sound : AutoCloseable {
    private val gate = Object()
    @Volatile private var running = true
    @Volatile private var muted = true
    @Volatile private var cover = .23f
    @Volatile private var water = 0f
    @Volatile private var rail = 0f
    @Volatile private var pan = 0f
    @Volatile private var kettle = 0f
    @Volatile private var cookPan = 0f
    @Volatile private var stride = 0
    @Volatile private var radio = 0f
    @Volatile private var radioPan = 0f
    @Volatile private var station = 0
    private val cue = AtomicInteger(-1)
    private val thread = Thread({ runCatching { stream() }.onFailure {
        Log.w(TAG, "Audio unavailable: ${it.javaClass.simpleName}")
    } }, "HarborSound")

    fun start() = thread.start()
    fun mute(stop: Boolean) {
        if (muted == stop) return
        synchronized(gate) {
            muted = stop
            if (stop) cue.set(-1)
            gate.notifyAll()
        }
    }

    fun play(signal: Int) = cue.set(signal)
    fun locate(game: Shift) {
        val w = game.walk
        val inside = abs(w.x) < 3.5f && w.z > 0f
        val shelter = !w.upper && (w.z in -17.5f..-15.2f ||
            w.z in -13.48f..-9.96f || (abs(w.x) in 2.08f..4.16f && w.z in -8.9f..-.5f))
        cover = if (inside) .17f else if (shelter) .54f else 1f
        water = ((-w.z - 4f) / 14f).coerceIn(0f, 1f).let { it * it }
        val dx = game.train - w.x
        val dz = -11.7f - w.z
        val d = sqrt(dx * dx + dz * dz + 9f)
        rail = (if (inside) .21f else 1f) / (1 + d * d * .019f)
        pan = (dx * cos(w.yaw) - dz * sin(w.yaw)) / d
        val pot = hypot(-1.3f - w.x, 3.16f - w.z)
        kettle = if (inside) 1f / (1f + pot * pot) else 0f
        cookPan = ((-1.3f - w.x) * cos(w.yaw) - (3.16f - w.z) * sin(w.yaw)) / max(1f, pot)
        stride = (w.distance / .69f).toInt()
        val distance = hypot(w.x + 2.449f, w.z + 5.994f)
        radio = if (inside || w.upper || w.x > 4.1f) 0f else ((3.85f - distance) * .3f).coerceIn(0f, 1f)
        radioPan = ((-2.449f - w.x) * cos(w.yaw) + (5.994f + w.z) * sin(w.yaw)) / max(1f, distance)
        station = game.channel
    }

    private fun stream() {
        val output = AudioTrack.Builder().setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        ).setAudioFormat(
            AudioFormat.Builder().setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        ).setBufferSizeInBytes(max(8192, AudioTrack.getMinBufferSize(24000,
            AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT))).build()
        try {
            val pcm = ShortArray(768)
            val hz = doubleArrayOf(119.0, 293.665, 369.994, 440.0, 587.33, 732.0, 261.63, 329.63, 392.0)
            val motifs = arrayOf(intArrayOf(6, 0, 8, 0), intArrayOf(3, 1, 2, 0), intArrayOf(8, 6, 7, 4))
            var seed = 112358
            var tick = 0L
            var lastStep = 0
            var step = 0.0
            var chime = 0.0
            var pitch = 0.0
            var echo = 0.0
            var low = 0.0
            var hiss = 0.0
            var rain = 0.0
            while (running) {
                if (muted) {
                    if (output.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        output.pause()
                        output.flush()
                    }
                    synchronized(gate) { while (running && muted) gate.wait() }
                    continue
                }
                if (output.playState != AudioTrack.PLAYSTATE_PLAYING) output.play()
                val note = cue.getAndSet(-1)
                if (note in hz.indices) {
                    pitch = hz[note]
                    chime = if (note == 0) .086 else .126
                    echo = if (note == 4) .145 else 0.0
                }
                if (lastStep != stride) {
                    lastStep = stride
                    step = .15
                }
                val traffic = rail
                val balance = pan
                val dist = water
                val steam = kettle
                val pot = cookPan
                val source = radio
                val bearing = radioPan
                val notes = motifs[station]
                for (i in pcm.indices step 2) {
                    val t = tick++ * (2 * PI / 24000)
                    seed = 1664525 * seed + 1013904223
                    val noise = seed / 2147483648.0
                    low += .045 * (noise - low)
                    hiss += .54 * (noise - hiss)
                    rain += .003 * (cover - rain)
                    val shore = dist * (low * (.23 + .14 * sin(t * .239)) + .039 * sin(t * 73))
                    val wheels = traffic * (.138 * sin(t * 91) + .083 * sin(t * 182.9) + .42 * low)
                    val stove = steam * (.056 * (noise - hiss) + .021 * sin(t * 528))
                    val ping = chime * (sin(t * pitch) + .37 * sin(t * pitch * 2.013)) +
                        echo * (.76 * sin(t * 440) + .59 * sin(t * 293.665))
                    val bed = ping + shore + step * (sin(t * 97) + .36 * noise) + .078 * rain * hiss
                    var broadcast = 0.0
                    if (source > .001f) {
                        val noteIndex = notes[((tick / 12300) % 4).toInt()]
                        if (noteIndex > 0) {
                            val envelope = 1.0 - (tick % 12300) / 12300.0
                            broadcast = source * .073 * (sin(t * hz[noteIndex]) + low * .19) *
                                envelope * envelope * min(1.0, (1.0 - envelope) * 70)
                        }
                    }
                    val left = bed + broadcast * (1 - .73 * bearing) + wheels * (1 - .76 * balance) + stove * (1 - .72 * pot)
                    val right = bed + broadcast * (1 + .73 * bearing) + wheels * (1 + .76 * balance) + stove * (1 + .72 * pot)
                    pcm[i] = (left.coerceIn(-1.0, 1.0) * 23000).toInt().toShort()
                    pcm[i+1] = (right.coerceIn(-1.0, 1.0) * 23000).toInt().toShort()
                    step *= .9976
                    chime *= .99983
                    echo *= .999962
                }
                if (output.write(pcm, 0, pcm.size) < 0) break
            }
        } finally {
            output.release()
        }
    }

    override fun close() {
        synchronized(gate) {
            running = false
            gate.notifyAll()
        }
    }
}
