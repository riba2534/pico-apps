package com.riba2534.oilpaint3d.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.util.Log
import com.riba2534.oilpaint3d.BuildConfig
import com.riba2534.oilpaint3d.oil.SceneId
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.clamp01
import com.riba2534.oilpaint3d.oil.smoothstep
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure-Kotlin distance attenuation & stereo L/R spatial panning math for OilPaint3D's
 * environmental proximity soundscapes (cabin hearth fire crackle, woodland brook babble & birdsong).
 */
object SpatialAudioMath {

    /** Warm hearth crackle gain: rich inside the cabin, gently audible at the threshold, zero far outdoors. */
    fun hearthProximityGain(distMeters: Float, indoors: Boolean): Float {
        if (!distMeters.isFinite() || distMeters < 0f) return 0f
        return if (indoors) {
            val nearBoost = 1f - smoothstep(1.2f, 5.2f, distMeters)
            (0.46f + 0.36f * nearBoost).coerceIn(0f, 1f)
        } else {
            val outdoorFalloff = 1f - smoothstep(2.4f, 14.5f, distMeters)
            (0.28f * outdoorFalloff * outdoorFalloff).coerceIn(0f, 1f)
        }
    }

    /** Sparkling woodland brook gain: vivid on the rustic bridge & banks, softly fading beyond 24m. */
    fun streamProximityGain(distMeters: Float): Float {
        if (!distMeters.isFinite() || distMeters < 0f) return 0f
        val falloff = 1f - smoothstep(2.5f, 24.5f, distMeters)
        return (0.74f * falloff * falloff).coerceIn(0f, 1f)
    }

    /** Computes signed stereo pan in `[-1, +1]` (`-1` = left ear, `+1` = right ear) from listener right axis. */
    fun stereoPan(listenerPos: Vec3, listenerRight: Vec3, sourcePos: Vec3): Float {
        if (!listenerPos.isFinite() || !listenerRight.isFinite() || !sourcePos.isFinite()) return 0f
        val dx = sourcePos.x - listenerPos.x
        val dz = sourcePos.z - listenerPos.z
        val dist = sqrt(dx * dx + dz * dz)
        if (dist < 0.15f) return 0f
        val dot = (dx * listenerRight.x + dz * listenerRight.z) / dist
        return clamp(dot, -1f, 1f)
    }

    /** Equal-power stereo left/right volume pair with comfortable 75% head-tracking stereo width. */
    fun stereoVolumes(gain: Float, pan: Float): Pair<Float, Float> {
        val g = clamp01(gain)
        val p = clamp(pan, -1f, 1f) * 0.75f
        val left = (g * sqrt(0.5f * (1f - p))).coerceIn(0f, 1f)
        val right = (g * sqrt(0.5f * (1f + p))).coerceIn(0f, 1f)
        return left to right
    }
}

/**
 * Thread-safe dual-scene stereo ambient soundscape + proximity environmental loop (cabin hearth crackle
 * / woodland brook babble with real-time L/R head-tracked stereo panning) + spatialized tactile SFX manager.
 * Reads uncompressed 44.1kHz stereo WAV assets from `assets/audio/`.
 */
class AmbientAudio(context: Context) {
    private val assets = context.applicationContext.assets
    private val lock = Any()
    private val sfxAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val pool = SoundPool.Builder().setMaxStreams(12).setAudioAttributes(sfxAttrs).build()
    private val ids = HashMap<String, Int>()
    private val loaded = HashSet<Int>()

