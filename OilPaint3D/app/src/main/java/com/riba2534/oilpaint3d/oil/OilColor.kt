// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.oil

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Atmosphere(
    val sunDir: Vec3,
    val wind: Vec2,
    val haze: Rgb,
    val hazeSun: Rgb,
    val hazeGlow: Rgb,
    val hazeDensity: Float,
    val bounce: Rgb,
    val lampCol: Rgb,
    val glazeMul: Rgb,
    val glazeAdd: Rgb,
) {
    companion object {
        val AUTUMN = Atmosphere(
            sunDir = Vec3(-0.44f, 0.50f, -0.75f).normalized(),
            wind = Vec2(0.8f, 0.6f).normalized(),
            haze = Rgb(0.60f, 0.60f, 0.67f),
            hazeSun = Rgb(1.00f, 0.89f, 0.62f),
            hazeGlow = Rgb(0.10f, 0.08f, 0.02f),
            hazeDensity = 0.0105f,
            bounce = Rgb(0.10f, 0.045f, 0f),
            lampCol = Rgb(1.0f, 0.62f, 0.25f),
            glazeMul = Rgb(0.50f, 0.38f, 0.46f),
            glazeAdd = Rgb(0.03f, 0.02f, 0.06f),
        )

        val AURORA = Atmosphere(
            sunDir = Vec3(-0.78f, 0.44f, 0.30f).normalized(),
            wind = Vec2(0.8f, 0.6f).normalized(),
            haze = Rgb(0.035f, 0.12f, 0.17f),
            hazeSun = Rgb(0.06f, 0.16f, 0.20f),
            hazeGlow = Rgb(0.03f, 0.045f, 0.05f),
            hazeDensity = 0.00046f,
            bounce = Rgb(0.015f, 0.06f, 0.07f),
            lampCol = Rgb(1.0f, 0.60f, 0.24f),
            glazeMul = Rgb(0.30f, 0.38f, 0.62f),
            glazeAdd = Rgb(0f, 0.008f, 0.03f),
        )
    }
}

/**
 * Kotlin adaptation of the original oil-painting shading, broken-colour jitter, atmospheric mist,
 * lantern warm light transfer, snow/rock/aurora/autumn palettes, and varnish roll-off curve.
 */
object OilColor {
    /** Three-mix painterly light/mid/shadow step with dab-by-dab edge break (`paint3`). */
    fun paint3(cL: Rgb, cM: Rgb, cS: Rgb, xIn: Float, r: Float): Rgb {
        val x = xIn + (r - 0.5f) * 0.2f
        val c = cS.mix(cM, smoothstep(0.24f, 0.36f, x))
        return c.mix(cL, smoothstep(0.56f, 0.70f, x))
    }

    /** Broken colour via Rodrigues hue twist + saturation + value variation (`jitter`). */
    fun jitter(c: Rgb, rx: Float, ry: Float, rz: Float, amount: Float): Rgb {
        val a = (ry - 0.5f) * 0.9f * amount
        return jitterWith(c, cos(a), sin(a), 1f + (rz - 0.5f) * 0.7f * amount,
            1f + (rx - 0.5f) * 0.5f * amount)
    }

    /** A moving stroke keeps its seed and pigment twist for the whole scene. */
    internal class FixedJitter(rx: Float, ry: Float, rz: Float, amount: Float) {
        private val angle = (ry - 0.5f) * 0.9f * amount
        private val ca = cos(angle)
        private val sa = sin(angle)
        private val sat = 1f + (rz - 0.5f) * 0.7f * amount
        private val value = 1f + (rx - 0.5f) * 0.5f * amount

        fun apply(c: Rgb) = jitterWith(c, ca, sa, sat, value)

        fun curtainInto(out: FloatArray, offset: Int, s: Float, intensity: Float, base: Rgb? = null) {
            val t = footBoost(s, intensity)
            if (base != null) write(out, offset, base.r, base.g, base.b, t)
            else curtainBase(s) { r, g, b -> write(out, offset, r, g, b, t) }
        }

