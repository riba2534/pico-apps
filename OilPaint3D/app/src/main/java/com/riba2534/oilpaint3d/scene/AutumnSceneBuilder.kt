// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.scene

import com.riba2534.oilpaint3d.interaction.AutumnVortexState
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.PaintArchive
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Prepares the complete 3D living-oil-painting Autumn Wood world off the main thread.
 * Ported faithfully from `main-DMghWsEL.js`: winding forest trail, dappled golden sunbeams &
 * violet-plum shadows, 4 tree species (beech/oak, white birch with black scars, ancient oak,
 * crimson maple) + Hero Clearing Oak, 3D impasto bark sheaths, lush backlit autumn canopies,
 * dense leaf-litter carpet, arched fern & grass clumps, volumetric sunbeam god-ray shafts,
 * animated swirling falling leaves, and the cobalt-cloaked straw-hat wanderer.
 */
object AutumnSceneBuilder {

    const val SKY_RADIUS = 520f

    data class FallingLeafSeed(
        val rx: Float, val ry: Float, val rz: Float, val rw: Float,
        val qx: Float, val qy: Float, val qz: Float, val qw: Float,
    )

    data class BirdSeed(
        val cx: Float, val cz: Float,
        val rx: Float, val rz: Float,
        val baseY: Float, val bobAmp: Float,
        val speed: Float, val phase: Float,
        val scale: Float, val highFlock: Boolean,
        val colorKind: Int,
    )

    data class StreamDriftSeed(
        val u0: Float, val lateral: Float, val speed: Float,
        val seed: Float, val size: Float, val kind: Int,
    )

    class Prepared(
        val terrain: AutumnTerrain,
        val skyDome: StrokeMeshBuilder,
        val terrainMesh: StrokeMeshBuilder,
        val leafCarpetStrokes: StrokeMeshBuilder,
        val fernGrassStrokes: StrokeMeshBuilder,
        val trunksSolid: StrokeMeshBuilder,
        val barkStrokes: StrokeMeshBuilder,
        val canopyStrokes: StrokeMeshBuilder,
        val streamBridgeSolid: StrokeMeshBuilder,
        val streamBridgeStrokes: StrokeMeshBuilder,
        val ecologySolid: StrokeMeshBuilder,
        val ecologyStrokes: StrokeMeshBuilder,
        val sunbeamShafts: StrokeMeshBuilder,
        val fallingLeavesDynamic: StrokeMeshBuilder,
        val livingStreamBirdsDynamic: StrokeMeshBuilder,
        val sunbeamDustDynamic: StrokeMeshBuilder,
        val wanderer: WandererBuilder.WandererMeshes,
        val leafSeeds: List<FallingLeafSeed>,
        val birdSeeds: List<BirdSeed>,
        val streamDriftSeeds: List<StreamDriftSeed>,
        val dustSeeds: List<FallingLeafSeed>,
    )

    suspend fun prepare(archive: PaintArchive = PaintArchive(), onProgress: (Float, String) -> Unit = { _, _ -> }): Prepared = coroutineScope {
        onProgress(0.06f, "铺陈金秋林径地形与清溪河床 · Laying the ground")
        val terrain = AutumnTerrain(gridSize = 193, archive = archive)
        val noise = NoiseTable.shared
        val sun = Atmosphere.AUTUMN.sunDir
        val spawn = terrain.spawn
        val focusY = spawn.y

        onProgress(0.24f, "并行绘制 4K 晨雾天空、清溪木桥、四类秋林、微距花菇与金色光柱 · Growing the wood")
        val terrainMeshDef = async(Dispatchers.Default) { archive.mesh("autumn_terrainMesh") { buildTerrainGrid(terrain, steps = 148) } }
        val leafCarpetDef = async(Dispatchers.Default) { archive.mesh("autumn_leafCarpet") { buildLeafCarpet(terrain, noise, sun, focusY) } }
        val fernGrassDef = async(Dispatchers.Default) { archive.mesh("autumn_fernGrass") { buildFernsAndGrass(terrain, noise, focusY) } }
        val forestDef = async(Dispatchers.Default) { archive.triple("autumn_forest") { buildForest(terrain, sun, focusY) } }
        val streamBridgeDef = async(Dispatchers.Default) { archive.pair("autumn_streamBridge") { buildStreamAndBridge(terrain, sun, focusY) } }
        val ecologyDef = async(Dispatchers.Default) { archive.pair("autumn_ecology") { buildMacroForestEcology(terrain, sun, focusY) } }
        val sunbeamsDef = async(Dispatchers.Default) { archive.mesh("autumn_sunbeams") { buildVolumetricSunbeams(terrain, sun) } }
        val wandererDef = async(Dispatchers.Default) { WandererBuilder.build(SceneId.AUTUMN) }

        val skyDome = StrokeMeshBuilder(2600).apply {
            addSphere(Vec3.ZERO, SKY_RADIUS, rings = 36, segments = 72, inward = true)
        }
        val leafSeeds = List(750) { id ->
            val r = OilHash.hash4(id * 1.13f + 3f)
            val q = OilHash.hash4(id * 2.71f + 19f)
            FallingLeafSeed(r.x, r.y, r.z, r.w, q.x, q.y, q.z, q.w)
        }
        val fallingLeaves = StrokeMeshBuilder(leafSeeds.size)
        updateFallingLeaves(fallingLeaves, leafSeeds, terrain, eyePos = spawn, time = 0f, initial = true)

        val birdSeeds = buildBirdSeeds()
        val streamDriftSeeds = buildStreamDriftSeeds()
        val livingDyn = StrokeMeshBuilder(AUTUMN_LIVING_QUADS)
        updateLivingStreamAndBirds(livingDyn, birdSeeds, streamDriftSeeds, terrain, time = 0f, initial = true)

        val dustSeeds = List(SUNBEAM_DUST_COUNT + STREAM_CAUSTIC_COUNT) { id ->
            val r = OilHash.hash4(id * 1.97f + 41f)
            val q = OilHash.hash4(id * 3.11f + 7f)
            FallingLeafSeed(r.x, r.y, r.z, r.w, q.x, q.y, q.z, q.w)
        }
        val sunbeamDustDyn = StrokeMeshBuilder(AUTUMN_DUST_QUADS)
        updateSunbeamDustAndCaustics(sunbeamDustDyn, dustSeeds, terrain, eyePos = spawn, time = 0f, initial = true)

        val (trunksSolid, barkStrokes, canopyStrokes) = forestDef.await()
        val (streamBridgeSolid, streamBridgeStrokes) = streamBridgeDef.await()
        val (ecologySolid, ecologyStrokes) = ecologyDef.await()
        onProgress(0.96f, "笔触就绪 · First strokes")

        Prepared(
            terrain, skyDome, terrainMeshDef.await(),
            leafCarpetDef.await(), fernGrassDef.await(), trunksSolid, barkStrokes, canopyStrokes,
            streamBridgeSolid, streamBridgeStrokes, ecologySolid, ecologyStrokes,
            sunbeamsDef.await(), fallingLeaves, livingDyn, sunbeamDustDyn,
            wandererDef.await(), leafSeeds, birdSeeds, streamDriftSeeds, dustSeeds,
        )
    }

    private fun buildTerrainGrid(terrain: AutumnTerrain, steps: Int): StrokeMeshBuilder {
        val b = StrokeMeshBuilder((steps + 1) * (steps + 1) / 2)
        val ext = terrain.extent
        val white = Rgb(1f, 1f, 1f)
        for (iz in 0..steps) {
            val vz = iz.toFloat() / steps
            val z = -ext + vz * 2f * ext
            for (ix in 0..steps) {
                val ux = ix.toFloat() / steps
                val x = -ext + ux * 2f * ext
                val y = terrain.groundHeightAt(x, z) - 0.04f
                val n = terrain.normalAt(x, z)
                b.addVertex(x, y, z, n.x, n.y, n.z, ux, vz, white)
            }
        }
        val stride = steps + 1
        for (iz in 0 until steps) {
            for (ix in 0 until steps) {
                val a = iz * stride + ix
                val c = a + stride
                b.addQuadIndices(a, c, c + 1, a + 1)
            }
        }
        return b
    }

