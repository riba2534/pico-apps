// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.oil

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Deterministic LCG PRNG adapted from original JS `Hb(seed)`:
 * `t = (Math.imul(t, 1664525) + 1013904223) >>> 0; return t / 4294967296`.
 */
class LcgRng(seed: Long) {
    private var state: UInt = seed.toUInt()

    fun nextFloat(): Float {
        state = state * 1664525u + 1013904223u
        return (state.toDouble() / 4294967296.0).toFloat()
    }

    fun nextInt(bound: Int): Int = min(bound - 1, (nextFloat() * bound).toInt())
}

/** Exact GLSL hash4 functions from shared `Ob` shader library. */
object OilHash {
    fun hash4(n: Float): Vec4 {
        var qx = fract(n * 0.1031f)
        var qy = fract(n * 0.1030f)
        var qz = fract(n * 0.0973f)
        var qw = fract(n * 0.1099f)
        val d = qx * (qw + 33.33f) + qy * (qz + 33.33f) + qz * (qx + 33.33f) + qw * (qy + 33.33f)
        qx += d; qy += d; qz += d; qw += d
        return Vec4(
            fract((qx + qy) * qz),
            fract((qx + qz) * qy),
            fract((qy + qz) * qw),
            fract((qz + qw) * qx),
        )
    }

    fun hash4(px: Float, py: Float, salt: Float): Vec4 {
        val s = salt * 0.0713f
        var qx = fract(px * 0.1031f + s)
        var qy = fract(py * 0.1030f + s)
        var qz = fract(px * 0.0973f + s)
        var qw = fract(py * 0.1099f + s)
        val d = qx * (qw + 33.33f) + qy * (qz + 33.33f) + qz * (qx + 33.33f) + qw * (qy + 33.33f)
        qx += d; qy += d; qz += d; qw += d
        return Vec4(
            fract((qx + qy) * qz),
            fract((qx + qz) * qy),
            fract((qy + qz) * qw),
            fract((qz + qw) * qx),
        )
    }
}

/**
 * 2D Perlin/gradient noise adapted from original JS `Vb(x, y)` (permutation seed 20261110).
 * Ensures identical terrain topography, mountain horns, ridge crests, and tree distribution.
 */
object PerlinNoise {
    private val perm = IntArray(512)

    init {
        val p = IntArray(256) { it }
        var s = 20261110u
        for (i in 255 downTo 1) {
            s = s * 1664525u + 1013904223u
            val j = (s % (i + 1).toUInt()).toInt()
            val tmp = p[i]
            p[i] = p[j]
            p[j] = tmp
        }
        for (i in 0 until 512) perm[i] = p[i and 255]
    }

    private fun fade(t: Float): Float = t * t * t * (t * (t * 6f - 15f) + 10f)
    private fun grad(h: Int, x: Float, y: Float): Float =
        (if ((h and 1) != 0) -x else x) + (if ((h and 2) != 0) -y else y)

    fun noise2D(x: Float, y: Float): Float {
        val fx = floor(x)
        val fy = floor(y)
        val xi = fx.toInt() and 255
        val yi = fy.toInt() and 255
        val xf = x - fx
        val yf = y - fy
        val u = fade(xf)
        val v = fade(yf)
        val aa = perm[xi] + yi
        val ba = perm[xi + 1] + yi
        val x1 = lerp(grad(perm[aa], xf, yf), grad(perm[ba], xf - 1f, yf), u)
        val x2 = lerp(grad(perm[aa + 1], xf, yf - 1f), grad(perm[ba + 1], xf - 1f, yf - 1f), u)
        return lerp(x1, x2, v) * 1.4f
    }
}

/**
 * 4-channel tileable multi-octave value noise table adapted from original `Eb(256, 7)`.
 */
class NoiseTable(val size: Int = 256, seed: Long = 7L) {
    private val data = FloatArray(size * size * 4)