        private fun write(out: FloatArray, offset: Int, r: Float, g: Float, b: Float, t: Float) {
            jitterWith(lerp(r, .38f, t), lerp(g, 1f, t), lerp(b, .36f, t), ca, sa, sat, value) { red, green, blue ->
                out[offset] = red
                out[offset + 1] = green
                out[offset + 2] = blue
            }
        }
    }

    private fun jitterWith(c: Rgb, ca: Float, sa: Float, sat: Float, valMul: Float): Rgb =
        jitterWith(c.r, c.g, c.b, ca, sa, sat, valMul, ::Rgb)

    private inline fun <T> jitterWith(red: Float, green: Float, blue: Float, ca: Float, sa: Float,
                                      sat: Float, valMul: Float, emit: (Float, Float, Float) -> T): T {
        val k = 0.57735027f
        val dotKc = k * (red + green + blue)
        val cx = k * blue - k * green
        val cy = k * red - k * blue
        val cz = k * green - k * red
        var rr = red * ca + cx * sa + k * dotKc * (1f - ca)
        var gg = green * ca + cy * sa + k * dotKc * (1f - ca)
        var bb = blue * ca + cz * sa + k * dotKc * (1f - ca)
        val lum = rr * 0.3f + gg * 0.59f + bb * 0.11f
        rr = lum + (rr - lum) * sat
        gg = lum + (gg - lum) * sat
        bb = lum + (bb - lum) * sat
        return emit(max(0f, rr * valMul), max(0f, gg * valMul), max(0f, bb * valMul))
    }

    fun airColour(dir: Vec3, atm: Atmosphere): Rgb {
        val sunward = max(dir.dot(atm.sunDir), 0f)
        val air = atm.haze.mix(atm.hazeSun, sunward * sunward)
        return air + atm.hazeGlow * sunward.pow(12f)
    }

    fun mistBetween(world: Vec3, eye: Vec3, focusY: Float, atm: Atmosphere): Float {
        val d = world - eye
        val dist = d.length()
        if (dist < 1e-4f) return 0f
        val sunward = max((d / dist).dot(atm.sunDir), 0f)
        val up = clamp01((0.5f * (world.y + eye.y) - focusY - 2f) / 22f)
        return 1f - exp(-dist * atm.hazeDensity * lerp(1.2f, 0.4f, up) * (1f + 0.7f * sunward * sunward))
    }

    fun hazed(c: Rgb, world: Vec3, eye: Vec3, focusY: Float, atm: Atmosphere): Rgb {
        val dir = (world - eye).normalized()
        return c.mix(airColour(dir, atm), mistBetween(world, eye, focusY, atm))
    }

    /** Highlight roll-off and oil varnish contrast curve from `$b` post-process shader. */
    fun varnish(c: Rgb): Rgb {
        fun ch(v: Float): Float {
            val clamped = max(0f, v)
            val over = max(clamped - 0.8f, 0f)
            val rolled = min(clamped, 0.8f) + over / (1f + over * 5f)
            val s = rolled * rolled * (3f - 2f * rolled)
            return clamp01(lerp(rolled, s, 0.22f))
        }
        return Rgb(ch(c.r), ch(c.g), ch(c.b))
    }

    /**
     * Exact IEC 61966-2-1 sRGB -> Linear conversion (with smooth HDR extension above 1.0).
     * PICO Spatial SDK's Filament renderer reads RawMesh vertex COLOR in linear space and encodes
     * Linear -> sRGB at swapchain output, while OilColor formulas operate directly in display sRGB.
     */
    fun srgbToLinear(v: Float): Float {
        if (v <= 0f) return 0f
        if (v <= 0.04045f) return v / 12.92f
        if (v <= 1f) return ((v + 0.055f) / 1.055f).pow(2.4f)
        return v.pow(2.2f)
    }

