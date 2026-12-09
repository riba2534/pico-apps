package com.riba2534.crimsonloong.core

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Exact frozen 90-second 80-BPM beat sheet and dramatic atmospheric curves
 * ported 1:1 from 88_film.js & 20_sky.js.
 */
object FilmBeats {
    const val DUR = 90.0f
    const val EMERGE = 9.0f
    const val DRUMS = 15.0f
    const val CHARGE = 21.4f
    const val ROAR = 24.0f
    const val ROAR_END = 27.0f
    const val OMEN = 27.0f
    const val DESCENT = 30.0f
    const val FACEOFF = 36.0f
    const val WROAR = 39.0f
    const val WROAR_END = 41.2f
    const val CLASH1 = 42.0f
    const val FIRE2 = 46.5f
    const val BOLT = 49.5f
    const val CLASH2 = 51.0f
    const val SPLASH = 57.0f
    const val BEAM = 63.0f
    const val BLAST = 67.5f
    const val FINALE = 69.0f
    const val GONG = 84.0f
    const val OUT = 86.6f

    val STRIKES = floatArrayOf(27.45f, 28.20f, 28.65f, 29.55f)
}

/** Curated chapters for instant spatial UI jumping & multi-scene inspection. */
enum class StoryChapter(
    val id: String,
    val label: String,
    val startTimeSec: Float,
    val subtitle: String,
) {
    AWAKEN("awaken", "盘柱苏醒", 4.0f, "赤龍盘踞百米石柱，黄昏云海漫卷赤龍谷"),
    SURGE("surge", "破水近观", 21.2f, "跃下孤峰破开翡翠湖面，贴面昂首蓄势"),
    FIRE_ROAR("roar", "烈焰长啸", 24.4f, "赤金龙炎直冲霄汉，震碎山谷暮霭"),
    STORM_DESCENT("descent", "白龍破云", 30.8f, "雷云裂隙洞开，霜白神龙凌空盘旋降世"),
    FACEOFF("faceoff", "双龙对峙", 39.4f, "冰霜雷息与赤炎交锋，双龙凌空缠斗"),
    CLASH("clash", "锁喉坠湖", 51.6f, "百米双龙凌空撕咬纠缠，轰然坠入寒潭"),
    BEAM_DUEL("beam", "冰火对波", 64.5f, "赤焰与霜雷对轰山谷，龙珠破空而生"),
    FINALE("finale", "追珠入云", 73.5f, "双龙盘绕璀璨龙珠螺旋升空，归于苍穹");

    fun next(): StoryChapter = entries[(ordinal + 1) % entries.size]

    companion object {
        fun activeAt(t: Float): StoryChapter {
            var best = AWAKEN
            for (ch in entries) {
                if (t >= ch.startTimeSec - 0.5f) best = ch
            }
            return best
        }
    }
}

data class AtmosphereState(
    val time: Float,
    val stormMix: Float,      // 0 = warm golden dusk, 1 = brooding blue-violet storm
    val duskFade: Float,      // 0..1 deeper twilight around OUT
    val flash: Float,         // lightning + beam flash intensity (0..2.5)
    val stormFlash: Float,    // pure lightning flash
    val riftGlow: Float,      // 0..1 storm cloud rift glow
    val blastWhite: Float,    // 0..1 detonation bloom peak at t=67.5s
    val gust: Float,          // wind gust strength (0.1..1.5)
    val shake: Float,         // impact rumble envelope (0..1.7)
    val sunLux: Float,        // directional dusk sunlight intensity
    val stormLux: Float,      // directional cold storm light intensity
    val iblBlend: Float,      // ImageBasedLightSource.Blend factor
    val hapticPulse: Float,   // controller vibration amplitude (0..1)
)