    init {
        val rng = LcgRng(seed)
        val octaves = arrayOf(8 to 1.0f, 16 to 0.5f, 32 to 0.25f, 64 to 0.125f)
        val buf = FloatArray(size * size)
        for (ch in 0 until 4) {
            buf.fill(0f)
            for ((freq, amp) in octaves) {
                val grid = FloatArray(freq * freq) { rng.nextFloat() }
                for (y in 0 until size) {
                    val v = y.toFloat() / size * freq
                    val y0 = floor(v).toInt()
                    val fy0 = v - y0
                    val fy = fy0 * fy0 * (3f - 2f * fy0)
                    val row0 = (y0 % freq) * freq
                    val row1 = ((y0 + 1) % freq) * freq
                    for (x in 0 until size) {
                        val u = x.toFloat() / size * freq
                        val x0 = floor(u).toInt()
                        val fx0 = u - x0
                        val fx = fx0 * fx0 * (3f - 2f * fx0)
                        val x0m = x0 % freq
                        val x1m = (x0 + 1) % freq
                        val p00 = grid[x0m + row0]
                        val p10 = grid[x1m + row0]
                        val p01 = grid[x0m + row1]
                        val p11 = grid[x1m + row1]
                        buf[x + y * size] += amp * (p00 + (p10 - p00) * fx + (p01 - p00) * fy + (p00 - p10 - p01 + p11) * fx * fy)
                    }
                }
            }
            var lo = Float.POSITIVE_INFINITY
            var hi = Float.NEGATIVE_INFINITY
            for (v in buf) {
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            val inv = 1f / (hi - lo).coerceAtLeast(1e-6f)
            for (i in buf.indices) {
                data[i * 4 + ch] = (buf[i] - lo) * inv
            }
        }
    }

    /** Two adjacent rows for one fixed vertical coordinate. Extend each by
     * the wrapped first texel. Blend horizontally first, as in sample(). */
    internal class Row(table: NoiseTable, v: Float, channel: Int) {
        private val size = table.size
        private val top = FloatArray(size + 1)
        private val bottom = FloatArray(size + 1)
        private val ty: Float

        init {
            require(size > 0 && (size and (size - 1)) == 0 && channel in 0..3 && v.isFinite())
            val y = fract(v) * size
            val iy = y.toInt()
            ty = y - iy
            val row0 = (iy and (size - 1)) * size
            val row1 = ((iy + 1) and (size - 1)) * size
            for (i in 0..size) {
                val x = i and (size - 1)
                top[i] = table.data[(row0 + x) * 4 + channel]
                bottom[i] = table.data[(row1 + x) * 4 + channel]
            }
        }

        fun sample(u: Float): Float {
            val x = fract(u) * size
            // A tiny negative u can round fract(u) to 1. Keep tx before wrapping.
            val ix = x.toInt()
            val tx = x - ix
            val i = ix and (size - 1)
            return lerp(lerp(top[i], top[i + 1], tx), lerp(bottom[i], bottom[i + 1], tx), ty)
        }
    }

    fun sample(u: Float, v: Float, ch: Int): Float {
        val fx = fract(u) * size
        val fy = fract(v) * size
        val x0 = floor(fx).toInt() and (size - 1)
        val y0 = floor(fy).toInt() and (size - 1)
        val x1 = (x0 + 1) and (size - 1)
        val y1 = (y0 + 1) and (size - 1)
        val tx = fx - floor(fx)
        val ty = fy - floor(fy)
        val c00 = data[(x0 + y0 * size) * 4 + ch]
        val c10 = data[(x1 + y0 * size) * 4 + ch]
        val c01 = data[(x0 + y1 * size) * 4 + ch]
        val c11 = data[(x1 + y1 * size) * 4 + ch]
        return lerp(lerp(c00, c10, tx), lerp(c01, c11, tx), ty)
    }

    fun r(u: Float, v: Float) = sample(u, v, 0)
    fun g(u: Float, v: Float) = sample(u, v, 1)
    fun b(u: Float, v: Float) = sample(u, v, 2)
    fun a(u: Float, v: Float) = sample(u, v, 3)

    companion object {
        val shared: NoiseTable by lazy { NoiseTable(256, 7L) }
    }
}

/**
 * Master procedural oil-paint brushstroke mark evaluator across the 8-cell 2048x1024 atlas.
 * Cell layout (`cellKinds`):
 * - Cell 0 (kind 0): Loaded hog-bristle flat brush with heavy heel & ragged dry-brush tail
 * - Cell 1 (kind 3): Broad beveled palette knife with diagonal blade scrape & extruded butter-paint rim
 * - Cell 2 (kind 4): Expressive dry-brush drag with parallel split-bristle flying-white ("飞白") tracks
 * - Cell 3 (kind 2): Curved sweeping filbert bending right (+0.34) with feathery botanical tip
 * - Cell 4 (kind 1): Pointillist starburst / scalloped botanical rosette dab with pressed impasto crown
 * - Cell 5 (kind 1): Chunky loaded impasto paint mound with concentric spatula swirl
 * - Cell 6 (kind 5): Fine silk tapered liner brush for blades, icicles, stream ripples & feathers
 * - Cell 7 (kind 2): Curved feathered foliage brush bending left (-0.34) with serrated leaf edges
 */
object BrushShape {
    val cellKinds = intArrayOf(0, 3, 4, 2, 1, 1, 5, 2)

