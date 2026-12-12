// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.scene

import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Builds the museum-grade cobalt-blue cloaked wanderer with wide-brimmed painter's hat,
 * layered woven traveler's scarf/collar, pleated flowing impasto cloak (pivoted at shoulders for
 * organic walking sway), and wrought-iron brass lantern with multi-layered candle core & soft
 * four-ring radial glow halo (Aurora mode).
 * Local origin `(0, 0, 0)` sits at the wanderer's boots facing `-Z` (North).
 */
object WandererBuilder {

    val CLOAK_PIVOT = Vec3(0f, 1.49f, 0f)
    val LANTERN_LOCAL_POS = Vec3(0.56f, 1.06f, -0.22f)

    data class WandererMeshes(
        val solidBody: StrokeMeshBuilder,
        val impastoDabs: StrokeMeshBuilder,
        /** Cloak meshes authored relative to [CLOAK_PIVOT] so hem gently sways in rhythm while walking. */
        val cloakSolid: StrokeMeshBuilder,
        val cloakDabs: StrokeMeshBuilder,
        /** Lantern candle core + 4-layer radial halo authored relative to [LANTERN_LOCAL_POS] (zero pivot drift!). */
        val lanternGlow: StrokeMeshBuilder?,
        /** Moving golden snow pool resting cleanly on the snow beneath the lantern (stays grounded during flame pulse). */
        val lanternSnowPool: StrokeMeshBuilder?,
        val shadowPatch: StrokeMeshBuilder,
    )

    private data class PaletteSet(
        val cloak: Array<Rgb>,
        val scarf: Array<Rgb>,
        val hat: Array<Rgb>,
        val hatBand: Array<Rgb>,
        val trousers: Array<Rgb>,
        val boots: Array<Rgb>,
        val shirt: Array<Rgb>,
        val skin: Array<Rgb>,
        val ownCloak: Rgb,
        val ownScarf: Rgb,
        val ownHat: Rgb,
    )

    private val AUTUMN_PAL = PaletteSet(
        cloak = arrayOf(Rgb(0.26f, 0.53f, 0.78f), Rgb(0.11f, 0.27f, 0.54f), Rgb(0.065f, 0.105f, 0.31f)),
        scarf = arrayOf(Rgb(0.96f, 0.62f, 0.22f), Rgb(0.76f, 0.34f, 0.14f), Rgb(0.36f, 0.14f, 0.12f)),
        hat = arrayOf(Rgb(1.00f, 0.89f, 0.54f), Rgb(0.82f, 0.63f, 0.32f), Rgb(0.45f, 0.34f, 0.27f)),
        hatBand = arrayOf(Rgb(0.84f, 0.22f, 0.14f), Rgb(0.54f, 0.11f, 0.10f), Rgb(0.24f, 0.05f, 0.08f)),
        trousers = arrayOf(Rgb(0.60f, 0.42f, 0.27f), Rgb(0.36f, 0.25f, 0.20f), Rgb(0.18f, 0.13f, 0.18f)),
        boots = arrayOf(Rgb(0.48f, 0.30f, 0.18f), Rgb(0.25f, 0.16f, 0.13f), Rgb(0.12f, 0.08f, 0.12f)),
        shirt = arrayOf(Rgb(0.97f, 0.88f, 0.68f), Rgb(0.64f, 0.54f, 0.45f), Rgb(0.29f, 0.25f, 0.32f)),
        skin = arrayOf(Rgb(1.00f, 0.78f, 0.58f), Rgb(0.76f, 0.51f, 0.39f), Rgb(0.40f, 0.26f, 0.28f)),
        ownCloak = Rgb(0.24f, 0.50f, 0.74f),
        ownScarf = Rgb(0.94f, 0.58f, 0.22f),
        ownHat = Rgb(1.00f, 0.88f, 0.52f),
    )