    /**
     * Corridor-relative atmospheric mist for walkable 6DoF Autumn Wood so every viewpoint
     * (trail spawn, sunbeams, maple bend, and Hero Oak clearing) retains blazing rich foreground
     * pigments while deeper rows of trees recede into glowing golden/lavender morning mist.
     */
    fun autumnCorridorHaze(c: Rgb, world: Vec3, corridorDist: Float, focusY: Float = 0f): Rgb {
        val atm = Atmosphere.AUTUMN
        val sunSide = clamp01((-world.x * 0.015f) + 0.45f)
        val air = atm.haze.mix(atm.hazeSun, sunSide * sunSide) + atm.hazeGlow * (sunSide * sunSide * sunSide)
        val up = clamp01((world.y - focusY - 2f) / 24f)
        val effDist = max(0f, corridorDist - 7.5f)
        val mist = (1f - exp(-effDist * 0.0145f * lerp(1.15f, 0.48f, up) * (1f + 0.45f * sunSide))).coerceAtMost(0.76f)
        return c.mix(air, mist)
    }

    fun lampAt(world: Vec3, nrm: Vec3, lampPos: Vec3, lampStrength: Float): Float {
        if (lampStrength <= 0f) return 0f
        val to = lampPos - world
        val d2 = to.lengthSq()
        val face = clamp01(nrm.dot(to) / sqrt(d2 + 1e-4f) * 0.72f + 0.42f)
        return lampStrength * face / (1f + d2 * 0.115f)
    }

    /** Cabin window/door warm light wedge from `aurora_main.js` `warmAt`. */
    fun warmAt(world: Vec3, nrm: Vec3, openings: List<Vec4>): Float {
        var sum = 0f
        for (w in openings) {
            val toX = w.x - world.x
            val toY = w.y - world.y
            val toZ = w.z - world.z
            val front = (if (w.w >= 0f) 1f else -1f) * (world.z - w.z)
            if (front <= 0f) continue
            val d2 = toX * toX + toY * toY + toZ * toZ
            val wedge = smoothstep(0f, 0.7f, front) * smoothstep(0.28f, 1.2f, front / (abs(toX) + 0.5f))
            val ndot = (nrm.x * toX + nrm.y * toY + nrm.z * toZ) / sqrt(d2 + 1e-4f)
            sum += abs(w.w) * 1.45f * wedge * clamp01(ndot * 0.65f + 0.5f) / (1f + d2 * 0.18f)
        }
        return sum
    }

    /** Exact `lampOn` warm colour transfer in Aurora scene (prevents muddy blue+orange grey). */
    fun lampOn(
        c: Rgb,
        own: Rgb,
        world: Vec3,
        nrm: Vec3,
        lampPos: Vec3,
        lampStrength: Float,
        openings: List<Vec4>,
    ): Rgb {
        val k = clamp01((lampAt(world, nrm, lampPos, lampStrength) + warmAt(world, nrm, openings)) * 1.55f)
        if (k < 1e-4f) return c
        val whole = k.pow(1.1f)
        val warm = own * Rgb(1.0f, 0.72f, 0.38f)
        return c.mix(warm, whole) + warm * (0.4f * k * (1f - whole))
    }

    // ---------------- Aurora Palettes ----------------

    fun snowPaint(x: Float, r: Float, aurora: Float, kind: Float): Rgb {
        var l = Rgb(0.42f, 0.60f, 0.74f).mix(Rgb(0.30f, 0.68f, 0.64f), aurora)
        var m = Rgb(0.16f, 0.29f, 0.46f).mix(Rgb(0.10f, 0.36f, 0.42f), aurora)
        val s = Rgb(0.05f, 0.10f, 0.25f).mix(Rgb(0.035f, 0.13f, 0.23f), aurora)
        val crust = smoothstep(0.52f, 0.66f, kind)
        val ice = smoothstep(0.80f, 0.90f, kind)
        l = l.mix(l * Rgb(0.84f, 0.90f, 0.90f), crust)
        m = m.mix(m * Rgb(0.90f, 0.96f, 0.92f), crust)
        l = l.mix(Rgb(0.26f, 0.58f, 0.72f), ice)
        m = m.mix(Rgb(0.07f, 0.28f, 0.44f), ice)
        return paint3(l, m, s, x, r)
    }