object FilmTimeline {
    private val beamPushKeys = floatArrayOf(
        FilmBeats.BEAM, 0f,
        FilmBeats.BEAM + 1.25f, 0.27f,
        FilmBeats.BEAM + 2.75f, -0.245f,
        FilmBeats.BEAM + 3.9f, 0.02f,
        FilmBeats.BLAST, 0f,
    )

    private fun h1(i: Int): Float {
        val x = sin(i * 127.1f + 3.7f) * 43758.5453f
        return x - floor(x)
    }

    private fun flick(t: Float, hz: Float): Float {
        val x = t * hz
        val i = floor(x).toInt()
        val f = x - i
        return lerp(h1(i), h1(i + 1), f * f * (3f - 2f * f))
    }

    fun strikesAt(t: Float): Float {
        var f = 0f
        for (s in FilmBeats.STRIKES) {
            val d = t - s
            if (d >= 0f && d < 0.7f) {
                f += exp(-d / 0.07f)
                if (d > 0.11f) f += 0.6f * exp(-(d - 0.11f) / 0.05f)
            }
        }
        return f
    }

    fun beamFlickAt(t: Float): Float =
        win(t, FilmBeats.BEAM, FilmBeats.BLAST, 0.3f, 0.1f) * (0.15f + 0.35f * flick(t, 9f))

    fun stormFlashAt(t: Float): Float =
        strikesAt(t) +
            1.3f * pulse(t, FilmBeats.DESCENT - 0.04f, 0.04f, 0.22f) +
            1.2f * pulse(t, FilmBeats.BOLT, 0.03f, 0.14f) +
            1.5f * pulse(t, FilmBeats.BLAST, 0.04f, 0.30f) +
            0.9f * pulse(t, FilmBeats.GONG - 0.02f, 0.03f, 0.50f)

    fun flashAt(t: Float): Float = stormFlashAt(t) + beamFlickAt(t)

    /** 0 = golden sunset dusk, 1 = brooding slate-violet tempest (matches 20_sky.js gloomAt). */
    fun stormMixAt(t: Float): Float {
        val rise = sm(24.5f, 30.8f, t)
        val settle = 1f - sm(76.0f, 84.5f, t)
        return clamp(rise * settle, 0f, 1f)
    }

    /** Deeper dusk darkening near the end of the 90s loop. */
    fun duskFadeAt(t: Float): Float = sm(FilmBeats.OUT, 88.5f, t)

    fun riftGlowAt(t: Float): Float {
        val enter = sm(28.3f, FilmBeats.DESCENT - 0.25f, t) *
            (1f - sm(FilmBeats.DESCENT + 1.3f, FilmBeats.DESCENT + 3.3f, t))
        val exit = 0.85f * sm(FilmBeats.GONG - 2.4f, FilmBeats.GONG - 0.2f, t) *
            (1f - sm(FilmBeats.GONG + 1.6f, FilmBeats.GONG + 2.1f, t))
        return clamp(maxOf(enter, exit), 0f, 1f)
    }

    fun gustAt(t: Float): Float =
        0.10f + 0.06f * sin(t * 0.37f) +
            0.50f * pulse(t, FilmBeats.EMERGE + 1.2f, 1.6f, 3.2f) +
            0.40f * pulse(t, FilmBeats.DRUMS - 0.1f, 0.25f, 1.8f) +
            0.25f * pulse(t, FilmBeats.DRUMS + 5f, 2f, 4f) +
            0.50f * pulse(t, 19.4f, 0.4f, 1.9f) +
            1.00f * pulse(t, FilmBeats.ROAR + 0.12f, 0.28f, 2.6f) +
            0.45f * pulse(t, FilmBeats.DESCENT + 3.2f, 1.5f, 3f) +
            0.50f * pulse(t, FilmBeats.CLASH1, 0.2f, 2.0f) +
            0.45f * pulse(t, 47.6f, 0.6f, 1.6f) +
            0.30f * pulse(t, FilmBeats.BOLT + 0.1f, 0.15f, 1.2f) +
            0.60f * pulse(t, FilmBeats.CLASH2, 0.2f, 2.2f) +
            0.60f * pulse(t, FilmBeats.SPLASH, 0.2f, 2.5f) +
            0.30f * win(t, FilmBeats.BEAM, FilmBeats.BLAST, 1f, 0.2f) +
            1.40f * pulse(t, FilmBeats.BLAST + 0.1f, 0.25f, 3.5f)