    /** Signed lateral bend coefficient used both by shape field evaluation and 512px bristle striations. */
    fun bendForCell(cellIndex: Int): Float {
        val c = cellIndex and 7
        return when (c) {
            3 -> 0.34f
            7 -> -0.34f
            else -> ((h1((c * 7 + 1) * 3.1) - 0.5) * 0.12).toFloat()
        }
    }

    private fun h1(x: Double): Double {
        val t = sin(x * 127.1 + 311.7) * 43758.5453
        return t - floor(t)
    }

    private fun sstep(x: Double): Double = x * x * (3.0 - 2.0 * x)

    private fun n1(x: Double, s: Double): Double {
        val i = floor(x)
        val f = sstep(x - i)
        return h1(i + s * 57.3) * (1.0 - f) + h1(i + 1.0 + s * 57.3) * f
    }

    private fun n2(x: Double, y: Double, s: Double): Double {
        val ix = floor(x)
        val iy = floor(y)
        val fx = sstep(x - ix)
        val fy = sstep(y - iy)
        fun g(a: Double, b: Double) = h1(a * 1.31 + b * 91.7 + s * 13.9)
        return (g(ix, iy) * (1.0 - fx) + g(ix + 1.0, iy) * fx) * (1.0 - fy) +
            (g(ix, iy + 1.0) * (1.0 - fx) + g(ix + 1.0, iy + 1.0) * fx) * fy
    }

    private fun ss(a: Double, b: Double, x: Double): Double =
        sstep(min(1.0, kotlin.math.max(0.0, (x - a) / (b - a))))

    data class Sample(val height: Float, val alpha: Float, val streak: Float)