    fun rockPaint(x: Float, r: Float, kind: Float): Rgb {
        val t = smoothstep(0.45f, 0.70f, kind)
        val l = Rgb(0.12f, 0.20f, 0.28f).mix(Rgb(0.16f, 0.17f, 0.27f), t)
        val m = Rgb(0.04f, 0.07f, 0.12f).mix(Rgb(0.06f, 0.06f, 0.115f), t)
        val s = Rgb(0.012f, 0.024f, 0.055f)
        return paint3(l, m, s, x, r)
    }

    fun nightSky(dir: Vec3, glow: Float = 1.05f): Rgb {
        val atm = Atmosphere.AURORA
        if (dir.y < 0f) return airColour(dir, atm)
        val up = clamp01(dir.y).pow(0.5f)
        var c = Rgb(0.04f, 0.15f, 0.20f).mix(Rgb(0.01f, 0.036f, 0.09f), up)
        val horiz = max(sqrt(dir.x * dir.x + dir.z * dir.z), 1e-4f)
        val north = max(-dir.z, 0f) / horiz
        val dy = (dir.y - 0.24f) / 0.30f
        c += Rgb(0.015f, 0.11f, 0.08f) * (north * north * exp(-(dy * dy)) * glow)
        val moon = max(dir.dot(atm.sunDir), 0f)
        c += Rgb(0.10f, 0.14f, 0.18f) * moon.pow(30f) + Rgb(0.25f, 0.30f, 0.32f) * moon.pow(600f)
        return airColour(dir, atm).mix(c, smoothstep(0f, 0.06f, dir.y))
    }

    fun auroraSoft(dir: Vec3, time: Float = 0f, glow: Float = 1.05f): Rgb {
        val az = atan2(dir.x, -dir.z)
        val d1 = (dir.y - 0.30f - 0.05f * sin(az * 3f + time * 0.02f)) / 0.13f
        val band = exp(-(d1 * d1))
        val d2 = (dir.y - 0.17f) / 0.06f
        val low = 0.55f * exp(-(d2 * d2))
        return Rgb(0.08f, 0.60f, 0.38f) * ((band + low) * smoothstep(1.7f, 0.4f, abs(az)) * glow)
    }

    internal fun curtainBase(s: Float) = curtainBase(s, ::Rgb)

    private inline fun <T> curtainBase(s: Float, emit: (Float, Float, Float) -> T): T {
        val a = smoothstep(.18f, .50f, s)
        val b = smoothstep(.45f, .80f, s)
        val c = smoothstep(.80f, 1.10f, s)
        return emit(
            lerp(lerp(lerp(.05f, .03f, a), .50f, b), .78f, c),
            lerp(lerp(lerp(.92f, .55f, a), .20f, b), .20f, c),
            lerp(lerp(lerp(.45f, .62f, a), .82f, b), .55f, c),
        )
    }

    fun curtainColour(s: Float, intensity: Float): Rgb = curtainColour(s, intensity, curtainBase(s))

    private fun footBoost(s: Float, intensity: Float) =
        (1f - smoothstep(0f, .16f, s)) * smoothstep(.30f, .85f, intensity)

    internal fun curtainColour(s: Float, intensity: Float, c: Rgb): Rgb =
        c.mix(Rgb(.38f, 1f, .36f), footBoost(s, intensity))

    fun waterPaint(pos: Vec3, eye: Vec3, wobble: Vec3, glow: Float = 1.05f): Rgb {
        val v = (pos - eye).normalized()
        var up = Vec3(v.x, -v.y, v.z) + wobble
        up = Vec3(up.x, abs(up.y), up.z).normalized()
        var sky = nightSky(up, glow) * 1.5f + auroraSoft(up, 0f, glow) * 0.75f
        val colDir = Vec3(up.x, up.y * 2.6f + 0.13f, up.z).normalized()
        sky += auroraSoft(colDir, 0f, glow) * 0.5f
        val graze = (1f - clamp01(-v.y)).pow(3f)
        return Rgb(0.012f, 0.06f, 0.09f).mix(sky, 0.35f + 0.65f * graze)
    }

