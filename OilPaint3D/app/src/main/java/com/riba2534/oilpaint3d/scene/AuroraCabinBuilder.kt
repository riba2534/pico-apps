// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.scene

import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Builds the iconic cozy illuminated Arctic Log Cabin & Nordic Painter's Atelier at `terrain.cabin`:
 * - Exterior: stacked impasto timber walls, snow-laden pitched gable roof with icy-blue icicles,
 *   sculpted stone chimney, firewood stack, warm golden porch light spill, and frost-rimmed
 *   translucent windows looking directly into the firelit studio (and looking OUT onto the live
 *   flowing aurora & snow from inside!).
 * - Interior (walkable museum-grade Nordic atelier):
 *   - Exposed timber roof trusses, collar rafters, ridge beam & fully painted vertical plank gables
 *     (zero flat dark triangular polygons!).
 *   - Sculpted 3D fieldstone hearth with crossed birch logs, wrought-iron andirons, glowing ember
 *     bed (fed by live dynamic flickering flames, sparks & flickering firelight bounce), hand-hewn
 *     oak mantel with turned brass candelabra & crimson terracotta vase with golden autumn twigs.
 *   - Miniature framed Aurora oil painting above the mantel painted with ~140 fine impasto strokes
 *     depicting the starry sky, aurora ribbons, twin horns, pines, and a tiny lit cabin!
 *   - Wooden A-frame painter's easel with an unfinished Aurora canvas, oval artist's palette with
 *     7 raised impasto pigment daubs, brush jar & wooden paint stool.
 *   - Table with crimson runner, glowing candle, steaming glazed ceramic mug (live dynamic steam!),
 *     sourdough bread, apple bowl & open sketchbook.
 *   - Hanging wrought-iron 4-candle pendant chandelier, multi-layered woven hearth rug with fringe,
 *     curled sleeping ginger tabby cat (separate pivoted entity for gentle breathing animation!),
 *     colorful leather-bound bookshelves, patchwork quilt bed & crimson curtains.
 */
object AuroraCabinBuilder {
    private const val GLASS_DEPTH = .024f

    /** Two reflected bands inside the upper lights. Their entire soft halo
     * clears both crossbars even at full pressure and maximum tilt. */
    fun reflectAurora(core: StrokeMeshBuilder, halo: StrokeMeshBuilder, window: Vec3,
                      direction: Float, pressure: Float, time: Float) {
        if (pressure <= 0f) return
        val tilt = Vec3(.32f * direction * pressure, 1f, 0f).normalized()
        val across = Vec3(tilt.y, -tilt.x, 0f)
        for (j in 0 until 32) {
            val u = j / 31f
            val x = (j % 16 - 7.5f) * .024f + if (j < 16) -.286f else .286f
            val y = .208f + .04f * sin(u * 7f - time * direction * .8f)
            val p = window + Vec3(x, y, -GLASS_DEPTH + .007f + j * .00016f)
            val color = Rgb(.045f, .82f, .51f).mix(Rgb(.47f, .38f, .91f), u) * (.27f + .73f * pressure)
            val length = (.079f + .114f * pressure) *
                (.77f + .17f * sin(19f * u + time) + .06f * cos(j * 3.5f))
            core.addDab(p, tilt, across, -Vec3.FORWARD, .029f, length, j % 4,
                color * .13f, color, alreadyLinear = true)
            halo.addDab(p + Vec3(0f, 0f, .002f), tilt, across, -Vec3.FORWARD,
                .056f, length * 1.28f, j % 4, color * .43f, color * .12f, alreadyLinear = true)
        }
    }


    data class CabinMeshes(
        val solid: StrokeMeshBuilder,
        val strokes: StrokeMeshBuilder,
        /** Translucent frosted window glaze (`impastoFading`) letting live outdoor aurora shine right through! */
        val translucentFrost: StrokeMeshBuilder,
        val additiveGlow: StrokeMeshBuilder,
        /** Curled sleeping ginger cat meshes authored relative to [catPivot] for gentle breathing animation. */
        val catSolid: StrokeMeshBuilder,
        val catStrokes: StrokeMeshBuilder,
        val catPivot: Vec3,
        val fireCenter: Vec3,
        val chimneyTop: Vec3,
        val mugSteamOrigin: Vec3,
        val candlePositions: List<Vec3>,
    )

    private data class Pal(val l: Rgb, val m: Rgb, val s: Rgb, val own: Rgb, val glow: Int = 0)

    private val EXT = mapOf(
        "log" to Pal(Rgb(0.22f, 0.20f, 0.21f), Rgb(0.095f, 0.082f, 0.095f), Rgb(0.030f, 0.028f, 0.048f), Rgb(0.58f, 0.38f, 0.22f)),
        "snow" to Pal(Rgb(0.42f, 0.60f, 0.74f), Rgb(0.18f, 0.32f, 0.48f), Rgb(0.06f, 0.12f, 0.26f), Rgb(0.95f, 0.95f, 0.95f)),
        "stone" to Pal(Rgb(0.24f, 0.28f, 0.32f), Rgb(0.10f, 0.12f, 0.15f), Rgb(0.032f, 0.042f, 0.062f), Rgb(0.50f, 0.45f, 0.40f)),
        "frame" to Pal(Rgb(0.15f, 0.13f, 0.14f), Rgb(0.065f, 0.06f, 0.07f), Rgb(0.022f, 0.02f, 0.035f), Rgb(0.42f, 0.28f, 0.16f)),
        "door" to Pal(Rgb(0.22f, 0.18f, 0.18f), Rgb(0.095f, 0.078f, 0.082f), Rgb(0.032f, 0.028f, 0.042f), Rgb(0.64f, 0.38f, 0.20f)),
        "ice" to Pal(Rgb(0.58f, 0.84f, 0.94f), Rgb(0.30f, 0.54f, 0.70f), Rgb(0.13f, 0.25f, 0.42f), Rgb(1.0f, 0.92f, 0.78f)),
        "pane" to Pal(Rgb(1.00f, 0.74f, 0.30f), Rgb(1.00f, 0.74f, 0.30f), Rgb(1.00f, 0.74f, 0.30f), Rgb(1.0f, 0.74f, 0.3f), glow = 1),
    )

    private val INT = mapOf(
        "wall" to Pal(Rgb(0.84f, 0.50f, 0.22f), Rgb(0.46f, 0.24f, 0.13f), Rgb(0.16f, 0.080f, 0.072f), Rgb(0.82f, 0.50f, 0.22f)),
        "beam" to Pal(Rgb(0.54f, 0.31f, 0.14f), Rgb(0.26f, 0.14f, 0.082f), Rgb(0.088f, 0.050f, 0.048f), Rgb(0.52f, 0.30f, 0.14f)),
        "floor" to Pal(Rgb(0.74f, 0.45f, 0.21f), Rgb(0.38f, 0.21f, 0.12f), Rgb(0.12f, 0.065f, 0.065f), Rgb(0.72f, 0.43f, 0.2f)),
        "stone" to Pal(Rgb(0.78f, 0.66f, 0.54f), Rgb(0.42f, 0.34f, 0.30f), Rgb(0.14f, 0.12f, 0.14f), Rgb(0.76f, 0.64f, 0.52f)),
        "stoneWarm" to Pal(Rgb(0.86f, 0.64f, 0.42f), Rgb(0.50f, 0.34f, 0.24f), Rgb(0.18f, 0.11f, 0.11f), Rgb(0.84f, 0.62f, 0.40f)),
        "soot" to Pal(Rgb(0.18f, 0.09f, 0.06f), Rgb(0.07f, 0.040f, 0.036f), Rgb(0.025f, 0.018f, 0.026f), Rgb(0.18f, 0.09f, 0.06f)),
        "iron" to Pal(Rgb(0.24f, 0.22f, 0.24f), Rgb(0.11f, 0.10f, 0.12f), Rgb(0.04f, 0.038f, 0.05f), Rgb(0.24f, 0.22f, 0.24f)),
        "brass" to Pal(Rgb(0.98f, 0.78f, 0.32f), Rgb(0.68f, 0.48f, 0.16f), Rgb(0.26f, 0.16f, 0.08f), Rgb(0.98f, 0.78f, 0.32f)),
        "wood" to Pal(Rgb(0.66f, 0.38f, 0.18f), Rgb(0.34f, 0.18f, 0.10f), Rgb(0.10f, 0.058f, 0.054f), Rgb(0.64f, 0.36f, 0.17f)),
        "crimson" to Pal(Rgb(0.90f, 0.21f, 0.14f), Rgb(0.54f, 0.09f, 0.10f), Rgb(0.20f, 0.04f, 0.075f), Rgb(0.88f, 0.19f, 0.13f)),
        "ochre" to Pal(Rgb(0.98f, 0.74f, 0.28f), Rgb(0.64f, 0.44f, 0.16f), Rgb(0.23f, 0.15f, 0.09f), Rgb(0.96f, 0.72f, 0.26f)),
        "teal" to Pal(Rgb(0.24f, 0.62f, 0.58f), Rgb(0.12f, 0.34f, 0.37f), Rgb(0.05f, 0.13f, 0.18f), Rgb(0.22f, 0.58f, 0.56f)),
        "blue" to Pal(Rgb(0.30f, 0.44f, 0.80f), Rgb(0.15f, 0.23f, 0.49f), Rgb(0.055f, 0.08f, 0.22f), Rgb(0.28f, 0.42f, 0.78f)),
        "violet" to Pal(Rgb(0.60f, 0.34f, 0.76f), Rgb(0.30f, 0.16f, 0.44f), Rgb(0.10f, 0.06f, 0.18f), Rgb(0.58f, 0.32f, 0.74f)),
        "green" to Pal(Rgb(0.34f, 0.66f, 0.34f), Rgb(0.15f, 0.36f, 0.19f), Rgb(0.055f, 0.14f, 0.10f), Rgb(0.32f, 0.62f, 0.32f)),
        "cream" to Pal(Rgb(0.98f, 0.92f, 0.78f), Rgb(0.70f, 0.60f, 0.48f), Rgb(0.27f, 0.22f, 0.24f), Rgb(0.98f, 0.90f, 0.74f)),
        "linen" to Pal(Rgb(0.95f, 0.88f, 0.74f), Rgb(0.68f, 0.59f, 0.46f), Rgb(0.28f, 0.23f, 0.22f), Rgb(0.94f, 0.86f, 0.72f)),
        "fur" to Pal(Rgb(0.96f, 0.58f, 0.22f), Rgb(0.58f, 0.31f, 0.14f), Rgb(0.20f, 0.10f, 0.075f), Rgb(0.94f, 0.56f, 0.22f)),
        "furDark" to Pal(Rgb(0.72f, 0.34f, 0.12f), Rgb(0.38f, 0.17f, 0.08f), Rgb(0.14f, 0.065f, 0.055f), Rgb(0.70f, 0.32f, 0.12f)),
        "ember" to Pal(Rgb(1.00f, 0.46f, 0.08f), Rgb(1.00f, 0.46f, 0.08f), Rgb(1.00f, 0.46f, 0.08f), Rgb(1f, 0.46f, 0.08f), glow = 1),
        "flame" to Pal(Rgb(1.00f, 0.90f, 0.54f), Rgb(1.00f, 0.90f, 0.54f), Rgb(1.00f, 0.90f, 0.54f), Rgb(1f, 0.90f, 0.54f), glow = 1),
    )