    fun eval(u: Float, v: Float, cellIndex: Int): Sample {
        val sRaw = u * 2.0 - 1.0
        val tRaw = v.toDouble()
        val margin = 0.9
        if (abs(sRaw) > margin || tRaw < 0.04 || tRaw > 0.96) {
            return Sample(0f, 0f, 0.5f)
        }
        val cell = cellIndex and 7
        val s = sRaw / margin
        val t = (tRaw - 0.04) / 0.92
        val n = (cell * 7 + 1).toDouble()
        val kind = cellKinds[cell]
        val bend = bendForCell(cell).toDouble()
        val i = s - bend * (4.0 * (t - 0.5) * (t - 0.5) - 0.5)
        val wobble = (n1(t * 5.0, n + 3.0) - 0.5) * 0.095
        val o = abs(i + wobble)

        // Kind 1: Organic rosette / pointillist floral dab (Cell 4) & cohesive chunky impasto mound (Cell 5)
        if (kind == 1) {
            val isRosette = cell == 4
            val ang = atan2(t - 0.5, i)
            val d = hypot(i / 0.68, (t - 0.5) / 0.45)
            val petalMod = if (isRosette) {
                0.14 * sin(ang * 6.0 + 0.7) + 0.07 * sin(ang * 11.0 - 1.1)
            } else {
                0.06 * sin(ang * 3.0 + 0.4)
            }
            val rad = 1.0 + petalMod + (n1(ang * 2.4 + 9.0, n) - 0.5) * 0.28
            val edgeMask = 1.0 - ss(rad - 0.15, rad, d)
            // Keep outer bristle fray connected to the paint body (never slicing detached islands!)
            val bristleCut = n1(i * 11.0 + sin(ang * 2.5) * 0.6, n + 11.0)
            val dryThreshold = ss(0.74, 1.02, d) * (if (isRosette) 0.52 else 0.42)
            val dry = if (bristleCut > dryThreshold) 1.0 else 0.22
            val a = edgeMask * dry
            // Organic palette-press oil swirl without concentric bullseye rings
            val dabSweep = n1(i * 9.5 + (t - 0.5) * 5.0 + n1(t * 3.5, n) * 1.4, n + 31.0) * 0.65 +
                n1(i * 19.0 - (t - 0.5) * 6.0, n + 35.0) * 0.35
            val lip = ss(0.54, 0.92, d) * (1.0 - ss(0.92, 1.02, d))
            val crown = 0.22 * (1.0 - ss(0.0, 0.62, d))
            val h = a * (0.36 + crown + 0.26 * dabSweep + 0.30 * lip + 0.12 * n2(i * 4.2, t * 6.0, n))
            return Sample(
                min(1.0, h).toFloat().coerceIn(0f, 1f),
                a.toFloat().coerceIn(0f, 1f),
                n2(i * 3.4, t * 1.6, n + 20.0).toFloat().coerceIn(0f, 1f),
            )
        }

        // Kind 3: Broad beveled palette knife (Cell 1) — clean knife bevel, diagonal scrape, thick rim bead
        if (kind == 3) {
            val slant = (i + 0.08) * 0.12
            val halfW = (0.64 - 0.09 * t) * (1.0 + (n1(t * 4.0, n + 2.0) - 0.5) * 0.06)
            val foot = 0.06 + slant * 0.45 + 0.025 * n1(i * 4.0, n + 1.0)
            val tip = 0.94 - slant * 0.65 - 0.07 * n1(i * 5.0 + 1.3, n + 4.0)
            val sideMask = 1.0 - ss(halfW - 0.055, halfW, abs(i + wobble * 0.45))
            val footMask = ss(foot, foot + 0.028, t)
            val tipMask = 1.0 - ss(tip - 0.028, tip + 0.015, t)
            // Subtle crisp knife-skip notches only right near lift-off tip
            val liftSkip = ss(tip - 0.14, tip, t)
            val scrape = n1(i * 14.0 + t * 5.5, n + 15.0)
            val dryCut = if (1.0 - ss(liftSkip * 0.45 - 0.08, liftSkip * 0.45, scrape) < 0.5) 1.0 else 0.0
            val alpha = sideMask * footMask * tipMask * dryCut
            val rightBead = ss(halfW - 0.22, halfW - 0.04, i + wobble * 0.45)
            val topBead = ss(tip - 0.14, tip - 0.03, t)
            val bladeLines = 0.5 + 0.5 * sin((i * 18.0 + t * 6.0) * PI)
            val height = alpha * (0.42 + 0.28 * rightBead + 0.22 * topBead +
                0.10 * bladeLines * n1(i * 9.0, n + 21.0) + 0.08 * n2(i * 3.0, t * 5.0, n + 9.0))
            return Sample(
                min(1.0, height).toFloat().coerceIn(0f, 1f),
                alpha.toFloat().coerceIn(0f, 1f),
                (0.35 + 0.65 * n2(i * 4.5 + t * 1.4, t * 1.2, n + 22.0)).toFloat().coerceIn(0f, 1f),
            )
        }

        // Kind 4: Expressive dry-brush drag with flying-white ("飞白") parallel bristle splits (Cell 2)
        if (kind == 4) {
            val halfW = 0.58 * (0.86 + 0.16 * sin(PI * min(1.0, t * 1.1))) * (1.0 + (n1(t * 6.5, n + 1.0) - 0.5) * 0.10)
            val foot = 0.05 + 0.05 * n1(i * 6.0, n + 2.0)
            val tip = 0.96 - 0.28 * n1(i * 5.5 + 1.7, n + 4.0) - 0.08 * n1(i * 23.0, n + 6.0)
            val sideMask = 1.0 - ss(halfW - 0.08, halfW, o)
            val footMask = ss(foot, foot + 0.035, t)
            val tipMask = 1.0 - ss(tip - 0.025, tip + 0.015, t)
            val dragZone = ss(0.56, tip, t)
            val sideDry = ss(halfW * 0.64, halfW, o) * ss(0.24, 0.72, t)
            val bristles = n1(i * 19.0, n + 8.0) * 0.55 + n1(i * 41.0, n + 9.0) * 0.45
            val cutProb = min(0.88, dragZone * 0.68 + sideDry * 0.55)
            val dryCut = if (bristles > cutProb * 0.72) 1.0 else 0.0
            val alpha = sideMask * footMask * tipMask * dryCut
            val ridge = n1(i * 16.0 + n1(t * 2.5, n + 12.0) * 1.1, n + 33.0) * 0.65 + n1(i * 37.0, n + 34.0) * 0.35
            val rim = ss(halfW - 0.24, halfW - 0.05, o)
            val height = alpha * (0.34 + 0.30 * ridge + 0.24 * rim + 0.18 * (1.0 - ss(foot, foot + 0.30, t)))
            return Sample(
                min(1.0, height).toFloat().coerceIn(0f, 1f),
                alpha.toFloat().coerceIn(0f, 1f),
                n2(i * 4.8, t * 1.2, n + 24.0).toFloat().coerceIn(0f, 1f),
            )
        }

        // Kind 5: Fine silk tapered liner brush (Cell 6) — slender, tapered tip & silky satin crest
        if (kind == 5) {
            val taper = sin(PI * min(1.0, t * 0.96 + 0.02))
            val halfW = 0.43 * (0.32 + 0.68 * taper) * (1.0 + (n1(t * 7.5, n + 1.0) - 0.5) * 0.07)
            val foot = 0.05 + 0.04 * n1(i * 6.0, n + 2.0)
            val tip = 0.95 - 0.14 * n1(i * 6.0 + 1.5, n + 4.0)
            val sideMask = 1.0 - ss(halfW - 0.06, halfW, o)
            val footMask = ss(foot, foot + 0.04, t)
            val tipMask = 1.0 - ss(tip - 0.03, tip + 0.015, t)
            val alpha = sideMask * footMask * tipMask
            val silkCenter = 1.0 - ss(0.0, halfW, o)
            val fineStrands = n1(i * 22.0 + n1(t * 3.0, n + 7.0) * 0.8, n + 31.0)
            val height = alpha * (0.36 + 0.34 * silkCenter + 0.22 * fineStrands + 0.10 * n2(i * 4.0, t * 5.0, n + 14.0))
            return Sample(
                min(1.0, height).toFloat().coerceIn(0f, 1f),
                alpha.toFloat().coerceIn(0f, 1f),
                n2(i * 5.0, t * 1.1, n + 26.0).toFloat().coerceIn(0f, 1f),
            )
        }

        // Kind 0 (Loaded hog-bristle flat, Cell 0) & Kind 2 (Curved sweeping filbert / feathered foliage, Cells 3 & 7)
        val featherEdge = if (cell == 7) (n1(t * 15.0 + 2.0, n + 19.0) - 0.5) * 0.14 else 0.0
        val halfW = (0.60 + featherEdge) * (0.80 + 0.20 * sin(PI * min(1.0, t * 1.15))) * (1.0 + (n1(t * 7.0, n + 1.0) - 0.5) * 0.10)
        val foot = 0.05 + 0.05 * n1(i * 5.0, n + 2.0)
        val tip = 0.95 - 0.28 * n1(i * 4.5 + 2.0, n + 4.0) - 0.06 * n1(i * 19.0, n + 6.0)
        val sideMask = 1.0 - ss(halfW - 0.07, halfW, o)
        val footMask = ss(foot, foot + 0.035, t)
        val tipMask = 1.0 - ss(tip - 0.02, tip + 0.015, t)
        val tail = ss(tip - 0.22, tip, t)
        val bristles = n1(i * 13.0, n + 8.0) * 0.65 + n1(i * 33.0, n + 9.0) * 0.35
        val dryCut = if (1.0 - ss(tail * 0.55 - 0.08, tail * 0.55, bristles) < 0.5) 1.0 else 0.0
        val alpha = sideMask * footMask * tipMask * dryCut
        val ridge = n1(i * 14.0 + n1(t * 2.5, n + 12.0) * 1.2, n + 33.0) * 0.65 + n1(i * 33.0, n + 34.0) * 0.35
        val load = 1.0 - 0.52 * ss(0.1, 0.9, t)
        val rim = ss(halfW - 0.28, halfW - 0.055, o)
        val height = alpha * (0.30 + 0.26 * ridge * (0.5 + 0.5 * n1(i * 11.0, n + 13.0)) +
            0.32 * rim + 0.24 * load * (1.0 - ss(foot, foot + 0.25, t)) + 0.10 * n2(i * 3.0, t * 7.0, n + 14.0))
        return Sample(
            min(1.0, height).toFloat().coerceIn(0f, 1f),
            alpha.toFloat().coerceIn(0f, 1f),
            n2(i * 3.6, t * 1.1, n + 20.0).toFloat().coerceIn(0f, 1f),
        )
    }
}