    private val AURORA_PAL = PaletteSet(
        cloak = arrayOf(Rgb(0.22f, 0.45f, 0.64f), Rgb(0.075f, 0.18f, 0.35f), Rgb(0.024f, 0.06f, 0.16f)),
        scarf = arrayOf(Rgb(0.88f, 0.58f, 0.26f), Rgb(0.50f, 0.26f, 0.14f), Rgb(0.18f, 0.09f, 0.11f)),
        hat = arrayOf(Rgb(0.42f, 0.48f, 0.46f), Rgb(0.18f, 0.21f, 0.24f), Rgb(0.06f, 0.075f, 0.11f)),
        hatBand = arrayOf(Rgb(0.76f, 0.56f, 0.24f), Rgb(0.38f, 0.24f, 0.12f), Rgb(0.14f, 0.09f, 0.08f)),
        trousers = arrayOf(Rgb(0.26f, 0.28f, 0.30f), Rgb(0.12f, 0.13f, 0.17f), Rgb(0.05f, 0.055f, 0.09f)),
        boots = arrayOf(Rgb(0.20f, 0.18f, 0.17f), Rgb(0.09f, 0.08f, 0.09f), Rgb(0.04f, 0.035f, 0.05f)),
        shirt = arrayOf(Rgb(0.38f, 0.45f, 0.50f), Rgb(0.15f, 0.20f, 0.27f), Rgb(0.055f, 0.08f, 0.13f)),
        skin = arrayOf(Rgb(0.60f, 0.53f, 0.50f), Rgb(0.30f, 0.25f, 0.27f), Rgb(0.12f, 0.10f, 0.14f)),
        ownCloak = Rgb(0.16f, 0.32f, 0.54f),
        ownScarf = Rgb(0.88f, 0.54f, 0.24f),
        ownHat = Rgb(0.85f, 0.72f, 0.42f),
    )