    // ---------------- Autumn Wood Palettes ----------------

    val LIT_L = arrayOf(
        Rgb(0.97f, 0.71f, 0.20f), Rgb(0.94f, 0.50f, 0.13f), Rgb(0.80f, 0.25f, 0.11f),
        Rgb(0.64f, 0.45f, 0.28f), Rgb(0.56f, 0.62f, 0.20f), Rgb(0.74f, 0.58f, 0.42f),
    )
    val LIT_M = arrayOf(
        Rgb(0.74f, 0.47f, 0.15f), Rgb(0.70f, 0.33f, 0.11f), Rgb(0.58f, 0.18f, 0.11f),
        Rgb(0.45f, 0.30f, 0.21f), Rgb(0.34f, 0.42f, 0.15f), Rgb(0.50f, 0.38f, 0.30f),
    )
    val LIT_S = arrayOf(
        Rgb(0.43f, 0.25f, 0.20f), Rgb(0.40f, 0.19f, 0.18f), Rgb(0.33f, 0.12f, 0.17f),
        Rgb(0.25f, 0.18f, 0.22f), Rgb(0.16f, 0.25f, 0.20f), Rgb(0.27f, 0.22f, 0.27f),
    )

    val BARK_L = arrayOf(
        Rgb(0.88f, 0.60f, 0.33f), Rgb(1.00f, 0.94f, 0.74f),
        Rgb(0.84f, 0.60f, 0.34f), Rgb(0.86f, 0.62f, 0.40f),
    )
    val BARK_M = arrayOf(
        Rgb(0.37f, 0.30f, 0.31f), Rgb(0.76f, 0.71f, 0.68f),
        Rgb(0.30f, 0.22f, 0.20f), Rgb(0.33f, 0.25f, 0.25f),
    )
    val BARK_S = arrayOf(
        Rgb(0.15f, 0.12f, 0.19f), Rgb(0.40f, 0.40f, 0.53f),
        Rgb(0.12f, 0.09f, 0.14f), Rgb(0.14f, 0.10f, 0.16f),
    )

    val LEAF_L = arrayOf(
        Rgb(1.00f, 0.80f, 0.20f), Rgb(1.00f, 0.57f, 0.12f), Rgb(0.94f, 0.26f, 0.09f),
        Rgb(0.86f, 0.82f, 0.24f), Rgb(1.00f, 0.90f, 0.36f),
    )
    val LEAF_M = arrayOf(
        Rgb(0.76f, 0.49f, 0.11f), Rgb(0.72f, 0.33f, 0.09f), Rgb(0.61f, 0.15f, 0.08f),
        Rgb(0.52f, 0.52f, 0.14f), Rgb(0.82f, 0.62f, 0.17f),
    )
    val LEAF_S = arrayOf(
        Rgb(0.46f, 0.25f, 0.10f), Rgb(0.42f, 0.17f, 0.09f), Rgb(0.34f, 0.09f, 0.11f),
        Rgb(0.24f, 0.29f, 0.13f), Rgb(0.50f, 0.33f, 0.13f),
    )

    fun litterKind(r: Float, v: Float, moss: Float, way: Float): Int {
        if (r < way * 0.62f) return 5
        if (fract(r * 7.31f) < moss * 0.1f) return 4
        return when {
            v < 0.42f -> 0
            v < 0.70f -> 1
            v < 0.84f -> 2
            else -> 3
        }
    }

    fun autumnSky(dir: Vec3): Rgb {
        val atm = Atmosphere.AUTUMN
        val sunward = max(dir.dot(atm.sunDir), 0f)
        val low = airColour(dir, atm)
        val high = Rgb(0.56f, 0.68f, 0.84f).mix(Rgb(0.80f, 0.84f, 0.82f), sunward * sunward)
        var c = low.mix(high, smoothstep(0f, 0.75f, dir.y))
        c = c.mix(Rgb(1.0f, 0.95f, 0.78f), sunward.pow(24f) * 0.9f)
        return c
    }
}
