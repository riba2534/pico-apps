package com.riba2534.stardrift.audio

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Vector3
import com.riba2534.stardrift.HudProbe
import com.riba2534.stardrift.game.Kart
import com.riba2534.stardrift.render.SceneRefs
import com.riba2534.stardrift.render.transform
import kotlin.math.abs

/** Mono positional voices, parented to the exhausts. The runtime handles both ears and head turns. */
class SpatialEngines private constructor(private val engine: AudioResource) {
    private val voices = ArrayList<AudioPlayerController>()
    private val playing = BooleanArray(4)
    private val speed = FloatArray(4)
    private val volume = FloatArray(4)

    fun update(i: Int, kart: Kart, distance: Float, active: Boolean) {
        val voice = voices[i]
        val on = active && !kart.finished && distance < 32f
        if (!on) {
            if (playing[i]) voice.pause()
            playing[i] = false
            return
        }
        val rate = (0.68f + abs(kart.v) * 0.027f + i * 0.025f).coerceAtMost(1.95f)
        val gain = if (i == 0) 0.35f else 0.34f / (1f + distance * 0.16f)
        if (abs(rate - speed[i]) > 0.035f) {
            voice.setPlaybackSpeed(rate)
            if (HudProbe.ENABLED) HudProbe.hit(8)
            speed[i] = rate
        }
        if (abs(gain - volume[i]) > 0.01f) {
            voice.setVolume(gain)
            if (HudProbe.ENABLED) HudProbe.hit(16)
            volume[i] = gain
        }
        if (!playing[i]) {
            playing[i] = voice.play()
            if (HudProbe.ENABLED) Log.i(TAG, "engine=$i playing=${playing[i]}")
        }
    }

    fun pause() {
        for (i in voices.indices) {
            if (playing[i]) voices[i].pause()
            playing[i] = false
        }
    }

    fun release() {
        voices.forEach { it.stop() }
        engine.close()
    }

    companion object {
        private const val TAG = "StarDriftSfx"

        fun create(scene: SceneRefs): SpatialEngines? = runCatching {
            val resource = AudioResource.load("engine", "asset://audio/engine_loop.wav", LoadType.FROM_ASSETS)
            val engines = SpatialEngines(resource)
            try {
                scene.karts.forEachIndexed { i, kart ->
                    val source = Entity()
                    source.setName("exhaustAudio$i")
                    source.transform().setPosition(Vector3(if (i % 2 == 0) 0.38f else -0.38f, 0.56f, 1.22f))
                    source.components.set(ObjectAudioComponent(1f, Directivity(0f, 1f),
                        DistanceAttenuationMode.FIXED, 0.08f))
                    kart.root.addChild(source)
                    val voice = checkNotNull(source.prepareAudio(resource))
                    engines.voices += voice
                    check(voice.setLoop(true))
                }
            } catch (e: Exception) {
                engines.release()
                throw e
            }
            engines
        }.onFailure {
            if (HudProbe.ENABLED) Log.w(TAG, "Positional engines unavailable", it)
            else Log.w(TAG, "Positional engines unavailable")
        }.getOrNull()
    }
}