    private fun buildLeafCarpet(
        terrain: AutumnTerrain,
        noise: NoiseTable,
        sun: Vec3,
        focusY: Float,
    ): StrokeMeshBuilder {
        val b = StrokeMeshBuilder(49000)
        val spawn = terrain.spawn

        fun scatterCarpet(cx: Float, cz: Float, rx: Float, rz: Float, count: Int, sizeMin: Float, sizeMax: Float, seed: Long) {
            val rng = LcgRng(seed)
            repeat(count) { i ->
                val x = cx + (rng.nextFloat() * 2f - 1f) * rx
                val z = cz + (rng.nextFloat() * 2f - 1f) * rz
                if (abs(x) > terrain.extent - 4f || abs(z) > terrain.extent - 4f) return@repeat
                if (terrain.streamDistAt(x, z) < AutumnTerrain.STREAM_HALF_W + 0.15f) return@repeat
                if (terrain.isOnBridge(x, z)) return@repeat
                val y = terrain.groundHeightAt(x, z)
                val pos = Vec3(x, y, z)
                val n = terrain.normalAt(x, z)
                val land = terrain.landAt(x, z) // x=way, y=clearing, z=moss
                val r = OilHash.hash4(x * 1.7f, z * 1.7f, i * 0.05f + 1f)
                val q = OilHash.hash4(x + 31.7f, z + 11.0f, i * 0.09f + 11f)

                val lit = terrain.woodSunAt(x, y + 0.2f, z) * clamp01(n.dot(sun) * 2.4f)
                val patch = noise.r(x / 13f, z / 13f) * 1.9f + noise.g(x / 3.7f, z / 3.7f) * 0.5f
                val k1 = OilColor.litterKind(q.x, fract(patch + (q.z - 0.5f) * 0.3f), land.z, land.x)
                val k2 = OilColor.litterKind(q.z, fract(patch + 0.2f + (q.w - 0.5f) * 0.5f), land.z, land.x * 0.5f)
                var c1 = OilColor.paint3(OilColor.LIT_L[k1], OilColor.LIT_M[k1], OilColor.LIT_S[k1], lit, q.y)
                var c2 = OilColor.paint3(OilColor.LIT_L[k2], OilColor.LIT_M[k2], OilColor.LIT_S[k2], lit, q.w)

                if (r.z < land.y * 0.8f) {
                    c1 = OilColor.paint3(Rgb(0.96f, 0.82f, 0.32f), Rgb(0.64f, 0.52f, 0.18f), Rgb(0.22f, 0.19f, 0.19f), lit, q.y)
                }
                if (lit < 0.2f && q.w > 0.93f) {
                    c1 = Rgb(0.34f, 0.36f, 0.52f).mix(Rgb(0.20f, 0.17f, 0.26f), q.z)
                }
                val cd = terrain.corridorDistAt(x, z)
                c1 = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(c1, r.w, r.z, r.y, 0.45f), pos, cd, focusY))
                c2 = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(c2, q.w, q.z, q.y, 0.45f), pos, cd, focusY))

                val ang = (noise.a(x / 6.3f, z / 6.3f) * 1.2f + q.y * 0.8f) * TAU
                val dir = Vec3(cos(ang), 0f, sin(ang))
                val sz = lerp(sizeMin, sizeMax, rng.nextFloat())
                b.addSurfaceDab(
                    pos = pos, surfaceNormal = n, dirHint = dir,
                    heightOffset = 0.025f + 0.055f * q.z,
                    width = sz * (1.15f + 0.48f * r.z),
                    length = sz * (1.95f + 0.90f * r.w),
                    cell = (r.x * 8f).toInt().coerceIn(0, 7),
                    c1 = c1, c2 = c2, flipU = r.w > 0.5f, flipV = q.x > 0.5f,
                )
            }
        }

        // Ultra-dense unbroken foreground leaf carpet right around spawn & trail (zero bare dirt gaps!)
        scatterCarpet(spawn.x, spawn.z - 6f, 22f, 22f, count = 13500, sizeMin = 0.38f, sizeMax = 0.66f, seed = 1001L)
        // Blazing rich unbroken carpet across the entire sunlit Hero Oak clearing (ref/autumn_clearing.png!)
        scatterCarpet(AutumnTerrain.CLEARING.x, AutumnTerrain.CLEARING.z + 6f, 26f, 26f, count = 12000, sizeMin = 0.40f, sizeMax = 0.70f, seed = 1002L)
        // Dense overlapping bands along the entire winding woodland path (z = -90..90)
        var tz = -76f
        var idx = 0L
        while (tz <= 64f) {
            scatterCarpet(0f, tz, 34f, 28f, count = 3800, sizeMin = 0.48f, sizeMax = 0.84f, seed = 1100L + idx)
            tz += 28f
            idx++
        }
        return b
    }

    private fun buildFernsAndGrass(
        terrain: AutumnTerrain,
        noise: NoiseTable,
        focusY: Float,
    ): StrokeMeshBuilder {
        val b = StrokeMeshBuilder(13500)
        val rng = LcgRng(4051L)
        val wind = Atmosphere.AUTUMN.wind

        // Scatter 2,200 lush rosettes along trail edges & all across the sunlit Hero Oak clearing
        var clumps = 0
        var tries = 0
        while (clumps < 2200 && tries < 16000) {
            tries++
            val nearFocus = (tries % 3) != 0
            val x = if (nearFocus) {
                if (tries % 2 == 0) (rng.nextFloat() * 2f - 1f) * 28f else AutumnTerrain.CLEARING.x + (rng.nextFloat() * 2f - 1f) * 28f
            } else (rng.nextFloat() * 2f - 1f) * 48f
            val z = if (nearFocus) {
                if (tries % 2 == 0) terrain.spawn.z - 22f + rng.nextFloat() * 34f else AutumnTerrain.CLEARING.z + (rng.nextFloat() * 2f - 1f) * 28f
            } else -112f + rng.nextFloat() * 204f

            val land = terrain.landAt(x, z)
            if (terrain.streamDistAt(x, z) < AutumnTerrain.STREAM_HALF_W + 0.35f || terrain.isOnBridge(x, z)) continue
            val drift = smoothstep(0.42f, 0.68f, noise.a(x / 37f, z / 37f))
            val chance = max(0.08f + 0.80f * drift, land.y) * (1f - land.x * 0.92f)
            if (rng.nextFloat() > chance) continue

            val grass = rng.nextFloat() < max(land.y * 1.1f, 0.28f)
            val kind = fract(rng.nextFloat() * 3.7f + kotlin.math.floor(noise.r(x / 14f, z / 14f) * 3f) * 0.33f)
            val baseAng = rng.nextFloat() * TAU
            val blades = if (grass) 6 else 5
            clumps++

            val cd = terrain.corridorDistAt(x, z)
            for (sub in 0 until blades) {
                val f = OilHash.hash4(x + sub * 7.7f + 3.1f, z + sub * 5.3f, sub * 13f + 3f)
                val a = (sub + f.x) / blades * TAU + baseAng
                val fanX = cos(a); val fanZ = sin(a)
                val bx = x + fanX * (if (grass) 0.04f else 0.12f)
                val bz = z + fanZ * (if (grass) 0.04f else 0.12f)
                val by = terrain.groundHeightAt(bx, bz)
                val pos = Vec3(bx, by - 0.02f, bz)
                val lit = terrain.woodSunAt(bx, by + 0.3f, bz)

                val baseC = when {
                    grass -> OilColor.paint3(Rgb(1.00f, 0.88f, 0.42f), Rgb(0.76f, 0.58f, 0.20f), Rgb(0.28f, 0.24f, 0.18f), lit, f.w)
                    kind < 0.45f -> OilColor.paint3(Rgb(0.98f, 0.56f, 0.14f), Rgb(0.68f, 0.34f, 0.11f), Rgb(0.32f, 0.16f, 0.15f), lit, f.w)
                    kind < 0.75f -> OilColor.paint3(Rgb(1.00f, 0.82f, 0.22f), Rgb(0.72f, 0.52f, 0.14f), Rgb(0.32f, 0.24f, 0.15f), lit, f.w)
                    else -> OilColor.paint3(Rgb(0.68f, 0.78f, 0.22f), Rgb(0.34f, 0.46f, 0.15f), Rgb(0.13f, 0.22f, 0.16f), lit, f.w)
                }
                val j1 = OilColor.jitter(baseC, f.z, f.w, f.x, 0.52f)
                val c1 = OilColor.varnish(OilColor.autumnCorridorHaze(j1, pos, cd, focusY))
                val c2 = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(j1 * 1.22f, f.x, f.z, f.y, 0.72f), pos, cd, focusY))

                val leanMag = if (grass) 0.16f + 0.42f * f.y else 0.88f + 1.2f * f.y
                val dir = Vec3(fanX * leanMag + wind.x * 0.14f, 1.0f, fanZ * leanMag + wind.y * 0.14f).normalized()
                val across = Vec3(-fanZ, 0f, fanX)
                val nrm = (dir cross across).normalized()
                val tall = lerp(0.52f, 0.98f, f.z) * lerp(1.0f, 1.35f, land.y) * (if (grass) 0.85f else 1.05f)
                val w = (if (grass) 0.072f else 0.22f) * (0.85f + 0.46f * f.x)
                val cell = if (grass) (f.y * 3f).toInt().coerceIn(0, 2) else if (f.x > 0.5f) 3 else 7
                b.addArchedDab(pos, dir, across, nrm, w, tall, archLift = if (grass) 0.04f else 0.13f, cell = cell, c1 = c1, c2 = c2, basePinned = true)
            }
        }
        return b
    }

    private fun buildForest(
        terrain: AutumnTerrain,
        sun: Vec3,
        focusY: Float,
    ): Triple<StrokeMeshBuilder, StrokeMeshBuilder, StrokeMeshBuilder> {
        val solids = StrokeMeshBuilder(16000)
        val barkDabs = StrokeMeshBuilder(22000)
        val leafDabs = StrokeMeshBuilder(40000)
        val rng = LcgRng(99173L)
        val noise = NoiseTable.shared

        fun barkColor(k: Int, p: Vec3, n: Vec3, r: Float, foot: Float): Rgb {
            val lit = terrain.woodSunAt(p.x + n.x * 0.35f, p.y, p.z + n.z * 0.35f) * clamp01(n.dot(sun) * 1.2f + 0.25f)
            var c = OilColor.paint3(OilColor.BARK_L[k], OilColor.BARK_M[k], OilColor.BARK_S[k], lit, r)
            c += Rgb(0.11f, 0.05f, 0f) * ((1f - lit) * exp(-foot * 0.45f))
            return c
        }

        for (tr in terrain.trees) {
            val tier0 = tr.tier == 0
            val tier1 = tr.tier == 1
            val treeCorridorDist = terrain.corridorDistAt(tr.x, tr.z)
            if (!tier0 && !tier1 && treeCorridorDist > 118f) continue
            // Hero Oak trunk splits organically inside its sprawling golden crown (never poking out the top!)
            val trunkH = tr.h * when {
                tr.hero -> 0.60f
                tr.type == AutumnTerrain.TYPE_BIRCH -> 0.95f
                else -> 0.80f
            }
            val segs = if (tier0) 8 else if (tier1) 5 else 3
            val pts = ArrayList<Vec3>(segs)
            val rads = ArrayList<Float>(segs)
            for (s in 0 until segs) {
                val t = s.toFloat() / (segs - 1)
                val r = t * t * 0.4f + t * 0.6f
                val sway = sin(t * 2.4f + tr.seed) * 0.25f * (if (tr.type == AutumnTerrain.TYPE_BIRCH) 1.6f else 1f)
                pts.add(Vec3(tr.x + tr.leanX * r * trunkH + sway * tr.leanZ * 8f, tr.y - 0.3f + r * (trunkH + 0.3f), tr.z + tr.leanZ * r * trunkH - sway * tr.leanX * 8f))
                rads.add(tr.r * (1f - 0.6f * r) * (1f + 0.5f * exp(-(r * trunkH) / (0.35f + tr.r * 0.6f))))
            }

            // Solid painted bark trunk tube
            solids.addTube(pts, rads, if (tier0) 9 else if (tier1) 7 else 5) { wp, wn, _, ang ->
                val grain = noise.r((ang * 1.3f + tr.seed) / 6.28f, wp.y * 0.07f)
                val c = barkColor(tr.type, wp, wn, grain, wp.y - tr.y) * (0.76f + 0.28f * grain)
                OilColor.varnish(OilColor.autumnCorridorHaze(c, wp, treeCorridorDist, focusY))
            }

            fun sampleTrunk(hAbove: Float): Pair<Vec3, Float> {
                var i = 0
                while (i < segs - 2 && pts[i + 1].y - tr.y < hAbove) i++
                val t = clamp01((hAbove - (pts[i].y - tr.y)) / max(0.01f, pts[i + 1].y - pts[i].y))
                return pts[i].lerpTo(pts[i + 1], t) to lerp(rads[i], rads[i + 1], t)
            }

            val crownCenter = Vec3(tr.x + tr.leanX * trunkH, tr.y + tr.h * (if (tr.hero) 0.66f else 0.80f), tr.z + tr.leanZ * trunkH)
            val crownSpread = when {
                tr.hero -> 11.5f
                tr.type == AutumnTerrain.TYPE_ANCIENT -> 7.5f
                tr.type == AutumnTerrain.TYPE_BIRCH -> 2.8f + rng.nextFloat()
                else -> 4.2f + rng.nextFloat() * 1.8f + tr.r * 2f
            }
            val clusters = ArrayList<Vec4>(24)

            if (tier0) {
                val nBranches = if (tr.hero) 11 else if (tr.type == AutumnTerrain.TYPE_BIRCH) 4 else 5 + rng.nextInt(3)
                for (bi in 0 until nBranches) {
                    val az = bi.toFloat() / nBranches * TAU + rng.nextFloat() * 1.0f
                    val startH = trunkH * (if (tr.hero) 0.24f + bi.toFloat() / nBranches * 0.56f else 0.48f + bi.toFloat() / nBranches * 0.45f)
                    val (bOrigin, bRad0) = sampleTrunk(startH)
                    val pitch = if (tr.hero) {
                        if (bi < 4) 1.15f + rng.nextFloat() * 0.25f else 0.58f + rng.nextFloat() * 0.45f
                    } else if (tr.type == AutumnTerrain.TYPE_BIRCH) 0.35f else 0.45f + rng.nextFloat() * 0.45f
                    val bLen = crownSpread / max(0.32f, sin(pitch)) * (if (tr.hero) 0.78f + rng.nextFloat() * 0.34f else 0.7f + rng.nextFloat() * 0.4f) * (1f - bi.toFloat() / nBranches * 0.30f)
                    val out = Vec3(cos(az), 0f, sin(az))
                    val bEnd = bOrigin + out * (bLen * sin(pitch)) + Vec3(0f, bLen * cos(pitch), 0f)
                    val bMid = bOrigin.lerpTo(bEnd, 0.46f) + Vec3(0f, -bLen * (if (tr.hero && bi < 4) 0.14f else 0.09f), 0f) + out * (bLen * 0.14f)

                    val bPts = ArrayList<Vec3>(6)
                    val bRads = ArrayList<Float>(6)
                    for (k in 0..5) {
                        val t = k / 5f; val it = 1f - t
                        bPts.add(bOrigin * (it * it) + bMid * (2f * it * t) + bEnd * (t * t))
                        bRads.add(max(0.042f, bRad0 * (if (tr.hero) 0.66f else 0.50f) * (1f - 0.80f * t)))
                    }
                    solids.addTube(bPts, bRads, if (tr.hero) 6 else 5) { wp, wn, _, _ ->
                        val c = barkColor(tr.type, wp, wn, 0.5f, wp.y - tr.y)
                        OilColor.varnish(OilColor.autumnCorridorHaze(c, wp, treeCorridorDist, focusY))
                    }

                    val cFracs = if (tr.hero) floatArrayOf(0.58f, 0.78f, 0.96f, 1.08f) else floatArrayOf(0.70f, 1.00f)
                    for (cf in cFracs) {
                        val it = 1f - cf
                        val cp = bOrigin * (it * it) + bMid * (2f * it * cf) + bEnd * (cf * cf) +
                            Vec3((rng.nextFloat() - 0.5f) * 1.5f, (rng.nextFloat() - 0.35f) * 1.3f, (rng.nextFloat() - 0.5f) * 1.5f)
                        clusters.add(Vec4(cp.x, cp.y, cp.z, (if (tr.hero) 2.15f else 1.35f) + rng.nextFloat() * 0.95f + tr.r * 0.55f))
                    }
                }
                // Monumental gnarled buttress roots radiating out from Hero Oak base!
                if (tr.hero) {
                    for (ri in 0 until 7) {
                        val ra = (ri / 7f) * TAU + rng.nextFloat() * 0.35f
                        val rDir = Vec3(cos(ra), 0f, sin(ra))
                        val rootLen = 2.6f + rng.nextFloat() * 1.5f
                        val rPts = (0..4).map { k ->
                            val t = k / 4f
                            val rx = tr.x + rDir.x * (tr.r * 0.55f + rootLen * t)
                            val rz = tr.z + rDir.z * (tr.r * 0.55f + rootLen * t)
                            val ry = terrain.groundHeightAt(rx, rz) + (1f - t) * (1f - t) * 1.05f - 0.08f
                            Vec3(rx, ry, rz)
                        }
                        val rRads = listOf(0.42f, 0.32f, 0.22f, 0.13f, 0.06f)
                        solids.addTube(rPts, rRads, 6) { wp, wn, t, _ ->
                            var c = barkColor(tr.type, wp, wn, 0.5f, wp.y - tr.y)
                            if (wn.y > 0.35f) c = c.mix(Rgb(0.24f, 0.40f, 0.14f), 0.55f * (1f - t * 0.4f))
                            OilColor.varnish(OilColor.autumnCorridorHaze(c, wp, treeCorridorDist, focusY))
                        }
                    }
                }
                repeat(if (tr.hero) 15 else 3) {
                    clusters.add(
                        Vec4(
                            crownCenter.x + (rng.nextFloat() - 0.5f) * crownSpread * (if (tr.hero) 0.92f else 0.9f),
                            tr.y + tr.h * (if (tr.hero) 0.76f + rng.nextFloat() * 0.28f else 0.96f) + (rng.nextFloat() - 0.5f) * 2.2f,
                            crownCenter.z + (rng.nextFloat() - 0.5f) * crownSpread * (if (tr.hero) 0.92f else 0.9f),
                            (if (tr.hero) 2.2f else 1.6f) + rng.nextFloat() * (if (tr.hero) 1.3f else 0.9f),
                        )
                    )
                }
            } else {
                val nc = if (tier1) 6 else 4
                repeat(nc) {
                    val a = rng.nextFloat() * TAU
                    val dist = kotlin.math.sqrt(rng.nextFloat()) * crownSpread
                    clusters.add(
                        Vec4(
                            crownCenter.x + cos(a) * dist,
                            crownCenter.y + (rng.nextFloat() - 0.45f) * tr.h * 0.28f,
                            crownCenter.z + sin(a) * dist,
                            (if (tier1) 2.4f else 3.5f) + rng.nextFloat() * 1.2f,
                        )
                    )
                }
            }

            // Thick 3D vertical (or horizontal birch-banded) impasto bark brushstrokes sheathing every near/mid trunk!
            val nearSpawnOrClear = hypot(tr.x - terrain.spawn.x, tr.z - terrain.spawn.z) < 42f ||
                hypot(tr.x - AutumnTerrain.CLEARING.x, tr.z - AutumnTerrain.CLEARING.z) < 36f
            val barkCount = when {
                tier0 && nearSpawnOrClear -> (95 + tr.r * 130f).toInt()
                tier0 -> (52 + tr.r * 65f).toInt()
                tier1 -> 20
                else -> 0
            }
            val barkHMax = min(trunkH, if (tier0) 14f else 18f)
            repeat(barkCount) {
                val hAbove = rng.nextFloat().pow(1.28f) * barkHMax
                val ang = rng.nextFloat() * TAU
                val (tp, trRad) = sampleTrunk(hAbove)
                val ca = cos(ang); val sa = sin(ang)
                val pos = Vec3(tp.x + ca * trRad, tp.y, tp.z + sa * trRad)
                val n = Vec3(ca, 0f, sa)
                val rv = OilHash.hash4(rng.nextFloat() * 1000f)
                var col = barkColor(tr.type, pos, n, rv.x, hAbove)
                var dir = Vec3(tr.leanX, 1f, tr.leanZ).normalized()
                if (tr.type == AutumnTerrain.TYPE_BIRCH) {
                    dir = (dir cross n).normalized()
                    if (rv.y < 0.16f) col = Rgb(0.13f, 0.11f, 0.15f)
                }
                if (tr.type != AutumnTerrain.TYPE_BIRCH && hAbove < 2.2f && rv.z < 0.30f * (1f - hAbove / 2.2f) + 0.1f * max(-n.dot(sun), 0f)) {
                    col = col.mix(Rgb(0.34f, 0.40f, 0.14f) * (0.5f + 0.9f * terrain.woodSunAt(pos.x, pos.y, pos.z)), 0.8f)
                }
                if (rv.w < 0.10f) {
                    col = col.mix(Rgb(0.56f, 0.58f, 0.40f) * (0.45f + 0.6f * (col.r + col.g + col.b) * 0.33f), 0.7f)
                } else if (rv.w > 0.90f && n.dot(sun) < 0f) {
                    col = col.mix(Rgb(0.30f, 0.33f, 0.48f), 0.6f)
                }
                val j1 = OilColor.jitter(col, rv.y, rv.z, rv.w, 0.56f)
                val c1 = OilColor.varnish(OilColor.autumnCorridorHaze(j1, pos, treeCorridorDist, focusY))
                val c2 = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(j1 * 1.22f + Rgb(0.02f, 0.02f, 0.05f), rv.w, rv.x, rv.y, 0.50f), pos, treeCorridorDist, focusY))
                val bw = min(0.50f, trRad * (if (tr.type == AutumnTerrain.TYPE_BIRCH) 1.45f else 0.78f)) * (if (tier1) 1.45f else 1f)
                val bl = (if (tr.type == AutumnTerrain.TYPE_BIRCH) min(0.52f, trRad * 2.3f) else 1.05f + rng.nextFloat() * 1.55f) * (if (tier1) 1.5f else 1f)
                barkDabs.addSurfaceDab(pos, n, dir, 0.032f, bw, bl, (rv.z * 4f).toInt().coerceIn(0, 3), c1, c2, rv.w > 0.5f)
            }

            // Lush volumetric 3D autumn canopy impasto leaf-cluster brushstrokes!
            val perCluster = when {
                tr.hero -> 115
                tier0 && nearSpawnOrClear -> 36
                tier0 -> 22
                tier1 -> 12
                else -> 7
            }
            val sizeRatio = if (tr.hero) 0.20f else if (tier0) 0.34f else 0.48f
            for (cl in clusters) {
                val cPos = Vec3(cl.x, cl.y, cl.z)
                val cRad = cl.w
                val outCrown = (cPos - crownCenter).normalized()
                run {
                    val k = tr.family
                    val coreC = OilColor.varnish(OilColor.autumnCorridorHaze((OilColor.LEAF_S[k] * 0.62f).mix(Rgb(0.12f, 0.10f, 0.17f), 0.3f), cPos, treeCorridorDist, focusY))
                    val sz = cRad * 1.15f
                    leafDabs.addDab(cPos, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, sz, sz * 1.15f, 4, coreC, coreC * 1.15f)
                    leafDabs.addDab(cPos, Vec3.UP, Vec3.FORWARD, Vec3.RIGHT, sz, sz * 1.15f, 5, coreC, coreC * 1.15f)
                }

                repeat(perCluster) {
                    val dirRand = Vec3(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f).normalized()
                    val offsetDir = (dirRand + outCrown * 0.5f + Vec3(0f, 0.15f, 0f)).normalized()
                    val rad = cRad * (0.72f + rng.nextFloat() * 0.40f)
                    val wp = cPos + offsetDir * rad
                    val n = (offsetDir * 0.6f + (wp - crownCenter).normalized() * 0.55f).normalized()
                    val fam = if (rng.nextFloat() < 0.14f) rng.nextInt(4) else tr.family
                    val rv = OilHash.hash4(rng.nextFloat() * 1000f)
                    val qv = OilHash.hash4(rv.x * 371.3f + 271.3f)

                    val sunFac = lerp(0.52f, 1.0f, terrain.woodSunAt(wp.x + n.x * 0.9f, wp.y + n.y * 0.9f, wp.z + n.z * 0.9f))
                    // Sunlit golden rim glow on sun-facing side of every crown (works from all 6DoF viewpoints!)
                    val through = max(-n.dot(sun) * 0.5f + 0.5f, 0f).pow(2f) * 0.55f
                    var xLit = sunFac * clamp01(0.52f + 0.48f * n.dot(sun) + 0.52f * through)
                    xLit *= lerp(0.62f, 1.0f, smoothstep(-0.7f, 0.1f, n.y))

                    var col = OilColor.paint3(OilColor.LEAF_L[fam], OilColor.LEAF_M[fam], OilColor.LEAF_S[fam], xLit, rv.x)
                    if (tr.hero) {
                        val crownRelY = clamp01((wp.y - (tr.y + tr.h * 0.42f)) / (tr.h * 0.65f))
                        val outerShell = smoothstep(4.5f, 11.5f, hypot(wp.x - crownCenter.x, wp.z - crownCenter.z))
                        // Sculpted cathedral oak light layering: deep amber-crimson shadow vault -> blazing golden outer halo!
                        val warmCrown = Rgb(1.00f, 0.84f, 0.24f)
                        val innerAmber = Rgb(0.68f, 0.24f, 0.10f)
                        col = col.mix(innerAmber, (1f - crownRelY) * (1f - outerShell) * 0.38f)
                        col = (col.mix(warmCrown, crownRelY * outerShell * 0.40f) * 1.16f + Rgb(0.05f, 0.04f, 0f)).clamp01Rgb()
                    }
                    col = col.mix(Rgb(0.20f, 0.16f, 0.25f), (1f - smoothstep(0.1f, 0.4f, xLit)) * 0.14f)
                    col = OilColor.jitter(col, rv.y, rv.z, rv.w, 0.50f)
                    val c1 = OilColor.varnish(OilColor.autumnCorridorHaze(col, wp, treeCorridorDist, focusY))
                    val c2 = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(col * 1.18f, qv.z, qv.x, qv.y, 0.64f), wp, treeCorridorDist, focusY))

                    val tangent = (n cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                    val bitan = (n cross tangent).normalized()
                    val spin = (qv.y - 0.5f) * 3.1f
                    val along = (tangent * cos(spin) + bitan * sin(spin)).normalized()
                    val across = (n cross along).normalized()
                    val sz = cRad * sizeRatio * (0.90f + rng.nextFloat() * 0.62f)
                    val leafCell = if (tr.hero) {
                        when {
                            qv.x < 0.35f -> 4
                            qv.x < 0.65f -> 5
                            qv.x < 0.82f -> 7
                            else -> 3
                        }
                    } else 4 + (qv.x * 2f).toInt().coerceIn(0, 1)
                    leafDabs.addDab(wp, along, across, n, sz, sz * (1.42f + 0.48f * qv.z), leafCell, c1, c2, rv.w > 0.5f)
                }
            }
        }

        // 240 vibrant eye-level trailside & clearing saplings (fiery gold, crimson, chartreuse!)
        repeat(240) {
            val sx = (rng.nextFloat() - 0.5f) * 90f
            val sz = -112f + rng.nextFloat() * 208f
            val dp = terrain.corridorDistAt(sx, sz)
            if (dp < 2.0f || dp > 34f) return@repeat
            if (terrain.streamDistAt(sx, sz) < AutumnTerrain.STREAM_HALF_W + 1.0f) return@repeat
            val sy = terrain.groundHeightAt(sx, sz)
            val h = 1.2f + rng.nextFloat() * rng.nextFloat() * 3.2f
            val fam = if (rng.nextFloat() < 0.35f) 3 else if (rng.nextFloat() < 0.6f) 0 else if (rng.nextFloat() < 0.5f) 1 else 2
            val nClusters = 3 + rng.nextInt(4)
            repeat(nClusters) {
                val cx = sx + (rng.nextFloat() - 0.5f) * h * 0.9f
                val cy = sy + h * (0.45f + rng.nextFloat() * 0.6f)
                val cz = sz + (rng.nextFloat() - 0.5f) * h * 0.9f
                val rad = 0.38f + rng.nextFloat() * 0.52f
                val twigDir = Vec3(cx - sx, cy - sy, cz - sz).normalized()
                val twigPos = Vec3(sx + twigDir.x * h * 0.3f, sy + h * 0.32f, sz + twigDir.z * h * 0.3f)
                val twigC = OilColor.varnish(OilColor.autumnCorridorHaze(Rgb(0.28f, 0.20f, 0.21f), twigPos, dp, focusY))
                barkDabs.addDab(twigPos, twigDir, Vec3(-twigDir.z, 0f, twigDir.x).normalized(), Vec3.UP, 0.055f, h * 0.75f, 0, twigC, twigC * 1.15f)

                repeat(12) {
                    val d = Vec3(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.3f, rng.nextFloat() - 0.5f).normalized()
                    val wp = Vec3(cx + d.x * rad, cy + d.y * rad, cz + d.z * rad)
                    val k = if (rng.nextFloat() < 0.2f) rng.nextInt(4) else fam
                    val lit = lerp(0.55f, 1.0f, terrain.woodSunAt(wp.x, wp.y, wp.z)) * clamp01(0.55f + 0.45f * d.dot(sun))
                    val rv = OilHash.hash4(rng.nextFloat() * 1000f)
                    val col = OilColor.jitter(OilColor.paint3(OilColor.LEAF_L[k], OilColor.LEAF_M[k], OilColor.LEAF_S[k], lit, rv.x), rv.y, rv.z, rv.w, 0.52f)
                    val c1 = OilColor.varnish(OilColor.autumnCorridorHaze(col, wp, dp, focusY))
                    val c2 = OilColor.varnish(OilColor.autumnCorridorHaze(col * 1.18f, wp, dp, focusY))
                    val ls = 0.26f + rng.nextFloat() * 0.24f
                    val across = (d cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                    leafDabs.addDab(wp, (across cross d).normalized(), across, d, ls, ls * 1.55f, 4 + (rv.w * 2f).toInt().coerceIn(0, 1), c1, c2)
                }
            }
        }

        return Triple(solids, barkDabs, leafDabs)
    }

    /**
     * Slanted 3D volumetric golden sunbeam god-ray shafts & warm sunlit mist veils filtering between
     * the tall autumn tree trunks along `Atmosphere.AUTUMN.sunDir` (recreating `$b` sun-in-the-mist!).
     */
    private fun buildVolumetricSunbeams(terrain: AutumnTerrain, sun: Vec3): StrokeMeshBuilder {
        val b = StrokeMeshBuilder(340)
        val rng = LcgRng(7741L)
        val beamDir = -sun
        val side1 = (beamDir cross Vec3.UP).normalized()
        val side2 = (beamDir cross side1).normalized()

        // 1) 120 luminous slanted golden god-ray shafts pouring down through sunlit canopy gaps
        var placed = 0
        var tries = 0
        while (placed < 120 && tries < 800) {
            tries++
            val x = (rng.nextFloat() * 2f - 1f) * 58f
            val z = -112f + rng.nextFloat() * 204f
            val y = terrain.heightAt(x, z)
            if (terrain.woodSunAt(x, y + 0.5f, z) < 0.56f) continue
            val center = Vec3(x, y + 9.0f, z) - beamDir * 2.5f
            val width = 3.8f + rng.nextFloat() * 5.6f
            val length = 26f + rng.nextFloat() * 16f
            val intensity = 0.34f + rng.nextFloat() * 0.22f
            val c1 = Rgb(1.00f, 0.87f, 0.48f) * intensity
            val c2 = Rgb(1.00f, 0.95f, 0.72f) * (intensity * 1.22f)
            b.addDab(center, beamDir, side1, side2, width, length, placed % 4, c1, c2)
            b.addDab(center, beamDir, side2, side1, width * 0.85f, length, (placed + 1) % 4, c1 * 0.85f, c2 * 0.85f)
            placed++
        }

        // 2) 48 broad warm golden sunlit morning mist veils glowing behind the sunward mid-row trunks!
        repeat(48) { i ->
            val z = -118f + (i / 48f) * 210f + (rng.nextFloat() - 0.5f) * 12f
            val side = if (rng.nextFloat() < 0.72f) -1f else 1f
            val x = side * (14f + rng.nextFloat() * 26f)
            val y = terrain.heightAt(x, z) + 7.5f + rng.nextFloat() * 6f
            val c = if (side < 0f) Rgb(0.46f, 0.37f, 0.19f) else Rgb(0.20f, 0.18f, 0.25f)
            b.addDab(Vec3(x, y, z), Vec3.UP, Vec3(0f, 0f, 1f), Vec3(-side, 0f, 0f), 20f + rng.nextFloat() * 15f, 16f + rng.nextFloat() * 9f, 4 + (i % 4), c, c * 1.12f)
            b.addDab(Vec3(x, y, z), Vec3.UP, Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f), 20f + rng.nextFloat() * 15f, 16f + rng.nextFloat() * 9f, 4 + ((i + 1) % 4), c * 0.85f, c)
        }
        return b
    }

    private fun wrapBox(v: Float, origin: Float, span: Float): Float {
        val d = ((v - origin + span * 0.5f) % span + span) % span
        return d - span * 0.5f + origin
    }

    /** Updates 750 live swirling golden, orange & crimson painted autumn leaves drifting around the player! */
    fun updateFallingLeaves(
        b: StrokeMeshBuilder,
        seeds: List<FallingLeafSeed>,
        terrain: AutumnTerrain,
        eyePos: Vec3,
        time: Float,
        initial: Boolean = false,
        vortexState: AutumnVortexState? = null,
    ) {
        val wind = Atmosphere.AUTUMN.wind
        val boxX = 52f; val boxY = 22f; val boxZ = 52f
        val vortexOn = vortexState?.active == true
        val vc = vortexState?.center ?: Vec3.ZERO
        val vStr = vortexState?.strength ?: 0f
        val vDir = vortexState?.sweepDir ?: Vec3.FORWARD
        val vSpin = vortexState?.spinPhase ?: 0f
        b.clearForRewrite()
        if (initial) b.expandBounds(0f, 12f, 0f, 260f, 48f, 260f)

        for (i in seeds.indices) {
            val s = seeds[i]
            val fall = 0.85f + 1.25f * s.rw
            var px = s.rx * boxX + wind.x * time * (0.55f + 1.45f * s.qx) + sin(time * (0.7f + s.qy) + s.qz * 20f) * 0.65f
            var py = s.ry * boxY - time * fall
            var pz = s.rz * boxZ + wind.y * time * (0.55f + 1.45f * s.qx) + cos(time * (0.9f + s.qw) + s.qx * 20f) * 0.65f

            px = wrapBox(px, eyePos.x, boxX)
            py = wrapBox(py, eyePos.y + 8.5f, boxY)
            pz = wrapBox(pz, eyePos.z, boxZ)

            var vortexBoost = 0f
            if (vortexOn) {
                val dx = px - vc.x
                val dz = pz - vc.z
                val d = hypot(dx, dz)
                if (d < 12.0f && d > 0.05f) {
                    val f = (1f - d / 12.0f) * vStr
                    vortexBoost = f
                    val ang = f * (1.8f + 0.5f * sin(vSpin + s.qw * 10f))
                    val cs = cos(ang); val sn = sin(ang)
                    px = vc.x + dx * cs - dz * sn + vDir.x * f * 0.85f
                    pz = vc.z + dx * sn + dz * cs + vDir.z * f * 0.85f
                    py += f * (1.35f + 0.65f * s.qy)
                }
            }

            val ground = terrain.heightAt(px, pz)
            val dist = hypot(px - eyePos.x, pz - eyePos.z)
            val alive = smoothstep(ground, ground + 0.45f, py) * (1f - smoothstep(boxX * 0.36f, boxX * 0.5f, dist))
            val pos = Vec3(px, py, pz)
            val sun = max(terrain.woodSunAt(px, py, pz), 0.86f * vortexBoost)
            val turn = sin(time * (2.0f + 3.0f * s.qy + 2.5f * vortexBoost) + s.qw * 30f)

            var c = when {
                s.qx < 0.50f -> Rgb(1.00f, 0.78f, 0.18f)
                s.qx < 0.80f -> Rgb(0.98f, 0.48f, 0.10f)
                else -> Rgb(0.88f, 0.20f, 0.09f)
            }
            c = (c * Rgb(0.36f, 0.30f, 0.36f)).mix(c, sun * (0.72f + 0.28f * turn))
            val c1 = OilColor.varnish(OilColor.hazed(OilColor.jitter(c, s.rz, s.rx, s.ry, 0.38f), pos, eyePos, eyePos.y, Atmosphere.AUTUMN))
            val c2 = (c1 * (1.18f + 0.18f * vortexBoost)).clamp01Rgb()

            val dir = Vec3(sin(time * 1.3f + s.qz * 9f), turn, cos(time * 1.7f + s.qx * 9f)).normalized()
            val toEye = (eyePos - pos).normalized()
            val across = (dir cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val scale = (0.85f + 0.85f * s.rx) * (0.62f + 0.38f * abs(turn)) * (1f + 0.22f * vortexBoost) * alive
            b.addDab(pos, dir, across, toEye, 0.125f * scale, 0.20f * scale, 4 + (i % 2), c1, c2)
        }
    }

    // --------------------------------------------------------- Shimmering Autumn Brook & Rustic Wooden Footbridge

    private fun buildStreamAndBridge(
        terrain: AutumnTerrain,
        sun: Vec3,
        focusY: Float,
    ): Pair<StrokeMeshBuilder, StrokeMeshBuilder> {
        val solids = StrokeMeshBuilder(2600)
        val strokes = StrokeMeshBuilder(4600)
        val rng = LcgRng(6241L)
        val noise = NoiseTable.shared

        // 1) Continuous shimmering Monet-style reflective autumn stream surface ribbon
        val samples = 144
        val cols = 9
        val waterBase = solids.vertexCount
        for (i in 0..samples) {
            val u = i.toFloat() / samples
            val (center, dir) = terrain.sampleStream(u)
            val right = Vec2(-dir.y, dir.x)
            val halfW = terrain.streamWidth(u)
            for (cIdx in 0 until cols) {
                val frac = (cIdx.toFloat() / (cols - 1)) * 2f - 1f
                val wx = center.x + right.x * frac * halfW
                val wz = center.y + right.y * frac * halfW
                val wy = terrain.streamWaterHeightAt(wx, wz)
                val lit = terrain.woodSunAt(wx, wy + 0.3f, wz)
                val edge = 1f - abs(frac) * 0.45f
                // Deep teal-cerulean sky reflection shifting to liquid golden-amber in sunlit pools!
                val deepPool = Rgb(0.08f, 0.22f, 0.34f).mix(Rgb(0.24f, 0.46f, 0.58f), edge * 0.65f)
                val goldReflect = Rgb(0.94f, 0.64f, 0.16f).mix(Rgb(0.98f, 0.84f, 0.36f), edge * 0.5f)
                val col = OilColor.varnish(
                    OilColor.autumnCorridorHaze(
                        deepPool.mix(goldReflect, .07f + lit * (.12f + .18f * noise.b(wx * .47f, wz))),
                        Vec3(wx, wy, wz),
                        terrain.corridorDistAt(wx, wz),
                        focusY,
                    )
                )
                solids.addVertex(wx, wy, wz, .015f, 1f, .013f, (frac + 1f) * 0.5f, u * 12f, col)
            }
        }
        for (i in 0 until samples) {
            for (cIdx in 0 until cols - 1) {
                val a = waterBase + i * cols + cIdx
                val b = a + 1
                val c = a + cols
                val d = c + 1
                solids.addQuadIndices(a, c, d, b)
            }
        }

        // Wet, dark edge eases the sloping ribbon up into the mossy banks.
        for (side in listOf(-1f, 1f)) {
            val first = solids.vertexCount
            for (i in 0..samples) {
                val u = i.toFloat() / samples
                val (p, dir) = terrain.sampleStream(u)
                for (step in 0..3) {
                    val off = side * (terrain.streamWidth(u) + (step - 1) * .56f)
                    val x = p.x - dir.y * off
                    val z = p.y + dir.x * off
                    val y = terrain.streamWaterHeightAt(x, z)
                    val height = when (step) {
                        0 -> y - .25f
                        1 -> y + .018f
                        2 -> max(y + .11f, terrain.groundHeightAt(x, z))
                        else -> terrain.groundHeightAt(x, z) - .14f
                    }
                    val col = if (step < 2) Rgb(.10f, .21f, .24f) else Rgb(.31f, .42f, .15f)
                    solids.addVertex(x, height, z, 0f, 1f, 0f, u, step / 3f,
                        col * (.65f + noise.g(x, z) * .6f))
                    if (i > 0 && step > 0) {
                        val d = first + i * 4 + step
                        solids.addQuadIndices(d - 5, d - 4, d, d - 1)
                    }
                }
            }
        }

        // 2) 1,050 static Monet water-reflection & bank-ripple impasto brushstrokes
        repeat(1050) { i ->
            val u = rng.nextFloat()
            val (center, dir) = terrain.sampleStream(u)
            val right = Vec2(-dir.y, dir.x)
            val halfW = terrain.streamWidth(u)
            val lat = (rng.nextFloat() * 2f - 1f) * halfW * 0.94f
            val wx = center.x + right.x * lat
            val wz = center.y + right.y * lat
            val wy = terrain.streamWaterHeightAt(wx, wz)
            val pos = Vec3(wx, wy, wz)
            val lit = terrain.woodSunAt(wx, wy + 0.3f, wz)
            val r4 = OilHash.hash4(i * 1.93f + 5f)
            val palette = when {
                r4.x < 0.38f -> Rgb(0.96f, 0.72f, 0.20f) // reflected golden oak canopy
                r4.x < 0.62f -> Rgb(0.86f, 0.34f, 0.12f) // reflected crimson maple
                r4.x < 0.86f -> Rgb(0.28f, 0.56f, 0.70f) // reflected clear autumn sky
                else -> Rgb(0.96f, 0.94f, 0.80f)         // frothy ripple glint
            }
            val shaded = (palette * (0.42f + 0.68f * lit)).clamp01Rgb()
            val cd = terrain.corridorDistAt(wx, wz)
            val c1 = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(shaded, r4.y, r4.z, r4.w, 0.30f), pos, cd, focusY))
            val c2 = OilColor.varnish(OilColor.autumnCorridorHaze((shaded * 1.24f).clamp01Rgb(), pos, cd, focusY))
            val flowDir = Vec3(dir.x + (r4.y - 0.5f) * 0.22f, 0f, dir.y + (r4.z - 0.5f) * 0.22f).normalized()
            strokes.addSurfaceDab(
                pos, terrain.streamNormal, flowDir,
                heightOffset = .002f + .004f * r4.w,
                width = .045f + .15f * r4.y,
                length = 0.58f + 0.85f * r4.z,
                cell = if (i % 3 == 0) 6 else (i % 3),
                c1 = c1, c2 = c2,
            )
        }

        // 3) 155 sculpted rounded mossy river cobbles & shallow stepping boulders lining both banks!
        repeat(155) { i ->
            val u = 0.03f + 0.94f * rng.nextFloat()
            val (center, dir) = terrain.sampleStream(u)
            val right = Vec2(-dir.y, dir.x)
            val side = if (i % 2 == 0) 1f else -1f
            val inWater = (i % 5) == 0
            val offset = if (inWater) (rng.nextFloat() * 2f - 1f) * (AutumnTerrain.STREAM_HALF_W * 0.68f)
            else side * (AutumnTerrain.STREAM_HALF_W * (0.78f + 0.55f * rng.nextFloat()))
            val rx = center.x + right.x * offset
            val rz = center.y + right.y * offset
            if (terrain.isOnBridge(rx, rz)) return@repeat
            val ry = if (inWater) terrain.streamWaterHeightAt(rx, rz) - 0.04f else terrain.groundHeightAt(rx, rz) - 0.06f
            val rad = (if (inWater) 0.26f else 0.22f) + rng.nextFloat().pow(1.4f) * 0.44f
            val lit = terrain.woodSunAt(rx, ry + 0.4f, rz)
            val cd = terrain.corridorDistAt(rx, rz)
            val rCenter = Vec3(rx, ry + rad * 0.26f, rz)
            val waterY = terrain.streamWaterHeightAt(rx, rz)
            // Irregular, compressed slabs. Anchor the moss to that same contour.
            fun facet(n: Vec3): Vec3 {
                val edge = 1f + .14f * sin(5f * n.z + rx) * sin(4f * n.x + rz)
                val top = min(.74f + .14f * n.x, n.y)
                return Vec3(n.x * edge * (1.12f + .21f * sin(rz)), top * (.69f + .16f * cos(rx)),
                    (n.z + .21f * n.x) * edge * .84f)
            }
            solids.addSphere(rCenter, rad, 10, 12, deform = ::facet) { wp, wn ->
                val wet = smoothstep(waterY + .19f, waterY + .012f, wp.y)
                val stoneBase = OilColor.paint3(Rgb(0.58f, 0.54f, 0.48f), Rgb(0.32f, 0.30f, 0.32f), Rgb(0.14f, 0.13f, 0.18f), lit * clamp01(wn.dot(sun) * 0.8f + 0.35f), noise.r(wp.x, wp.z))
                val grain = noise.b(wp.x * 13f, wp.z * 13f)
                var col = stoneBase * lerp(1f, .56f, wet) + Rgb(.035f, .07f, .10f) * wet
                col += Rgb(.33f, .52f, .58f) * (smoothstep(.096f, 0f, abs(wp.y - waterY - .045f)) * grain)
                if (wn.y + grain * .3f > .31f) {
                    val moss = OilColor.paint3(Rgb(0.46f, 0.64f, 0.18f), Rgb(0.20f, 0.36f, 0.12f), Rgb(0.08f, 0.16f, 0.10f), lit, 0.5f)
                    col = col.mix(moss, smoothstep(.28f, .82f, wn.y + grain * .26f) * (0.45f + 0.45f * noise.g(rx * 0.7f, rz * 0.7f)))
                }
                OilColor.varnish(OilColor.autumnCorridorHaze(col, wp, cd, focusY))
            }
            // Plush emerald impasto moss & wet-stone highlight strokes wrapping each boulder
            repeat(5) { k ->
                val a = (k / 5f) * TAU + rng.nextFloat() * 0.5f
                val wn = Vec3(cos(a) * 0.48f, 0.88f, sin(a) * 0.48f).normalized()
                val wp = rCenter + facet(wn) * (rad * 1.005f)
                val mossy = k < 3
                val colRaw = if (mossy) {
                    OilColor.paint3(Rgb(0.52f, 0.72f, 0.20f), Rgb(0.22f, 0.40f, 0.13f), Rgb(0.09f, 0.18f, 0.10f), lit, rng.nextFloat())
                } else {
                    OilColor.paint3(Rgb(0.64f, 0.58f, 0.50f), Rgb(0.34f, 0.32f, 0.34f), Rgb(0.15f, 0.14f, 0.20f), lit, rng.nextFloat())
                }
                val c1 = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(colRaw, rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.28f), wp, cd, focusY))
                strokes.addSurfaceDab(wp, wn, Vec3(-sin(a), 0f, cos(a)), 0.006f, rad * 0.36f, rad * 0.57f, if (mossy) 4 else 1, c1, (c1 * 1.22f).clamp01Rgb())
            }
        }

        // 4) Rustic Hand-Painted Arched Timber Footbridge spanning the brook right across the autumn trail!
        val bCenter = AutumnTerrain.BRIDGE_CENTER
        val bAlong = AutumnTerrain.BRIDGE_ALONG
        val bRight = AutumnTerrain.BRIDGE_RIGHT
        val halfL = AutumnTerrain.BRIDGE_HALF_LEN
        val halfW = AutumnTerrain.BRIDGE_HALF_W
        val bYaw = kotlin.math.atan2(-bAlong.x, -bAlong.y)
        val cdBridge = terrain.corridorDistAt(bCenter.x, bCenter.y)

        fun bridgePt(u: Float, v: Float, dy: Float = 0f): Vec3 {
            val wx = bCenter.x + bAlong.x * u + bRight.x * v
            val wz = bCenter.y + bAlong.y * u + bRight.y * v
            val uNorm = clamp(u / halfL, -1f, 1f)
            val arch = cos(uNorm * (PI.toFloat() * 0.5f)).coerceAtLeast(0f)
            return Vec3(wx, terrain.bridgeBaseY + 0.04f + 0.44f * arch + dy, wz)
        }

        fun bridgeWoodCol(wp: Vec3, wn: Vec3, tone: Float, r: Float): Rgb {
            val lit = terrain.woodSunAt(wp.x, wp.y + 0.4f, wp.z) * clamp01(wn.dot(sun) * 0.95f + 0.36f)
            val low = smoothstep(.32f, .0f, wp.y - terrain.streamWaterHeightAt(wp.x, wp.z))
            val graze = .19f * clamp01(wn.dot(Vec3(.85f, .35f, .39f)) + .21f)
            val dry = OilColor.paint3(Rgb(.85f, .57f, .29f), Rgb(.51f, .31f, .17f),
                Rgb(.32f, .17f, .10f), lit + graze, r) * tone + Rgb(.1f, .05f, .017f)
            val c = dry.mix(Rgb(.18f, .21f, .22f), low * .74f)
            return OilColor.varnish(OilColor.autumnCorridorHaze(c, wp, cdBridge, focusY))
        }

        // Two arched oak under-stringer beams supporting the deck
        for (vSide in floatArrayOf(-halfW * 0.72f, halfW * 0.72f)) {
            val sPts = (0..10).map { k ->
                val u = lerp(-halfL - 0.35f, halfL + 0.35f, k / 10f)
                bridgePt(u, vSide, -0.14f)
            }
            solids.addTube(sPts, List(11) { 0.12f }, 6) { wp, wn, _, _ -> bridgeWoodCol(wp, wn, 0.80f, 0.5f) }
        }

        // 26 individual weathered impasto wooden deck planks following the arch!
        val plankCount = 26
        val along3 = Vec3(bAlong.x, 0f, bAlong.y).normalized()
        val right3 = Vec3(bRight.x, 0f, bRight.y).normalized()
        for (p in 0 until plankCount) {
            val frac = (p + 0.5f) / plankCount
            val u = lerp(-halfL + 0.12f, halfL - 0.12f, frac)
            val center = bridgePt(u, 0f, -0.025f)
            val tone = 0.84f + 0.32f * rng.nextFloat()
            val pW = halfW * 2.02f
            val pL = (halfL * 2f / plankCount) * 0.86f
            solids.addBox(center, pW, 0.065f, pL, rotY = bYaw) { wp, wn -> bridgeWoodCol(wp, wn, tone * 0.9f, 0.5f) }
            // 4 textured dry-brush impasto plank strokes across the top of each plank
            for (s in 0 until 4) {
                val lv = lerp(-halfW * 0.78f, halfW * 0.78f, (s + 0.5f) / 4f) + (rng.nextFloat() - 0.5f) * 0.15f
                val sp = bridgePt(u, lv, 0.016f)
                val c1 = OilColor.jitter(bridgeWoodCol(sp, Vec3.UP, tone, rng.nextFloat()), rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.24f)
                strokes.addSurfaceDab(sp, Vec3.UP, right3, 0.006f, pL * 1.04f, 0.92f, if (s % 2 == 0) 2 else 1, c1, (c1 * 1.18f).clamp01Rgb())
            }
            // Occasional tiny golden leaf or moss dab tucked at plank edges
            if (p % 3 == 0) {
                val edgeV = (if (p % 2 == 0) 1f else -1f) * (halfW - 0.22f)
                val lp = bridgePt(u, edgeV, 0.024f)
                val mossOrLeaf = if (p % 6 == 0) Rgb(0.38f, 0.56f, 0.16f) else Rgb(0.95f, 0.42f, 0.12f)
                val lc = OilColor.varnish(OilColor.autumnCorridorHaze(mossOrLeaf, lp, cdBridge, focusY))
                strokes.addSurfaceDab(lp, Vec3.UP, along3, 0.008f, 0.18f, 0.26f, 4, lc, (lc * 1.2f).clamp01Rgb())
            }
        }

        // Stone bank abutments anchoring both South & North bridge ends cleanly into the trail
        for (endSign in floatArrayOf(-1f, 1f)) {
            val endU = endSign * (halfL + 0.25f)
            val ap = bridgePt(endU, 0f, -0.18f)
            solids.addBox(ap, halfW * 2.25f, 0.42f, 0.65f, rotY = bYaw) { wp, wn ->
                val lit = terrain.woodSunAt(wp.x, wp.y + 0.4f, wp.z)
                OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.paint3(Rgb(0.56f, 0.52f, 0.46f), Rgb(0.30f, 0.28f, 0.32f), Rgb(0.14f, 0.13f, 0.18f), lit, 0.5f), wp, cdBridge, focusY))
            }
        }

        // Rustic handrail posts (4 per side), arched top/mid rails, X cross-braces & hanging crimson autumn vines!
        val postUs = floatArrayOf(-halfL + 0.16f, -halfL * 0.34f, halfL * 0.34f, halfL - 0.16f)
        for (side in floatArrayOf(-1f, 1f)) {
            val rv = side * (halfW - 0.06f)
            // Vertical timber posts with chamfered post caps
            for ((pi, pu) in postUs.withIndex()) {
                val foot = bridgePt(pu, rv)
                val bot = if (pi in 1..2) foot.copy(y = terrain.streamWaterHeightAt(foot.x, foot.z) - .36f)
                    else bridgePt(pu, rv, -.28f)
                if (pi in 1..2) {
                    val current = Vec3(.92f, 0f, .39f)
                    val across = Vec3(-.39f, 0f, .92f)
                    val waterLevel = terrain.streamWaterHeightAt(foot.x, foot.z)
                    val ring = foot.copy(y = waterLevel + .037f)
                    solids.addTube(listOf(ring - Vec3.UP * .30f, ring, ring + Vec3.UP * .045f),
                        listOf(.10f, .102f, .081f), 9) { pos, normal, _, _ ->
                        val glint = clamp01(normal.dot(sun) + .51f)
                        Rgb(.092f, .143f, .14f).mix(Rgb(.7f, .62f, .34f), glint * smoothstep(waterLevel, waterLevel + .074f, pos.y))
                    }
                    for (bank in -1..1 step 2) {
                        for (j in 0..11) {
                            val t = (j - 4f) * .11f
                            val p = foot + current * t + across * (bank * (.115f + .24f * smoothstep(-.4f, .8f, t)))
                            val foam = p.copy(y = terrain.streamWaterHeightAt(p.x, p.z) + .012f)
                            strokes.addSurfaceDab(foam, terrain.streamNormal, current + across * (bank * .28f), .001f,
                                .041f + .013f * sin(j.toFloat()), .19f, 2, Rgb(.32f, .70f, .75f), Rgb(.94f, .94f, .74f))
                            val ripple = foam + across * (bank * (.094f + .017f * sin(j * 1.8f)))
                            strokes.addSurfaceDab(ripple, terrain.streamNormal, current + across * (bank * .31f),
                                .005f, .073f, .14f, 1, Rgb(.086f, .28f, .35f), Rgb(.22f, .46f, .53f))
                        }
                    }
                }
                val top = bridgePt(pu, rv, 1.04f)
                if (pi in 1..2) {
                    // Separate damp foot, dry grain, deck shadow and upper rail.
                    // Two end colours alone smeared the wet tint over the full post.
                    val water = foot.copy(y = terrain.streamWaterHeightAt(foot.x, foot.z))
                    val rings = listOf(bot, water + Vec3.UP * .08f, water + Vec3.UP * .22f,
                        foot - Vec3.UP * .16f, foot, top)
                    solids.addTube(rings, listOf(.084f, .082f, .081f, .08f, .078f, .074f), 9) { wp, n, _, angle ->
                        val grain = .94f + .115f * cos(angle * 4f + pi)
                        bridgeWoodCol(wp, n, grain, .54f)
                    }
                    // Fit narrow bristles on each flat face of the taper.
                    for (face in 0 until 9) {
                        val angle = .291457f - (face + .5f) * TAU / 9f
                        val n = Vec3(cos(angle), 0f, sin(angle))
                        val along = Vec3(-n.z, 0f, n.x)
                        for (k in 0..3) {
                            val seed = face * 7f + k * 2.7f + pu
                            val h = .168f + .103f * k + .038f * sin(seed)
                            val p = water + Vec3.UP * h + n * .079f + along * (.012f * cos(seed * .7f))
                            val c = bridgeWoodCol(p, n, 1f, .45f)
                            val tip = if (k == 0) Rgb(.31f, .39f, .34f) else Rgb(.84f, .54f, .27f)
                            strokes.addSurfaceDab(p, n, Vec3.UP + along * (.028f * sin(seed)), .001f,
                                .009f + .006f * (1f + cos(seed)), .147f + .05f * sin(seed),
                                if (k % 2 == 0) 6 else 1, c * .77f, c.mix(tip, .46f))
                        }
                    }
                } else {
                    solids.addTube(listOf(bot, top), listOf(.082f, .074f), 6) { wp, wn, _, _ ->
                        bridgeWoodCol(wp, wn, .88f, .5f)
                    }
                }
                solids.addBox(top + Vec3(0f, 0.03f, 0f), 0.19f, 0.065f, 0.19f, rotY = bYaw) { wp, wn -> bridgeWoodCol(wp, wn, 1.02f, 0.5f) }
                // Sculptural bark/grain dabs on each post
                repeat(4) { k ->
                    val tp = bot.lerpTo(top, (k + 0.5f) / 4f)
                    val outN = right3 * side
                    val c = bridgeWoodCol(tp, outN, 0.92f, rng.nextFloat())
                    strokes.addSurfaceDab(tp + outN * 0.075f, outN, Vec3.UP, 0.008f, 0.11f, 0.32f, 2, c, (c * 1.2f).clamp01Rgb())
                }
                // Trailing crimson & amber ivy vines draped gracefully from the bridge posts toward the water!
                if (pi == 1 || pi == 2) {
                    repeat(9) { vi ->
                        val vt = vi / 8f
                        val vp = top - Vec3(0f, 0.14f + vt * 0.88f, 0f) + right3 * (side * (0.09f + 0.06f * sin(vt * 5f))) + along3 * (sin(vt * 6f + pi) * 0.16f)
                        val vc = if (vi % 3 == 0) Rgb(0.98f, 0.68f, 0.14f) else Rgb(0.92f, 0.20f, 0.10f)
                        val vCol = OilColor.varnish(OilColor.autumnCorridorHaze(vc, vp, cdBridge, focusY))
                        strokes.addDab(vp, Vec3(0f, -1f, 0f), along3, right3 * side, 0.12f, 0.16f, 4 + (vi % 2), vCol, (vCol * 1.22f).clamp01Rgb())
                    }
                }
            }
            // Continuous arched top handrail & mid-rail
            for (railH in floatArrayOf(0.96f, 0.52f)) {
                val rPts = (0..10).map { k -> bridgePt(lerp(-halfL + 0.14f, halfL - 0.14f, k / 10f), rv, railH) }
                val rRad = if (railH > 0.7f) 0.056f else 0.038f
                solids.addTube(rPts, List(11) { rRad }, 6) { wp, wn, _, _ -> bridgeWoodCol(wp, wn, 0.96f, 0.5f) }
            }
            // Rustic diagonal X-braces between each pair of handrail posts
            for (seg in 0 until postUs.size - 1) {
                val u0 = postUs[seg]; val u1 = postUs[seg + 1]
                solids.addTube(listOf(bridgePt(u0, rv, 0.08f), bridgePt(u1, rv, 0.90f)), listOf(0.030f, 0.030f), 5) { wp, wn, _, _ -> bridgeWoodCol(wp, wn, 0.84f, 0.5f) }
                solids.addTube(listOf(bridgePt(u0, rv, 0.90f), bridgePt(u1, rv, 0.08f)), listOf(0.030f, 0.030f), 5) { wp, wn, _, _ -> bridgeWoodCol(wp, wn, 0.84f, 0.5f) }
            }
        }

        return solids to strokes
    }

    // --------------------------------------------------------- Macro Woodland Ecology (Mushrooms, Wildflowers, Moss, Ivy, Logs)

    private fun buildMacroForestEcology(
        terrain: AutumnTerrain,
        sun: Vec3,
        focusY: Float,
    ): Pair<StrokeMeshBuilder, StrokeMeshBuilder> {
        val solids = StrokeMeshBuilder(2800)
        val strokes = StrokeMeshBuilder(7600)
        val rng = LcgRng(88421L)

        // 1) 110 Sculpted 3D Oil-Paint Mushroom Clusters (Amanita red-white toadstools & golden chanterelles!)
        val nearTrees = terrain.trees.filter { it.tier == 0 && terrain.corridorDistAt(it.x, it.z) < 28f }
        var mushPlaced = 0
        for (ti in nearTrees.indices) {
            if (mushPlaced >= 110) break
            val tr = nearTrees[(ti * 7 + 3) % nearTrees.size]
            if (rng.nextFloat() > 0.58f && !tr.hero) continue
            val ang = rng.nextFloat() * TAU
            val dist = tr.r + 0.35f + rng.nextFloat() * 1.45f
            val cx = tr.x + cos(ang) * dist
            val cz = tr.z + sin(ang) * dist
            if (terrain.streamDistAt(cx, cz) < AutumnTerrain.STREAM_HALF_W + 0.45f || terrain.isOnBridge(cx, cz)) continue
            val cd = terrain.corridorDistAt(cx, cz)
            val isAmanita = (mushPlaced % 3) != 0
            val count = 2 + rng.nextInt(4)
            mushPlaced++

            repeat(count) { m ->
                val ma = rng.nextFloat() * TAU
                val mr = 0.05f + rng.nextFloat() * 0.28f
                val mx = cx + cos(ma) * mr
                val mz = cz + sin(ma) * mr
                val my = terrain.groundHeightAt(mx, mz)
                val lit = terrain.woodSunAt(mx, my + 0.25f, mz)
                val h = (if (isAmanita) 0.13f else 0.09f) + rng.nextFloat() * 0.12f
                val capR = h * (if (isAmanita) 0.78f else 0.68f)
                val leanX = (rng.nextFloat() - 0.5f) * 0.04f
                val leanZ = (rng.nextFloat() - 0.5f) * 0.04f
                val stemTop = Vec3(mx + leanX, my + h, mz + leanZ)
                val stemCol = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.paint3(Rgb(0.98f, 0.93f, 0.80f), Rgb(0.72f, 0.64f, 0.52f), Rgb(0.32f, 0.26f, 0.28f), lit, 0.5f), stemTop, cd, focusY))
                solids.addTube(
                    listOf(Vec3(mx, my - 0.02f, mz), Vec3(mx + leanX * 0.5f, my + h * 0.55f, mz + leanZ * 0.5f), stemTop),
                    listOf(capR * 0.30f, capR * 0.20f, capR * 0.22f), 6,
                ) { _, _, _, _ -> stemCol }

                val capCenter = stemTop + Vec3(0f, capR * 0.18f, 0f)
                solids.addSphere(capCenter, capR, 5, 8) { wp, wn ->
                    val capLit = lit * clamp01(wn.dot(sun) * 0.9f + 0.38f)
                    val baseCap = if (isAmanita) {
                        OilColor.paint3(Rgb(0.96f, 0.16f, 0.10f), Rgb(0.68f, 0.08f, 0.08f), Rgb(0.28f, 0.04f, 0.08f), capLit, 0.5f)
                    } else {
                        OilColor.paint3(Rgb(1.00f, 0.78f, 0.16f), Rgb(0.80f, 0.48f, 0.10f), Rgb(0.38f, 0.20f, 0.10f), capLit, 0.5f)
                    }
                    OilColor.varnish(OilColor.autumnCorridorHaze(baseCap, wp, cd, focusY))
                }
                // Iconic white-cream oil-paint spots dotting the crimson Amanita cap!
                if (isAmanita) {
                    repeat(5) { sp ->
                        val sa = sp * 1.25f + rng.nextFloat() * 0.4f
                        val sr = capR * (0.28f + 0.44f * (sp % 2))
                        val sn = Vec3(cos(sa) * 0.45f, 0.92f, sin(sa) * 0.45f).normalized()
                        val wp = capCenter + Vec3(cos(sa) * sr, capR * 0.72f, sin(sa) * sr)
                        val spotC = OilColor.varnish(OilColor.autumnCorridorHaze(Rgb(1.0f, 0.96f, 0.86f) * (0.65f + 0.35f * lit), wp, cd, focusY))
                        strokes.addSurfaceDab(wp, sn, Vec3(-sin(sa), 0f, cos(sa)), 0.008f, capR * 0.28f, capR * 0.32f, 5, spotC, spotC)
                    }
                }
            }
        }

        // 2) 220 Pointillist Woodland Wildflower Clusters (violet asters, goldenrod, ivory Queen Anne's lace!)
        var flowerClumps = 0
        var fTries = 0
        while (flowerClumps < 220 && fTries < 2400) {
            fTries++
            val zone = fTries % 3
            val fx: Float
            val fz: Float
            when (zone) {
                0 -> { // Near spawn trail & sunlit path
                    fx = (rng.nextFloat() * 2f - 1f) * 20f
                    fz = terrain.spawn.z - 28f + rng.nextFloat() * 34f
                }
                1 -> { // Along lush stream banks & footbridge approaches!
                    val (sp, dir) = terrain.sampleStream(0.12f + rng.nextFloat() * 0.76f)
                    val right = Vec2(-dir.y, dir.x)
                    val side = if (rng.nextFloat() > 0.5f) 1f else -1f
                    val d = AutumnTerrain.STREAM_HALF_W + 0.65f + rng.nextFloat() * 3.8f
                    fx = sp.x + right.x * side * d
                    fz = sp.y + right.y * side * d
                }
                else -> { // Around Hero Oak sunlit clearing
                    fx = AutumnTerrain.CLEARING.x + (rng.nextFloat() * 2f - 1f) * 22f
                    fz = AutumnTerrain.CLEARING.z + (rng.nextFloat() * 2f - 1f) * 22f
                }
            }
            val land = terrain.landAt(fx, fz)
            if (land.x > 0.45f || terrain.streamDistAt(fx, fz) < AutumnTerrain.STREAM_HALF_W + 0.35f || terrain.isOnBridge(fx, fz)) continue
            val cd = terrain.corridorDistAt(fx, fz)
            val species = flowerClumps % 3 // 0=violet aster, 1=goldenrod, 2=white wood aster
            flowerClumps++

            val stems = 5 + rng.nextInt(4)
            repeat(stems) { si ->
                val a = (si.toFloat() / stems) * TAU + rng.nextFloat() * 0.5f
                val dist = 0.05f + rng.nextFloat() * 0.34f
                val sx = fx + cos(a) * dist
                val sz = fz + sin(a) * dist
                val sy = terrain.groundHeightAt(sx, sz)
                val lit = terrain.woodSunAt(sx, sy + 0.3f, sz)
                val h = 0.28f + rng.nextFloat() * 0.36f
                val stemDir = Vec3(cos(a) * 0.22f, 1f, sin(a) * 0.22f).normalized()
                val across = Vec3(-sin(a), 0f, cos(a))
                val stemC = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.paint3(Rgb(0.42f, 0.64f, 0.20f), Rgb(0.18f, 0.34f, 0.12f), Rgb(0.08f, 0.16f, 0.10f), lit, 0.5f), Vec3(sx, sy, sz), cd, focusY))
                strokes.addDab(Vec3(sx, sy, sz), stemDir, across, (stemDir cross across).normalized(), 0.032f, h, 6, stemC, stemC * 1.15f, basePinned = true)
                val blossomPos = Vec3(sx + stemDir.x * h, sy + stemDir.y * h, sz + stemDir.z * h)
                val bBase = when (species) {
                    0 -> OilColor.paint3(Rgb(0.76f, 0.52f, 0.98f), Rgb(0.44f, 0.24f, 0.72f), Rgb(0.18f, 0.10f, 0.36f), lit, rng.nextFloat())
                    1 -> OilColor.paint3(Rgb(1.00f, 0.86f, 0.18f), Rgb(0.84f, 0.58f, 0.10f), Rgb(0.36f, 0.24f, 0.10f), lit, rng.nextFloat())
                    else -> OilColor.paint3(Rgb(1.00f, 0.97f, 0.88f), Rgb(0.74f, 0.72f, 0.68f), Rgb(0.34f, 0.34f, 0.42f), lit, rng.nextFloat())
                }
                val bCol = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.jitter(bBase, rng.nextFloat(), rng.nextFloat(), rng.nextFloat(), 0.24f), blossomPos, cd, focusY))
                val bSz = 0.095f + 0.055f * rng.nextFloat()
                // Crossed pointillist rosette petals (Cell 4) visible from all 6DoF crouch angles!
                strokes.addDab(blossomPos, Vec3.UP, across, Vec3(cos(a), 0f, sin(a)), bSz, bSz, 4, bCol, (bCol * 1.18f).clamp01Rgb())
                strokes.addSurfaceDab(blossomPos + Vec3(0f, 0.01f, 0f), Vec3.UP, across, 0.005f, bSz * 1.05f, bSz * 1.05f, 4, bCol, (bCol * 1.22f).clamp01Rgb())
            }
        }

        // 3) 14 Sculpted Fallen Mossy Nurse Logs + Emerald Moss Cushions & Climbing Crimson Ivy Vines!
        val logSpots = listOf(
            Vec2(-6.5f, 69f), Vec2(7.2f, 52f), Vec2(-8.8f, 36f), Vec2(12.2f, 22f),
            Vec2(-4.2f, -6f), Vec2(13.5f, -22f), Vec2(-8.5f, -34f), Vec2(15.2f, -62f),
            Vec2(3.5f, -84f), Vec2(22.0f, -88f), Vec2(-16.0f, -23f), Vec2(21.5f, -2f),
            Vec2(1.5f, 46f), Vec2(10.8f, -46f),
        )
        for (spot in logSpots) {
            if (terrain.streamDistAt(spot.x, spot.y) < AutumnTerrain.STREAM_HALF_W + 0.8f || terrain.isOnBridge(spot.x, spot.y)) continue
            val yaw = rng.nextFloat() * TAU
            val dir = Vec2(cos(yaw), sin(yaw))
            val len = 3.2f + rng.nextFloat() * 2.2f
            val r0 = 0.24f + rng.nextFloat() * 0.14f
            val cd = terrain.corridorDistAt(spot.x, spot.y)
            val pts = (0..5).map { k ->
                val t = k / 5f - 0.5f
                val lx = spot.x + dir.x * t * len
                val lz = spot.y + dir.y * t * len
                Vec3(lx, terrain.groundHeightAt(lx, lz) + r0 * 0.62f, lz)
            }
            solids.addTube(pts, List(6) { k -> r0 * lerp(1.08f, 0.72f, k / 5f) }, 7) { wp, wn, _, _ ->
                val lit = terrain.woodSunAt(wp.x, wp.y + 0.3f, wp.z)
                var c = OilColor.paint3(Rgb(0.44f, 0.29f, 0.20f), Rgb(0.22f, 0.15f, 0.14f), Rgb(0.10f, 0.08f, 0.12f), lit, 0.5f)
                if (wn.y > 0.25f) {
                    val m = OilColor.paint3(Rgb(0.42f, 0.64f, 0.18f), Rgb(0.18f, 0.36f, 0.11f), Rgb(0.08f, 0.16f, 0.09f), lit, 0.5f)
                    c = c.mix(m, smoothstep(0.25f, 0.80f, wn.y) * 0.85f)
                }
                OilColor.varnish(OilColor.autumnCorridorHaze(c, wp, cd, focusY))
            }
            // Plush velvety emerald moss blanket + golden shelf fungi along each fallen log!
            val dir3 = Vec3(dir.x, 0f, dir.y)
            repeat(24) { k ->
                val t = (k + 0.5f) / 24f
                val p = pts[(t * 4.99f).toInt()].lerpTo(pts[min(5, (t * 4.99f).toInt() + 1)], fract(t * 5f))
                val ang = (rng.nextFloat() - 0.5f) * 1.8f
                val side = Vec3(-dir.y, 0f, dir.x)
                val wn = (Vec3.UP * cos(ang) + side * sin(ang)).normalized()
                val wp = p + wn * (r0 * 0.92f)
                val lit = terrain.woodSunAt(wp.x, wp.y + 0.3f, wp.z)
                val mossC = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.paint3(Rgb(0.48f, 0.72f, 0.18f), Rgb(0.20f, 0.40f, 0.12f), Rgb(0.08f, 0.18f, 0.10f), lit, rng.nextFloat()), wp, cd, focusY))
                strokes.addSurfaceDab(wp, wn, dir3, 0.018f, 0.24f, 0.42f, if (k % 2 == 0) 4 else 7, mossC, (mossC * 1.24f).clamp01Rgb())
            }
        }

        // 4) Velvety Shaded-Side Emerald Trunk Moss & Climbing Crimson Ivy Vines on Hero & Trailside Trees!
        for ((ti, tr) in nearTrees.withIndex()) {
            if (tr.type == AutumnTerrain.TYPE_BIRCH) continue
            if (!tr.hero && (ti % 2) != 0) continue
            val cd = terrain.corridorDistAt(tr.x, tr.z)
            // Lush shaded-side emerald moss hugging lower trunk (0..2.4m, away from sun)
            val shadeDir = Vec3(-sun.x, 0f, -sun.z).normalized()
            val shadeAng = kotlin.math.atan2(shadeDir.z, shadeDir.x)
            val mossDabs = if (tr.hero) 34 else 14
            repeat(mossDabs) { k ->
                val h = rng.nextFloat().pow(1.4f) * (if (tr.hero) 3.4f else 2.2f)
                val a = shadeAng + (rng.nextFloat() - 0.5f) * 2.1f
                val rad = tr.r * (1f + 0.35f * exp(-h / 0.8f))
                val wp = Vec3(tr.x + cos(a) * rad, tr.y + h, tr.z + sin(a) * rad)
                val wn = Vec3(cos(a), 0.15f, sin(a)).normalized()
                val lit = terrain.woodSunAt(wp.x, wp.y + 0.2f, wp.z)
                val mCol = OilColor.varnish(OilColor.autumnCorridorHaze(OilColor.paint3(Rgb(0.44f, 0.68f, 0.18f), Rgb(0.18f, 0.38f, 0.12f), Rgb(0.08f, 0.17f, 0.10f), lit, rng.nextFloat()), wp, cd, focusY))
                strokes.addSurfaceDab(wp, wn, Vec3.UP, 0.042f, 0.22f + 0.16f * rng.nextFloat(), 0.34f + 0.22f * rng.nextFloat(), if (k % 2 == 0) 4 else 5, mCol, (mCol * 1.25f).clamp01Rgb())
            }
            // Climbing fiery crimson autumn ivy spiral wrapping gracefully up selected trunks!
            if (tr.hero || (ti % 4) == 0) {
                val maxH = if (tr.hero) 6.5f else 4.8f
                val steps = if (tr.hero) 36 else 22
                val startA = rng.nextFloat() * TAU
                for (vi in 0 until steps) {
                    val vt = vi.toFloat() / steps
                    val h = 0.25f + vt * maxH
                    val a = startA + vt * TAU * 1.35f
                    val rad = tr.r * (1f - 0.15f * vt) * (1f + 0.35f * exp(-h / 0.8f))
                    val wp = Vec3(tr.x + cos(a) * rad, tr.y + h, tr.z + sin(a) * rad)
                    val wn = Vec3(cos(a), 0.1f, sin(a)).normalized()
                    val lit = terrain.woodSunAt(wp.x, wp.y + 0.3f, wp.z)
                    val leafC = if (vi % 4 == 0) Rgb(0.98f, 0.56f, 0.12f) else Rgb(0.90f, 0.16f, 0.09f)
                    val c = OilColor.varnish(OilColor.autumnCorridorHaze(leafC * (0.48f + 0.62f * lit), wp, cd, focusY))
                    val spiralDir = Vec3(-sin(a) * 0.7f, 0.7f, cos(a) * 0.7f).normalized()
                    strokes.addSurfaceDab(wp, wn, spiralDir, 0.048f, 0.16f + 0.08f * rng.nextFloat(), 0.24f + 0.10f * rng.nextFloat(), 4 + (vi % 2), c, (c * 1.22f).clamp01Rgb())
                }
            }
        }

        return solids to strokes
    }

    // --------------------------------------------------------- Zero-GC Dynamic Living Birds, Stream Current, Drifting Leaves & Sunbeam Dust

    const val AUTUMN_BIRD_COUNT = 14
    const val QUADS_PER_BIRD = 3 // body + left articulated wing + right articulated wing
    const val STREAM_DRIFT_LEAF_COUNT = 48
    const val STREAM_FLOW_STROKE_COUNT = 150
    const val AUTUMN_LIVING_QUADS = AUTUMN_BIRD_COUNT * QUADS_PER_BIRD + STREAM_DRIFT_LEAF_COUNT + STREAM_FLOW_STROKE_COUNT // 240

    const val SUNBEAM_DUST_COUNT = 180
    const val STREAM_CAUSTIC_COUNT = 40
    const val AUTUMN_DUST_QUADS = SUNBEAM_DUST_COUNT + STREAM_CAUSTIC_COUNT // 220

    private val ZERO_RGB = Rgb(0f, 0f, 0f)

    fun buildBirdSeeds(): List<BirdSeed> {
        val out = ArrayList<BirdSeed>(AUTUMN_BIRD_COUNT)
        // 7 High-soaring Autumn Geese in a majestic V-formation gliding across the golden morning sky!
        for (i in 0 until 7) {
            val rank = (i + 1) / 2
            val side = if (i % 2 == 0) 1f else -1f
            out.add(
                BirdSeed(
                    cx = 4f + side * rank * 2.8f,
                    cz = -18f + rank * 1.6f,
                    rx = 46f + rank * 2.2f,
                    rz = 74f + rank * 2.5f,
                    baseY = 23f + (i % 3) * 1.8f,
                    bobAmp = 1.6f,
                    speed = 0.115f,
                    phase = -rank * 0.055f,
                    scale = 1.05f + (i % 2) * 0.14f,
                    highFlock = true,
                    colorKind = 0,
                )
            )
        }
        // 7 Agile Woodland Songbirds wheeling through the sunlit canopy gaps, over the brook & Hero Oak clearing!
        val rng = LcgRng(5321L)
        val hubs = arrayOf(
            Vec2(4.7f, -15f), Vec2(11f, -88f), Vec2(-2f, 48f), Vec2(6f, 12f),
            Vec2(14f, -40f), Vec2(-4f, 68f), Vec2(8f, -66f),
        )
        for (i in 0 until 7) {
            val h = hubs[i]
            out.add(
                BirdSeed(
                    cx = h.x,
                    cz = h.y,
                    rx = 11f + rng.nextFloat() * 14f,
                    rz = 14f + rng.nextFloat() * 18f,
                    baseY = 7.5f + rng.nextFloat() * 6.5f,
                    bobAmp = 1.2f + rng.nextFloat() * 1.0f,
                    speed = 0.24f + rng.nextFloat() * 0.14f,
                    phase = rng.nextFloat() * TAU,
                    scale = 0.56f + rng.nextFloat() * 0.22f,
                    highFlock = false,
                    colorKind = 1 + (i % 2),
                )
            )
        }
        return out
    }

    fun buildStreamDriftSeeds(): List<StreamDriftSeed> {
        val rng = LcgRng(6671L)
        val out = ArrayList<StreamDriftSeed>(STREAM_DRIFT_LEAF_COUNT + STREAM_FLOW_STROKE_COUNT)
        repeat(STREAM_DRIFT_LEAF_COUNT) { i ->
            out.add(
                StreamDriftSeed(
                    u0 = i.toFloat() / STREAM_DRIFT_LEAF_COUNT + rng.nextFloat() * 0.02f,
                    lateral = (rng.nextFloat() * 2f - 1f) * 0.72f,
                    speed = 0.022f + rng.nextFloat() * 0.016f,
                    seed = rng.nextFloat() * 100f,
                    size = 0.15f + rng.nextFloat() * 0.11f,
                    kind = i % 3,
                )
            )
        }
        repeat(STREAM_FLOW_STROKE_COUNT) { i ->
            out.add(
                StreamDriftSeed(
                    u0 = i.toFloat() / STREAM_FLOW_STROKE_COUNT,
                    lateral = (rng.nextFloat() * 2f - 1f) * 0.86f,
                    speed = 0.036f + rng.nextFloat() * 0.028f,
                    seed = rng.nextFloat() * 100f,
                    size = 0.55f + rng.nextFloat() * 0.75f,
                    kind = i % 4,
                )
            )
        }
        return out
    }

    private fun evalBirdPos(s: BirdSeed, time: Float): Vec3 {
        val a = time * s.speed + s.phase
        val x = s.cx + cos(a) * s.rx
        val z = s.cz + sin(if (s.highFlock) a else a * 2f) * s.rz * (if (s.highFlock) 1f else 0.58f)
        val y = s.baseY + sin(a * 1.7f + s.phase) * s.bobAmp
        return Vec3(x, y, z)
    }

    /** Returns the world position of the nearest soaring woodland songbird for spatial bird-call panning! */
    fun nearestBirdPosition(seeds: List<BirdSeed>, time: Float, eyePos: Vec3): Vec3 {
        var bestPos = eyePos + Vec3(4f, 6f, -6f)
        var bestD2 = Float.POSITIVE_INFINITY
        for (s in seeds) {
            val p = evalBirdPos(s, time)
            val d2 = (p - eyePos).lengthSq()
            if (d2 < bestD2) {
                bestD2 = d2
                bestPos = p
            }
        }
        return bestPos
    }

    /**
     * Updates 14 articulated soaring 3D impasto birds (42 quads), 48 spinning floating maple leaves
     * drifting downstream under the wooden footbridge, and 150 flowing golden-amber stream current strokes!
     * Fixed capacity = [AUTUMN_LIVING_QUADS] (240 quads).
     */
    fun updateLivingStreamAndBirds(
        b: StrokeMeshBuilder,
        birdSeeds: List<BirdSeed>,
        streamSeeds: List<StreamDriftSeed>,
        terrain: AutumnTerrain,
        time: Float,
        initial: Boolean = false,
    ) {
        b.clearForRewrite()
        if (initial) b.expandBounds(0f, 16f, -10f, 180f, 52f, 180f)

        // 1) 14 Soaring Articulated 3D Impasto Birds (body + flapping left wing + flapping right wing)
        for (i in birdSeeds.indices) {
            val s = birdSeeds[i]
            val p = evalBirdPos(s, time)
            val pNext = evalBirdPos(s, time + 0.08f)
            val fwd = (pNext - p).let { if (it.lengthSq() < 1e-6f) Vec3.FORWARD else it.normalized() }
            val rightFlat = (fwd cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val upFlat = (rightFlat cross fwd).normalized()
            val bank = sin(time * s.speed + s.phase) * 0.24f
            val right = (rightFlat * cos(bank) + upFlat * sin(bank)).normalized()
            val up = (right cross fwd).normalized()

            // Natural wingbeat with alternating gentle glide pauses
            val glideEnv = smoothstep(0.15f, 0.55f, 0.5f + 0.5f * sin(time * 0.75f + i * 1.7f))
            val flapFreq = if (s.highFlock) 5.2f else 9.5f
            val flap = sin(time * flapFreq + i * 2.1f) * (0.58f * glideEnv + 0.14f)
            val sc = s.scale

            val bodyCol1: Rgb
            val bodyCol2: Rgb
            val wingCol1: Rgb
            val wingCol2: Rgb
            when (s.colorKind) {
                0 -> { // Autumn wild goose: dark slate-brown back & creamy sunlit wing edge
                    bodyCol1 = Rgb(0.18f, 0.14f, 0.16f)
                    bodyCol2 = Rgb(0.86f, 0.78f, 0.64f)
                    wingCol1 = Rgb(0.26f, 0.20f, 0.18f)
                    wingCol2 = Rgb(0.95f, 0.84f, 0.56f)
                }
                1 -> { // Golden-amber woodland thrush
                    bodyCol1 = Rgb(0.88f, 0.48f, 0.12f)
                    bodyCol2 = Rgb(1.00f, 0.86f, 0.36f)
                    wingCol1 = Rgb(0.46f, 0.22f, 0.12f)
                    wingCol2 = Rgb(0.96f, 0.68f, 0.22f)
                }
                else -> { // Crimson-russet autumn cardinal/robin
                    bodyCol1 = Rgb(0.84f, 0.18f, 0.12f)
                    bodyCol2 = Rgb(0.98f, 0.54f, 0.20f)
                    wingCol1 = Rgb(0.34f, 0.12f, 0.14f)
                    wingCol2 = Rgb(0.92f, 0.32f, 0.16f)
                }
            }
            val cB1 = OilColor.varnish(bodyCol1)
            val cB2 = OilColor.varnish(bodyCol2)
            val cW1 = OilColor.varnish(wingCol1)
            val cW2 = OilColor.varnish(wingCol2)

            // Bird torso stroke
            b.addDab(p, fwd, right, up, 0.18f * sc, 0.58f * sc, 6, cB1, cB2)
            // Articulated left & right wings pivoting cleanly from bird shoulders
            val wLen = 0.68f * sc
            val wChord = 0.26f * sc
            val leftDir = (-right * cos(flap) + up * sin(flap) - fwd * 0.22f).normalized()
            val leftNrm = (fwd cross leftDir).normalized()
            b.addDab(p - right * (0.04f * sc), leftDir, fwd, leftNrm, wChord, wLen, 3, cW1, cW2, basePinned = true)

            val rightDir = (right * cos(flap) + up * sin(flap) - fwd * 0.22f).normalized()
            val rightNrm = (rightDir cross fwd).normalized()
            b.addDab(p + right * (0.04f * sc), rightDir, fwd, rightNrm, wChord, wLen, 7, cW1, cW2, basePinned = true)
        }

        // 2) 48 Spinning Floating Red/Gold Maple Leaves drifting continuously downstream along the brook!
        for (i in 0 until STREAM_DRIFT_LEAF_COUNT) {
            val s = streamSeeds[i]
            val u = fract(s.u0 + time * s.speed)
            val meander = sin(time * 1.4f + s.seed) * .11f
            val pos = terrain.flowPoint(u, (s.lateral + meander) * .80f, s.lateral * .80f)
            val (wx, wy, wz) = pos
            val fade = smoothstep(0f, 0.05f, u) * (1f - smoothstep(0.94f, 1f, u))
            val lit = terrain.woodSunAt(wx, wy + 0.25f, wz)
            val spin = time * (1.2f + (i % 3) * 0.55f) + s.seed
            val dir = Vec3(cos(spin), 0f, sin(spin))
            val leafCol = when (s.kind) {
                0 -> Rgb(0.94f, 0.20f, 0.08f)
                1 -> Rgb(1.00f, 0.76f, 0.16f)
                else -> Rgb(0.98f, 0.44f, 0.10f)
            } * (0.55f + 0.55f * lit)
            val c1 = OilColor.varnish(leafCol.clamp01Rgb())
            val c2Col = OilColor.varnish((leafCol * 1.24f).clamp01Rgb())
            b.addSurfaceDab(pos, terrain.streamNormal, dir, .016f, s.size * fade, s.size * 1.38f * fade, 4 + (i % 2), c1, c2Col)
        }

        // 3) 150 Animated Shimmering Golden-Amber Stream Current Strokes flowing continuously downstream!
        for (i in 0 until STREAM_FLOW_STROKE_COUNT) {
            val s = streamSeeds[STREAM_DRIFT_LEAF_COUNT + i]
            val u = fract(s.u0 + time * s.speed)
            val pos = terrain.flowPoint(u, s.lateral * .86f)
            val (wx, wy, wz) = pos
            val fade = smoothstep(0f, 0.06f, u) * (1f - smoothstep(0.92f, 1f, u))
            val lit = terrain.woodSunAt(wx, wy + 0.25f, wz)
            val ripplePulse = 0.78f + 0.22f * sin(time * 3.8f + s.seed)
            val rawCol = when (s.kind) {
                0 -> Rgb(1.00f, 0.80f, 0.26f) * (0.52f + 0.58f * lit) // liquid gold sun shimmer
                1 -> Rgb(0.32f, 0.62f, 0.78f) * (0.50f + 0.50f * lit) // sky blue current streak
                2 -> Rgb(0.96f, 0.94f, 0.82f) * (0.45f + 0.55f * lit) // crisp frothy riffle highlight
                else -> Rgb(0.88f, 0.44f, 0.14f) * (0.48f + 0.52f * lit) // amber autumn reflection
            } * ripplePulse
            val c1 = OilColor.varnish(rawCol.clamp01Rgb())
            val c2Col = OilColor.varnish((rawCol * 1.25f).clamp01Rgb())
            val flow3 = (terrain.flowPoint(min(1f, u + .002f), s.lateral * .86f) - pos).normalized()
            b.addSurfaceDab(pos, terrain.streamNormal, flow3, .009f, .075f * fade, s.size * fade, if (s.kind == 2) 6 else 0, c1, c2Col)
        }
    }

    /**
     * Updates 180 near-field (0.6-4.5m) floating golden sunbeam pollen & dust motes (swirling dramatically
     * with controller wind vortex!) plus 40 sparkling Monet water-glint caustics along the brook.
     * Fixed capacity = [AUTUMN_DUST_QUADS] (220 quads).
     */
    fun updateSunbeamDustAndCaustics(
        b: StrokeMeshBuilder,
        seeds: List<FallingLeafSeed>,
        terrain: AutumnTerrain,
        eyePos: Vec3,
        time: Float,
        initial: Boolean = false,
        vortexState: AutumnVortexState? = null,
    ) {
        b.clearForRewrite()
        if (initial) b.expandBounds(0f, 10f, 0f, 220f, 44f, 220f)

        val wind = Atmosphere.AUTUMN.wind
        val vortexOn = vortexState?.active == true
        val vc = vortexState?.center ?: Vec3.ZERO
        val vStr = vortexState?.strength ?: 0f
        val vSpin = vortexState?.spinPhase ?: 0f
        val box = 9.0f
        val boxY = 4.6f

        // 1) 180 Near-field floating golden pollen & sunbeam dust motes around the viewer!
        for (i in 0 until SUNBEAM_DUST_COUNT) {
            val s = seeds[i]
            var px = s.rx * box + wind.x * time * (0.18f + 0.28f * s.qx) + sin(time * (0.65f + s.qy) + s.qz * TAU) * 0.42f
            var py = s.ry * boxY + sin(time * (0.55f + s.qw) + s.rx * TAU) * 0.36f - time * 0.04f
            var pz = s.rz * box + wind.y * time * (0.18f + 0.28f * s.qx) + cos(time * (0.72f + s.qz) + s.qw * TAU) * 0.42f

            px = wrapBox(px, eyePos.x, box)
            py = wrapBox(py, eyePos.y + 0.20f, boxY)
            pz = wrapBox(pz, eyePos.z, box)

            var vortexBoost = 0f
            if (vortexOn) {
                val dx = px - vc.x
                val dz = pz - vc.z
                val d = hypot(dx, dz)
                if (d < 5.5f && d > 0.05f) {
                    val f = (1f - d / 5.5f) * vStr
                    vortexBoost = f
                    val ang = f * (1.85f + 0.5f * sin(vSpin + s.qw * 8f))
                    val cs = cos(ang); val sn = sin(ang)
                    px = vc.x + dx * cs - dz * sn
                    pz = vc.z + dx * sn + dz * cs
                    py += f * (0.65f + 0.45f * s.qy)
                }
            }

            val ground = terrain.groundHeightAt(px, pz)
            val dEye = kotlin.math.sqrt((px - eyePos.x).let { it * it } + (py - eyePos.y).let { it * it } + (pz - eyePos.z).let { it * it })
            val rangeFade = smoothstep(0.45f, 0.95f, dEye) * (1f - smoothstep(3.4f, 4.5f, dEye))
            val alive = rangeFade * smoothstep(ground, ground + 0.25f, py)
            if (alive < 0.02f) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 4, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                continue
            }
            val pos = Vec3(px, py, pz)
            val sunLit = max(terrain.woodSunAt(px, py, pz), 0.72f * vortexBoost)
            val twinkle = 0.42f + 0.58f * (0.5f + 0.5f * sin(time * (2.4f + 3.2f * s.rw) + i * 1.9f))
            val gold = Rgb(1.00f, 0.88f, 0.46f).mix(Rgb(1.00f, 0.96f, 0.74f), s.qx)
            val gain = (0.14f + 0.56f * sunLit + 0.35f * vortexBoost) * twinkle * alive
            val toEye = (eyePos - pos).normalized()
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val sz = (0.024f + 0.032f * s.rx) * (0.8f + 0.4f * sunLit)
            b.addDab(pos, Vec3.UP, across, toEye, sz, sz, if (sunLit > 0.7f) 6 else 4, gold * gain, gold * (gain * 1.2f), alreadyLinear = true)
        }

        // 2) 40 Sparkling golden sunlight diamond-glint caustics twinkling along the babbling brook!
        val distToBridge = hypot(eyePos.x - AutumnTerrain.BRIDGE_CENTER.x, eyePos.z - AutumnTerrain.BRIDGE_CENTER.y)
        val streamVisible = distToBridge < 56f
        for (i in 0 until STREAM_CAUSTIC_COUNT) {
            if (!streamVisible) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 6, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                continue
            }
            val s = seeds[SUNBEAM_DUST_COUNT + i]
            val u = 0.08f + 0.84f * s.rx
            val pos = terrain.flowPoint(u, (s.ry * 2f - 1f) * .70f) + Vec3.UP * .026f
            val (wx, wy, wz) = pos
            val lit = terrain.woodSunAt(wx, wy + 0.3f, wz)
            val glint = (0.5f + 0.5f * sin(time * (3.6f + 4.2f * s.rz) + i * 2.3f)).pow(3f)
            val col = Rgb(1.00f, 0.92f, 0.58f) * (0.72f * glint * (0.35f + 0.65f * lit))
            val toEye = (eyePos - pos).let { if (it.lengthSq() < 1e-4f) Vec3.UP else it.normalized() }
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val sz = (0.14f + 0.22f * s.rw) * (0.6f + 0.6f * glint)
            b.addDab(pos, Vec3.UP, across, toEye, sz, sz, 6, col, col * 1.25f, alreadyLinear = true)
        }
    }
}