    fun build(terrain: AuroraTerrain): CabinMeshes {
        val origin = terrain.cabin
        val firePos = origin + Vec3(-2.45f, 0.56f, 0f)
        val candlePos = origin + Vec3(0.60f, 1.03f, 0.50f)
        val chandelierPos = origin + Vec3(0.0f, 2.70f, -0.10f)
        val northPane = origin + Vec3(-0.30f, 1.45f, -2.40f)
        val moon = Atmosphere.AURORA.sunDir
        val noise = NoiseTable.shared
        val rng = LcgRng(811L)

        val solid = StrokeMeshBuilder(4600)
        val strokes = StrokeMeshBuilder(13500)
        val frost = StrokeMeshBuilder(256)
        val glow = StrokeMeshBuilder(160)
        val catSolid = StrokeMeshBuilder(320)
        val catStrokes = StrokeMeshBuilder(320)

        fun extColor(key: String, world: Vec3, nrm: Vec3, tone: Float, r: Float): Rgb {
            val p = EXT.getValue(key)
            if (p.glow > 0) return OilColor.varnish(p.l * tone)
            val x = terrain.woodSunAt(world.x, world.y, world.z) * clamp01(nrm.dot(moon) * 1.4f + 0.06f)
            var c = if (key == "snow") {
                val aur = clamp(1.1f * smoothstep(0.2f, 0.75f, noise.r(world.x / 900f, world.z / 900f)) * max(nrm.y, 0f), 0f, 0.85f)
                OilColor.snowPaint(x, r, 0.7f * aur, 0.15f + 0.6f * noise.r(world.x / 2.7f + world.y * 0.3f, world.z / 2.7f)) * lerp(1f, tone, 0.75f)
            } else {
                OilColor.paint3(p.l, p.m, p.s, x, r) * tone
            }
            c = OilColor.lampOn(c, p.own, world, nrm, Vec3.ZERO, 0f, terrain.warmOpenings)
            return OilColor.varnish(c)
        }

        fun intColor(key: String, world: Vec3, nrm: Vec3, tone: Float, r: Float): Rgb {
            val p = INT.getValue(key)
            if (p.glow > 0) return OilColor.varnish(p.l * tone)
            val toF = firePos - world
            val df2 = toF.lengthSq()
            var lum = 1.18f * clamp01(nrm.dot(toF) / sqrt(df2 + 1e-4f) * 0.74f + 0.42f) / (0.45f + df2 * 0.16f)
            val toC = candlePos - world
            val dc2 = toC.lengthSq()
            lum += 0.56f * clamp01(nrm.dot(toC) / sqrt(dc2 + 1e-4f) * 0.68f + 0.42f) / (0.20f + dc2 * 1.15f)
            // Warm overhead pendant chandelier fills the timber trusses, gable planks & painter's easel!
            val toL = chandelierPos - world
            val dl2 = toL.lengthSq()
            lum += 0.78f * clamp01(nrm.dot(toL) / sqrt(dl2 + 1e-4f) * 0.58f + 0.48f) / (0.55f + dl2 * 0.24f)
            val x = clamp01(0.14f + lum)
            var c = OilColor.paint3(p.l, p.m, p.s, x, r) * tone
            val toN = northPane - world
            val night = clamp01(nrm.dot(toN.normalized()) * 0.5f + 0.5f) / (1f + toN.lengthSq() * 0.45f)
            c += Rgb(0.014f, 0.11f, 0.085f) * (night * (1f - x * 0.75f))
            return OilColor.varnish(c)
        }

        fun addPaintedQuad(
            p0: Vec3, uVec: Vec3, vVec: Vec3, key: String, isExt: Boolean,
            rows: Float = 0f, strokeW: Float = 0.14f, strokeL: Float = 0.55f,
            holes: List<FloatArray> = emptyList(), tone: Float = 1f,
            emitSolid: Boolean = true,
        ) {
            val nrm = (uVec cross vVec).normalized()
            val uLen = uVec.length()
            val vLen = vVec.length()
            val uDir = uVec.normalized()
            fun pt(u: Float, v: Float) = origin + p0 + uVec * u + vVec * v
            fun inHole(u: Float, v: Float) = holes.any { u > it[0] && u < it[1] && v > it[2] && v < it[3] }
            fun evalC(w: Vec3, t: Float, r: Float) = if (isExt) extColor(key, w, nrm, t, r) else intColor(key, w, nrm, t, r)

            if (emitSolid) {
                val rects = ArrayList<FloatArray>()
                var g = 0f
                for (h in holes.sortedBy { it[0] }) {
                    if (h[0] > g) rects.add(floatArrayOf(g, h[0], 0f, 1f))
                    if (h[2] > 0f) rects.add(floatArrayOf(h[0], h[1], 0f, h[2]))
                    if (h[3] < 1f) rects.add(floatArrayOf(h[0], h[1], h[3], 1f))
                    g = h[1]
                }
                if (g < 1f) rects.add(floatArrayOf(g, 1f, 0f, 1f))

                for (rc in rects) {
                    val a = pt(rc[0], rc[2]); val b = pt(rc[1], rc[2])
                    val c = pt(rc[1], rc[3]); val d = pt(rc[0], rc[3])
                    val mid = (a + b + c + d) * 0.25f
                    val col = evalC(mid, tone * 0.85f, 0.5f)
                    val i0 = solid.addVertex(a.x, a.y, a.z, nrm.x, nrm.y, nrm.z, 0f, 0f, col)
                    val i1 = solid.addVertex(b.x, b.y, b.z, nrm.x, nrm.y, nrm.z, 1f, 0f, col)
                    val i2 = solid.addVertex(c.x, c.y, c.z, nrm.x, nrm.y, nrm.z, 1f, 1f, col)
                    val i3 = solid.addVertex(d.x, d.y, d.z, nrm.x, nrm.y, nrm.z, 0f, 1f, col)
                    solid.addQuadIndices(i0, i1, i2, i3)
                }
            }

            // A seam can start on timber and end over a pane. Intersect the whole
            // bristle rectangle with the opening, including the width across rows.
            fun plank(u: Float, v: Float, lift: Float, width: Float, length: Float, cell: Int,
                      a: Rgb, b: Rgb, flip: Boolean = false) {
                if (holes.isEmpty()) {
                    strokes.addSurfaceDab(pt(u, v), nrm, uDir, lift, width, length, cell, a, b, flip)
                    return
                }
                var x0 = u * uLen - length * .5f
                var x1 = x0 + length
                for (hole in holes) {
                    val half = width * .5f / vLen
                    if (v + half < hole[2] || v - half > hole[3]) continue
                    if (u <= hole[0]) x1 = min(x1, hole[0] * uLen - .003f)
                    else if (u >= hole[1]) x0 = max(x0, hole[1] * uLen + .003f)
                    else return
                }
                if (x1 - x0 > .01f) strokes.addSurfaceDab(pt((x0 + x1) * .5f / uLen, v),
                    nrm, uDir, lift, width, x1 - x0, cell, a, b, flip)
            }

            if (rows > 0f) {
                val nRows = max(1, (vLen / rows).toInt())
                val rowH = vLen / nRows
                for (r in 0 until nRows) {
                    val rowTone = tone * (0.82f + 0.36f * rng.nextFloat())
                    var dist = -rng.nextFloat() * strokeL * 0.4f
                    while (dist < uLen) {
                        val l = strokeL * (0.72f + 0.60f * rng.nextFloat())
                        val u = (dist + l * 0.5f) / uLen
                        val v = (r + 0.5f + (rng.nextFloat() - 0.5f) * 0.14f) / nRows
                        if (u in 0.02f..0.98f && !inHole(u, v) && !inHole(u - l * 0.4f / uLen, v) && !inHole(u + l * 0.4f / uLen, v)) {
                            val wp = pt(u, v)
                            val c1 = OilColor.jitter(evalC(wp, rowTone, rng.nextFloat()), rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.26f)
                            plank(u, v, 0.014f + 0.006f * rng.nextFloat(), rowH * 1.24f, l, rng.nextInt(3), c1, (c1 * 1.22f).clamp01Rgb(), rng.nextFloat() > 0.5f)
                        }
                        dist += l * 0.78f
                    }
                    if (r > 0) {
                        var seamD = 0f
                        while (seamD < uLen) {
                            val l = strokeL * (0.6f + 0.5f * rng.nextFloat())
                            val u = (seamD + l * 0.5f) / uLen
                            val v = r.toFloat() / nRows
                            if (u in 0.02f..0.98f && !inHole(u, v)) {
                                val wp = pt(u, v)
                                val sc = evalC(wp, tone * (if (isExt) .34f else .73f), rng.nextFloat())
                                plank(u, v, 0.020f, rowH * (if (isExt) .20f else .083f), l, 6, sc, sc * 1.1f)
                            }
                            seamD += l * 0.90f
                        }
                    }
                }
            } else {
                val area = uLen * vLen
                val count = ((area / (strokeW * strokeL)) * 2.3f).toInt().coerceIn(8, 360)
                repeat(count) {
                    val u = rng.nextFloat(); val v = rng.nextFloat()
                    if (!inHole(u, v)) {
                        val wp = pt(u, v)
                        val c1 = OilColor.jitter(evalC(wp, tone * (0.88f + 0.24f * rng.nextFloat()), rng.nextFloat()), rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.24f)
                        strokes.addSurfaceDab(wp, nrm, uDir, 0.012f + 0.008f * rng.nextFloat(), strokeW * (0.85f + 0.35f * rng.nextFloat()), strokeL * (0.8f + 0.45f * rng.nextFloat()), rng.nextInt(6), c1, (c1 * 1.2f).clamp01Rgb(), rng.nextFloat() > 0.5f)
                    }
                }
            }
        }

        fun addPaintedBox(
            lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float,
            key: String, isExt: Boolean, tone: Float = 1f, dabsCount: Int = 24, rotY: Float = 0f,
            northBar: Boolean = false,
        ) {
            val center = origin + Vec3(lx, ly, lz)
            val q = if (rotY != 0f) Quat.fromYaw(rotY) else Quat.IDENTITY
            solid.addBox(center, sx, sy, sz, rotY) { wp, wn ->
                if (northBar && wn.z > .99f) intColor("beam", wp, wn, .67f, .45f)
                else (if (isExt) extColor(key, wp, wn, tone, 0.5f) else intColor(key, wp, wn, tone, 0.5f)) * 0.86f
            }
            val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
            repeat(dabsCount) { i ->
                val face = i % 6
                val rx = (rng.nextFloat() - 0.5f) * 2f
                val ry = (rng.nextFloat() - 0.5f) * 2f
                val lp: Vec3; val ln: Vec3; val ld: Vec3; val w: Float; val l: Float
                when (face) {
                    0 -> { lp = Vec3(rx * hx, ry * hy, hz); ln = Vec3(0f, 0f, 1f); ld = Vec3(1f, 0f, 0f); w = minOf(sy, 0.22f); l = minOf(sx, 0.55f) }
                    1 -> { lp = Vec3(rx * hx, ry * hy, -hz); ln = Vec3(0f, 0f, -1f); ld = Vec3(1f, 0f, 0f); w = minOf(sy, 0.22f); l = minOf(sx, 0.55f) }
                    2 -> { lp = Vec3(hx, ry * hy, rx * hz); ln = Vec3(1f, 0f, 0f); ld = Vec3(0f, 0f, 1f); w = minOf(sy, 0.22f); l = minOf(sz, 0.55f) }
                    3 -> { lp = Vec3(-hx, ry * hy, rx * hz); ln = Vec3(-1f, 0f, 0f); ld = Vec3(0f, 0f, 1f); w = minOf(sy, 0.22f); l = minOf(sz, 0.55f) }
                    4 -> { lp = Vec3(rx * hx, hy, ry * hz); ln = Vec3(0f, 1f, 0f); ld = Vec3(1f, 0f, 0f); w = minOf(sz, 0.22f); l = minOf(sx, 0.55f) }
                    else -> { lp = Vec3(rx * hx, -hy, ry * hz); ln = Vec3(0f, -1f, 0f); ld = Vec3(1f, 0f, 0f); w = minOf(sz, 0.22f); l = minOf(sx, 0.55f) }
                }
                // Keep the complete bristle footprint on its own face. In
                // particular no gold or masonry dabs may cross a picture frame.
                val fitted = lp - ld * (rx * l * .43f) -
                    (if (face < 4) Vec3.UP else -Vec3.FORWARD) * (ry * w * .37f)
                val wp = center + q.rotate(fitted)
                val wn = q.rotate(ln).normalized()
                val wd = q.rotate(ld).normalized()
                val c0 = if (isExt) extColor(key, wp, wn, tone, rng.nextFloat()) else intColor(key, wp, wn, tone, rng.nextFloat())
                val c1 = OilColor.jitter(c0, rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.26f)
                val cell = rng.nextInt(5)
                if (northBar && face == 0) {
                    // Follow the grain rather than crossing the narrow face with
                    // a dark transverse dab. The crosspiece covers the centre.
                    val grain = if (sy > sx) Vec3.UP else Vec3.RIGHT
                    val width = if (sy > sx) Vec3.RIGHT else Vec3.UP
                    for (j in -1..1) {
                        val p = center + wn * hz + grain * (.12f * j) + width * (.014f * j)
                        val tint = intColor("beam", p, wn, .82f, .45f)
                        strokes.addSurfaceDab(p, wn, grain, .0015f, .008f, .47f,
                            6, tint * .72f, tint * 1.17f)
                    }
                } else {
                    strokes.addSurfaceDab(wp, wn, wd, .003f, w * .72f, l * .85f, cell, c1, (c1 * 1.2f).clamp01Rgb())
                }
            }
        }

        fun addPaintedBeam(aLocal: Vec3, bLocal: Vec3, radius: Float, key: String, isExt: Boolean = false, tone: Float = 0.86f, dabs: Int = 14) {
            val a = origin + aLocal
            val b = origin + bLocal
            val dir = (b - a).normalized()
            val len = (b - a).length()
            solid.addTube(listOf(a, b), listOf(radius, radius), 6) { wp, wn, _, _ ->
                (if (isExt) extColor(key, wp, wn, tone, 0.5f) else intColor(key, wp, wn, tone, 0.5f)) * 0.90f
            }
            val sideA = (dir cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val sideB = (dir cross sideA).normalized()
            repeat(dabs) { i ->
                val t = (i + 0.5f) / dabs
                val ang = rng.nextFloat() * TAU
                val wn = (sideA * cos(ang) + sideB * sin(ang)).normalized()
                val wp = a.lerpTo(b, t) + wn * radius
                val c0 = if (isExt) extColor(key, wp, wn, tone, rng.nextFloat()) else intColor(key, wp, wn, tone, rng.nextFloat())
                val c1 = OilColor.jitter(c0, rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.24f)
                strokes.addSurfaceDab(wp, wn, dir, 0.010f, radius * 1.45f, min(0.65f, len * 0.35f), i % 3, c1, (c1 * 1.22f).clamp01Rgb())
            }
        }

        /** Builds a frost-rimmed translucent window pane so exterior glows warm amber while interior sees live outdoor Aurora! */
        fun addFrostedWindowGlaze(centerLocal: Vec3, uAxis: Vec3, vAxis: Vec3, outNrm: Vec3, width: Float, height: Float) {
            // Set the glass inside the rebate, well behind the room-facing
            // mullions. Clear glass adds no geometry or blend over the view.
            val glass = origin + centerLocal + outNrm * GLASS_DEPTH
            val ice = Rgb(.53f, .75f, .88f)
            val light = Rgb(.94f, .90f, .71f)
            for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) {
                val corner = glass + uAxis * (sx * width * .389f) + vAxis * (sy * height * .373f)
                frost.addDab(corner, vAxis, uAxis, outNrm, width * .146f, height * .158f,
                    4, ice * .65f, ice, alpha = .27f)
                repeat(4) { k ->
                    val fx = sx * width * (.412f - .037f * k * rng.nextFloat())
                    val fy = sy * height * (.405f - .068f * rng.nextFloat())
                    val fp = glass + uAxis * fx + vAxis * fy
                    val dir = (uAxis * (-sx * (.5f + rng.nextFloat())) +
                        vAxis * (-sy * (.4f + rng.nextFloat()))).normalized()
                    val tint = ice.mix(light, .16f + .19f * k)
                    strokes.addSurfaceDab(fp, -outNrm, dir, .003f + k * .0008f,
                        .012f + .002f * k, .048f + .035f * rng.nextFloat(), 6, tint * .74f, tint)
                }
            }
        }

        // =================== EXTERIOR SHELL (aurora_cabin.png!) ===================
        // South front wall (+Z=2.6): left frosted window + right open doorway
        addPaintedQuad(Vec3(-3.2f, 0f, 2.6f), Vec3(6.4f, 0f, 0f), Vec3(0f, 2.4f, 0f), "log", true, rows = 0.27f, strokeL = 1.1f,
            holes = listOf(floatArrayOf(0.234f, 0.406f, 0.417f, 0.792f), floatArrayOf(0.695f, 0.852f, 0f, 0.833f)))
        // North wall (-Z=-2.6): window
        addPaintedQuad(Vec3(3.2f, 0f, -2.6f), Vec3(-6.4f, 0f, 0f), Vec3(0f, 2.4f, 0f), "log", true, rows = 0.27f, strokeL = 1.1f,
            holes = listOf(floatArrayOf(2.88f / 6.4f, 4.02f / 6.4f, .417f, .792f)))
        // West wall (-X=-3.2) & East wall (+X=3.2 with window)
        addPaintedQuad(Vec3(-3.2f, 0f, -2.6f), Vec3(0f, 0f, 5.2f), Vec3(0f, 2.4f, 0f), "log", true, rows = 0.27f, strokeL = 1.1f)
        addPaintedQuad(Vec3(3.2f, 0f, 2.6f), Vec3(0f, 0f, -5.2f), Vec3(0f, 2.4f, 0f), "log", true, rows = 0.27f, strokeL = 1.1f,
            holes = listOf(floatArrayOf(0.25f, 0.481f, 0.417f, 0.792f)))

        // Frost-rimmed translucent windows (South, North, East) — live aurora visible through every pane!
        addFrostedWindowGlaze(Vec3(-1.15f, 1.45f, 2.54f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, 1f), 1.08f, 0.88f)
        addFrostedWindowGlaze(Vec3(-0.25f, 1.45f, -2.54f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, -1f), 1.16f, 0.88f)
        addFrostedWindowGlaze(Vec3(3.12f, 1.45f, 0.70f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f), 1.18f, 0.88f)

        // Window mullion crosses, sills & snow ledges (South, North, AND East!)
        for ((wx, wz, signZ) in listOf(Triple(-1.15f, 2.58f, 1f), Triple(-0.25f, -2.58f, -1f))) {
            addPaintedBox(wx, 1.45f, wz, 0.055f, 0.90f, 0.08f, "frame", true, dabsCount = 6, northBar = signZ < 0f)
            addPaintedBox(wx, 1.45f, wz, 1.14f, 0.055f, 0.102f, "frame", true, dabsCount = 6, northBar = signZ < 0f)
            addPaintedBox(wx, 0.97f, wz, 1.26f, 0.085f, 0.18f, "frame", true, dabsCount = 8)
            addPaintedBox(wx, 1.93f, wz, 1.26f, 0.085f, 0.16f, "frame", true, dabsCount = 8)
            addPaintedBox(wx - 0.59f, 1.45f, wz, 0.08f, 0.96f, 0.14f, "frame", true, dabsCount = 6)
            addPaintedBox(wx + 0.59f, 1.45f, wz, 0.08f, 0.96f, 0.14f, "frame", true, dabsCount = 6)
            addPaintedBox(wx, 2.02f, wz + signZ * 0.06f, 1.32f, 0.10f, 0.22f, "snow", true, dabsCount = 12)
        }
        // The warm inner reveal closes the gap between the two north wall skins.
        for (sign in floatArrayOf(-1f, 1f)) {
            fun reveal(x: Float, y: Float, sx: Float, sy: Float, depth: Float) {
                solid.addBox(origin + Vec3(x, y, -2.451f), sx, sy, depth) { p, n ->
                    intColor("beam", p, n, .90f + n.z * .22f, .46f)
                }
            }
            reveal(-.25f + sign * .582f, 1.45f, .080f, .941f, .171f)
            reveal(-.25f, 1.45f + sign * .455f, 1.244f, .075f, .176f)
        }
        // East window mullions & frame
        addPaintedBox(3.14f, 1.45f, 0.70f, 0.08f, 0.90f, 0.055f, "frame", true, dabsCount = 6)
        addPaintedBox(3.14f, 1.45f, 0.70f, 0.102f, 0.055f, 1.22f, "frame", true, dabsCount = 6)
        addPaintedBox(3.14f, 0.97f, 0.70f, 0.18f, 0.085f, 1.30f, "frame", true, dabsCount = 8)
        addPaintedBox(3.14f, 1.93f, 0.70f, 0.16f, 0.085f, 1.30f, "frame", true, dabsCount = 8)

        // Open wooden front door & threshold stone + firewood pile
        addPaintedBox(1.20f, 1.0f, 2.62f, 0.10f, 2.0f, 0.16f, "frame", true, dabsCount = 8)
        addPaintedBox(2.30f, 1.0f, 2.62f, 0.10f, 2.0f, 0.16f, "frame", true, dabsCount = 8)
        addPaintedBox(1.75f, 2.05f, 2.62f, 1.20f, 0.10f, 0.16f, "frame", true, dabsCount = 8)
        addPaintedBox(2.42f, 1.0f, 3.12f, 0.07f, 1.96f, 1.0f, "door", true, dabsCount = 24)
        addPaintedBox(1.75f, 0.04f, 3.0f, 1.50f, 0.08f, 0.72f, "stone", true, dabsCount = 14)
        addPaintedBox(-2.6f, 0.45f, 2.85f, 1.10f, 0.90f, 0.45f, "door", true, dabsCount = 24)
        addPaintedBox(-2.6f, 0.95f, 2.87f, 1.20f, 0.14f, 0.55f, "snow", true, dabsCount = 12)

        // Stone chimney on West side (-3.65, 2.45, 0) + snow cap
        addPaintedBox(-3.65f, 2.45f, 0f, 0.92f, 4.9f, 1.02f, "stone", true, dabsCount = 72)
        addPaintedBox(-3.65f, 4.99f, 0f, 1.04f, 0.20f, 1.14f, "snow", true, dabsCount = 18)

        // Thick snow-draped pitched roof + hanging glistening icy-blue icicles!
        for (side in floatArrayOf(1f, -1f)) {
            val eaveY = 2.25f
            val ridgeY = 4.35f
            val p0 = Vec3(-3.60f, eaveY, side * 3.05f)
            val uVec = Vec3(7.20f, 0f, 0f)
            val vVec = Vec3(0f, ridgeY - eaveY, -side * 3.05f)
            val (q0, qU, qV) = if (side > 0f) Triple(p0, uVec, vVec) else Triple(p0 + uVec, -uVec, vVec)
            addPaintedQuad(q0, qU, qV, "snow", true, strokeW = 0.26f, strokeL = 0.58f, tone = 1.0f)

            repeat(26) {
                val ix = -3.35f + 6.7f * rng.nextFloat()
                val len = 0.16f + 0.44f * rng.nextFloat() * rng.nextFloat()
                val wp = origin + Vec3(ix, eaveY - len * 0.5f, side * 3.08f)
                val c = extColor("ice", wp, Vec3(0f, 0f, side), 1f, rng.nextFloat())
                strokes.addSurfaceDab(wp, Vec3(0f, 0f, side), Vec3(0f, -1f, 0f), 0.015f, 0.052f, len, 6, c, (c * 1.25f).clamp01Rgb())
            }
        }
        // Exterior gable wall ends with horizontal impasto log rows
        for (sx in floatArrayOf(-3.2f, 3.2f)) {
            val a = origin + Vec3(sx, 2.4f, -2.6f)
            val b = origin + Vec3(sx, 2.4f, 2.6f)
            val top = origin + Vec3(sx, 4.15f, 0f)
            val wn = Vec3(if (sx > 0f) 1f else -1f, 0f, 0f)
            val col = extColor("log", top, wn, 0.85f, 0.5f)
            val i0 = solid.addVertex(a.x, a.y, a.z, wn.x, wn.y, wn.z, 0f, 0f, col)
            val i1 = solid.addVertex(b.x, b.y, b.z, wn.x, wn.y, wn.z, 1f, 0f, col)
            val i2 = solid.addVertex(top.x, top.y, top.z, wn.x, wn.y, wn.z, 0.5f, 1f, col)
            if (sx > 0f) solid.addTri(i0, i2, i1) else solid.addTri(i0, i1, i2)
            // Impasto log rows across exterior gable
            for (row in 0 until 7) {
                val frac = (row + 0.5f) / 7f
                val y = lerp(2.46f, 4.02f, frac)
                val halfZ = 2.55f * (1f - frac * 0.92f)
                var z = -halfZ
                while (z < halfZ) {
                    val segL = min(halfZ - z + 0.2f, 0.72f + 0.35f * rng.nextFloat())
                    val wp = origin + Vec3(sx, y, z + segL * 0.45f)
                    val c = OilColor.jitter(extColor("log", wp, wn, 0.82f + 0.30f * rng.nextFloat(), rng.nextFloat()), rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.22f)
                    strokes.addSurfaceDab(wp, wn, Vec3(0f, 0f, 1f), 0.018f, 0.28f, segL, row % 3, c, (c * 1.18f).clamp01Rgb())
                    z += segL * 0.78f
                }
            }
        }

        // =================== WALKABLE NORDIC PAINTER'S ATELIER INTERIOR ===================
        // Warm timber floor & inner log walls with dense overlapping impasto planks
        addPaintedQuad(Vec3(-3.0f, 0.03f, 2.4f), Vec3(6.0f, 0f, 0f), Vec3(0f, 0f, -4.8f), "floor", false, rows = 0.22f, strokeL = 1.05f)
        addPaintedQuad(Vec3(-3.0f, 0f, -2.4f), Vec3(6.0f, 0f, 0f), Vec3(0f, 2.4f, 0f), "wall", false, rows = 0.25f, strokeL = 0.95f,
            holes = listOf(floatArrayOf(2.18f / 6f, 3.32f / 6f, .417f, .792f)))
        addPaintedQuad(Vec3(3.0f, 0f, 2.4f), Vec3(-6.0f, 0f, 0f), Vec3(0f, 2.4f, 0f), "wall", false, rows = 0.25f, strokeL = 0.95f,
            holes = listOf(floatArrayOf(0.125f, 0.292f, 0f, 0.833f), floatArrayOf(0.60f, 0.783f, 0.417f, 0.792f)))
        addPaintedQuad(Vec3(-3.0f, 0f, 2.4f), Vec3(0f, 0f, -4.8f), Vec3(0f, 2.4f, 0f), "wall", false, rows = 0.25f, strokeL = 0.95f)
        addPaintedQuad(Vec3(3.0f, 0f, -2.4f), Vec3(0f, 0f, 4.8f), Vec3(0f, 2.4f, 0f), "wall", false, rows = 0.25f, strokeL = 0.95f,
            holes = listOf(floatArrayOf(0.521f, 0.771f, 0.417f, 0.792f)))

        // Firelit pitched interior timber ceiling (dense planks!) + exposed Nordic roof trusses & rafters!
        for (side in floatArrayOf(1f, -1f)) {
            val eaveY = 2.34f
            val ridgeY = 4.18f
            val p0 = Vec3(-3.05f, eaveY, side * 2.48f)
            val uVec = Vec3(6.10f, 0f, 0f)
            val vVec = Vec3(0f, ridgeY - eaveY, -side * 2.48f)
            val (q0, qU, qV) = if (side > 0f) Triple(p0 + uVec, -uVec, vVec) else Triple(p0, uVec, vVec)
            addPaintedQuad(q0, qU, qV, "wall", false, rows = 0.22f, strokeL = 0.96f, tone = 0.88f)
        }
        // Central heavy ridge beam + 4 sculpted A-frame timber trusses (rafters + horizontal tie beams + king posts!)
        addPaintedBox(0f, 4.06f, 0f, 6.0f, 0.22f, 0.20f, "beam", false, tone = 0.88f, dabsCount = 26)
        // Wall-plate timber cornice beams running along North & South eaves
        addPaintedBox(0f, 2.34f, -2.38f, 6.0f, 0.14f, 0.14f, "beam", false, tone = 0.86f, dabsCount = 18)
        addPaintedBox(0f, 2.34f, 2.38f, 6.0f, 0.14f, 0.14f, "beam", false, tone = 0.86f, dabsCount = 18)
        for (tx in floatArrayOf(-2.20f, -0.75f, 0.75f, 2.20f)) {
            // Sloped roof rafters hugging the pitched ceiling
            addPaintedBeam(Vec3(tx, 2.34f, -2.42f), Vec3(tx, 4.08f, 0f), 0.068f, "beam", dabs = 14)
            addPaintedBeam(Vec3(tx, 2.34f, 2.42f), Vec3(tx, 4.08f, 0f), 0.068f, "beam", dabs = 14)
            // Collar tie beam across upper loft + vertical king post up to ridge
            addPaintedBeam(Vec3(tx, 3.08f, -1.42f), Vec3(tx, 3.08f, 1.42f), 0.056f, "beam", dabs = 12)
            addPaintedBeam(Vec3(tx, 3.08f, 0f), Vec3(tx, 4.04f, 0f), 0.052f, "beam", dabs = 8)
            // Diagonal decorative Nordic knee struts
            addPaintedBeam(Vec3(tx, 3.08f, 0f), Vec3(tx, 3.55f, -0.68f), 0.040f, "beam", dabs = 6)
            addPaintedBeam(Vec3(tx, 3.08f, 0f), Vec3(tx, 3.55f, 0.68f), 0.040f, "beam", dabs = 6)
        }
        // Richly painted interior gable walls (ELIMINATES the giant flat dark triangle in aurora_inside.png!)
        for (sx in floatArrayOf(-3.0f, 3.0f)) {
            val a = origin + Vec3(sx, 2.38f, -2.45f)
            val b = origin + Vec3(sx, 2.38f, 2.45f)
            val top = origin + Vec3(sx, 4.16f, 0f)
            val wn = Vec3(if (sx > 0f) -1f else 1f, 0f, 0f)
            val col = intColor("wall", top, wn, 0.78f, 0.5f)
            val i0 = solid.addVertex(a.x, a.y, a.z, wn.x, wn.y, wn.z, 0f, 0f, col)
            val i1 = solid.addVertex(b.x, b.y, b.z, wn.x, wn.y, wn.z, 1f, 0f, col)
            val i2 = solid.addVertex(top.x, top.y, top.z, wn.x, wn.y, wn.z, 0.5f, 1f, col)
            if (sx > 0f) solid.addTri(i0, i1, i2) else solid.addTri(i0, i2, i1)

            // Horizontal warm timber planks + dark chinking seams covering 100% of the gable triangle!
            val gRows = 9
            for (r in 0 until gRows) {
                val frac = (r + 0.5f) / gRows
                val y = lerp(2.44f, 4.06f, frac)
                val halfZ = 2.42f * (1f - frac * 0.94f)
                val rowTone = 0.82f + 0.34f * rng.nextFloat()
                var z = -halfZ
                while (z < halfZ) {
                    val segL = min(halfZ - z + 0.14f, 0.58f + 0.42f * rng.nextFloat())
                    val zc = (z + segL * 0.45f).coerceIn(-halfZ, halfZ)
                    val wp = origin + Vec3(sx, y, zc)
                    val c = OilColor.jitter(intColor("wall", wp, wn, rowTone, rng.nextFloat()), rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.25f)
                    strokes.addSurfaceDab(wp, wn, Vec3(0f, 0f, 1f), 0.016f + 0.005f * rng.nextFloat(), 0.24f, max(0.28f, segL), r % 3, c, (c * 1.24f).clamp01Rgb(), rng.nextFloat() > 0.5f)
                    z += max(0.20f, segL * 0.72f)
                }
                if (r > 0) {
                    val seamY = lerp(2.44f, 4.06f, r.toFloat() / gRows)
                    val seamHalf = 2.42f * (1f - (r.toFloat() / gRows) * 0.94f)
                    var sz = -seamHalf
                    while (sz < seamHalf) {
                        val sl = min(seamHalf - sz + 0.05f, 0.60f)
                        val wp = origin + Vec3(sx, seamY, sz + sl * 0.5f)
                        val sc = intColor("beam", wp, wn, 0.38f, rng.nextFloat())
                        strokes.addSurfaceDab(wp, wn, Vec3(0f, 0f, 1f), 0.022f, 0.042f, max(0.20f, sl), 6, sc, sc * 1.1f)
                        sz += max(0.20f, sl * 0.90f)
                    }
                }
            }
            // Sculpted timber truss framing directly against each gable wall
            val tx = sx + (if (sx > 0f) -0.07f else 0.07f)
            addPaintedBeam(Vec3(tx, 2.38f, -2.42f), Vec3(tx, 2.38f, 2.42f), 0.075f, "beam", dabs = 14)
            addPaintedBeam(Vec3(tx, 2.38f, -2.42f), Vec3(tx, 4.10f, 0f), 0.070f, "beam", dabs = 12)
            addPaintedBeam(Vec3(tx, 2.38f, 2.42f), Vec3(tx, 4.10f, 0f), 0.070f, "beam", dabs = 12)
            addPaintedBeam(Vec3(tx, 2.38f, 0f), Vec3(tx, 4.06f, 0f), 0.064f, "beam", dabs = 10)
            addPaintedBeam(Vec3(tx, 2.42f, -0.95f), Vec3(tx, 3.22f, 0f), 0.048f, "beam", dabs = 8)
            addPaintedBeam(Vec3(tx, 2.42f, 0.95f), Vec3(tx, 3.22f, 0f), 0.048f, "beam", dabs = 8)
        }

        // =================== SCULPTED 3D FIELDSTONE HEARTH & FIREBOX (West wall) ===================
        // Deep soot firebox recess behind flames
        addPaintedBox(-2.92f, 0.62f, 0.0f, 0.14f, 1.18f, 1.24f, "soot", false, dabsCount = 22)
        // Tapered stone chimney breast rising cleanly all the way into the rafters!
        addPaintedBox(-2.82f, 0.60f, -0.82f, 0.44f, 1.22f, 0.42f, "stone", false, dabsCount = 38)
        addPaintedBox(-2.82f, 0.60f, 0.82f, 0.44f, 1.22f, 0.42f, "stone", false, dabsCount = 38)
        addPaintedBox(-2.80f, 1.36f, 0.0f, 0.46f, 0.34f, 2.04f, "stone", false, dabsCount = 42)
        addPaintedBox(-2.84f, 2.22f, 0.0f, 0.36f, 1.34f, 1.66f, "stone", false, dabsCount = 54)
        addPaintedBox(-2.88f, 3.38f, 0.0f, 0.28f, 1.10f, 1.12f, "stone", false, dabsCount = 34)
        // Individual 3D protruding river-stone masonry blocks framing the firebox arch & chimney!
        val stoneKeys = arrayOf("stone", "stoneWarm", "stone", "wood")
        // Left & right stacked stone quoins
        for (side in floatArrayOf(-1f, 1f)) {
            for (row in 0 until 6) {
                val sy = 0.12f + row * 0.21f
                val sz = side * (0.80f + (if (row % 2 == 0) 0.04f else -0.05f))
                val sx = -2.56f + (rng.nextFloat() - 0.5f) * 0.05f
                val key = stoneKeys[(row + (if (side > 0f) 1 else 0)) % stoneKeys.size]
                addPaintedBox(sx, sy, sz, 0.14f + 0.04f * rng.nextFloat(), 0.18f, 0.34f + 0.08f * rng.nextFloat(), key, false, tone = 0.85f + 0.26f * rng.nextFloat(), dabsCount = 8)
            }
        }
        // Sculpted stone voussoir arch & keystone across the firebox lintel
        for (k in 0 until 7) {
            val z = -0.78f + k * 0.26f
            val archLift = sin((k / 6f) * PI.toFloat()) * 0.065f
            val isKeystone = k == 3
            addPaintedBox(
                -2.55f + (if (isKeystone) 0.03f else 0f),
                1.30f + archLift,
                z,
                if (isKeystone) 0.18f else 0.14f,
                if (isKeystone) 0.30f else 0.24f,
                0.22f,
                if (k % 2 == 0) "stoneWarm" else "stone",
                false,
                tone = 0.88f + 0.22f * rng.nextFloat(),
                dabsCount = 8,
            )
        }
        // Stagger the exposed courses and face them into the room (+X).
        for (row in 0 until 12) {
            val lower = row < 7
            val half = if (lower) .823f else .553f
            val y = if (lower) 1.668f + row * .187f else 2.98f + (row - 7) * .21f
            val count = (if (lower) 4 else 3) + row % 2
            var z = -half
            for (col in 1..count) {
                val end = if (col == count) half else -half + 2f * half * col / count + sin(4f * col + row) * .067f
                val w = end - z - .009f
                val center = origin + Vec3(if (lower) -2.65f else -2.731f, y, (z + end) * .5f)
                val tone = .76f + .16f * sin(col * 8f + row * 1.5f)
                val material = if ((row + col) % 3 == 0) "stoneWarm" else "stone"
                solid.addBox(center, .027f + .006f * sin(row + col * 3f), if (lower) .178f else .20f, w) { p, n ->
                    intColor(material, p, n, tone, .4f)
                }
                val n = Vec3.RIGHT
                val c = intColor(material, center, n, tone, .7f)
                strokes.addSurfaceDab(center + Vec3.UP * .034f, n, Vec3.FORWARD, .018f,
                    .061f, .87f * w, (row + col) % 3, c, c * 1.2f)
                z = end
            }
        }

        // Hearthstone slab + wrought-iron andirons + crossed burning birch firewood logs + glowing ember bed!
        addPaintedBox(-2.46f, 0.055f, 0.0f, 1.12f, 0.09f, 2.18f, "stone", false, dabsCount = 34)
        for (az in floatArrayOf(-0.34f, 0.34f)) {
            addPaintedBox(-2.54f, 0.14f, az, 0.42f, 0.045f, 0.045f, "iron", false, dabsCount = 4)
            addPaintedBox(-2.34f, 0.22f, az, 0.05f, 0.20f, 0.05f, "iron", false, dabsCount = 4)
            solid.addSphere(origin + Vec3(-2.34f, 0.33f, az), 0.042f, 6, 8) { wp, wn -> intColor("brass", wp, wn, 0.95f, 0.5f) }
        }
        // Crossed crackling firewood logs resting over incandescent glowing coals
        addPaintedBeam(Vec3(-2.64f, 0.19f, -0.46f), Vec3(-2.48f, 0.25f, 0.42f), 0.075f, "soot", tone = 0.95f, dabs = 12)
        addPaintedBeam(Vec3(-2.56f, 0.23f, 0.44f), Vec3(-2.72f, 0.36f, -0.34f), 0.068f, "beam", tone = 0.85f, dabs = 12)
        addPaintedBeam(Vec3(-2.68f, 0.21f, -0.18f), Vec3(-2.44f, 0.34f, 0.26f), 0.058f, "wood", tone = 0.92f, dabs = 10)
        // Incandescent ember coal mound beneath logs
        repeat(16) { k ->
            val ang = k * 2.399f
            val r = 0.08f + 0.26f * ((k * 0.618f) % 1f)
            val cp = origin + Vec3(-2.58f + cos(ang) * r * 0.55f, 0.125f + 0.035f * rng.nextFloat(), sin(ang) * r * 1.45f)
            val emberC = Rgb(1.0f, 0.42f + 0.36f * rng.nextFloat(), 0.06f)
            solid.addSphere(cp, 0.055f + 0.035f * rng.nextFloat(), 5, 7) { _, _ -> emberC }
            strokes.addSurfaceDab(cp + Vec3(0f, 0.04f, 0f), Vec3.UP, Vec3(0f, 0f, 1f), 0.01f, 0.12f, 0.18f, 4, emberC, Rgb(1.0f, 0.84f, 0.32f))
        }

        // Heavy hand-hewn oak mantel beam + decorative carved corbel brackets
        addPaintedBox(-2.58f, 1.56f, 0.0f, 0.66f, 0.11f, 2.22f, "wood", false, dabsCount = 34)
        for (cz in floatArrayOf(-0.84f, 0.84f)) {
            addPaintedBox(-2.52f, 1.45f, cz, 0.24f, 0.14f, 0.12f, "beam", false, dabsCount = 6)
        }

        // =================== MASTERPIECE FRAMED MINIATURE AURORA PAINTING ABOVE MANTEL ===================
        val artX = -2.604f
        val artY = 2.16f
        val artW = 0.94f // along Z
        val artH = 0.60f // along Y
        // Stepped walnut outer frame + warm antique-gold inner gilt fillet
        addPaintedBox(artX - 0.02f, artY, 0.0f, 0.05f, artH + 0.12f, artW + 0.12f, "beam", false, dabsCount = 16)
        addPaintedBox(artX + 0.005f, artY, 0.0f, 0.025f, artH + 0.04f, artW + 0.04f, "brass", false, dabsCount = 14)
        // Rich dark midnight canvas backing
        val artNrm = Vec3(1f, 0f, 0f)
        val cBack = Rgb(0.035f, 0.075f, 0.14f)
        run {
            val z0 = -artW * 0.5f; val z1 = artW * 0.5f
            val y0 = artY - artH * 0.5f; val y1 = artY + artH * 0.5f
            val pA = origin + Vec3(artX + 0.020f, y0, z0)
            val pB = origin + Vec3(artX + 0.020f, y0, z1)
            val pC = origin + Vec3(artX + 0.020f, y1, z1)
            val pD = origin + Vec3(artX + 0.020f, y1, z0)
            val i0 = solid.addVertex(pA.x, pA.y, pA.z, 1f, 0f, 0f, 0f, 0f, cBack)
            val i1 = solid.addVertex(pB.x, pB.y, pB.z, 1f, 0f, 0f, 1f, 0f, cBack)
            val i2 = solid.addVertex(pC.x, pC.y, pC.z, 1f, 0f, 0f, 1f, 1f, cBack)
            val i3 = solid.addVertex(pD.x, pD.y, pD.z, 1f, 0f, 0f, 0f, 1f, cBack)
            solid.addQuadIndices(i0, i1, i2, i3)
        }
        // 1) Swirling Starry Night impasto sky & golden moon inside the miniature painting
        repeat(42) { k ->
            val u = (k + 0.5f) / 42f
            val lz = (u - 0.5f) * artW * .84f
            val ly = artY + artH * (0.08f + .30f * rng.nextFloat())
            val swirlAng = sin(u * TAU * 1.4f) * 0.55f
            val dir = Vec3(0f, sin(swirlAng), cos(swirlAng)).normalized()
            val skyC = Rgb(0.05f, 0.12f, 0.28f).mix(Rgb(0.11f, 0.24f, 0.44f), rng.nextFloat())
            strokes.addSurfaceDab(origin + Vec3(artX + 0.024f, ly, lz), artNrm, dir, 0.002f, 0.048f, 0.13f, 3, skyC, (skyC * 1.25f).clamp01Rgb())
        }
        // Miniature glowing moon + golden halo ring & tiny twinkling stars
        strokes.addSurfaceDab(origin + Vec3(artX + 0.032f, artY + 0.18f, -0.28f), artNrm, Vec3.UP, 0.002f, 0.095f, 0.095f, 4, Rgb(0.95f, 0.88f, 0.52f), Rgb(1.0f, 0.96f, 0.78f))
        repeat(16) { k ->
            val lz = (rng.nextFloat() - 0.5f) * artW * 0.86f
            val ly = artY + 0.04f + rng.nextFloat() * 0.22f
            strokes.addSurfaceDab(origin + Vec3(artX + 0.035f, ly, lz), artNrm, Vec3.UP, 0.001f, 0.020f, 0.022f, 4, Rgb(1.0f, 0.94f, 0.72f), Rgb(0.84f, 0.94f, 1.0f))
        }
        // 2) Flowing emerald-cyan-violet Aurora ribbon sweeping across the miniature sky!
        for (k in 0 until 26) {
            val u = k / 25f
            val lz = -artW * 0.42f + u * artW * 0.84f
            val curveY = artY + 0.06f + sin(u * PI.toFloat() * 1.8f + 0.4f) * 0.085f
            val cBot = Rgb(0.16f, 0.92f, 0.56f).mix(Rgb(0.12f, 0.78f, 0.78f), u * 0.5f)
            val cTop = Rgb(0.46f, 0.28f, 0.88f).mix(Rgb(0.88f, 0.34f, 0.68f), sin(u * PI.toFloat()) * 0.4f)
            strokes.addSurfaceDab(origin + Vec3(artX + 0.029f, curveY, lz), artNrm, Vec3(0f, 1f, 0.18f).normalized(), 0.002f, 0.052f, 0.155f + 0.04f * sin(u * 9f), 6, cBot, cTop)
        }
        // 3) Miniature twin snow-capped indigo mountain horns & moonlit snow ridge + tiny pine trees + warm cabin dot!
        for (k in 0 until 18) {
            val u = k / 17f
            val lz = -artW * 0.44f + u * artW * 0.88f
            val peak = max(0f, 1f - abs(u - 0.38f) * 3.4f) * 0.18f + max(0f, 1f - abs(u - 0.66f) * 4.2f) * 0.13f
            val ly = artY - 0.13f + peak * 0.5f
            val mCol = Rgb(0.08f, 0.13f, 0.26f).mix(Rgb(0.36f, 0.56f, 0.70f), peak * 3.2f)
            strokes.addSurfaceDab(origin + Vec3(artX + 0.031f, ly, lz), artNrm, Vec3(0f, 1f, if (u < 0.5f) 0.4f else -0.4f).normalized(), 0.002f, 0.068f, 0.12f + peak * 0.6f, 1, mCol, (mCol * 1.3f).clamp01Rgb())
        }
        // Foreground snowy slope & tiny glowing cabin window Easter egg!
        for (k in 0 until 14) {
            val u = k / 13f
            val lz = -artW * 0.44f + u * artW * 0.88f
            val ly = artY - 0.22f + sin(u * 3.1f) * 0.025f
            val sCol = Rgb(0.34f, 0.58f, 0.72f).mix(Rgb(0.68f, 0.88f, 0.90f), 0.35f + 0.5f * rng.nextFloat())
            strokes.addSurfaceDab(origin + Vec3(artX + 0.034f, ly, lz), artNrm, Vec3(0f, 0.15f, 1f).normalized(), 0.002f, 0.068f, 0.14f, 0, sCol, (sCol * 1.15f).clamp01Rgb())
        }
        // Tiny warm glowing cabin window in the lower-right foreground of the miniature painting!
        strokes.addSurfaceDab(origin + Vec3(artX + 0.038f, artY - 0.19f, 0.16f), artNrm, Vec3.UP, 0.001f, 0.042f, 0.034f, 1, Rgb(0.14f, 0.09f, 0.08f), Rgb(0.24f, 0.16f, 0.12f))
        strokes.addSurfaceDab(origin + Vec3(artX + 0.041f, artY - 0.19f, 0.16f), artNrm, Vec3.UP, 0.001f, 0.022f, 0.022f, 4, Rgb(1.0f, 0.78f, 0.28f), Rgb(1.0f, 0.92f, 0.56f))

        // =================== REFINED MANTEL CURIOS (zero boxy blocks!) ===================
        val dynamicCandles = ArrayList<Vec3>(8)
        // Turned brass twin candelabra on left mantel
        val candBase = origin + Vec3(-2.46f, 1.615f, -0.74f)
        solid.addTube(
            listOf(candBase, candBase + Vec3(0f, 0.04f, 0f), candBase + Vec3(0f, 0.16f, 0f), candBase + Vec3(0f, 0.20f, 0f)),
            listOf(0.065f, 0.022f, 0.018f, 0.046f), 8,
        ) { wp, wn, _, _ -> intColor("brass", wp, wn, 1.0f, 0.5f) }
        for (dz in floatArrayOf(-0.075f, 0.075f)) {
            val armP = candBase + Vec3(0f, 0.16f, 0f)
            val cupP = candBase + Vec3(0f, 0.21f, dz)
            solid.addTube(listOf(armP, candBase + Vec3(0f, 0.15f, dz * 0.65f), cupP), listOf(0.012f, 0.010f, 0.028f), 6) { wp, wn, _, _ -> intColor("brass", wp, wn, 1.0f, 0.5f) }
            solid.addTube(listOf(cupP, cupP + Vec3(0f, 0.13f, 0f)), listOf(0.018f, 0.016f), 8) { wp, wn, _, _ -> intColor("cream", wp, wn, 1.0f, 0.5f) }
            dynamicCandles.add(cupP + Vec3(0f, 0.16f, 0f))
        }
        // Sculpted crimson terracotta amphora vase on right mantel with golden dried autumn twigs!
        val vaseBase = origin + Vec3(-2.46f, 1.615f, 0.74f)
        solid.addTube(
            listOf(
                vaseBase, vaseBase + Vec3(0f, 0.06f, 0f), vaseBase + Vec3(0f, 0.16f, 0f),
                vaseBase + Vec3(0f, 0.25f, 0f), vaseBase + Vec3(0f, 0.31f, 0f),
            ),
            listOf(0.052f, 0.088f, 0.095f, 0.045f, 0.062f), 10,
        ) { wp, wn, _, _ -> intColor("crimson", wp, wn, 1.0f, 0.5f) }
        repeat(16) { k ->
            val a = k / 16f * TAU
            val p = vaseBase + Vec3(cos(a) * 0.09f, 0.09f + 0.14f * rng.nextFloat(), sin(a) * 0.09f)
            val n = Vec3(cos(a), 0.15f, sin(a)).normalized()
            val c = OilColor.jitter(intColor("crimson", p, n, 1.0f, rng.nextFloat()), rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.25f)
            strokes.addSurfaceDab(p, n, Vec3.UP, 0.008f, 0.045f, 0.095f, 1, c, (c * 1.24f).clamp01Rgb())
        }
        // Delicate golden autumn twigs & crimson berries arranged in the vase (poetic nod to Autumn wood!)
        repeat(7) { k ->
            val a = (k / 7f) * TAU + 0.3f
            val tip = vaseBase + Vec3(cos(a) * 0.12f, 0.46f + 0.14f * rng.nextFloat(), sin(a) * 0.14f)
            val stemDir = (tip - (vaseBase + Vec3(0f, 0.28f, 0f))).normalized()
            val across = (stemDir cross Vec3.RIGHT).let { if (it.lengthSq() < 1e-4f) Vec3.FORWARD else it.normalized() }
            strokes.addDab(vaseBase + Vec3(0f, 0.29f, 0f), stemDir, across, (stemDir cross across).normalized(), 0.018f, 0.24f, 6, Rgb(0.32f, 0.18f, 0.10f), Rgb(0.56f, 0.32f, 0.14f), basePinned = true)
            val leafC = if (k % 2 == 0) Rgb(0.98f, 0.72f, 0.18f) else Rgb(0.92f, 0.28f, 0.12f)
            strokes.addDab(tip, stemDir, across, Vec3(1f, 0f, 0f), 0.055f, 0.075f, 4, leafC, (leafC * 1.2f).clamp01Rgb())
        }

        // =================== WOODEN PAINTER'S EASEL + UNFINISHED AURORA CANVAS + PALETTE (NW Atelier!) ===================
        val frame = terrain.easel
        val easelBase = CanvasFrame.BASE
        val easelYaw = CanvasFrame.YAW // angled invitingly toward inside viewpoint & catching warm hearth firelight!
        val eq = Quat.fromYaw(easelYaw)
        fun ePt(lx: Float, ly: Float, lz: Float) = easelBase + eq.rotate(Vec3(lx, ly, lz))
        // A-frame wooden legs (2 front splayed legs + 1 rear support tripod leg + horizontal shelf)
        addPaintedBeam(ePt(-0.34f, 0.0f, 0.12f), ePt(-0.07f, 2.04f, -0.12f), 0.024f, "wood", tone = 0.94f, dabs = 10)
        addPaintedBeam(ePt(0.34f, 0.0f, 0.12f), ePt(0.07f, 2.04f, -0.12f), 0.024f, "wood", tone = 0.94f, dabs = 10)
        addPaintedBeam(ePt(0.0f, 0.0f, -0.52f), ePt(0.0f, 1.72f, -0.10f), 0.022f, "wood", tone = 0.86f, dabs = 10)
        addPaintedBeam(ePt(-0.46f, 1.40f, 0.02f), ePt(0.46f, 1.40f, 0.02f), 0.026f, "wood", tone = 0.96f, dabs = 8)
        addPaintedBox(ePt(0f, 1.387f, 0.08f).x, ePt(0f, 1.387f, 0.08f).y, ePt(0f, 1.387f, 0.08f).z, 0.92f, 0.035f, 0.11f, "wood", false, dabsCount = 10, rotY = easelYaw)
        // Stretched linen oil canvas resting on the easel ledge (tilted gently back ~6 degrees)
        val cRight = frame.right
        val cUp = frame.up
        val cNrm = frame.normal
        val cw = CanvasFrame.WIDTH
        val ch = CanvasFrame.HEIGHT
        run {
            solid.addBox(frame.point(0f, 0f, CanvasFrame.BACK), cw + .034f, ch + .034f,
                CanvasFrame.THICKNESS, rotation = frame.pose) { wp, wn ->
                intColor("wood", wp, wn, .84f + .10f * sin(frame.local(wp).y * 162f), .4f)
            }
            // Fine crossed flax yarns over a warmer, fire-facing left selvedge.
            solid.addBox(frame.point(0f, 0f, -.0025f), cw, ch, .005f, rotation = frame.pose) { wp, _ ->
                Rgb(.79f, .62f, .42f) * (.94f - .18f * frame.local(wp).x)
            }
            for (i in -98..98) {
                val x = i * .0041f
                strokes.addDab(frame.point(x, 0f, .00035f), cUp, cRight, cNrm, .0017f, ch, 6,
                    Rgb(.94f, .80f, .57f), Rgb(.66f, .50f, .32f))
            }
            for (i in -70..70) {
                strokes.addDab(frame.point(0f, i * .0043f, .00062f), cRight, cUp, cNrm,
                    .0015f, cw, 6, Rgb(.66f, .49f, .31f), Rgb(.91f, .74f, .52f))
            }
            // Turned copper lip and rivets, separate from the matt wood and canvas.
            val copper = Rgb(.66f, .32f, .13f)
            for (sign in intArrayOf(-1, 1)) {
                val y = sign * .318f
                solid.addBox(frame.point(0f, y, -.002f), cw + .026f, .011f, .009f, rotation = frame.pose) { _, n ->
                    copper * (1.05f + .27f * n.y)
                }
                for (x in listOf(-.396f, .396f)) {
                    solid.addSphere(frame.point(x, y, .002f), .006f, 5, 8) { _, n ->
                        copper.mix(Rgb(1f, .87f, .58f), max(0f, n.dot(cNrm + cUp * .6f)).pow(6))
                    }
                }
            }
            // A shallow double-well shelf with a gold pool and a turquoise undo medallion.
            solid.addBox(frame.point(0f, -.375f, .012f), .84f, .118f, .042f, rotation = frame.pose) { p, _ ->
                Rgb(.43f, .21f, .098f) * (.94f + .17f * sin(frame.local(p).y * 163f))
            }
            for (p in listOf(frame.gold, frame.undo)) {
                val color = if (p == frame.gold) Rgb(1f, .65f, .065f) else Rgb(.12f, .68f, .61f)
                solid.addSphere(p, .045f, 10, 16) { _, n ->
                    color.mix(Rgb(1f, .96f, .72f), max(0f, n.dot((cNrm + cUp - cRight).normalized())).pow(10)) *
                        (.84f + n.y * .3f)
                }
            }
            // Unfinished Aurora oil-painting strokes (raw warm linen peeking around the bottom-right corner!)
            val brush = LcgRng(197L)
            fun paint(x: Float, y: Float, angle: Float, w: Float, len: Float, layer: Float, color: Rgb, cell: Int) {
                val dir = (cRight * cos(angle) + cUp * sin(angle)).normalized()
                val dx = abs(cos(angle)) * len + abs(sin(angle)) * w
                val dy = abs(sin(angle)) * len + abs(cos(angle)) * w
                if (abs(x) + dx * .5f > .403f || abs(y) + dy * .5f > .303f) return
                val depth = layer + .00034f * brush.nextFloat()
                val tint = color * (.83f + .30f * brush.nextFloat())
                strokes.addSurfaceDab(frame.point(x, y), cNrm, dir, depth, w, len, cell, tint * .86f, tint * 1.18f)
                if (brush.nextFloat() < .25f) {
                    val start = frame.point(x, y, depth) - dir * (len * .32f)
                    solid.addTube(listOf(start, start + dir * (len * .29f) + cUp * .002f, start + dir * (len * .61f)),
                        listOf(.0003f, .0014f, .0002f), 5) { _, n, _, _ ->
                        tint * (.93f + n.y * .38f - n.dot(cRight) * .15f)
                    }
                }
            }
            // Deep transparent-looking washes below broken cobalt and vermilion knife marks.
            for (side in 0..1) {
                val x = if (side == 0) -.2f else .2f
                val y = if (side == 0) 0f else .145f
                solid.addBox(frame.point(x, y, .0008f), .40f, if (side == 0) .60f else .31f, .0003f,
                    rotation = frame.pose) { p, _ ->
                    Rgb(.028f, .063f, .17f).mix(Rgb(.17f, .46f, .56f), .45f - frame.local(p).y * 1.6f)
                }
            }
            repeat(500) {
                val x = brush.nextFloat() * .71f - .355f
                val y = brush.nextFloat() * .55f - .275f
                if (x > -.04f && y < .012f) return@repeat
                val col = if (y > -.02f) Rgb(.063f, .16f, .31f) else Rgb(.16f, .34f, .42f)
                paint(x, y, .34f * sin(x * 9f + y * 13f), .025f + brush.nextFloat() * .03f, .094f, .0011f, col, it % 4)
            }
            for (i in 0..116) {
                val x = i / 150f - .384f
                val y = .145f + .043f * sin(x * 11f) + .018f * sin(x * 29f)
                val c = Rgb(.09f, .94f, .64f).mix(Rgb(.75f, .50f, .97f), .35f + .32f * sin(x * 7f))
                paint(x, y, 1.34f + .20f * sin(x * 22f), .018f, .041f + brush.nextFloat() * .11f, .0019f, c, 3)
                val crest = .025f + .055f * sin(x * 17f) - .03f * abs(sin(x * 27f))
                if (x < -.03f || crest >= .012f) {
                    paint(x, crest, .56f * cos(x * 17f), .038f, .042f, .0025f, Rgb(.50f, .74f, .84f), 1)
                }
            }
            for (i in 0..18) {
                val x = -.365f + .018f * i
                val y = -.173f + .046f * sin(i * .47f)
                val h = .06f + .125f * brush.nextFloat()
                for (j in 0..6) {
                    paint(x, y + j * h / 7f, .16f, .031f, (.09f - j * .011f),
                        .003f + j * .00005f, Rgb(.018f, .085f, .112f), 7)
                }
            }
            // A dry teal underwash feathers into linen at the missing river.
            // Short guide grooves echo the direction of the three gold strokes.
            val ground = Rgb(.20f, .32f, .37f)
            for (j in 0..56) {
                val y = -.018f - j * .0049f
                val reach = .025f + .06f * (.5f + .5f * sin(43f * y + cos(y * 84f)))
                paint(.016f, y, .11f, .011f, reach + .076f, .001f, ground, j % 3)
                paint(.373f, y, -.19f, .012f, .049f, .001f, ground, j % 3)
            }
            for (row in 0..2) for (i in 0..31) {
                val t = i / 31f
                val x = .038f + t * .308f
                val y = -.079f - .077f * row + .022f * sin(5.2f * t + row * .44f)
                val tint = if (i % 3 == 0) Rgb(.90f, .74f, .50f) else Rgb(.57f, .43f, .27f)
                strokes.addSurfaceDab(frame.point(x, y), cNrm, cRight, .00089f,
                    .005f, .011f, 1, tint, tint * 1.07f)
            }
            solid.addSphere(frame.point(.231f, .236f, .002f), .019f, 8, 12) { _, n ->
                Rgb(1f, .84f, .52f) * (.92f + .18f * n.y)
            }
        }
        // Wooden painter's side stool holding the oval palette with 7 raised oil pigment daubs + brush jar!
        val palCenter = ePt(0.54f, 0.56f, 0.26f)
        addPaintedBox(palCenter.x, 0.52f, palCenter.z, 0.42f, 0.045f, 0.36f, "wood", false, dabsCount = 8, rotY = easelYaw)
        for ((sx, sz) in listOf(-0.14f to -0.11f, 0.14f to -0.11f, 0f to 0.13f)) {
            val legTop = palCenter + eq.rotate(Vec3(sx, -0.02f, sz))
            val legBot = Vec3(legTop.x, 0.03f, legTop.z) + eq.rotate(Vec3(sx * 0.25f, 0f, sz * 0.25f))
            addPaintedBeam(legBot, legTop, 0.018f, "wood", dabs = 4)
        }
        // Oval wooden artist's palette + 7 vibrant impasto pigment mounds
        val palWorld = origin + Vec3(palCenter.x, 0.555f, palCenter.z)
        strokes.addSurfaceDab(palWorld, Vec3.UP, cRight, 0.004f, 0.28f, 0.38f, 5, Rgb(0.76f, 0.52f, 0.26f), Rgb(0.84f, 0.60f, 0.34f))
        val pigments = arrayOf(
            Rgb(0.98f, 0.84f, 0.18f), Rgb(0.95f, 0.30f, 0.12f), Rgb(0.16f, 0.44f, 0.90f),
            Rgb(0.14f, 0.82f, 0.48f), Rgb(0.62f, 0.26f, 0.86f), Rgb(0.98f, 0.96f, 0.90f), Rgb(0.46f, 0.22f, 0.10f),
        )
        for (pi in pigments.indices) {
            val pa = -1.6f + pi * 0.52f
            val pp = palWorld + cRight * (cos(pa) * 0.11f) + cNrm * (sin(pa) * 0.085f) + Vec3(0f, 0.014f, 0f)
            solid.addSphere(pp, 0.020f, 5, 7) { _, _ -> pigments[pi] }
            strokes.addSurfaceDab(pp + Vec3(0f, 0.012f, 0f), Vec3.UP, cRight, 0.002f, 0.038f, 0.044f, 5, pigments[pi], (pigments[pi] * 1.18f).clamp01Rgb())
        }
        // Terracotta brush jar with 5 standing paintbrushes
        val jarP = origin + palCenter + eq.rotate(Vec3(-0.14f, 0.03f, -0.09f))
        solid.addTube(listOf(jarP, jarP + Vec3(0f, 0.14f, 0f)), listOf(0.042f, 0.038f), 8) { wp, wn, _, _ -> intColor("teal", wp, wn, 0.95f, 0.5f) }
        repeat(5) { bi ->
            val ba = bi * 1.25f
            val tip = jarP + Vec3(cos(ba) * 0.045f, 0.26f + 0.04f * (bi % 2), sin(ba) * 0.045f)
            solid.addTube(listOf(jarP + Vec3(0f, 0.08f, 0f), tip), listOf(0.006f, 0.005f), 5) { _, _, t, _ ->
                if (t > 0.85f) pigments[bi % pigments.size] else Rgb(0.46f, 0.24f, 0.11f)
            }
        }

        // =================== HANGING WROUGHT-IRON WARM PENDANT CHANDELIER ===================
        val chanTop = origin + Vec3(0f, 4.04f, -0.10f)
        val chanCenter = origin + Vec3(0f, 2.68f, -0.10f)
        solid.addTube(listOf(chanTop, chanCenter + Vec3(0f, 0.14f, 0f)), listOf(0.016f, 0.014f), 6) { wp, wn, _, _ -> intColor("iron", wp, wn, 0.9f, 0.5f) }
        val hoopPts = (0..16).map { k ->
            val a = k / 16f * TAU
            chanCenter + Vec3(cos(a) * 0.42f, 0f, sin(a) * 0.42f)
        }
        solid.addTube(hoopPts, List(17) { 0.018f }, 6) { wp, wn, _, _ -> intColor("iron", wp, wn, 0.95f, 0.5f) }
        for (k in 0 until 4) {
            val a = k * (PI.toFloat() * 0.5f) + 0.4f
            val rimP = chanCenter + Vec3(cos(a) * 0.42f, 0f, sin(a) * 0.42f)
            solid.addTube(listOf(chanCenter + Vec3(0f, 0.14f, 0f), rimP), listOf(0.009f, 0.009f), 5) { wp, wn, _, _ -> intColor("iron", wp, wn, 0.9f, 0.5f) }
            solid.addTube(listOf(rimP, rimP + Vec3(0f, 0.025f, 0f)), listOf(0.044f, 0.050f), 8) { wp, wn, _, _ -> intColor("brass", wp, wn, 1.0f, 0.5f) }
            solid.addTube(listOf(rimP + Vec3(0f, 0.025f, 0f), rimP + Vec3(0f, 0.115f, 0f)), listOf(0.018f, 0.016f), 8) { wp, wn, _, _ -> intColor("cream", wp, wn, 1.0f, 0.5f) }
            val flP = rimP + Vec3(0f, 0.145f, 0f)
            if (k < 3) dynamicCandles.add(flP)
            glow.addDab(flP, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0.44f, 0.44f, 4, Rgb(1.0f, 0.78f, 0.34f) * 0.36f, Rgb(1.0f, 0.88f, 0.54f) * 0.36f)
        }

        // =================== WOVEN HEARTH RUG + CURLED BREATHING GINGER TABBY CAT ===================
        addPaintedQuad(Vec3(-2.12f, 0.044f, 0.96f), Vec3(2.38f, 0f, 0f), Vec3(0f, 0f, -1.72f), "ochre", false, strokeW = 0.08f, strokeL = 0.18f)
        addPaintedQuad(Vec3(-1.90f, 0.052f, 0.74f), Vec3(1.94f, 0f, 0f), Vec3(0f, 0f, -1.28f), "teal", false, strokeW = 0.08f, strokeL = 0.18f)
        addPaintedQuad(Vec3(-1.66f, 0.059f, 0.52f), Vec3(1.46f, 0f, 0f), Vec3(0f, 0f, -0.84f), "crimson", false, strokeW = 0.07f, strokeL = 0.16f)
        // Woven Nordic tassels along both short ends of the hearth rug
        for (rx in floatArrayOf(-2.16f, 0.30f)) {
            repeat(12) { ti ->
                val tz = -0.68f + ti * 0.14f
                val tp = origin + Vec3(rx, 0.048f, tz)
                val tc = intColor("cream", tp, Vec3.UP, 0.92f, rng.nextFloat())
                strokes.addSurfaceDab(tp, Vec3.UP, Vec3(1f, 0f, 0f), 0.004f, 0.032f, 0.12f, 6, tc, tc * 1.1f)
            }
        }

        // Curled sleeping ginger tabby cat authored relative to catPivot (for live gentle breathing!)
        val catPivot = origin + Vec3(-1.44f, 0.06f, 0.46f)
        // Coiled plump tabby torso
        val bodyPts = (0..10).map { k ->
            val a = -0.35f + (k / 10f) * 4.4f
            Vec3(cos(a) * 0.17f, 0.095f + sin(k / 10f * PI.toFloat()) * 0.035f, sin(a) * 0.14f)
        }
        val bodyR = List(11) { k -> lerp(0.065f, 0.115f, sin((k / 10f) * PI.toFloat()).coerceAtLeast(0.25f)) }
        catSolid.addTube(bodyPts, bodyR, 10) { lp, wn, t, _ ->
            val striped = sin(t * 26f) > 0.35f
            intColor(if (striped) "furDark" else "fur", catPivot + lp, wn, 1.0f, 0.5f)
        }
        // Tucked round cat head + pointed ears + curled fluffy tail
        val headLocal = Vec3(0.14f, 0.125f, 0.11f)
        catSolid.addSphere(headLocal, 0.092f, 8, 10) { lp, wn -> intColor("fur", catPivot + lp, wn, 1.04f, 0.5f) }
        for (es in floatArrayOf(-0.048f, 0.048f)) {
            catSolid.addTube(
                listOf(headLocal + Vec3(es, 0.068f, -0.01f), headLocal + Vec3(es * 1.25f, 0.135f, 0.005f)),
                listOf(0.028f, 0.005f), 6,
            ) { lp, wn, _, _ -> intColor("furDark", catPivot + lp, wn, 1.0f, 0.5f) }
        }
        // Soft fluffy tabby fur impasto dabs over the sleeping cat!
        repeat(68) { k ->
            val a = (k / 68f) * TAU * 2.3f
            val r = 0.04f + 0.19f * rng.nextFloat()
            val lp = Vec3(cos(a) * r, 0.10f + 0.095f * (1f - r / 0.25f), sin(a) * r * 0.85f)
            val wn = Vec3(cos(a) * 0.5f, 0.85f, sin(a) * 0.5f).normalized()
            val dir = Vec3(-sin(a), 0.05f, cos(a)).normalized()
            val stripe = (k % 4) == 0
            val fc = OilColor.jitter(intColor(if (stripe) "furDark" else "fur", catPivot + lp, wn, 1.02f, rng.nextFloat()), rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.22f)
            catStrokes.addSurfaceDab(lp, wn, dir, 0.014f, 0.042f, 0.092f, 6, fc, (fc * 1.18f).clamp01Rgb())
        }

        // =================== COZY TABLE + STEAMING MUG + OPEN SKETCHBOOK + STOOLS ===================
        addPaintedBox(0.90f, 0.76f, 0.60f, 1.32f, 0.065f, 0.82f, "wood", false, dabsCount = 28)
        for ((lx, lz) in listOf(-0.57f to -0.32f, -0.57f to 0.32f, 0.57f to -0.32f, 0.57f to 0.32f)) {
            addPaintedBox(0.90f + lx, 0.365f, 0.60f + lz, 0.07f, 0.73f, 0.07f, "wood", false, dabsCount = 6)
        }
        addPaintedBox(0.90f, 0.80f, 0.60f, 1.32f, 0.015f, 0.26f, "crimson", false, dabsCount = 14)
        // Table candle in brass saucer (live dynamic flame!)
        val tCandBase = origin + Vec3(0.60f, 0.805f, 0.50f)
        solid.addTube(listOf(tCandBase, tCandBase + Vec3(0f, 0.025f, 0f)), listOf(0.055f, 0.062f), 8) { wp, wn, _, _ -> intColor("brass", wp, wn, 1.0f, 0.5f) }
        solid.addTube(listOf(tCandBase + Vec3(0f, 0.025f, 0f), tCandBase + Vec3(0f, 0.19f, 0f)), listOf(0.024f, 0.022f), 8) { wp, wn, _, _ -> intColor("cream", wp, wn, 1.0f, 0.5f) }
        dynamicCandles.add(tCandBase + Vec3(0f, 0.22f, 0f))

        // Steaming glazed ceramic mug (hot cocoa / tea — emits rising dynamic steam wisps!)
        val mugBase = origin + Vec3(0.42f, 0.795f, 0.74f)
        solid.addTube(
            listOf(mugBase, mugBase + Vec3(0f, 0.05f, 0f), mugBase + Vec3(0f, 0.115f, 0f)),
            listOf(0.044f, 0.052f, 0.048f), 10,
        ) { wp, wn, _, _ -> intColor("teal", wp, wn, 1.06f, 0.5f) }
        // Curved mug handle + warm dark cocoa surface
        solid.addTube(
            listOf(mugBase + Vec3(0.046f, 0.095f, 0f), mugBase + Vec3(0.082f, 0.065f, 0f), mugBase + Vec3(0.044f, 0.032f, 0f)),
            listOf(0.009f, 0.009f, 0.009f), 6,
        ) { wp, wn, _, _ -> intColor("teal", wp, wn, 1.0f, 0.5f) }
        strokes.addSurfaceDab(mugBase + Vec3(0f, 0.112f, 0f), Vec3.UP, Vec3.RIGHT, 0.002f, 0.078f, 0.078f, 5, Rgb(0.28f, 0.14f, 0.07f), Rgb(0.44f, 0.24f, 0.12f))
        val mugSteamOrigin = mugBase + Vec3(0f, 0.125f, 0f)

        // Rustic golden sourdough loaf, fruit bowl with red/gold apples & open artist's sketchbook!
        solid.addSphere(origin + Vec3(0.96f, 0.85f, 0.38f), 0.11f, 6, 9) { wp, wn -> intColor("ochre", wp, wn, 0.96f, 0.5f) }
        solid.addTube(
            listOf(origin + Vec3(1.22f, 0.80f, 0.72f), origin + Vec3(1.22f, 0.87f, 0.72f)),
            listOf(0.085f, 0.13f), 10,
        ) { wp, wn, _, _ -> intColor("wood", wp, wn, 0.95f, 0.5f) }
        for ((ax, az, colK) in listOf(Triple(1.18f, 0.70f, "crimson"), Triple(1.26f, 0.75f, "ochre"), Triple(1.21f, 0.76f, "crimson"))) {
            solid.addSphere(origin + Vec3(ax, 0.89f, az), 0.042f, 6, 8) { wp, wn -> intColor(colK, wp, wn, 1.05f, 0.5f) }
        }
        // Open cream sketchbook resting at table corner
        addPaintedBox(0.84f, 0.806f, 0.82f, 0.30f, 0.016f, 0.22f, "cream", false, dabsCount = 6, rotY = -0.18f)

        // =================== PATCHWORK QUILT BED (NE Corner) ===================
        addPaintedBox(1.95f, 0.26f, -1.86f, 2.00f, 0.52f, 1.00f, "wood", false, dabsCount = 24)
        // Carved bed headboard & footboard corner posts
        for ((px, pz) in listOf(0.97f to -2.34f, 0.97f to -1.38f, 2.93f to -2.34f, 2.93f to -1.38f)) {
            val topH = if (px > 2f) 1.02f else 0.72f
            addPaintedBeam(Vec3(px, 0.03f, pz), Vec3(px, topH, pz), 0.045f, "wood", dabs = 6)
        }
        addPaintedBox(2.92f, 0.74f, -1.86f, 0.06f, 0.42f, 0.96f, "wood", false, dabsCount = 10)
        // Plump cream pillows
        solid.addSphere(origin + Vec3(2.62f, 0.61f, -2.06f), 0.20f, 6, 9) { wp, wn -> intColor("cream", wp, wn, 1.0f, 0.5f) }
        solid.addSphere(origin + Vec3(2.62f, 0.61f, -1.66f), 0.20f, 6, 9) { wp, wn -> intColor("cream", wp, wn, 0.98f, 0.5f) }
        val quiltPals = arrayOf("crimson", "ochre", "teal", "cream", "blue", "green")
        for (qx in 0 until 5) for (qz in 0 until 3) {
            addPaintedBox(1.09f + qx * 0.28f, 0.54f, -2.19f + qz * 0.33f, 0.27f, 0.036f, 0.32f, quiltPals[(qx * 3 + qz) % quiltPals.size], false, dabsCount = 6)
        }

        // =================== CRIMSON CURTAINS & COLORFUL BOOKSHELVES ===================
        // Curtain rods + draped pleated crimson curtains flanking East & South windows
        addPaintedBeam(Vec3(2.90f, 2.02f, -0.20f), Vec3(2.90f, 2.02f, 1.60f), 0.018f, "iron", dabs = 4)
        addPaintedBox(2.91f, 1.44f, -0.06f, 0.07f, 1.18f, 0.34f, "crimson", false, dabsCount = 14)
        addPaintedBox(2.91f, 1.44f, 1.46f, 0.07f, 1.18f, 0.34f, "crimson", false, dabsCount = 14)
        addPaintedBeam(Vec3(-1.90f, 2.02f, 2.34f), Vec3(-0.40f, 2.02f, 2.34f), 0.018f, "iron", dabs = 4)
        addPaintedBox(-1.82f, 1.44f, 2.34f, 0.28f, 1.18f, 0.07f, "crimson", false, dabsCount = 12)
        addPaintedBox(-0.48f, 1.44f, 2.34f, 0.28f, 1.18f, 0.07f, "crimson", false, dabsCount = 12)

        // North-West wooden bookshelves packed with colorful hand-painted leather-bound books & glass jars!
        val bookPals = arrayOf("crimson", "blue", "green", "ochre", "teal", "violet", "cream")
        for (shelfY in floatArrayOf(1.22f, 1.72f)) {
            addPaintedBox(-1.97f, shelfY, -2.26f, 1.48f, 0.045f, 0.24f, "wood", false, dabsCount = 10)
            var bx = -2.62f
            var bi = 0
            while (bx < -1.32f) {
                val bw = 0.048f + 0.032f * rng.nextFloat()
                val bh = 0.22f + 0.14f * rng.nextFloat()
                val bKey = bookPals[(bi + (if (shelfY > 1.5f) 3 else 0)) % bookPals.size]
                addPaintedBox(bx + bw * 0.5f, shelfY + 0.025f + bh * 0.5f, -2.25f, bw, bh, 0.18f, bKey, false, dabsCount = 4)
                bx += bw + 0.014f + (if (rng.nextFloat() > 0.84f) 0.08f else 0f)
                bi++
            }
        }
        // Framed golden Autumn landscape sketch on East wall (mirroring the other world!)
        addPaintedBox(2.96f, 1.52f, -0.62f, 0.045f, 0.56f, 0.70f, "beam", false, dabsCount = 10)
        addPaintedQuad(Vec3(2.93f, 1.30f, -0.34f), Vec3(0f, 0f, -0.56f), Vec3(0f, 0.44f, 0f), "ochre", false, strokeW = 0.08f, strokeL = 0.16f)
        repeat(14) { k ->
            val lz = -0.84f + (k / 13f) * 0.44f
            val ly = 1.42f + 0.20f * rng.nextFloat()
            val ac = if (k % 3 == 0) Rgb(0.94f, 0.34f, 0.10f) else Rgb(1.0f, 0.78f, 0.20f)
            strokes.addSurfaceDab(origin + Vec3(2.92f, ly, lz), Vec3(-1f, 0f, 0f), Vec3.UP, 0.004f, 0.055f, 0.11f, 4, ac, (ac * 1.18f).clamp01Rgb())
        }

        // =================== STATIC BASE AMBIENT GLOWS (Dynamic fire/sparks/smoke live in AuroraSceneBuilder!) ===================
        // Soft exterior warm window & doorway glow halos (round radial cells, zero starburst artifacts!)
        for (w in terrain.warmOpenings) {
            val outZ = if (w.w >= 0f) 1f else -1f
            val p = Vec3(w.x, w.y, w.z + 0.16f * outZ)
            val c = Rgb(1.0f, 0.68f, 0.26f) * (0.30f * abs(w.w))
            glow.addDab(p, Vec3.UP, Vec3(1f, 0f, 0f), Vec3(0f, 0f, outZ), 2.3f, 2.3f, 4, c, c)
            glow.addDab(p + Vec3(0f, 0f, 0.08f * outZ), Vec3.UP, Vec3(1f, 0f, 0f), Vec3(0f, 0f, outZ), 1.35f, 1.35f, 5, c * 1.15f, c * 1.15f)
        }
        // Golden warm spill on the snowy front porch right outside the cabin doorway & window!
        val porchPos = origin + Vec3(0.45f, 0.08f, 5.4f)
        glow.addSurfaceDab(porchPos, Vec3.UP, Vec3(1f, 0f, 0f), 0.03f, 8.8f, 6.8f, 4, Rgb(0.48f, 0.29f, 0.08f), Rgb(0.56f, 0.35f, 0.10f))
        glow.addSurfaceDab(origin + Vec3(1.55f, 0.09f, 4.2f), Vec3.UP, Vec3(0f, 0f, 1f), 0.04f, 4.4f, 5.0f, 5, Rgb(0.70f, 0.45f, 0.14f), Rgb(0.76f, 0.49f, 0.16f))
        // Subtle warm glow pool resting right on the hearth rug in front of the fire
        glow.addSurfaceDab(origin + Vec3(-1.45f, 0.075f, 0.05f), Vec3.UP, Vec3(1f, 0f, 0f), 0.015f, 2.8f, 2.6f, 4, Rgb(0.42f, 0.18f, 0.04f), Rgb(0.54f, 0.24f, 0.06f))

        val chimneyTop = origin + Vec3(-3.65f, 5.15f, 0f)
        return CabinMeshes(
            solid = solid,
            strokes = strokes,
            translucentFrost = frost,
            additiveGlow = glow,
            catSolid = catSolid,
            catStrokes = catStrokes,
            catPivot = catPivot,
            fireCenter = firePos,
            chimneyTop = chimneyTop,
            mugSteamOrigin = mugSteamOrigin,
            candlePositions = dynamicCandles,
        )
    }
}