    fun shakeAmtAt(t: Float): Float =
        pulse(t, FilmBeats.ROAR, 0.22f, 1.15f) +
            0.25f * pulse(t, FilmBeats.DRUMS, 0.05f, 0.5f) +
            0.30f * pulse(t, FilmBeats.GONG, 0.05f, 0.6f) +
            0.30f * pulse(t, 20.9f, 0.4f, 0.7f) +
            0.20f * pulse(t, 17.15f, 0.05f, 0.4f) +
            0.45f * pulse(t, 19.55f, 0.05f, 0.5f) +
            0.25f * strikesAt(t) +
            0.30f * pulse(t, FilmBeats.WROAR + 0.1f, 0.2f, 0.9f) +
            0.80f * pulse(t, FilmBeats.CLASH1, 0.03f, 0.5f) +
            0.35f * pulse(t, 48.3f, 0.4f, 0.6f) +
            0.50f * pulse(t, FilmBeats.BOLT + 0.08f, 0.03f, 0.4f) +
            1.00f * pulse(t, FilmBeats.CLASH2, 0.03f, 0.55f) +
            0.90f * pulse(t, FilmBeats.SPLASH, 0.04f, 0.7f) +
            0.22f * win(t, FilmBeats.BEAM, FilmBeats.BLAST, 0.5f, 0.1f) * (0.6f + 0.4f * flick(t, 7f)) +
            1.70f * pulse(t, FilmBeats.BLAST, 0.04f, 0.9f)

    fun beamMidAt(t: Float, redHead: Vec3, whiteHead: Vec3): Vec3 {
        val ratio = 0.5f + keyed(beamPushKeys, t) +
            0.012f * sin(t * 17f) * win(t, FilmBeats.BEAM, FilmBeats.BLAST, 0.5f, 0.2f)
        val p = redHead.lerpTo(whiteHead, clamp(ratio, 0.15f, 0.85f))
        return Vec3(p.x, p.y + 1.4f, p.z)
    }

    fun evaluate(rawTime: Float): AtmosphereState {
        val t = ((rawTime % FilmBeats.DUR) + FilmBeats.DUR) % FilmBeats.DUR
        val storm = stormMixAt(t)
        val duskFade = duskFadeAt(t)
        val sf = stormFlashAt(t)
        val bf = beamFlickAt(t)
        val fl = sf + bf
        val rift = riftGlowAt(t)
        val blastW = pulse(t, FilmBeats.BLAST, 0.034f, 0.18f)
        val shake = shakeAmtAt(t)
        val presence = sm(FilmBeats.DESCENT - 0.5f, FilmBeats.DESCENT + 2.5f, t) *
            (1f - sm(FilmBeats.GONG - 2f, FilmBeats.GONG + 1f, t))

        // Golden late-afternoon sun dips softly during storm & dusk outro
        val duskMult = lerp(1f, 0.45f, duskFade)
        val sunLux = lerp(3400f, 1150f, storm) * duskMult
        val stormLux = (1450f * presence + min(4200f * sf, 3800f) + 850f * bf) * duskMult
        val haptic = clamp(shake * 0.55f, 0f, 1f)

        return AtmosphereState(
            time = t,
            stormMix = storm,
            duskFade = duskFade,
            flash = fl,
            stormFlash = sf,
            riftGlow = rift,
            blastWhite = blastW,
            gust = gustAt(t),
            shake = shake,
            sunLux = sunLux,
            stormLux = stormLux,
            iblBlend = storm,
            hapticPulse = haptic,
        )
    }
}
