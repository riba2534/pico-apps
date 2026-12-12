package com.riba2534.stardrift.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.util.Log
import com.riba2534.stardrift.HudProbe

/**
 * Short effects through SoundPool (engine/drift loops support live rate changes), music through
 * MediaPlayer. All files live in assets/audio and are stored uncompressed (see build.gradle.kts).
 */
class Sfx(context: Context) {
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val pool = SoundPool.Builder().setMaxStreams(10).setAudioAttributes(attrs).build()
    private val ids = HashMap<String, Int>()
    private val loaded = HashSet<Int>()
    private var engineStream = 0
    private var driftStream = 0
    private var music: MediaPlayer? = null
    private var musicWanted = false
    private var prepared = false

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) synchronized(loaded) { loaded += id } }
        val names = listOf(
            "engine_loop", "drift_loop", "boost", "charge_1", "charge_2", "charge_3",
            "count_beep", "go_beep", "lap", "finish", "hit", "pad_boost",
        )
        for (n in names) {
            try {
                context.assets.openFd("audio/$n.wav").use { fd -> ids[n] = pool.load(fd, 1) }
            } catch (e: Exception) {
                if (HudProbe.ENABLED) Log.w(TAG, "load $n failed", e)
                else Log.w(TAG, "Sound effect unavailable")
            }
        }
        try {
            music = MediaPlayer()
            context.assets.openFd("audio/bgm_loop.wav").use { fd ->
                music!!.apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                    isLooping = true
                    setVolume(0.45f, 0.45f)
                    setOnPreparedListener {
                        if (music === it) {
                            prepared = true
                            if (musicWanted) it.start()
                        }
                    }
                    prepareAsync()
                }
            }
        } catch (e: Exception) {
            if (HudProbe.ENABLED) Log.w(TAG, "music init failed", e)
            else Log.w(TAG, "music init failed")
        }
    }

    private fun ready(name: String): Int? {
        val id = ids[name] ?: return null
        return if (synchronized(loaded) { id in loaded }) id else null
    }

    fun play(name: String, volume: Float = 1f, rate: Float = 1f) {
        val id = ready(name) ?: return
        pool.play(id, volume, volume, 1, 0, rate)
    }

    /** Keeps the engine loop running and maps speed (0..1+) and throttle to pitch/volume. */
    fun engine(active: Boolean, speed01: Float, throttle: Float, boosting: Boolean) {
        if (!active) {
            if (engineStream != 0) { pool.stop(engineStream); engineStream = 0 }
            return
        }
        if (engineStream == 0) {
            val id = ready("engine_loop") ?: return
            engineStream = pool.play(id, 0.4f, 0.4f, 2, -1, 0.6f)
        }
        val rate = (0.6f + 1.15f * speed01 + if (boosting) 0.25f else 0f).coerceIn(0.5f, 2f)
        val vol = (0.28f + 0.35f * throttle + 0.15f * speed01).coerceIn(0f, 0.85f)
        pool.setRate(engineStream, rate)
        pool.setVolume(engineStream, vol, vol)
    }

    fun drift(active: Boolean, intensity: Float) {
        if (active && driftStream == 0) {
            val id = ready("drift_loop") ?: return
            driftStream = pool.play(id, 0.5f, 0.5f, 1, -1, 1f)
        } else if (!active && driftStream != 0) {
            pool.stop(driftStream)
            driftStream = 0
        }
        if (driftStream != 0) {
            val v = (0.3f + 0.4f * intensity).coerceIn(0f, 0.8f)
            pool.setVolume(driftStream, v, v)
            pool.setRate(driftStream, 0.9f + 0.25f * intensity)
        }
    }

    fun music(on: Boolean) {
        musicWanted = on
        val m = music ?: return
        if (!prepared) return
        try {
            if (on && !m.isPlaying) m.start() else if (!on && m.isPlaying) m.pause()
        } catch (_: IllegalStateException) {
            // not prepared yet; the prepared listener starts it when wanted
        }
    }

    fun pauseAll() {
        pool.autoPause()
        music(false)
    }

    fun resumeAll(withMusic: Boolean) {
        pool.autoResume()
        music(withMusic)
    }

    fun release() {
        pool.release()
        prepared = false
        music?.setOnPreparedListener(null)
        music?.release()
        music = null
    }

    companion object {
        private const val TAG = "StarDriftSfx"
    }
}