    private var ambientPlayer: MediaPlayer? = null
    private var ambientPrepared = false
    private var proximityPlayer: MediaPlayer? = null
    private var proximityPrepared = false
    private var activeScene: SceneId? = null
    private var playingWanted = false
    private var ambientScale = 1f
    private var proximityGain = 0f
    private var proximityPan = 0f
    private var released = false

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) synchronized(lock) { loaded += id }
        }
        val clips = listOf(
            "step_snow",
            "step_leaves",
            "step_wood",
            "jump_whoosh",
            "scene_chime",
            "ui_click",
            "aurora_shimmer",
            "autumn_breeze",
            "brush_stroke",
            "step_back_whoosh",
            "bird_call",
        )
        for (name in clips) {
            runCatching {
                assets.openFd("audio/$name.wav").use { fd ->
                    ids[name] = pool.load(fd, 1)
                }
            }.onFailure {
                if (BuildConfig.DEBUG) Log.w(TAG, "load $name failed", it)
                else Log.w(TAG, "Sound load failed")
            }
        }
    }

    fun setScene(scene: SceneId) {
        synchronized(lock) {
            if (released) return
            if (activeScene == scene && ambientPlayer != null) return
            activeScene = scene
            releaseLoopsLocked()
            proximityGain = 0f
            proximityPan = 0f

            val ambientAsset = if (scene == SceneId.AURORA) "audio/aurora_ambient.wav" else "audio/autumn_ambient.wav"
            val proxAsset = if (scene == SceneId.AURORA) "audio/hearth_crackle.wav" else "audio/stream_babble.wav"

            ambientPlayer = startLoopPlayerLocked(ambientAsset, isProximity = false)
            proximityPlayer = startLoopPlayerLocked(proxAsset, isProximity = true)
        }
    }

    private fun startLoopPlayerLocked(assetName: String, isProximity: Boolean): MediaPlayer? {
        return runCatching {
            val player = MediaPlayer()
            assets.openFd(assetName).use { fd ->
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                player.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            player.isLooping = true
            if (isProximity) {
                val (vl, vr) = SpatialAudioMath.stereoVolumes(proximityGain, proximityPan)
                player.setVolume(vl, vr)
            } else {
                val vol = (BASE_AMBIENT_VOLUME * ambientScale).coerceIn(0f, 1f)
                player.setVolume(vol, vol)
            }
            player.setOnPreparedListener { mp ->
                synchronized(lock) {
                    val expected = if (isProximity) proximityPlayer else ambientPlayer
                    if (released || expected !== mp) {
                        mp.runCatching { release() }
                        return@synchronized
                    }
                    if (isProximity) proximityPrepared = true else ambientPrepared = true
                    if (playingWanted) {
                        mp.runCatching { if (!isPlaying) start() }
                    }
                }
            }
            player.setOnErrorListener { mp, what, extra ->
                if (BuildConfig.DEBUG) Log.w(TAG, "MediaPlayer error what=$what extra=$extra for $assetName")
                else Log.w(TAG, "Playback failed")
                synchronized(lock) {
                    if (isProximity && proximityPlayer === mp) proximityPrepared = false
                    else if (!isProximity && ambientPlayer === mp) ambientPrepared = false
                }
                true
            }
            if (isProximity) proximityPrepared = false else ambientPrepared = false
            player.prepareAsync()
            player
        }.onFailure {
            if (BuildConfig.DEBUG) Log.w(TAG, "loop init failed for $assetName", it)
            else Log.w(TAG, "Audio loop failed")
        }.getOrNull()
    }

    fun setPlaying(on: Boolean) {
        synchronized(lock) {
            if (released) return
            playingWanted = on
            syncPlayStateLocked(ambientPlayer, ambientPrepared, on)
            syncPlayStateLocked(proximityPlayer, proximityPrepared, on)
        }
    }

    private fun syncPlayStateLocked(mp: MediaPlayer?, prepared: Boolean, on: Boolean) {
        if (mp == null || !prepared) return
        mp.runCatching {
            if (on && !isPlaying) start()
            else if (!on && isPlaying) pause()
        }
    }

    /** Softly scales outdoor wind/ambient volume (e.g., 0.50 indoors inside the cozy cabin vs 1.0 outdoors). */
    fun setAmbientScale(scale: Float) {
        val clamped = scale.coerceIn(0f, 1.2f)
        synchronized(lock) {
            if (released || abs(clamped - ambientScale) < 0.02f) return
            ambientScale = clamped
            val mp = ambientPlayer ?: return
            val vol = (BASE_AMBIENT_VOLUME * ambientScale).coerceIn(0f, 1f)
            mp.runCatching { setVolume(vol, vol) }
        }
    }

    /** Updates distance-attenuated & stereo-panned hearth crackle (Aurora) or woodland brook babble (Autumn). */
    fun setProximitySpatial(gain: Float, pan: Float) {
        val g = clamp01(gain)
        val p = clamp(pan, -1f, 1f)
        synchronized(lock) {
            if (released) return
            if (abs(g - proximityGain) < 0.018f && (g < 0.01f || abs(p - proximityPan) < 0.04f)) return
            proximityGain = g
            proximityPan = p
            val mp = proximityPlayer ?: return
            val (vl, vr) = SpatialAudioMath.stereoVolumes(g, p)
            mp.runCatching { setVolume(vl, vr) }
        }
    }

    fun play(name: String, volume: Float = 0.8f, rate: Float = 1f) {
        playSpatial(name, volume, pan = 0f, rate = rate)
    }

    fun playSpatial(name: String, volume: Float = 0.8f, pan: Float = 0f, rate: Float = 1f) {
        synchronized(lock) {
            if (released) return
            val id = ids[name] ?: return
            if (id !in loaded) return
            val (vl, vr) = if (abs(pan) < 0.02f) {
                val v = volume.coerceIn(0f, 1f)
                v to v
            } else {
                SpatialAudioMath.stereoVolumes(volume, pan)
            }
            val r = rate.coerceIn(0.5f, 2.0f)
            runCatching { pool.play(id, vl, vr, 1, 0, r) }
        }
    }

    fun pauseAll() {
        synchronized(lock) {
            if (released) return
            runCatching { pool.autoPause() }
            playingWanted = false
            syncPlayStateLocked(ambientPlayer, ambientPrepared, false)
            syncPlayStateLocked(proximityPlayer, proximityPrepared, false)
        }
    }

    fun resumeAll(shouldPlayAmbient: Boolean = true) {
        synchronized(lock) {
            if (released) return
            runCatching { pool.autoResume() }
            playingWanted = shouldPlayAmbient
            if (shouldPlayAmbient) {
                syncPlayStateLocked(ambientPlayer, ambientPrepared, true)
                syncPlayStateLocked(proximityPlayer, proximityPrepared, true)
            }
        }
    }

    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            playingWanted = false
            runCatching { pool.release() }
            releaseLoopsLocked()
        }
    }

    private fun releaseLoopsLocked() {
        ambientPlayer?.let { mp ->
            ambientPlayer = null
            ambientPrepared = false
            mp.runCatching {
                if (isPlaying) stop()
                release()
            }
        }
        proximityPlayer?.let { mp ->
            proximityPlayer = null
            proximityPrepared = false
            mp.runCatching {
                if (isPlaying) stop()
                release()
            }
        }
    }

    companion object {
        private const val TAG = "OilPaintAudio"
        private const val BASE_AMBIENT_VOLUME = 0.55f
    }
}
