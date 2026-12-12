package com.riba2534.crimsonloong.core

import kotlin.math.abs
import kotlin.math.sin

/** Cue points shared with the authored rails, percussion, haptics and chapter controls. */
object FilmBeats {
    const val BEAT = .75f
    const val DUR = 120 * BEAT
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

    val STRIKES = FloatArray(4) { OMEN + .45f + BEAT * it }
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
    FINALE("finale", "追珠入云", 72.0f, "双龙盘绕璀璨龙珠螺旋升空，归于苍穹");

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

/** Independent lighting track. Cross-fade weather on musical bars, layer a soft afterglow
 * on percussive accents, and keep the two breath jets apart at every point in their cycle. */
object FilmTimeline {
    private const val BAR = 4 * FilmBeats.BEAT
    private val impacts = floatArrayOf(
        FilmBeats.EMERGE, FilmBeats.DRUMS, FilmBeats.ROAR, FilmBeats.DESCENT, FilmBeats.WROAR,
        FilmBeats.CLASH1, FilmBeats.FIRE2, FilmBeats.CLASH2, FilmBeats.SPLASH, FilmBeats.BLAST,
    )

    private fun swell(time: Float, center: Float, width: Float): Float =
        1f - sm(0f, width, abs(time - center))

    fun strikesAt(t: Float): Float {
        var light = 0f
        for (onset in FilmBeats.STRIKES) {
            val main = swell(t, onset, .095f)
            val echo = swell(t, onset + .19f, .18f)
            light = maxOf(light, main + .24f * echo)
        }
        return light
    }

    /** Keep the fading blast at the same contact until the last visible frame. */
    fun contactPower(beam: Float, blast: Float): Float =
        maxOf(beam * 0.95f, blast * 1.65f).let { if (it > 0.03f) it else 0f }

    fun beamMidAt(t: Float, redHead: Vec3, whiteHead: Vec3): Vec3 {
        val progress = clamp((t - FilmBeats.BEAM) / (FilmBeats.BLAST - FilmBeats.BEAM))
        val surge = sin(progress * TAU) * sin(progress * TAU * .5f)
        val contact = redHead.lerpTo(whiteHead, .5f + .148f * surge)
        return contact + Vec3(0f, 1.4f, 0f)
    }

    fun evaluate(rawTime: Float): AtmosphereState {
        val t = if (!rawTime.isFinite()) 0f else rawTime - FilmBeats.DUR * kotlin.math.floor(rawTime / FilmBeats.DUR)
        val rain = sm(FilmBeats.ROAR, FilmBeats.DESCENT + BAR, t) * (1f - sm(75f, FilmBeats.GONG, t))
        val twilight = sm(FilmBeats.GONG, FilmBeats.DUR, t)
        val breath = swell(t, (FilmBeats.BEAM + FilmBeats.BLAST) * .5f, BAR * .83f)
        val drums = .5f + .5f * sin(t * TAU / FilmBeats.BEAT)
        val gate = swell(t, FilmBeats.DESCENT, BAR) + .7f * swell(t, FilmBeats.GONG, BAR)
        val detonation = swell(t, FilmBeats.BLAST, .24f)
        val flash = maxOf(strikesAt(t), swell(t, FilmBeats.BOLT, .25f), detonation, .42f * gate)
        var pressure = 0f
        for (cue in impacts) pressure = maxOf(pressure, swell(t, cue, FilmBeats.BEAT))
        val rumble = pressure + .45f * detonation + .18f * breath * drums
        val daylight = 1f - .41f * twilight
        return AtmosphereState(
            time = t,
            stormMix = rain,
            duskFade = twilight,
            flash = flash + .13f * breath * drums,
            stormFlash = flash,
            riftGlow = gate,
            blastWhite = detonation,
            gust = .17f + .24f * rain + .26f * breath + .66f * pressure + .12f * drums,
            shake = rumble,
            sunLux = daylight * (3360f - 2140f * rain),
            stormLux = daylight * (1380f * rain + 1960f * flash + 240f * breath),
            iblBlend = rain,
            hapticPulse = clamp(.61f * rumble),
        )
    }
}
