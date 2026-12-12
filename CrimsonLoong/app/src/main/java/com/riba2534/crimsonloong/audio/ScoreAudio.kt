package com.riba2534.crimsonloong.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import com.riba2534.crimsonloong.BuildConfig
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.WorldSpaceMapper
import com.riba2534.crimsonloong.core.clamp
import com.riba2534.crimsonloong.core.lerp
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synchronized spatial audio engine playing:
 * - Full 90-second procedurally composed stereo percussion, plucked strings and wind soundtrack (`audio/crimson_score.wav`)
 * - Zero-latency interactive dragon roars, celestial gong & synthesized thunderclap via SoundPool (6 streams, stereo-panned)
 *
 * Key hardening fixes:
 * - Closes every AssetFileDescriptor immediately after loading (zero FD leaks)
 * - Prepares MediaPlayer and synthesizes procedural thunder WAV on a background thread (never blocks main thread)
 * - Rate-limits MediaPlayer drift checks (600ms) with SEEK_CLOSEST + 850ms seek cooldown (zero per-frame Binder IPC)
 */
class ScoreAudio(context: Context) {
    private val appCtx = context.applicationContext
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "CrimsonAudioInit").apply { isDaemon = true }
    }

    @Volatile private var mediaPlayer: MediaPlayer? = null
    @Volatile private var soundPool: SoundPool? = null
    @Volatile private var sfxRoarRed = 0
    @Volatile private var sfxRoarWhite = 0
    @Volatile private var sfxGong = 0
    @Volatile private var sfxThunder = 0
    @Volatile private var prepared = false
    @Volatile private var muted = false
    @Volatile private var currentSpeed = 1.0f
    @Volatile private var released = false

    private var lastWantedPlay: Boolean? = null
    private var lastDriftCheckMs = 0L
    private var lastSeekMs = 0L

    init {
        initSoundPool()
        ioExecutor.execute {
            if (!released) initMediaPlayer()
            if (!released) initProceduralThunderSfx()
        }
    }

    private fun initSoundPool() {
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(6)
                .setAudioAttributes(attrs)
                .build()
            val am = appCtx.assets
            am.openFd("audio/roar_red.wav").use { sfxRoarRed = pool.load(it, 1) }
            am.openFd("audio/roar_white.wav").use { sfxRoarWhite = pool.load(it, 1) }
            am.openFd("audio/gong_chime.wav").use { sfxGong = pool.load(it, 1) }
            soundPool = pool
        }.onFailure {
            Log.w(TAG, if (BuildConfig.DEBUG) "SoundPool init failed: ${it.message}" else "SoundPool init failed")
        }
    }

    private fun initMediaPlayer() {
        runCatching {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            appCtx.assets.openFd("audio/crimson_score.wav").use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.isLooping = true
            mp.prepare()
            val vol = if (muted) 0f else 0.92f
            mp.setVolume(vol, vol)
            if (released) {
                mp.release()
                return
            }
            mediaPlayer = mp
            prepared = true
        }.onFailure {
            Log.w(TAG, if (BuildConfig.DEBUG) "Score MediaPlayer init failed: ${it.message}" else "Score MediaPlayer init failed")
        }
    }

    /** Synthesizes a compact 1.15s crisp thunderclap + sub-bass roll WAV once in cacheDir for SoundPool. */
    private fun initProceduralThunderSfx() {
        runCatching {
            val pool = soundPool ?: return
            val wavFile = File(appCtx.cacheDir, "crimson_thunder_v1.wav")
            if (!wavFile.exists() || wavFile.length() < 4096L) {
                writeThunderWav(wavFile)
            }
            if (!released) {
                sfxThunder = pool.load(wavFile.absolutePath, 1)
            }
        }.onFailure {
            Log.w(TAG, if (BuildConfig.DEBUG) "Procedural thunder SFX init failed: ${it.message}" else "Procedural thunder SFX init failed")
        }
    }

    fun sync(filmTimeSec: Float, playing: Boolean, speed: Float) {
        if (released || !prepared) return
        val mp = mediaPlayer ?: return
        val nowMs = SystemClock.elapsedRealtime()
        val wantPlay = playing && !muted
        val playStateChanged = lastWantedPlay != wantPlay
        val speedChanged = abs(speed - currentSpeed) > 0.02f

        // Skip Binder IPC entirely on steady-state frames between 600ms drift checks
        if (!playStateChanged && !speedChanged && (!wantPlay || (nowMs - lastDriftCheckMs) < DRIFT_CHECK_INTERVAL_MS)) {
            return
        }

        runCatching {
            if (wantPlay) {
                if (speedChanged) {
                    val targetSpd = speed.coerceIn(0.25f, 2.0f)
                    val ok = runCatching {
                        val params = mp.playbackParams
                        params.speed = targetSpd
                        mp.playbackParams = params
                    }.isSuccess
                    if (ok) currentSpeed = targetSpd
                }
                val targetMs = (((filmTimeSec % FilmBeats.DUR) + FilmBeats.DUR) % FilmBeats.DUR * 1000f).toInt()
                if (playStateChanged || !mp.isPlaying) {
                    mp.seekTo(targetMs.toLong(), MediaPlayer.SEEK_CLOSEST)
                    mp.start()
                    lastSeekMs = nowMs
                    lastDriftCheckMs = nowMs
                } else if ((nowMs - lastDriftCheckMs) >= DRIFT_CHECK_INTERVAL_MS) {
                    lastDriftCheckMs = nowMs
                    if ((nowMs - lastSeekMs) >= SEEK_COOLDOWN_MS) {
                        val driftMs = abs(mp.currentPosition - targetMs)
                        val durMs = (FilmBeats.DUR * 1000f).toInt()
                        val wrappedDrift = minOf(driftMs, abs(durMs - driftMs))
                        if (wrappedDrift > DRIFT_TOLERANCE_MS) {
                            mp.seekTo(targetMs.toLong(), MediaPlayer.SEEK_CLOSEST)
                            lastSeekMs = nowMs
                        }
                    }
                }
            } else if (playStateChanged || mp.isPlaying) {
                if (mp.isPlaying) mp.pause()
            }
            lastWantedPlay = wantPlay
        }.onFailure {
            Log.w(TAG, if (BuildConfig.DEBUG) "Audio sync warning: ${it.message}" else "Audio sync warning")
        }
    }

    fun seekTo(filmTimeSec: Float) {
        if (released || !prepared) return
        val mp = mediaPlayer ?: return
        runCatching {
            val targetMs = (((filmTimeSec % FilmBeats.DUR) + FilmBeats.DUR) % FilmBeats.DUR * 1000f).toLong()
            mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST)
            lastSeekMs = SystemClock.elapsedRealtime()
            lastDriftCheckMs = lastSeekMs
        }
    }

    fun setMuted(isMuted: Boolean) {
        muted = isMuted
        val vol = if (muted) 0f else 0.92f
        runCatching { mediaPlayer?.setVolume(vol, vol) }
    }

    fun playRoar(isWhite: Boolean = false, power: Float = 1.0f, stereoPan: Float = 0f) {
        if (released || muted) return
        val id = if (isWhite) sfxRoarWhite else sfxRoarRed
        if (id == 0) return
        val gain = clamp(lerp(0.82f, 1.0f, (power - 0.7f) / 0.65f), 0.75f, 1.0f)
        val (lVol, rVol) = WorldSpaceMapper.panToVolumes(stereoPan, gain)
        val rate = clamp(lerp(1.06f, 0.84f, (power - 0.75f) / 0.60f), 0.80f, 1.12f)
        soundPool?.play(id, lVol, rVol, 2, 0, rate)
    }

    fun playThunder(isDualResonance: Boolean = false, stereoPan: Float = 0f) {
        if (released || muted) return
        val pool = soundPool ?: return
        val (lVol, rVol) = WorldSpaceMapper.panToVolumes(stereoPan, 0.96f)
        if (sfxThunder != 0) {
            pool.play(sfxThunder, lVol, rVol, 2, 0, if (isDualResonance) 1.08f else 0.94f)
        }
        if (isDualResonance) {
            if (sfxRoarWhite != 0) pool.play(sfxRoarWhite, lVol * 0.52f, rVol * 0.52f, 1, 0, 1.24f)
            if (sfxGong != 0) pool.play(sfxGong, lVol * 0.42f, rVol * 0.42f, 1, 0, 0.62f)
        }
    }

    fun playGong(stereoPan: Float = 0f, rate: Float = 1.0f, gain: Float = 0.82f) {
        if (released || muted) return
        if (sfxGong == 0) return
        val (lVol, rVol) = WorldSpaceMapper.panToVolumes(stereoPan, clamp(gain, 0.2f, 1f))
        soundPool?.play(sfxGong, lVol, rVol, 1, 0, clamp(rate, 0.5f, 1.6f))
    }

    fun pauseAll() {
        lastWantedPlay = false
        runCatching { if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause() }
        runCatching { soundPool?.autoPause() }
    }

    fun resumeAll() {
        lastWantedPlay = null
        runCatching { soundPool?.autoResume() }
    }

    fun release() {
        if (released) return
        released = true
        ioExecutor.shutdownNow()
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        runCatching { soundPool?.release() }
        soundPool = null
    }

    private fun writeThunderWav(outFile: File) {
        val sampleRate = 22050
        val numSamples = (sampleRate * 1.15f).toInt()
        val pcm = ShortArray(numSamples)
        val rng = Random(20261209)
        var lp1 = 0f
        var lp2 = 0f
        for (i in 0 until numSamples) {
            val t = i.toFloat() / sampleRate
            val white = rng.nextFloat() * 2f - 1f
            // Low-pass filtered thunder rumble + high-frequency electric crack
            lp1 += 0.045f * (white - lp1)
            lp2 += 0.012f * (lp1 - lp2)
            val crack = white * exp(-t / 0.032f) * 0.78f
            val restrike = if (t > 0.11f) white * exp(-(t - 0.11f) / 0.028f) * 0.48f else 0f
            val subBoom = sin(2.0 * Math.PI * (48.0 - 16.0 * t) * t).toFloat() * exp(-t / 0.34f) * 0.55f
            val rumble = lp2 * 4.8f * exp(-t / 0.48f) * (1f - exp(-t / 0.018f))
            val mixed = clamp((crack + restrike + subBoom + rumble) * 0.85f, -0.98f, 0.98f)
            pcm[i] = (mixed * 32767f).toInt().toShort()
        }

        val dataBytes = numSamples * 2
        val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put("RIFF".toByteArray())
        hdr.putInt(36 + dataBytes)
        hdr.put("WAVE".toByteArray())
        hdr.put("fmt ".toByteArray())
        hdr.putInt(16)
        hdr.putShort(1) // PCM
        hdr.putShort(1) // mono
        hdr.putInt(sampleRate)
        hdr.putInt(sampleRate * 2)
        hdr.putShort(2)
        hdr.putShort(16)
        hdr.put("data".toByteArray())
        hdr.putInt(dataBytes)

        val pcmBytes = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (s in pcm) pcmBytes.putShort(s)

        FileOutputStream(outFile).use { fos ->
            fos.write(hdr.array())
            fos.write(pcmBytes.array())
        }
    }

    companion object {
        private const val TAG = "CrimsonAudio"
        private const val DRIFT_CHECK_INTERVAL_MS = 600L
        private const val SEEK_COOLDOWN_MS = 850L
        private const val DRIFT_TOLERANCE_MS = 420
    }
}
