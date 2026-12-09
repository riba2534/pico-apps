package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.audio.AbyssalSoundSynthesizer
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class AudioSynthTest {

    @Test
    fun producesNonZeroBoundedStereoOceanSoundscape() {
        val synth = AbyssalSoundSynthesizer(sampleRate = 24000)
        val buf = ShortArray(2048 * 2)
        var energy = 0.0
        var peak = 0
        repeat(6) {
            synth.renderStereoPcm16(buf, 2048)
            for (s in buf) {
                val v = abs(s.toInt())
                if (v > peak) peak = v
                energy += s.toDouble() * s.toDouble()
            }
        }
        val rms = sqrt(energy / (6 * buf.size))
        assertTrue("Expected audible underwater RMS > 100, got $rms", rms > 100.0)
        assertTrue("Expected soft-limited peak < 32767, got $peak", peak < 32767)
    }

    @Test
    fun muteFadesToSilenceAndSpeedIncreasesRushEnergy() {
        val calmSynth = AbyssalSoundSynthesizer(sampleRate = 24000, seed = 42L)
        val boostSynth = AbyssalSoundSynthesizer(sampleRate = 24000, seed = 42L)
        val calmBuf = ShortArray(4096 * 2)
        val boostBuf = ShortArray(4096 * 2)

        calmSynth.targetSpeed = 0f
        calmSynth.targetDepthY = -42f
        boostSynth.targetSpeed = 22f
        boostSynth.targetDepthY = -5f

        repeat(4) {
            calmSynth.renderStereoPcm16(calmBuf, 4096)
            boostSynth.renderStereoPcm16(boostBuf, 4096)
        }
        val calmRms = rmsOf(calmBuf)
        val boostRms = rmsOf(boostBuf)
        assertTrue("Boost swim RMS ($boostRms) should exceed calm ($calmRms)", boostRms > calmRms * 1.08)

        // Mute smoothly fades down to near silence
        boostSynth.targetMuted = true
        repeat(10) { boostSynth.renderStereoPcm16(boostBuf, 4096) }
        val mutedRms = rmsOf(boostBuf)
        assertTrue("Muted RMS should fade near zero, got $mutedRms", mutedRms < 2.0)
    }

    private fun rmsOf(pcm: ShortArray): Double {
        var sum = 0.0
        for (s in pcm) sum += s.toDouble() * s.toDouble()
        return sqrt(sum / pcm.size)
    }
}
