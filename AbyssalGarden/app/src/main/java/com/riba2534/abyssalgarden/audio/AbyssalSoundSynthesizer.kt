package com.riba2534.abyssalgarden.audio

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure-Kotlin real-time stereo underwater soundscape synthesizer recreating Abyssal Garden's
 * ambient ocean swell, depth-reactive water wash, swim current rush, D-major-9th harmonic drone,
 * cavern reverb, aquatic pentatonic chimes, 4-voice buoyancy-reactive bubble bursts, distant whale
 * song, plus lock-free interactive sonar pings, creature echo responses, sprint hydro-surge, and
 * cushioned reef contact thumps. Zero heap allocation in [renderStereoPcm16].
 */
class AbyssalSoundSynthesizer(
    val sampleRate: Int = 24000,
    seed: Long = 0x5A8B_1357_2468L,
) {
    private val invSr = 1.0 / sampleRate
    private val twoPi = 2.0 * PI

    // Deterministic xorshift64* PRNG (zero allocation in audio render loop)
    private var rngState: Long = if (seed != 0L) seed else 1L

    private fun nextRand01(): Double {
        var x = rngState
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        rngState = x
        val u = ((x * 0x2545F4914F6CDD1DL) ushr 11).toDouble()
        return u / (1L shl 53).toDouble()
    }

    private fun nextWhite(): Double = nextRand01() * 2.0 - 1.0

    // Continuous control parameters smoothed per sample
    @Volatile var targetMuted: Boolean = false
    @Volatile var targetSpeed: Float = 0f
    @Volatile var targetDepthY: Float = -42f
    @Volatile var targetVerticalVel: Float = 0f
    @Volatile var targetBoost01: Float = 0f

    // Spatial proximity atmosphere targets (default 0 -> silent when distant, zero change to baseline)
    @Volatile var targetLeviathanProx01: Float = 0f
    @Volatile var targetLeviathanPan: Float = 0f
    @Volatile var targetVentProx01: Float = 0f
    @Volatile var targetVentPan: Float = 0f
    @Volatile var targetJellyProx01: Float = 0f
    @Volatile var targetJellyPan: Float = 0f

    // Lock-free one-shot event trigger slots
    private val sonarReqSeq = AtomicInteger(0)
    private var sonarConsumedSeq = 0
    @Volatile private var sonarReqPan: Float = 0f
    @Volatile private var sonarReqHigh: Boolean = true

    private val echoReqSeq = AtomicInteger(0)
    private var echoConsumedSeq = 0
    @Volatile private var echoReqPan: Float = 0f
    @Volatile private var echoReqManta: Boolean = false

    private val levCallReqSeq = AtomicInteger(0)
    private var levCallConsumedSeq = 0
    @Volatile private var levCallReqPan: Float = 0f
    @Volatile private var levCallReqSonar: Boolean = false

    private val surgeReqSeq = AtomicInteger(0)
    private var surgeConsumedSeq = 0

    private val bumpReqSeq = AtomicInteger(0)
    private var bumpConsumedSeq = 0
    @Volatile private var bumpReqStrength: Float = 0.5f

    fun triggerSonar(pan: Float = 0f, highPitch: Boolean = true) {
        sonarReqPan = pan.coerceIn(-0.8f, 0.8f)
        sonarReqHigh = highPitch
        sonarReqSeq.incrementAndGet()
    }

    fun triggerEcho(pan: Float = 0f, isManta: Boolean = false) {
        echoReqPan = pan.coerceIn(-0.8f, 0.8f)
        echoReqManta = isManta
        echoReqSeq.incrementAndGet()
    }

    fun triggerLeviathanCall(pan: Float = 0f, isSonarResponse: Boolean = false) {
        levCallReqPan = pan.coerceIn(-0.8f, 0.8f)
        levCallReqSonar = isSonarResponse
        levCallReqSeq.incrementAndGet()
    }

    fun triggerBoostSurge() {
        surgeReqSeq.incrementAndGet()
    }

    fun triggerReefBump(strength01: Float) {
        bumpReqStrength = strength01.coerceIn(0.1f, 1f)
        bumpReqSeq.incrementAndGet()
    }

    private var smoothGain = 1.0
    private var smoothSpeed = 0.0
    private var smoothDepth = -42.0
    private var smoothVert = 0.0
    private var smoothBoost = 0.0
    private var smoothLevProx = 0.0
    private var smoothLevPan = 0.0
    private var smoothVentProx = 0.0
    private var smoothVentPan = 0.0
    private var smoothJellyProx = 0.0
    private var smoothJellyPan = 0.0
    private var timeSec = 0.0

    // Brown noise + 2-pole filter states (L/R)
    private var brownL = 0.0
    private var brownR = 0.0
    private var swellLpL = 0.0
    private var swellLpR = 0.0
    private var washLpL = 0.0
    private var washHpL = 0.0
    private var washLpR = 0.0
    private var washHpR = 0.0
    private var rushLpL = 0.0
    private var rushHpL = 0.0
    private var rushLpR = 0.0
    private var rushHpR = 0.0

    // D-major-9th harmonic drone voices (Hz)
    private val droneFreqs = doubleArrayOf(73.42, 110.0, 164.81, 246.94, 369.99)
    private val dronePhaseA = DoubleArray(droneFreqs.size) { it * 0.7 }
    private val dronePhaseB = DoubleArray(droneFreqs.size) { it * 1.9 }
    private val droneGains = doubleArrayOf(0.24, 0.20, 0.16, 0.12, 0.08)

    // Ambient pentatonic aquatic chime voice
    private val chimeSemitones = intArrayOf(0, 2, 5, 7, 9, 12, 14, 17, 19)
    private var nextChimeSec = 1.8
    private var chimeActive = false
    private var chimePhase = 0.0
    private var chimeFreq = 440.0
    private var chimeEnv = 0.0
    private var chimePan = 0.0

    // 4-voice polyphonic buoyancy & sprint-reactive bubble pool
    private val bubbleCount = 4
    private val bubActive = BooleanArray(bubbleCount)
    private val bubAge = DoubleArray(bubbleCount)
    private val bubDur = DoubleArray(bubbleCount)
    private val bubF0 = DoubleArray(bubbleCount)
    private val bubF1 = DoubleArray(bubbleCount)
    private val bubPhase = DoubleArray(bubbleCount)
    private val bubPan = DoubleArray(bubbleCount)
    private val bubAmp = DoubleArray(bubbleCount)
    private var nextBubbleSec = 0.65

    // Distant whale-song voice
    private var nextWhaleSec = 8.5
    private var whaleActive = false
    private var whaleAge = 0.0
    private var whaleDur = 3.6
    private var whaleF0 = 190.0
    private var whaleF1 = 310.0
    private var whalePhase = 0.0
    private var whalePan = 0.0

    // Interactive 2-voice sonar chime pool (allows rapid left/right alternating pings)
    private val sonarPoolCount = 2
    private val sActive = BooleanArray(sonarPoolCount)
    private val sAge = DoubleArray(sonarPoolCount)
    private val sDur = DoubleArray(sonarPoolCount)
    private val sFreq = DoubleArray(sonarPoolCount)
    private val sPhase1 = DoubleArray(sonarPoolCount)
    private val sPhase2 = DoubleArray(sonarPoolCount)
    private val sPan = DoubleArray(sonarPoolCount)
    private var sNextSlot = 0
    private var sonarScaleStep = 0

    // Interactive creature echo response voice
    private var echoActive = false
    private var echoAge = 0.0
    private var echoDur = 1.4
    private var echoF0 = 587.33
    private var echoF1 = 659.25
    private var echoPhase = 0.0
    private var echoPan = 0.0
    private var echoIsManta = false

    // Interactive grip sprint hydro-surge whoosh
    private var surgeActive = false
    private var surgeAge = 0.0
    private var surgeLpL = 0.0
    private var surgeHpL = 0.0
    private var surgeLpR = 0.0
    private var surgeHpR = 0.0

    // Interactive soft underwater reef contact thump
    private var bumpActive = false
    private var bumpAge = 0.0
    private var bumpPhase = 0.0
    private var bumpAmp = 0.0

    // Spatial Layer A: Abyssal Leviathan sub-harmonic tail pulse + resonant 4-harmonic whale song
    private var levSubPhase = 0.0
    private var levBodyPhase = 0.0
    private var levFifthPhase = 0.0
    private var levCallActive = false
    private var levCallAge = 0.0
    private var levCallDur = 4.8
    private var levCallF0 = 73.42
    private var levCallF1 = 110.0
    private var levCallPhase = 0.0
    private var levCallPan = 0.0
    private var levCallAmp = 0.0
    private var nextLevAutoCallSec = 6.0

    // Spatial Layer B: Bioluminescent hydrothermal vent mineral simmer + 4-voice crisp micro-bubble pool
    private var ventLpL = 0.0
    private var ventHpL = 0.0
    private var ventLpR = 0.0
    private var ventHpR = 0.0
    private var ventRumblePhase = 0.0
    private val ventBubCount = 4
    private val vBubActive = BooleanArray(ventBubCount)
    private val vBubAge = DoubleArray(ventBubCount)
    private val vBubDur = DoubleArray(ventBubCount)
    private val vBubF0 = DoubleArray(ventBubCount)
    private val vBubF1 = DoubleArray(ventBubCount)
    private val vBubPhase = DoubleArray(ventBubCount)
    private val vBubPan = DoubleArray(ventBubCount)
    private val vBubAmp = DoubleArray(ventBubCount)
    private var nextVentBubSec = 0.20

    // Spatial Layer C: Close-range jellyfish crystalline shimmer + 2-voice glassy bell chime pool
    private var jellyShimPhaseA = 0.0
    private var jellyShimPhaseB = 0.0
    private var jellyShimPhaseC = 0.0
    private val jellyChimeCount = 2
    private val jChimeActive = BooleanArray(jellyChimeCount)
    private val jChimePhase = DoubleArray(jellyChimeCount)
    private val jChimeFreq = DoubleArray(jellyChimeCount)
    private val jChimeEnv = DoubleArray(jellyChimeCount)
    private val jChimePan = DoubleArray(jellyChimeCount)
    private var nextJellyChimeSec = 0.55

    // Lush dual-tap stereo underwater cavern reverb (prime delay lengths)
    private val delayLenL = (sampleRate * 0.317).toInt()
    private val delayLenR = (sampleRate * 0.421).toInt()
    private val delayBufL = DoubleArray(delayLenL)
    private val delayBufR = DoubleArray(delayLenR)
    private var delayIdxL = 0
    private var delayIdxR = 0
    private var revDampL = 0.0
    private var revDampR = 0.0

    /**
     * Renders [frameCount] interleaved stereo PCM16 frames (`2 * frameCount` shorts) into [outPcm].
     */
    fun renderStereoPcm16(outPcm: ShortArray, frameCount: Int) {
        val frames = frameCount.coerceAtMost(outPcm.size / 2)
        val goalGain = if (targetMuted) 0.0 else 1.0
        val goalSpeed = targetSpeed.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(0.0, 30.0)
        val goalDepth = targetDepthY.let { if (it.isFinite()) it.toDouble() else -42.0 }.coerceIn(-55.0, 0.0)
        val goalVert = targetVerticalVel.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(-22.0, 22.0)
        val goalBoost = targetBoost01.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(0.0, 1.0)
        val goalLevProx = targetLeviathanProx01.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(0.0, 1.0)
        val goalLevPan = targetLeviathanPan.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(-0.85, 0.85)
        val goalVentProx = targetVentProx01.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(0.0, 1.0)
        val goalVentPan = targetVentPan.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(-0.85, 0.85)
        val goalJellyProx = targetJellyProx01.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(0.0, 1.0)
        val goalJellyPan = targetJellyPan.let { if (it.isFinite()) it.toDouble() else 0.0 }.coerceIn(-0.85, 0.85)

        // Consume any newly queued interactive one-shot audio triggers once per block
        consumeInteractiveTriggers()

        val alphaCtrl = 1.0 - exp(-12.0 * invSr)
        val alphaSwell = 1.0 - exp(-twoPi * 145.0 * invSr)
        val alphaWashLp = 1.0 - exp(-twoPi * 440.0 * invSr)
        val alphaWashHp = 1.0 - exp(-twoPi * 110.0 * invSr)
        val alphaVentLp = 1.0 - exp(-twoPi * 1750.0 * invSr)
        val alphaVentHp = 1.0 - exp(-twoPi * 540.0 * invSr)

        for (i in 0 until frames) {
            smoothGain += (goalGain - smoothGain) * alphaCtrl
            smoothSpeed += (goalSpeed - smoothSpeed) * alphaCtrl
            smoothDepth += (goalDepth - smoothDepth) * alphaCtrl
            smoothVert += (goalVert - smoothVert) * alphaCtrl
            smoothBoost += (goalBoost - smoothBoost) * alphaCtrl
            smoothLevProx += (goalLevProx - smoothLevProx) * alphaCtrl
            smoothLevPan += (goalLevPan - smoothLevPan) * alphaCtrl
            smoothVentProx += (goalVentProx - smoothVentProx) * alphaCtrl
            smoothVentPan += (goalVentPan - smoothVentPan) * alphaCtrl
            smoothJellyProx += (goalJellyProx - smoothJellyProx) * alphaCtrl
            smoothJellyPan += (goalJellyPan - smoothJellyPan) * alphaCtrl
            val t = timeSec
            timeSec += invSr

            // 1. Deep ocean swell (brown noise + dual-LFO breathing)
            val wL = nextWhite()
            val wR = nextWhite()
            brownL = (brownL + wL * 0.045) * 0.992
            brownR = (brownR + wR * 0.045) * 0.992
            swellLpL += (brownL - swellLpL) * alphaSwell
            swellLpR += (brownR - swellLpR) * alphaSwell
            val lfo1 = 0.72 + 0.28 * sin(twoPi * 0.070 * t)
            val lfo2 = 0.76 + 0.24 * cos(twoPi * 0.113 * t + 0.8)
            var left = swellLpL * 0.55 * lfo1
            var right = swellLpR * 0.55 * lfo2

            // 2. Depth-reactive mid water wash (brighter nearer surface)
            val shallowFac = ((smoothDepth + 48.0) / 46.0).coerceIn(0.0, 1.0)
            washLpL += (wL - washLpL) * alphaWashLp
            washHpL += (washLpL - washHpL) * alphaWashHp
            washLpR += (wR - washLpR) * alphaWashLp
            washHpR += (washLpR - washHpR) * alphaWashHp
            val washAmp = 0.030 + shallowFac * 0.065
            left += (washLpL - washHpL) * washAmp
            right += (washLpR - washHpR) * washAmp

            // 3. Swim-speed & sprint-boost reactive current rush
            val rushCutoff = (220.0 + smoothSpeed * 16.0 + smoothBoost * 210.0).coerceAtMost(1150.0)
            val alphaRushLp = 1.0 - exp(-twoPi * rushCutoff * invSr)
            val alphaRushHp = 1.0 - exp(-twoPi * (rushCutoff * 0.35) * invSr)
            rushLpL += (wL - rushLpL) * alphaRushLp
            rushHpL += (rushLpL - rushHpL) * alphaRushHp
            rushLpR += (wR - rushLpR) * alphaRushLp
            rushHpR += (rushLpR - rushHpR) * alphaRushHp
            val rushAmp = (smoothSpeed / 22.0).coerceIn(0.0, 1.0) * (0.36 + smoothBoost * 0.10)
            left += (rushLpL - rushHpL) * rushAmp
            right += (rushLpR - rushHpR) * rushAmp

            // 4. Ethereal D-major-9th harmonic drone pad
            var wetL = 0.0
            var wetR = 0.0
            for (v in droneFreqs.indices) {
                val f = droneFreqs[v]
                dronePhaseA[v] = (dronePhaseA[v] + twoPi * f * 1.0024 * invSr) % twoPi
                dronePhaseB[v] = (dronePhaseB[v] + twoPi * f * 0.9976 * invSr) % twoPi
                val breath = 0.55 + 0.45 * sin(twoPi * (0.031 + v * 0.011) * t + v * 1.3)
                val sigA = sin(dronePhaseA[v])
                val sigB = sin(dronePhaseB[v])
                val g = droneGains[v] * 0.18 * breath
                wetL += (sigA * 0.65 + sigB * 0.35) * g
                wetR += (sigA * 0.35 + sigB * 0.65) * g
            }

            // 5. Ambient aquatic pentatonic chime
            if (!chimeActive && t >= nextChimeSec) {
                chimeActive = true
                val semi = chimeSemitones[(nextRand01() * chimeSemitones.size).toInt().coerceIn(0, chimeSemitones.lastIndex)]
                chimeFreq = 293.66 * 2.0.pow(semi / 12.0)
                chimeEnv = 0.095 + nextRand01() * 0.045
                chimePhase = 0.0
                chimePan = nextRand01() * 1.2 - 0.6
                nextChimeSec = t + 2.8 + nextRand01() * 4.2
            }
            if (chimeActive) {
                chimePhase = (chimePhase + twoPi * chimeFreq * invSr) % twoPi
                val sig = (sin(chimePhase) + 0.25 * sin(chimePhase * 2.0)) * chimeEnv
                chimeEnv *= exp(-1.15 * invSr)
                if (chimeEnv < 1e-4) chimeActive = false
                wetL += sig * (0.5 - chimePan * 0.4)
                wetR += sig * (0.5 + chimePan * 0.4)
            }

            // 6. 4-voice polyphonic buoyancy & propulsion bubble bursts
            if (t >= nextBubbleSec) {
                spawnBubble(t)
            }
            for (b in 0 until bubbleCount) {
                if (!bubActive[b]) continue
                val u = bubAge[b] / bubDur[b]
                if (u >= 1.0) {
                    bubActive[b] = false
                } else {
                    val f = bubF0[b] + (bubF1[b] - bubF0[b]) * u * u
                    bubPhase[b] = (bubPhase[b] + twoPi * f * invSr) % twoPi
                    val env = sin(PI * u) * bubAmp[b]
                    val sig = sin(bubPhase[b]) * env
                    left += sig * (0.5 - bubPan[b] * 0.42)
                    right += sig * (0.5 + bubPan[b] * 0.42)
                    wetL += sig * 0.35
                    wetR += sig * 0.35
                    bubAge[b] += invSr
                }
            }

            // 7. Distant whale song glissando
            if (!whaleActive && t >= nextWhaleSec) {
                whaleActive = true
                whaleAge = 0.0
                whaleDur = 3.2 + nextRand01() * 2.4
                whaleF0 = 165.0 + nextRand01() * 85.0
                whaleF1 = whaleF0 * (0.68 + nextRand01() * 0.75)
                whalePhase = 0.0
                whalePan = nextRand01() * 1.2 - 0.6
                nextWhaleSec = t + 14.0 + nextRand01() * 18.0
            }
            if (whaleActive) {
                val u = whaleAge / whaleDur
                if (u >= 1.0) {
                    whaleActive = false
                } else {
                    val glide = sin(PI * u * 0.85)
                    val vib = 1.0 + 0.015 * sin(twoPi * 3.8 * whaleAge)
                    val f = (whaleF0 + (whaleF1 - whaleF0) * glide) * vib
                    whalePhase = (whalePhase + twoPi * f * invSr) % twoPi
                    val sig = (sin(whalePhase) * 0.8 + sin(whalePhase * 2.0) * 0.18 + sin(whalePhase * 3.0) * 0.06)
                    val env = sin(PI * u).pow(1.4) * 0.085
                    wetL += sig * env * (0.5 - whalePan * 0.45)
                    wetR += sig * env * (0.5 + whalePan * 0.45)
                    whaleAge += invSr
                }
            }

            // 8. Interactive bioluminescent sonar harmonic ping (2-voice pool)
            for (k in 0 until sonarPoolCount) {
                if (!sActive[k]) continue
                val age = sAge[k]
                if (age >= sDur[k]) {
                    sActive[k] = false
                } else {
                    val attack = (age / 0.012).coerceIn(0.0, 1.0)
                    val decay = exp(-2.25 * age)
                    // Subtle underwater droplet pitch bloom on attack
                    val fNow = sFreq[k] * (1.0 + 0.035 * exp(-28.0 * age))
                    sPhase1[k] = (sPhase1[k] + twoPi * fNow * invSr) % twoPi
                    sPhase2[k] = (sPhase2[k] + twoPi * fNow * 1.498 * invSr) % twoPi // pure fifth shimmer
                    val body = sin(sPhase1[k]) * 0.68 + sin(sPhase1[k] * 2.0) * 0.22 + sin(sPhase2[k]) * 0.16
                    val sig = body * attack * decay * 0.24
                    val gL = 0.5 - sPan[k] * 0.42
                    val gR = 0.5 + sPan[k] * 0.42
                    left += sig * 0.45 * gL
                    right += sig * 0.45 * gR
                    wetL += sig * 0.90 * gL
                    wetR += sig * 0.90 * gR
                    sAge[k] = age + invSr
                }
            }

            // 9. Delayed biological echo response (jellyfish sparkle / manta harmonic)
            if (echoActive) {
                val u = echoAge / echoDur
                if (u >= 1.0) {
                    echoActive = false
                } else {
                    val f = echoF0 + (echoF1 - echoF0) * sin(PI * u * 0.65)
                    echoPhase = (echoPhase + twoPi * f * invSr) % twoPi
                    val env = if (echoIsManta) {
                        sin(PI * u).pow(1.3) * 0.12
                    } else {
                        (echoAge / 0.015).coerceIn(0.0, 1.0) * exp(-2.9 * echoAge) * 0.15
                    }
                    val sig = (sin(echoPhase) * 0.78 + sin(echoPhase * 2.0) * 0.22) * env
                    wetL += sig * (0.5 - echoPan * 0.45)
                    wetR += sig * (0.5 + echoPan * 0.45)
                    echoAge += invSr
                }
            }

            // 10. Grip sprint hydro-surge propulsion transient (0.45s silky sweep)
            if (surgeActive) {
                val u = surgeAge / 0.45
                if (u >= 1.0) {
                    surgeActive = false
                } else {
                    val fSweep = 130.0 + 350.0 * sin(PI * u)
                    val aLp = 1.0 - exp(-twoPi * fSweep * invSr)
                    val aHp = 1.0 - exp(-twoPi * (fSweep * 0.35) * invSr)
                    surgeLpL += (wL - surgeLpL) * aLp
                    surgeHpL += (surgeLpL - surgeHpL) * aHp
                    surgeLpR += (wR - surgeLpR) * aLp
                    surgeHpR += (surgeLpR - surgeHpR) * aHp
                    val env = sin(PI * u) * 0.28
                    left += (surgeLpL - surgeHpL) * env
                    right += (surgeLpR - surgeHpR) * env
                    wetL += (surgeLpL - surgeHpL) * env * 0.35
                    wetR += (surgeLpR - surgeHpR) * env * 0.35
                    surgeAge += invSr
                }
            }

            // 11. Soft cushioned reef contact thump
            if (bumpActive) {
                val u = bumpAge / 0.16
                if (u >= 1.0) {
                    bumpActive = false
                } else {
                    val f = 76.0 - 30.0 * u
                    bumpPhase = (bumpPhase + twoPi * f * invSr) % twoPi
                    val env = (bumpAge / 0.008).coerceIn(0.0, 1.0) * exp(-16.0 * bumpAge) * bumpAmp
                    val sig = sin(bumpPhase) * env
                    left += sig * 0.55
                    right += sig * 0.55
                    bumpAge += invSr
                }
            }

            // 11b. Abyssal Leviathan proximity low-frequency tail-beat pressure + resonant whale song
            if (smoothLevProx > 0.005) {
                levSubPhase = (levSubPhase + twoPi * 36.71 * invSr) % twoPi
                levBodyPhase = (levBodyPhase + twoPi * 73.42 * invSr) % twoPi
                levFifthPhase = (levFifthPhase + twoPi * 110.0 * invSr) % twoPi
                val flukePulse = 0.58 + 0.42 * sin(twoPi * 0.183 * t)
                val subSig = (sin(levSubPhase) * 0.55 + sin(levBodyPhase) * 0.34 + sin(levFifthPhase) * 0.14) *
                    smoothLevProx * flukePulse * 0.18
                val gL = 0.5 - smoothLevPan * 0.42
                val gR = 0.5 + smoothLevPan * 0.42
                left += subSig * gL
                right += subSig * gR
                wetL += subSig * 0.55 * gL
                wetR += subSig * 0.55 * gR

                if (!levCallActive && smoothLevProx > 0.18 && t >= nextLevAutoCallSec) {
                    levCallActive = true
                    levCallAge = 0.0
                    levCallDur = 4.5 + nextRand01() * 1.4
                    levCallF0 = 65.4 + nextRand01() * 16.0
                    levCallF1 = levCallF0 * (1.38 + nextRand01() * 0.28)
                    levCallPhase = 0.0
                    levCallPan = smoothLevPan
                    levCallAmp = 0.11 + smoothLevProx * 0.09
                    nextLevAutoCallSec = t + 15.0 + nextRand01() * 10.0
                }
            }
            if (levCallActive) {
                val u = levCallAge / levCallDur
                if (u >= 1.0) {
                    levCallActive = false
                } else {
                    val contour = sin(PI * u * 0.88) + 0.18 * sin(twoPi * u)
                    val vib = 1.0 + 0.014 * sin(twoPi * 2.4 * levCallAge)
                    val f = (levCallF0 + (levCallF1 - levCallF0) * contour) * vib
                    levCallPhase = (levCallPhase + twoPi * f * invSr) % twoPi
                    val sig = (
                        sin(levCallPhase) * 0.62 +
                            sin(levCallPhase * 2.0) * 0.24 +
                            sin(levCallPhase * 3.0) * 0.10 +
                            sin(levCallPhase * 4.0) * 0.04
                        )
                    val env = sin(PI * u).pow(1.25) * levCallAmp
                    val gL = 0.5 - levCallPan * 0.45
                    val gR = 0.5 + levCallPan * 0.45
                    left += sig * env * 0.40 * gL
                    right += sig * env * 0.40 * gR
                    wetL += sig * env * 0.95 * gL
                    wetR += sig * env * 0.95 * gR
                    levCallAge += invSr
                }
            }

            // 11c. Hydrothermal vent mineral simmer, geothermal rumble & crisp rising micro-bubbles
            if (smoothVentProx > 0.005) {
                ventLpL += (wL - ventLpL) * alphaVentLp
                ventHpL += (ventLpL - ventHpL) * alphaVentHp
                ventLpR += (wR - ventLpR) * alphaVentLp
                ventHpR += (ventLpR - ventHpR) * alphaVentHp
                val plumeMod = 0.72 + 0.28 * sin(twoPi * 0.42 * t + 0.6)
                val hissAmp = smoothVentProx * plumeMod * 0.14
                val vGL = 0.5 - smoothVentPan * 0.45
                val vGR = 0.5 + smoothVentPan * 0.45
                left += (ventLpL - ventHpL) * hissAmp * vGL
                right += (ventLpR - ventHpR) * hissAmp * vGR

                ventRumblePhase = (ventRumblePhase + twoPi * 58.0 * invSr) % twoPi
                val rumble = (sin(ventRumblePhase) * 0.7 + sin(ventRumblePhase * 2.0) * 0.3) * smoothVentProx * 0.055
                left += rumble * vGL
                right += rumble * vGR

                if (t >= nextVentBubSec) {
                    spawnVentBubble(t)
                }
            }
            for (b in 0 until ventBubCount) {
                if (!vBubActive[b]) continue
                val u = vBubAge[b] / vBubDur[b]
                if (u >= 1.0) {
                    vBubActive[b] = false
                } else {
                    val f = vBubF0[b] + (vBubF1[b] - vBubF0[b]) * u * u
                    vBubPhase[b] = (vBubPhase[b] + twoPi * f * invSr) % twoPi
                    val sig = sin(vBubPhase[b]) * sin(PI * u) * vBubAmp[b]
                    left += sig * (0.5 - vBubPan[b] * 0.45)
                    right += sig * (0.5 + vBubPan[b] * 0.45)
                    wetL += sig * 0.30
                    wetR += sig * 0.30
                    vBubAge[b] += invSr
                }
            }

            // 11d. Close-range bioluminescent jellyfish crystalline bell shimmer & delicate micro-chimes
            if (smoothJellyProx > 0.005) {
                jellyShimPhaseA = (jellyShimPhaseA + twoPi * 587.33 * invSr) % twoPi
                jellyShimPhaseB = (jellyShimPhaseB + twoPi * 739.99 * invSr) % twoPi
                jellyShimPhaseC = (jellyShimPhaseC + twoPi * 1318.51 * invSr) % twoPi
                val bellPulse = 0.48 + 0.52 * sin(twoPi * 0.38 * t + 0.4)
                val shim = (sin(jellyShimPhaseA) * 0.48 + sin(jellyShimPhaseB) * 0.34 + sin(jellyShimPhaseC) * 0.18) *
                    smoothJellyProx * bellPulse * 0.048
                val jGL = 0.5 - smoothJellyPan * 0.45
                val jGR = 0.5 + smoothJellyPan * 0.45
                wetL += shim * jGL
                wetR += shim * jGR

                if (t >= nextJellyChimeSec) {
                    spawnJellyChime(t)
                }
            }
            for (c in 0 until jellyChimeCount) {
                if (!jChimeActive[c]) continue
                jChimePhase[c] = (jChimePhase[c] + twoPi * jChimeFreq[c] * invSr) % twoPi
                val sig = (sin(jChimePhase[c]) * 0.76 + sin(jChimePhase[c] * 2.0) * 0.24) * jChimeEnv[c]
                jChimeEnv[c] *= exp(-2.8 * invSr)
                if (jChimeEnv[c] < 1e-4) jChimeActive[c] = false
                wetL += sig * (0.5 - jChimePan[c] * 0.45)
                wetR += sig * (0.5 + jChimePan[c] * 0.45)
            }

            // 12. Stereo cross-feedback underwater cavern reverb
            val tapL = delayBufL[delayIdxL]
            val tapR = delayBufR[delayIdxR]
            revDampL += (tapL - revDampL) * 0.25
            revDampR += (tapR - revDampR) * 0.25
            delayBufL[delayIdxL] = wetL + revDampR * 0.62
            delayBufR[delayIdxR] = wetR + revDampL * 0.62
            delayIdxL = (delayIdxL + 1) % delayLenL
            delayIdxR = (delayIdxR + 1) % delayLenR

            val mixL = tanh((left + wetL * 0.55 + revDampL * 0.65) * 1.15) * smoothGain
            val mixR = tanh((right + wetR * 0.55 + revDampR * 0.65) * 1.15) * smoothGain

            val sL = (mixL * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
            val sR = (mixR * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
            outPcm[i * 2] = if (abs(sL.toInt()) < 1) 0 else sL
            outPcm[i * 2 + 1] = if (abs(sR.toInt()) < 1) 0 else sR
        }
    }

    private fun consumeInteractiveTriggers() {
        val sSeq = sonarReqSeq.get()
        if (sSeq != sonarConsumedSeq) {
            sonarConsumedSeq = sSeq
            val slot = sNextSlot % sonarPoolCount
            sNextSlot++
            // Musical D-major-9th sonar palette: left hand deeper (D4/A4/B4), right hand airy (E5/F#5/A5)
            val leftSemis = intArrayOf(0, 7, 9)
            val rightSemis = intArrayOf(14, 16, 19)
            val semi = if (sonarReqHigh) {
                rightSemis[sonarScaleStep % rightSemis.size]
            } else {
                leftSemis[sonarScaleStep % leftSemis.size]
            }
            sonarScaleStep++
            sActive[slot] = true
            sAge[slot] = 0.0
            sDur[slot] = 1.65
            sFreq[slot] = 293.66 * 2.0.pow(semi / 12.0)
            sPhase1[slot] = 0.0
            sPhase2[slot] = 0.0
            sPan[slot] = sonarReqPan.toDouble()
        }

        val eSeq = echoReqSeq.get()
        if (eSeq != echoConsumedSeq) {
            echoConsumedSeq = eSeq
            echoActive = true
            echoAge = 0.0
            echoIsManta = echoReqManta
            echoPan = echoReqPan.toDouble()
            echoPhase = 0.0
            if (echoReqManta) {
                echoDur = 1.75
                echoF0 = 220.0 + nextRand01() * 40.0
                echoF1 = echoF0 * 1.33
            } else {
                echoDur = 1.15
                val semi = chimeSemitones[(5 + (nextRand01() * 4).toInt()).coerceIn(0, chimeSemitones.lastIndex)]
                echoF0 = 293.66 * 2.0.pow((semi + 12) / 12.0)
                echoF1 = echoF0 * 1.02
            }
        }

        val lcSeq = levCallReqSeq.get()
        if (lcSeq != levCallConsumedSeq) {
            levCallConsumedSeq = lcSeq
            levCallActive = true
            levCallAge = 0.0
            levCallDur = if (levCallReqSonar) 5.2 else 4.6
            levCallF0 = if (levCallReqSonar) 73.42 else 65.41
            levCallF1 = if (levCallReqSonar) 110.0 else 98.0
            levCallPhase = 0.0
            levCallPan = levCallReqPan.toDouble()
            levCallAmp = if (levCallReqSonar) 0.23 else 0.16
            nextLevAutoCallSec = timeSec + 14.0
        }

        val sgSeq = surgeReqSeq.get()
        if (sgSeq != surgeConsumedSeq) {
            surgeConsumedSeq = sgSeq
            surgeActive = true
            surgeAge = 0.0
        }

        val bSeq = bumpReqSeq.get()
        if (bSeq != bumpConsumedSeq) {
            bumpConsumedSeq = bSeq
            bumpActive = true
            bumpAge = 0.0
            bumpPhase = 0.0
            bumpAmp = 0.10 + bumpReqStrength * 0.14
        }
    }

    private fun spawnBubble(t: Double) {
        val absVert = abs(smoothVert)
        val activity = ((absVert / 6.0) + smoothBoost * 0.85).coerceIn(0.0, 2.0)
        // Find an inactive voice in the 4-voice pool
        var slot = -1
        for (b in 0 until bubbleCount) {
            if (!bubActive[b]) {
                slot = b
                break
            }
        }
        if (slot >= 0) {
            bubActive[slot] = true
            bubAge[slot] = 0.0
            bubDur[slot] = 0.055 + nextRand01() * 0.085
            val fBase = when {
                smoothVert > 0.8 -> 460.0 + nextRand01() * 300.0 // bright rising bubbles
                smoothVert < -0.8 -> 250.0 + nextRand01() * 210.0 // deeper diving bubbles
                else -> 350.0 + nextRand01() * 320.0
            }
            bubF0[slot] = fBase
            bubF1[slot] = fBase * (1.75 + nextRand01() * 0.85)
            bubPhase[slot] = 0.0
            bubPan[slot] = nextRand01() * 1.4 - 0.7
            bubAmp[slot] = 0.048 + activity.coerceAtMost(1.0) * 0.028
        }
        // Faster stream during ascent/descent/sprint, calm cadence when floating still
        val minGap = (0.14 + 0.86 / (1.0 + activity * 2.4))
        nextBubbleSec = t + minGap * (0.45 + nextRand01() * 1.25)
    }

    private fun spawnVentBubble(t: Double) {
        var slot = -1
        for (b in 0 until ventBubCount) {
            if (!vBubActive[b]) {
                slot = b
                break
            }
        }
        if (slot >= 0) {
            vBubActive[slot] = true
            vBubAge[slot] = 0.0
            vBubDur[slot] = 0.024 + nextRand01() * 0.036
            val f0 = 780.0 + nextRand01() * 680.0
            vBubF0[slot] = f0
            vBubF1[slot] = f0 * (1.45 + nextRand01() * 0.45)
            vBubPhase[slot] = 0.0
            vBubPan[slot] = (smoothVentPan + (nextRand01() * 0.30 - 0.15)).coerceIn(-0.85, 0.85)
            vBubAmp[slot] = (0.045 + nextRand01() * 0.035) * smoothVentProx
        }
        val gap = 0.045 + 0.18 * (1.0 - smoothVentProx)
        nextVentBubSec = t + gap * (0.55 + nextRand01() * 0.90)
    }

    private fun spawnJellyChime(t: Double) {
        var slot = -1
        for (c in 0 until jellyChimeCount) {
            if (!jChimeActive[c]) {
                slot = c
                break
            }
        }
        if (slot >= 0) {
            jChimeActive[slot] = true
            val semi = chimeSemitones[(4 + (nextRand01() * 5).toInt()).coerceIn(0, chimeSemitones.lastIndex)]
            jChimeFreq[slot] = 587.33 * 2.0.pow(semi / 12.0)
            jChimeEnv[slot] = (0.042 + nextRand01() * 0.028) * smoothJellyProx
            jChimePhase[slot] = 0.0
            jChimePan[slot] = (smoothJellyPan + (nextRand01() * 0.36 - 0.18)).coerceIn(-0.85, 0.85)
        }
        val gap = 0.55 + 1.35 * (1.0 - smoothJellyProx)
        nextJellyChimeSec = t + gap * (0.6 + nextRand01() * 0.8)
    }
}