    fun build(sceneId: SceneId): WandererMeshes {
        val isAurora = sceneId == SceneId.AURORA
        val pal = if (isAurora) AURORA_PAL else AUTUMN_PAL
        val atm = if (isAurora) Atmosphere.AURORA else Atmosphere.AUTUMN
        val sun = atm.sunDir
        val lampLocal = LANTERN_LOCAL_POS
        val rng = LcgRng(if (isAurora) 7171L else 8282L)

        fun shade(p: Array<Rgb>, own: Rgb, pos: Vec3, nrm: Vec3, rand: Float): Rgb {
            val lit = clamp01(nrm.dot(sun) * 0.85f + 0.42f)
            var c = OilColor.paint3(p[0], p[1], p[2], lit, rand)
            c += atm.bounce * (max(-nrm.y, 0f) * (1f - lit))
            c = c.mix(c * Rgb(0.86f, 0.92f, 1.18f), (1f - lit) * max(nrm.y, 0f) * 0.6f)
            if (isAurora) {
                val lk = OilColor.lampAt(pos, nrm, lampLocal, 1.22f)
                c += own * atm.lampCol * lk
            }
            return OilColor.varnish(c)
        }

        val solid = StrokeMeshBuilder(768)
        val dabs = StrokeMeshBuilder(768)
        val cloakSolid = StrokeMeshBuilder(512)
        val cloakDabs = StrokeMeshBuilder(640)

        // 1. Boots & Trousers (legs planted slightly apart, natural traveler's stride)
        for (side in floatArrayOf(-0.13f, 0.13f)) {
            val legPts = listOf(
                Vec3(side * 1.1f, 0.04f, 0.02f),
                Vec3(side * 1.04f, 0.45f, 0.0f),
                Vec3(side * 0.85f, 0.88f, -0.01f),
            )
            val legR = listOf(0.068f, 0.075f, 0.095f)
            solid.addTube(legPts, legR, 8) { wp, wn, t, _ ->
                if (t < 0.24f) shade(pal.boots, Rgb(0.35f, 0.22f, 0.14f), wp, wn, 0.45f)
                else shade(pal.trousers, Rgb(0.45f, 0.32f, 0.20f), wp, wn, 0.5f)
            }
            solid.addBox(Vec3(side * 1.1f, 0.055f, -0.04f), 0.11f, 0.11f, 0.22f) { wp, wn ->
                shade(pal.boots, Rgb(0.35f, 0.22f, 0.14f), wp, wn, 0.4f)
            }
            repeat(30) {
                val t = rng.nextFloat()
                val ang = rng.nextFloat() * TAU
                val y = 0.08f + t * 0.78f
                val rad = lerp(0.07f, 0.095f, t)
                val cx = side * lerp(1.1f, 0.85f, t) + cos(ang) * rad
                val cz = sin(ang) * rad
                val pos = Vec3(cx, y, cz)
                val n = Vec3(cos(ang), 0.08f, sin(ang)).normalized()
                val baseC = if (y < 0.24f) shade(pal.boots, Rgb(0.35f, 0.22f, 0.14f), pos, n, rng.nextFloat())
                else shade(pal.trousers, Rgb(0.45f, 0.32f, 0.20f), pos, n, rng.nextFloat())
                val c1 = OilColor.jitter(baseC, rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.38f)
                dabs.addSurfaceDab(
                    pos = pos, surfaceNormal = n, dirHint = Vec3(0f, 1f, 0f),
                    heightOffset = 0.015f, width = 0.062f, length = 0.155f,
                    cell = if (rng.nextFloat() > 0.35f) rng.nextInt(3) else 6,
                    c1 = c1, c2 = (c1 * 1.22f).clamp01Rgb(),
                    flipU = rng.nextFloat() > 0.5f,
                )
            }
        }

        // 2. Torso, Woven Traveler's Scarf Collar, Head & Painterly Hair/Neck Detail
        solid.addTube(
            listOf(Vec3(0f, 0.85f, 0f), Vec3(0f, 1.22f, 0f), Vec3(0f, 1.50f, 0f)),
            listOf(0.15f, 0.19f, 0.17f), 10,
        ) { wp, wn, _, _ -> shade(pal.shirt, Rgb(0.8f, 0.72f, 0.56f), wp, wn, 0.5f) }

        // Sculpted layered scarf & shoulder mantle collar bridging shoulders to neck seamlessly!
        val scarfPts = ArrayList<Vec3>(19)
        val scarfR = ArrayList<Float>(19)
        for (i in 0..18) {
            val a = i / 18f * TAU
            val radX = 0.185f + 0.015f * sin(a * 3f)
            val radZ = 0.155f + 0.012f * cos(a * 2f)
            val y = 1.515f + 0.025f * cos(a)
            scarfPts.add(Vec3(sin(a) * radX, y, cos(a) * radZ))
            scarfR.add(0.062f + 0.010f * sin(a * 2f))
        }
        solid.addTube(scarfPts, scarfR, 8) { wp, wn, _, _ ->
            shade(pal.scarf, pal.ownScarf, wp, wn, 0.45f) * 0.92f
        }
        // Rich impasto brushwork wrapping around the woven scarf + trailing scarf tail over back-left shoulder!
        repeat(64) { i ->
            val a = (i / 64f) * TAU + (rng.nextFloat() - 0.5f) * 0.12f
            val radX = 0.215f
            val radZ = 0.182f
            val pos = Vec3(sin(a) * radX, 1.515f + (rng.nextFloat() - 0.5f) * 0.075f, cos(a) * radZ)
            val n = Vec3(sin(a), 0.35f, cos(a)).normalized()
            val tangent = Vec3(cos(a), 0.12f, -sin(a)).normalized()
            val c0 = shade(pal.scarf, pal.ownScarf, pos, n, rng.nextFloat())
            val c1 = OilColor.jitter(c0, rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.32f)
            dabs.addSurfaceDab(
                pos, n, tangent, 0.015f,
                width = 0.060f + 0.022f * rng.nextFloat(),
                length = 0.125f + 0.045f * rng.nextFloat(),
                cell = if (i % 3 == 0) 1 else (i % 3),
                c1 = c1, c2 = (c1 * 1.24f).clamp01Rgb(),
                flipU = rng.nextFloat() > 0.5f,
            )
        }
        // Trailing painterly scarf ribbon fluttering over the left shoulder back
        for (k in 0 until 8) {
            val t = k / 7f
            val p = Vec3(-0.18f - t * 0.09f, 1.46f - t * 0.44f, 0.20f + t * 0.11f)
            val n = Vec3(-0.35f, 0.15f, 0.92f).normalized()
            val dir = Vec3(-0.18f, -1f, 0.22f).normalized()
            val c0 = shade(pal.scarf, pal.ownScarf, p, n, rng.nextFloat())
            val c1 = OilColor.jitter(c0, rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.28f)
            cloakDabs.addSurfaceDab(
                p - CLOAK_PIVOT, n, dir, 0.026f,
                width = 0.095f * (1f - 0.22f * t),
                length = 0.15f,
                cell = if (k == 7) 2 else 0,
                c1 = c1, c2 = (c1 * 1.22f).clamp01Rgb(),
            )
        }

        // Head with painterly brushstrokes so neck/nape never looks like a bare smooth ball
        solid.addSphere(Vec3(0f, 1.66f, 0f), 0.112f, 10, 14) { wp, wn ->
            shade(pal.skin, Rgb(0.85f, 0.62f, 0.46f), wp, wn, 0.5f)
        }
        // Soft painterly chestnut-umber hair tufts tucked under the rear hat brim
        val hairPal = if (isAurora) {
            arrayOf(Rgb(0.24f, 0.18f, 0.15f), Rgb(0.11f, 0.08f, 0.09f), Rgb(0.04f, 0.03f, 0.05f))
        } else {
            arrayOf(Rgb(0.46f, 0.28f, 0.16f), Rgb(0.24f, 0.14f, 0.10f), Rgb(0.10f, 0.06f, 0.08f))
        }
        repeat(24) { i ->
            val a = -1.65f + (i / 23f) * 3.30f // back & sides (+Z)
            val pos = Vec3(sin(a) * 0.112f, 1.64f + (rng.nextFloat() - 0.5f) * 0.05f, cos(a) * 0.112f)
            val n = Vec3(sin(a), 0.1f, cos(a)).normalized()
            val c0 = shade(hairPal, Rgb(0.35f, 0.22f, 0.14f), pos, n, rng.nextFloat())
            dabs.addSurfaceDab(pos, n, Vec3(0f, -1f, 0.15f).normalized(), 0.012f, 0.042f, 0.095f, 6, c0, (c0 * 1.18f).clamp01Rgb())
        }

        // 3. Extended Right Arm & Sculpted Wrought-Iron Brass Lantern (Aurora only)
        if (isAurora) {
            val armPts = listOf(
                Vec3(0.20f, 1.44f, 0.0f),
                Vec3(0.38f, 1.32f, -0.09f),
                Vec3(0.55f, 1.24f, -0.22f),
            )
            solid.addTube(armPts, listOf(0.064f, 0.054f, 0.045f), 8) { wp, wn, t, _ ->
                if (t > 0.85f) shade(pal.skin, Rgb(0.85f, 0.62f, 0.46f), wp, wn, 0.5f)
                else shade(pal.shirt, Rgb(0.8f, 0.72f, 0.56f), wp, wn, 0.5f)
            }
            val darkIron = Rgb(0.055f, 0.048f, 0.052f)
            val warmBrass = Rgb(0.54f, 0.36f, 0.13f)
            val glassCol = Rgb(1.0f, 0.87f, 0.48f)
            // Tapered glowing lantern glass cylinder
            solid.addTube(
                listOf(lampLocal + Vec3(0f, -0.075f, 0f), lampLocal + Vec3(0f, 0.075f, 0f)),
                listOf(0.058f, 0.050f), 8,
            ) { _, _, t, _ -> glassCol * lerp(0.95f, 1.12f, t) }
            // Stepped brass & iron lantern hood + chimney vent + bottom bezel
            solid.addBox(lampLocal + Vec3(0f, 0.094f, 0f), 0.14f, 0.028f, 0.14f) { _, _ -> darkIron }
            solid.addBox(lampLocal + Vec3(0f, 0.122f, 0f), 0.092f, 0.032f, 0.092f) { _, _ -> warmBrass }
            solid.addBox(lampLocal + Vec3(0f, -0.088f, 0f), 0.138f, 0.026f, 0.138f) { _, _ -> darkIron }
            solid.addBox(lampLocal + Vec3(0f, -0.106f, 0f), 0.098f, 0.018f, 0.098f) { _, _ -> warmBrass }
            // 4 fine wrought-iron corner ribs
            for (k in 0 until 4) {
                val a = k * (PI.toFloat() * 0.5f) + 0.785f
                solid.addBox(
                    lampLocal + Vec3(cos(a) * 0.060f, 0f, sin(a) * 0.060f),
                    0.010f, 0.175f, 0.010f,
                ) { _, _ -> darkIron }
            }
            // Arched carrying bail handle up to hand
            solid.addTube(
                listOf(
                    lampLocal + Vec3(-0.048f, 0.11f, 0f),
                    lampLocal + Vec3(-0.032f, 0.185f, 0f),
                    lampLocal + Vec3(0f, 0.21f, 0f),
                    lampLocal + Vec3(0.032f, 0.185f, 0f),
                    lampLocal + Vec3(0.048f, 0.11f, 0f),
                ),
                listOf(0.008f, 0.008f, 0.009f, 0.008f, 0.008f),
                6,
            ) { _, _, _, _ -> darkIron }
        }

        // 4. Sculpted Cobalt-Blue Flowing Cloak (24x16 multi-pleat drape + 380 rich layered impasto strokes!)
        // Authored relative to CLOAK_PIVOT so the entire cloak sways organically during walking!
        val cols = 24
        val rows = 16
        val cloakPts = Array(rows) { Array(cols) { Vec3.ZERO } }
        val cloakNrm = Array(rows) { Array(cols) { Vec3.UP } }
        for (r in 0 until rows) {
            val rf = r.toFloat() / (rows - 1)
            val spread = 1f + 0.064f * r + 0.06f * rf * rf
            val y = 1.49f - rf * 1.09f
            for (c in 0 until cols) {
                val u = c.toFloat() / (cols - 1)
                val ang = (u * 2f - 1f) * 2.40f // open in front (-Z), draped generously over back (+Z)
                // Multi-harmonic sculptural velvet pleats deepening toward the flowing hem
                val fold = (sin(ang * 5.0f + rf * 1.5f) * 0.026f + sin(ang * 9.0f - rf * 2.2f) * 0.011f) * (0.25f + 0.85f * rf)
                val hemRipple = if (rf > 0.72f) sin(ang * 6.0f + 0.6f) * 0.025f * ((rf - 0.72f) / 0.28f) else 0f
                val windPush = rf * rf * 0.16f
                val x = sin(ang) * (0.248f * spread + fold) + windPush * 0.34f
                val z = cos(ang) * (0.188f * spread + fold) + windPush * 0.68f
                cloakPts[r][c] = Vec3(x, y + hemRipple, z)
            }
        }
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val pL = cloakPts[r][(c - 1).coerceAtLeast(0)]
                val pR = cloakPts[r][(c + 1).coerceAtMost(cols - 1)]
                val pU = cloakPts[(r - 1).coerceAtLeast(0)][c]
                val pD = cloakPts[(r + 1).coerceAtMost(rows - 1)][c]
                cloakNrm[r][c] = ((pD - pU) cross (pR - pL)).normalized()
            }
        }
        val cloakBaseVert = cloakSolid.vertexCount
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val wp = cloakPts[r][c]
                val wn = cloakNrm[r][c]
                val lp = wp - CLOAK_PIVOT
                val col = shade(pal.cloak, pal.ownCloak, wp, wn, 0.5f) * 0.88f
                cloakSolid.addVertex(lp.x, lp.y, lp.z, wn.x, wn.y, wn.z, c.toFloat() / (cols - 1), r.toFloat() / (rows - 1), col)
            }
        }
        for (r in 0 until rows - 1) {
            for (c in 0 until cols - 1) {
                val a = cloakBaseVert + r * cols + c
                val b = a + 1
                val d = a + cols
                val e = d + 1
                cloakSolid.addQuadIndices(a, d, e, b)
            }
        }
        // Layered vertical cobalt-to-ultramarine impasto brushstrokes following the sculpted cloak pleats
        for (r in 0 until rows - 1) {
            val rf = r.toFloat() / (rows - 1)
            for (c in 0 until cols - 1) {
                val p00 = cloakPts[r][c]
                val p10 = cloakPts[r][c + 1]
                val p01 = cloakPts[r + 1][c]
                val p11 = cloakPts[r + 1][c + 1]
                val mid = (p00 + p10 + p01 + p11) * 0.25f
                val down = (p01 - p00).normalized()
                val wn = cloakNrm[r][c]
                val rv = OilHash.hash4((r * cols + c) * 1.9f + 7f)
                var baseC = shade(pal.cloak, pal.ownCloak, mid, wn, rv.x)
                // Subtle golden / aurora-cyan painterly rim highlight along shoulder crest & lower hem pleats
                if (rf < 0.14f || rf > 0.84f) {
                    val accent = if (isAurora) Rgb(0.06f, 0.22f, 0.24f) else Rgb(0.18f, 0.13f, 0.03f)
                    baseC = (baseC + accent * (0.35f + 0.35f * rv.y)).clamp01Rgb()
                }
                val c1 = OilColor.jitter(baseC, rv.y, rv.z, rv.w, 0.36f)
                val c2 = (c1 * 1.30f + Rgb(0f, 0.022f, 0.048f)).clamp01Rgb()
                val cellChoice = when {
                    rv.w < 0.36f -> 0
                    rv.w < 0.62f -> 1 // palette knife crease highlight
                    rv.w < 0.82f -> 2 // dry-brush vertical pleat texture
                    else -> 6 // fine silk drapery line
                }
                cloakDabs.addSurfaceDab(
                    pos = mid - CLOAK_PIVOT, surfaceNormal = wn, dirHint = down,
                    heightOffset = 0.020f + 0.006f * rv.z,
                    width = lerp(0.088f, 0.118f, rf) * (0.82f + 0.34f * rv.y),
                    length = 0.185f * (0.84f + 0.34f * rv.z),
                    cell = cellChoice,
                    c1 = c1, c2 = c2, flipU = rv.x > 0.5f,
                )
            }
        }

        // 5. Wide-Brimmed Painter's Hat + Contrasting Hatband Ribbon + Swirling Impasto Brushwork
        val hatProfile = arrayOf(
            0.00f to 0.155f, 0.055f to 0.146f, 0.10f to 0.112f, 0.125f to 0.05f,
            0.136f to 0.00f, 0.225f to -0.034f, 0.315f to -0.074f, 0.395f to -0.106f,
        )
        val hatCenter = Vec3(0f, 1.79f, 0.01f)
        val hatSegs = 24
        val hatStart = solid.vertexCount
        for ((ringIdx, pair) in hatProfile.withIndex()) {
            val (rad, dy) = pair
            for (s in 0 until hatSegs) {
                val a = s.toFloat() / hatSegs * TAU
                val brimWave = if (ringIdx >= 5) sin(a * 2f + 0.5f) * 0.014f * (ringIdx - 4) * 0.35f else 0f
                val wp = Vec3(hatCenter.x + cos(a) * rad, hatCenter.y + dy + brimWave, hatCenter.z + sin(a) * rad)
                val wn = Vec3(cos(a) * 0.45f, 0.9f, sin(a) * 0.45f).normalized()
                val isBand = ringIdx == 3 || ringIdx == 4
                val c = if (isBand) shade(pal.hatBand, pal.ownHat, wp, wn, 0.45f)
                else shade(pal.hat, pal.ownHat, wp, wn, 0.5f) * 0.92f
                solid.addVertex(wp.x, wp.y, wp.z, wn.x, wn.y, wn.z, s.toFloat() / hatSegs, rad / 0.395f, c)
            }
        }
        for (ring in 0 until hatProfile.size - 1) {
            for (s in 0 until hatSegs) {
                val a = hatStart + ring * hatSegs + s
                val b = hatStart + ring * hatSegs + (s + 1) % hatSegs
                val c = a + hatSegs
                val d = b + hatSegs
                solid.addQuadIndices(a, c, d, b)
            }
        }
        repeat(240) { i ->
            val ang = (i * 2.399963f) % TAU
            val onBrim = (i % 3) != 0
            val frac = (i * 0.618034f) % 1f
            val rad = if (onBrim) 0.145f + 0.235f * frac else 0.03f + 0.095f * frac
            val dy = if (onBrim) -(rad - 0.125f) * 0.42f + sin(ang * 2f + 0.5f) * 0.012f * frac else 0.155f - rad * 0.6f
            val pos = Vec3(hatCenter.x + cos(ang) * rad, hatCenter.y + dy + 0.01f, hatCenter.z + sin(ang) * rad)
            val wn = if (onBrim) Vec3(cos(ang) * 0.45f, 1f, sin(ang) * 0.45f).normalized()
            else Vec3(cos(ang) * 0.7f, 0.7f, sin(ang) * 0.7f).normalized()
            val dir = Vec3(-sin(ang), 0f, cos(ang))
            val rv = OilHash.hash4(i * 3.7f + 1f)
            val c1 = OilColor.jitter(shade(pal.hat, pal.ownHat, pos, wn, rv.x), rv.y, rv.z, rv.w, 0.36f)
            dabs.addSurfaceDab(
                pos = pos, surfaceNormal = wn, dirHint = dir,
                heightOffset = 0.015f,
                width = 0.068f * (0.8f + 0.4f * rv.y),
                length = 0.155f * (0.8f + 0.4f * rv.z),
                cell = if (rv.w < 0.5f) 3 else 7,
                c1 = c1, c2 = (c1 * 1.25f).clamp01Rgb(),
            )
        }
        // Contrasting impasto ribbon strokes circling the hat crown base
        repeat(24) { i ->
            val ang = i / 24f * TAU
            val pos = Vec3(hatCenter.x + cos(ang) * 0.138f, hatCenter.y + 0.022f, hatCenter.z + sin(ang) * 0.138f)
            val wn = Vec3(cos(ang), 0.25f, sin(ang)).normalized()
            val dir = Vec3(-sin(ang), 0f, cos(ang))
            val c1 = shade(pal.hatBand, pal.ownHat, pos, wn, rng.nextFloat())
            dabs.addSurfaceDab(pos, wn, dir, 0.012f, 0.036f, 0.095f, 1, c1, (c1 * 1.2f).clamp01Rgb())
        }

        // 6. Pivoted 4-Layer Candle Core & Soft Halo (at LANTERN_LOCAL_POS) + Ground Snow Pool (Aurora only)
        val lanternGlow = if (isAurora) {
            StrokeMeshBuilder(72).apply {
                // Layer 1: Incandescent white-gold candle wick core (2 crossed teardrop tongues)
                val coreC1 = Rgb(1.0f, 0.96f, 0.74f) * 1.15f
                val coreC2 = Rgb(1.0f, 0.76f, 0.26f) * 0.92f
                addDab(Vec3(0f, -0.01f, 0f), Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0.075f, 0.145f, 4, coreC1, coreC2)
                addDab(Vec3(0f, -0.01f, 0f), Vec3.UP, Vec3.FORWARD, Vec3.RIGHT, 0.075f, 0.145f, 5, coreC1, coreC2)
                // Layer 2: Inner amber lantern glass glow
                val innerC = Rgb(1.0f, 0.78f, 0.34f) * 0.62f
                addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0.24f, 0.28f, 4, innerC, innerC * 1.15f)
                addDab(Vec3.ZERO, Vec3.UP, Vec3.FORWARD, Vec3.RIGHT, 0.24f, 0.28f, 5, innerC, innerC * 1.15f)
                // Layer 3: Mid warm honey halo + subtle star sparkle cross
                val midC = Rgb(1.0f, 0.64f, 0.22f) * 0.34f
                addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0.56f, 0.56f, 6, midC, midC)
                addDab(Vec3.ZERO, Vec3.UP, Vec3.FORWARD, Vec3.RIGHT, 0.56f, 0.56f, 6, midC, midC)
                // Layer 4: Outer velvety atmospheric lantern aura (12 crossed soft strokes around wick)
                repeat(12) { id ->
                    val r = OilHash.hash4(id * 7.3f + 2f)
                    val a = r.x * TAU
                    val outDir = Vec3(cos(a), (r.y - 0.45f) * 1.4f, sin(a)).normalized()
                    val p = outDir * (0.08f + 0.24f * r.z)
                    val c = Rgb(1.0f, 0.58f, 0.18f) * (0.20f / (1f + 2.0f * r.z))
                    val sz = 0.32f + 0.34f * r.w
                    val across = (outDir cross Vec3.FORWARD).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                    val nrm = (across cross outDir).normalized()
                    addDab(p, outDir, across, nrm, sz, sz * 1.15f, 4 + (id % 2), c, (c * 1.18f).clamp01Rgb())
                    addDab(p, outDir, nrm, across, sz, sz * 1.15f, 5 - (id % 2), c, (c * 1.18f).clamp01Rgb())
                }
            }
        } else null

        val lanternSnowPool = if (isAurora) {
            StrokeMeshBuilder(8).apply {
                // Warm golden-amber snow pool moving dynamically under the wanderer's lantern!
                val poolCenter = Vec3(0.45f, 0.08f, -0.15f)
                addSurfaceDab(poolCenter, Vec3.UP, Vec3(1f, 0f, 0f), 0.02f, 6.4f, 6.4f, 4, Rgb(0.46f, 0.27f, 0.07f), Rgb(0.52f, 0.31f, 0.09f))
                addSurfaceDab(poolCenter, Vec3.UP, Vec3(0f, 0f, 1f), 0.035f, 3.8f, 3.8f, 5, Rgb(0.60f, 0.38f, 0.11f), Rgb(0.68f, 0.44f, 0.14f))
                addSurfaceDab(poolCenter, Vec3.UP, Vec3(0.7f, 0f, 0.7f), 0.05f, 2.0f, 2.0f, 4, Rgb(0.76f, 0.52f, 0.18f), Rgb(0.84f, 0.58f, 0.22f))
            }
        } else null

        // 7. Soft plum/indigo shadow glaze patch under the wanderer's boots
        val shadow = StrokeMeshBuilder(24).apply {
            val sunFlat = Vec3(-sun.x, 0f, -sun.z).normalized()
            val side = Vec3(-sunFlat.z, 0f, sunFlat.x)
            val shadeC = if (isAurora) Rgb(0.03f, 0.06f, 0.16f) else Rgb(0.18f, 0.11f, 0.17f)
            repeat(12) { i ->
                val t = i / 11f
                val p = sunFlat * (t * 2.1f) + side * ((rng.nextFloat() - 0.5f) * 0.35f) + Vec3(0f, 0.05f + i * 0.002f, 0f)
                addSurfaceDab(
                    pos = p, surfaceNormal = Vec3.UP, dirHint = sunFlat, heightOffset = 0.02f,
                    width = lerp(0.55f, 0.35f, t), length = 0.72f, cell = 4 + (i % 2),
                    c1 = shadeC, c2 = shadeC * 1.15f,
                )
            }
        }

        return WandererMeshes(solid, dabs, cloakSolid, cloakDabs, lanternGlow, lanternSnowPool, shadow)
    }
}
