// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.scene

import com.riba2534.oilpaint3d.interaction.AuroraRippleState
import com.riba2534.oilpaint3d.interaction.AuroraSnowImpulse
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.BrushAtlas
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
import kotlin.math.sqrt

/**
 * Prepares the complete 3D living-oil-painting Aurora Arctic world off the main thread.
 * Every landmark, silhouette, colour palette, pine grove, twin mountain horn, fjord ring,
 * village shore light, cozy cabin, footprint trail, and 3-curtain animated aurora is ported
 * directly from `main-CQhsDeVg.js` and scaled for ultra-HD 6DoF stereo VR.
 */
object AuroraSceneBuilder {

    const val SKY_RADIUS = 820f
    const val AURORA_SCALE = 0.044f // Scales ~11km aurora coordinates cleanly inside 820m stereo sky dome

    data class CurtainRaySeed(
        val u0: Float,
        val s0: Float,
        val seed: Float,
        val curtain: Int,
        val kind: Int, // 0=ray, 1=broad glow, 2=bright foot, 3=rose tip
    ) {
        init {
            require(curtain in 0..2 && kind in 0..3)
        }

        val r = OilHash.hash4(seed)
        val q = OilHash.hash4(seed * 1.7f + 3f)

        val start = when (kind) {
            0 -> if (r.x < 0.55f) (q.y - 0.35f) * 0.04f else s0 * 0.65f
            1 -> s0 * 0.50f
            else -> (q.y - 0.5f) * 0.025f
        }
        val width = when (kind) {
            0 -> (10f + 10f * r.y) * (if (q.x > 0.82f) 1.9f else 1.0f)
            1 -> 28f + 16f * r.y
            2 -> 13f + 10f * r.y
            else -> 9f + 7f * r.y
        }
        private val lower = OilColor.FixedJitter(r.y, r.z, r.x, 0.22f)
        private val upper = OilColor.FixedJitter(q.y, q.z, q.x, 0.22f)
        private val base = when (kind) {
            0, 1 -> OilColor.curtainBase(start)
            2 -> lower.apply(Rgb(0.45f, 1f, 0.46f).mix(Rgb(0.85f, 1f, 0.82f), 0.35f + 0.45f * r.x))
            else -> lower.apply(Rgb(0.95f, 0.28f, 0.62f).mix(Rgb(0.75f, 0.22f, 0.88f), r.x))
        }
        private val cap = when (kind) {
            0 -> null // The tip moves with the local noise field.
            // This tip is always above the 0.16 foot boost band.
            1 -> upper.apply(OilColor.curtainBase(min(1f, start + (0.36f + 0.32f * r.z))))
            2 -> upper.apply(Rgb(0.08f, 0.92f, 0.55f))
            else -> upper.apply(Rgb(0.55f, 0.15f, 0.75f))
        }

        internal fun colors(out: FloatArray, intensity: Float, tip: Float, gain: Float, paint: Float) {
            if (gain == 0f) {
                out.fill(0f)
                return
            }
            if (kind < 2) lower.curtainInto(out, 0, start, intensity, base)
            else {
                out[0] = base.r
                out[1] = base.g
                out[2] = base.b
            }
            if (cap == null) upper.curtainInto(out, 3, tip, intensity)
            else {
                out[3] = cap.r
                out[4] = cap.g
                out[5] = cap.b
            }
            for (j in 0..2) {
                out[j] *= gain
                out[j + 3] *= gain * .92f
            }
            if (paint != 0f) {
                val gold = paint * gain
                out[0] += .38f * gold
                out[1] += .17f * gold
                out[2] += .026f * gold
            }
        }

        fun bottom(intensity: Float) = if (kind < 2) lower.apply(OilColor.curtainColour(start, intensity, base)) else base
        fun top(tip: Float, intensity: Float) = cap ?: upper.apply(OilColor.curtainColour(tip, intensity))
    }

    data class SnowParticleSeed(
        val rx: Float, val ry: Float, val rz: Float, val rw: Float,
        val qx: Float, val qy: Float, val qz: Float, val qw: Float,
        val flake: Boolean,
    )

    data class SkyWonderSeed(
        val phase: Float,
        val period: Float,
        val u0: Float,
        val elev: Float,
        val heading: Float,
        val kind: Int, // 0=meteor (6 segments), 1=nebula swirl glint, 2=fjord horizon sparkle
    )

    data class HearthSparkSeed(
        val rx: Float,
        val ry: Float,
        val rz: Float,
        val rw: Float,
    )

    class Prepared(
        val terrain: AuroraTerrain,
        val skyDome: StrokeMeshBuilder,
        val terrainMesh: StrokeMeshBuilder,
        val snowGroundStrokes: StrokeMeshBuilder,
        val rockHornStrokes: StrokeMeshBuilder,
        val pineCores: StrokeMeshBuilder,
        val pineStrokes: StrokeMeshBuilder,
        val fjordBase: StrokeMeshBuilder,
        val fjordAndMtnStrokes: StrokeMeshBuilder,
        val cabin: AuroraCabinBuilder.CabinMeshes,
        val auroraRaysDynamic: StrokeMeshBuilder,
        val snowFlurryDynamic: StrokeMeshBuilder,
        val skyWonderDynamic: StrokeMeshBuilder,
        val hearthAndDustDynamic: StrokeMeshBuilder,
        val smokeAndSteamDynamic: StrokeMeshBuilder,
        val wanderer: WandererBuilder.WandererMeshes,
        val raySeeds: List<CurtainRaySeed>,
        val snowSeeds: List<SnowParticleSeed>,
        val skyWonderSeeds: List<SkyWonderSeed>,
        val hearthSeeds: List<HearthSparkSeed>,
    )

    suspend fun prepare(archive: PaintArchive = PaintArchive(), onProgress: (Float, String) -> Unit = { _, _ -> }): Prepared = coroutineScope {
        onProgress(0.06f, "铺陈极地雪原地形 · Laying the snow ridge")
        val terrain = AuroraTerrain(gridSize = 193, archive = archive)
        val noise = NoiseTable.shared
        val moon = Atmosphere.AURORA.sunDir
        val spawn = terrain.spawn
        val eyeRef = Vec3(spawn.x, spawn.y + 2.0f, spawn.z + 4.8f)
        val cabinEye = Vec3(terrain.cabin.x, terrain.cabin.y + 2.0f, terrain.cabin.z + 10.5f)
        val lampPos = Vec3(spawn.x + 0.56f, spawn.y + 1.06f, spawn.z - 0.22f)

        fun nearestEye(p: Vec3): Vec3 =
            if ((p - cabinEye).lengthSq() < (p - eyeRef).lengthSq()) cabinEye else eyeRef

        fun moonOn(p: Vec3, n: Vec3): Float =
            terrain.woodSunAt(p.x, p.y, p.z) * clamp01(n.dot(moon) * 1.4f + 0.06f)

        fun auroraOn(x: Float, z: Float, n: Vec3): Float {
            val patch = noise.r(x / 900f, z / 900f)
            return clamp(1.1f * smoothstep(0.2f, 0.75f, patch) * max(n.y, 0f), 0f, 0.85f)
        }

        onProgress(0.24f, "并行绘制 4K 极光天空、针叶林、峡湾与雪地木屋 · Mixing paint")
        val terrainMeshDef = async(Dispatchers.Default) { archive.mesh("aurora_terrainMesh") { buildTerrainGrid(terrain, steps = terrain.gridSize - 1) } }
        val snowGroundDef = async(Dispatchers.Default) { archive.mesh("aurora_snowGround") { buildSnowGroundAndFootprints(terrain, noise, ::nearestEye, lampPos, ::moonOn, ::auroraOn) } }
        val rockHornsDef = async(Dispatchers.Default) { archive.mesh("aurora_rockHorns") { buildRockHornStrokes(terrain, noise, ::nearestEye, lampPos, ::moonOn, ::auroraOn) } }
        val pinesDef = async(Dispatchers.Default) { archive.pair("aurora_pines") { buildPines(terrain, ::nearestEye, lampPos, ::moonOn, ::auroraOn) } }
        val fjordDef = async(Dispatchers.Default) { archive.pair("aurora_fjord") { buildFjordAndMountains(terrain, noise, eyeRef) } }
        val cabinDef = async(Dispatchers.Default) { AuroraCabinBuilder.build(terrain) }
        val wandererDef = async(Dispatchers.Default) { WandererBuilder.build(SceneId.AURORA) }

        val skyDome = StrokeMeshBuilder(2600).apply {
            addSphere(Vec3.ZERO, SKY_RADIUS, rings = 36, segments = 72, inward = true)
        }
        val raySeeds = buildRaySeeds()
        val auroraRaysDyn = StrokeMeshBuilder(raySeeds.size)
        updateAuroraRays(auroraRaysDyn, raySeeds, time = 0f, glowStrength = 1.12f, initial = true)

        val snowSeeds = buildSnowSeeds(count = 650)
        val snowDyn = StrokeMeshBuilder(snowSeeds.size)
        updateSnowFlurries(snowDyn, snowSeeds, terrain, eyePos = spawn, lampPos = lampPos, time = 0f, initial = true)

        val cabinBuilt = cabinDef.await()
        val skyWonderSeeds = buildSkyWonderSeeds()
        val skyWonderDyn = StrokeMeshBuilder(SKY_WONDER_QUADS)
        updateSkyWonder(skyWonderDyn, skyWonderSeeds, time = 0f, initial = true)

        val hearthSeeds = buildHearthSeeds()
        val hearthAndDustDyn = StrokeMeshBuilder(HEARTH_DUST_QUADS)
        updateHearthAndIceDust(
            hearthAndDustDyn, hearthSeeds, terrain, cabinBuilt.fireCenter, cabinBuilt.candlePositions,
            eyePos = spawn, lampPos = lampPos, time = 0f, initial = true,
        )

        val smokeAndSteamDyn = StrokeMeshBuilder(SMOKE_STEAM_QUADS)
        updateSmokeAndSteam(
            smokeAndSteamDyn, cabinBuilt.chimneyTop, cabinBuilt.mugSteamOrigin,
            eyePos = spawn, time = 0f, initial = true,
        )

        val (pineCores, pineStrokes) = pinesDef.await()
        val (fjordBase, fjordStrokes) = fjordDef.await()
        onProgress(0.96f, "笔触就绪 · First strokes")

        Prepared(
            terrain, skyDome, terrainMeshDef.await(),
            snowGroundDef.await(), rockHornsDef.await(), pineCores, pineStrokes,
            fjordBase, fjordStrokes, cabinBuilt, auroraRaysDyn,
            snowDyn, skyWonderDyn, hearthAndDustDyn, smokeAndSteamDyn,
            wandererDef.await(), raySeeds, snowSeeds, skyWonderSeeds, hearthSeeds,
        )
    }

    private fun buildTerrainGrid(terrain: AuroraTerrain, steps: Int): StrokeMeshBuilder {
        val b = StrokeMeshBuilder((steps + 1) * (steps + 1) / 2)
        val ext = terrain.extent
        val white = Rgb(1f, 1f, 1f)
        for (iz in 0..steps) {
            val vz = iz.toFloat() / steps
            val z = -ext + vz * 2f * ext
            for (ix in 0..steps) {
                val ux = ix.toFloat() / steps
                val x = -ext + ux * 2f * ext
                val y = terrain.heightAt(x, z) - 0.003f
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

    private fun buildSnowGroundAndFootprints(
        terrain: AuroraTerrain,
        noise: NoiseTable,
        nearestEye: (Vec3) -> Vec3,
        lampPos: Vec3,
        moonOn: (Vec3, Vec3) -> Float,
        auroraOn: (Float, Float, Vec3) -> Float,
    ): StrokeMeshBuilder {
        val b = StrokeMeshBuilder(30000)
        val wind = Atmosphere.AURORA.wind
        val spawn = terrain.spawn
        val focusY = spawn.y

        // Concentric LOD rings centered on spawn ridge + around cabin + along ridge spine
        fun scatterSnowZone(cx: Float, cz: Float, rx: Float, rz: Float, count: Int, sizeMin: Float, sizeMax: Float, seedBase: Long) {
            val rng = LcgRng(seedBase)
            repeat(count) { i ->
                val dx = (rng.nextFloat() * 2f - 1f)
                val dz = (rng.nextFloat() * 2f - 1f)
                val x = cx + dx * rx
                val z = cz + dz * rz
                if (abs(x) > terrain.extent - 4f || abs(z) > terrain.extent - 4f) return@repeat
                if (abs(x - terrain.cabin.x) < 4.2f && abs(z - terrain.cabin.z) < 3.7f) return@repeat
                val y = terrain.heightAt(x, z)
                if (y < 1.5f) return@repeat
                val n = terrain.normalAt(x, z)
                val rock = terrain.rockAt(x, z)
                val r = OilHash.hash4(x * 1.13f, z * 1.13f, i * 0.07f + 1f)
                val q = OilHash.hash4(x + 31.7f, z + 11.0f, i * 0.11f + 3f)
                val pos = Vec3(x, y, z)
                val xLit = moonOn(pos, n)
                val contour = (n cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }

                val c1Raw: Rgb
                val c2Raw: Rgb
                val own: Rgb
                val dir: Vec3
                val w: Float
                val l: Float
                val scale = lerp(sizeMin, sizeMax, rng.nextFloat())

                if (rock + (q.x - 0.5f) * 0.35f > 0.5f) {
                    val kind = noise.g(x / 41f, z / 41f)
                    c1Raw = OilColor.rockPaint(xLit, q.y, kind)
                    c2Raw = OilColor.rockPaint(xLit + 0.1f, q.w, kind + 0.2f) * 1.3f
                    val down = contour cross n
                    dir = (if (r.z > 0.7f) contour else down).normalized()
                    w = scale * (0.95f + 0.55f * r.z)
                    l = scale * (1.95f + 1.2f * r.w)
                    own = Rgb(0.45f, 0.42f, 0.42f)
                } else {
                    val a = auroraOn(x, z, n)
                    val kind = noise.r(x / 23f, z / 23f) + (q.z - 0.5f) * 0.25f
                    c1Raw = OilColor.snowPaint(xLit, q.y, a, kind)
                    var c2t = OilColor.snowPaint(xLit + 0.14f, q.w, a, kind + 0.12f)
                    if (q.w > 0.955f && xLit > 0.6f) c2t = Rgb(0.72f, 0.90f, 0.90f)
                    c2Raw = c2t
                    val wa = (noise.a(x / 31f, z / 31f) - 0.5f) * 1.7f + (q.y - 0.5f) * 0.5f
                    val alongWind = Vec3(wind.x * cos(wa) - wind.y * sin(wa), 0f, wind.x * sin(wa) + wind.y * cos(wa))
                    dir = alongWind.lerpTo(contour, smoothstep(0.97f, 0.80f, n.y)).normalized()
                    w = scale * (0.95f + 0.55f * r.z)
                    l = scale * (2.4f + 1.7f * r.w)
                    own = Rgb(0.96f, 0.96f, 0.96f)
                }

                val eyeRef = nearestEye(pos)
                var c1 = OilColor.lampOn(OilColor.jitter(c1Raw, r.w, r.z, r.y, 0.28f), own, pos, n, lampPos, 1.22f, terrain.warmOpenings)
                var c2 = OilColor.lampOn(OilColor.jitter(c2Raw, q.w, q.z, q.y, 0.28f), own * 1.12f, pos, n, lampPos, 1.22f, terrain.warmOpenings)
                c1 = OilColor.varnish(OilColor.hazed(c1, pos, eyeRef, focusY, Atmosphere.AURORA))
                c2 = OilColor.varnish(OilColor.hazed(c2, pos, eyeRef, focusY, Atmosphere.AURORA))

                b.addSurfaceDab(
                    pos = pos, surfaceNormal = n, dirHint = dir,
                    heightOffset = 0.005f + 0.017f * q.z,
                    width = w, length = l,
                    cell = (r.x * 8f).toInt().coerceIn(0, 7),
                    c1 = c1, c2 = c2, flipU = r.w > 0.5f, flipV = q.x > 0.5f,
                )
            }
        }

        // Ultra-dense unbroken hero snow carpet right around spawn & lantern pool (aurora_default.png!)
        scatterSnowZone(spawn.x, spawn.z - 2f, 22f, 22f, count = 6800, sizeMin = 0.45f, sizeMax = 0.82f, seedBase = 101L)
        // Mid ridge foreground toward the mountain horn
        scatterSnowZone(spawn.x, spawn.z - 42f, 44f, 48f, count = 6500, sizeMin = 0.78f, sizeMax = 1.48f, seedBase = 202L)
        // Thick sweeping snow plateau & warm doorway apron in front of the cabin (aurora_cabin.png!)
        scatterSnowZone(terrain.cabin.x, terrain.cabin.z + 9f, 26f, 22f, count = 7400, sizeMin = 0.44f, sizeMax = 0.82f, seedBase = 303L)
        // Upper ridge spine connecting spawn (z=300) all the way to cabin (z=-64)
        var rz = -20f
        var seg = 0L
        while (rz <= 250f) {
            scatterSnowZone(AuroraTerrain.crestX(rz), rz, 34f, 36f, count = 1350, sizeMin = 0.95f, sizeMax = 1.85f, seedBase = 400L + seg)
            rz += 54f
            seg++
        }

        // Iconic snow footprints trailing along the ridge crest behind & ahead of the wanderer!
        var leftFoot = false
        var fz = spawn.z + 18f
        while (fz >= spawn.z - 16f) {
            val fx = AuroraTerrain.crestX(fz)
            val nextX = AuroraTerrain.crestX(fz - 1f)
            val heading = kotlin.math.atan2(nextX - fx, -1f)
            leftFoot = !leftFoot
            val sideOff = (if (leftFoot) 0.11f else -0.11f) + sin(fz * 12.9898f) * 0.025f
            val px = fx + cos(heading) * sideOff
            val pz = fz - sin(heading) * sideOff
            if (terrain.rockAt(px, pz) < 0.5f) {
                val py = terrain.heightAt(px, pz)
                val pos = Vec3(px, py, pz)
                val n = terrain.normalAt(px, pz)
                val xLit = moonOn(pos, n)
                val ahead = Vec3(sin(heading), 0f, cos(heading))
                // Deep blue footprint hollow
                var cDep = Rgb(0.05f, 0.10f, 0.27f).mix(Rgb(0.13f, 0.26f, 0.47f), xLit * 0.7f)
                cDep = OilColor.varnish(OilColor.lampOn(cDep, Rgb(0.5f, 0.42f, 0.5f), pos, n, lampPos, 1.0f, terrain.warmOpenings))
                b.addSurfaceDab(pos, n, ahead, 0.10f, 0.18f, 0.38f, 4, cDep, cDep * 1.15f)
                // Bright moonlit snow rim next to each footprint
                val away = Vec3(-Atmosphere.AURORA.sunDir.x, 0f, -Atmosphere.AURORA.sunDir.z).normalized()
                val rimPos = pos + away * 0.10f
                var cRim = OilColor.snowPaint(xLit + 0.25f, 0.5f, auroraOn(rimPos.x, rimPos.z, n), 0.2f) * 1.08f
                cRim = OilColor.varnish(OilColor.lampOn(cRim, Rgb(0.95f, 0.95f, 0.95f), rimPos, n, lampPos, 1.0f, terrain.warmOpenings))
                b.addSurfaceDab(rimPos, n, (Vec3.UP cross away) + ahead * 0.4f, 0.12f, 0.08f, 0.30f, 1, cRim, cRim * 1.1f)
            }
            fz -= 0.74f
        }

        return b
    }

    private fun buildRockHornStrokes(
        terrain: AuroraTerrain,
        noise: NoiseTable,
        nearestEye: (Vec3) -> Vec3,
        lampPos: Vec3,
        moonOn: (Vec3, Vec3) -> Float,
        auroraOn: (Float, Float, Vec3) -> Float,
    ): StrokeMeshBuilder {
        val b = StrokeMeshBuilder(16500)
        val rng = LcgRng(4141L)
        val focusY = terrain.spawn.y

        // 1) Zero-gap jittered-grid vertical impasto cliff wall right behind & flanking the cabin (ref/aurora_cabin.png!)
        var gx = -80f
        var gridIdx = 0
        while (gx <= 80f) {
            var gz = -142f
            while (gz <= -4f) {
                val x = terrain.cabin.x + gx + (rng.nextFloat() - 0.5f) * 3.0f
                val z = terrain.cabin.z + gz + (rng.nextFloat() - 0.5f) * 3.0f
                gz += 3.5f
                gridIdx++
                if (abs(x) > terrain.extent - 8f || abs(z) > terrain.extent - 8f) continue
                if (abs(x - terrain.cabin.x) < 13f && abs(z - terrain.cabin.z) < 14f) continue
                val y = terrain.heightAt(x, z)
                if (y < terrain.cabin.y - 14f) continue
                val pos = Vec3(x, y, z)
                val n = terrain.normalAt(x, z)
                val contour = (n cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                val down = (contour cross n).normalized()
                val xLit = moonOn(pos, n) * 0.78f
                val r = OilHash.hash4(gridIdx * 1.91f + 13f)
                val q = OilHash.hash4(gridIdx * 2.37f + 57f)
                val kind = noise.g(x / 36f, z / 36f) + (q.x - 0.5f) * 0.30f
                // Moody deep midnight-indigo, violet-plum, and dark slate vertical brushwork
                var c = OilColor.rockPaint(xLit, q.y, kind)
                c += Rgb(0.006f, 0.025f, 0.040f) * max(n.y, 0f)
                val eyeRef = nearestEye(pos)
                c = OilColor.jitter(c, r.w, r.z, r.y, 0.36f)
                val c1 = OilColor.varnish(OilColor.hazed(c, pos, eyeRef, focusY, Atmosphere.AURORA))
                val c2 = OilColor.varnish(OilColor.hazed(c * 1.42f + Rgb(0.012f, 0.016f, 0.036f), pos, eyeRef, focusY, Atmosphere.AURORA))
                val w = 4.8f + 2.8f * r.y
                val l = 12.0f + 7.5f * r.w
                // Lift 1.05m along surface normal so concave cliff grid chords NEVER occlude these vertical rock strokes!
                b.addSurfaceDab(pos, n, down, 1.05f + 0.35f * q.z, w, l, (r.x * 8f).toInt().coerceIn(0, 7), c1, c2, r.w > 0.5f)
            }
            gx += 3.5f
        }
        // Extra medium detail impasto highlights layered cleanly in front of the cliff behind the cabin
        repeat(2000) { i ->
            val x = terrain.cabin.x + (rng.nextFloat() * 2f - 1f) * 76f
            val z = terrain.cabin.z - 6f - rng.nextFloat().pow(1.1f) * 125f
            if (abs(x) > terrain.extent - 8f || abs(z) > terrain.extent - 8f) return@repeat
            val y = terrain.heightAt(x, z)
            if (abs(x - terrain.cabin.x) < 10f && abs(z - terrain.cabin.z) < 11f) return@repeat
            if (y < terrain.cabin.y - 10f) return@repeat
            val pos = Vec3(x, y, z)
            val n = terrain.normalAt(x, z)
            val contour = (n cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val down = (contour cross n).normalized()
            val xLit = moonOn(pos, n) * 0.92f
            val r = OilHash.hash4(i * 3.13f + 29f)
            val q = OilHash.hash4(i * 1.67f + 71f)
            var c = OilColor.rockPaint(xLit, q.y, noise.g(x / 24f, z / 24f)) * 1.12f
            val eyeRef = nearestEye(pos)
            c = OilColor.jitter(c, r.w, r.z, r.y, 0.42f)
            val c1 = OilColor.varnish(OilColor.hazed(c, pos, eyeRef, focusY, Atmosphere.AURORA))
            val c2 = OilColor.varnish(OilColor.hazed(c * 1.38f, pos, eyeRef, focusY, Atmosphere.AURORA))
            b.addSurfaceDab(pos, n, down, 1.35f + 0.30f * q.z, 2.4f + 1.8f * r.y, 6.8f + 5.5f * r.w, (r.x * 8f).toInt().coerceIn(0, 7), c1, c2, r.w > 0.5f)
        }

        // 2) Twin monumental mountain horns & distant rocky canyon ridges
        var placed = 0
        var attempts = 0
        while (placed < 10500 && attempts < 130000) {
            attempts++
            val nearHorns = (attempts % 3) != 0
            val x = if (nearHorns) terrain.horns[attempts % 2].x + (rng.nextFloat() * 2f - 1f) * 135f
            else (rng.nextFloat() * 2f - 1f) * 440f
            val z = if (nearHorns) terrain.horns[attempts % 2].z + (rng.nextFloat() * 2f - 1f) * 135f
            else (rng.nextFloat() * 2f - 1f) * 440f
            if (abs(x) > terrain.extent - 8f || abs(z) > terrain.extent - 8f) continue
            val y = terrain.heightAt(x, z)
            if (abs(x - terrain.cabin.x) < 15f && abs(z - terrain.cabin.z) < 15f) continue
            if (y < 4f) continue
            val rock = terrain.rockAt(x, z)
            val horn = terrain.hornAt(x, z)
            val isRock = rock > 0.45f
            if (!isRock && horn < 0.25f) continue

            val pos = Vec3(x, y, z)
            val n = terrain.normalAt(x, z)
            val xLit = moonOn(pos, n)
            val r = OilHash.hash4(placed * 1.37f + 7f)
            val q = OilHash.hash4(placed * 1.7f + 41f)
            val contour = (n cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val down = (contour cross n).normalized()

            var c: Rgb
            val dir: Vec3
            val w: Float
            val l: Float
            val own: Rgb
            val sBoost = if (isRock) 1.25f + 0.55f * horn else 1.0f + 0.25f * horn
            if (isRock) {
                val kind = noise.g(x / 41f, z / 41f) + (q.x - 0.5f) * 0.2f
                val bed = r.z > 0.80f && horn < 0.97f
                c = if (bed && n.y > 0.42f && q.w > 0.35f) {
                    OilColor.snowPaint(xLit + 0.1f, q.y, 0.5f * auroraOn(x, z, n), 0.3f)
                } else {
                    OilColor.rockPaint(xLit, q.y, kind)
                }
                c += Rgb(0f, 0.045f, 0.035f) * max(n.y, 0f)
                dir = (if (bed) contour else down).normalized()
                w = (1.7f + 1.5f * r.y) * sBoost
                l = (4.8f + 4.2f * r.y) * sBoost
                own = Rgb(0.45f, 0.42f, 0.42f)
            } else {
                val kind = noise.r(x / 23f, z / 23f) + (q.z - 0.5f) * 0.25f
                c = OilColor.snowPaint(xLit, q.y, 0.6f * auroraOn(x, z, n), kind)
                dir = contour.lerpTo(down, lerp(0.25f + 0.5f * q.x, 0.9f, horn)).normalized()
                w = (2.4f + 1.8f * r.y) * sBoost
                l = (6.6f + 4.8f * r.y) * sBoost
                own = Rgb(0.95f, 0.95f, 0.95f)
            }

            val eyeRef = nearestEye(pos)
            c = OilColor.lampOn(OilColor.jitter(c, r.w, r.z, r.y, 0.32f), own, pos, n, lampPos, 1.0f, terrain.warmOpenings)
            val c1 = OilColor.varnish(OilColor.hazed(c, pos, eyeRef, focusY, Atmosphere.AURORA))
            val c2 = OilColor.varnish(OilColor.hazed(c * 1.32f + Rgb(0f, 0.01f, 0.015f), pos, eyeRef, focusY, Atmosphere.AURORA))
            b.addSurfaceDab(pos, n, dir, 0.85f + 0.25f * q.z, w, l, (r.x * 8f).toInt().coerceIn(0, 7), c1, c2, r.w > 0.5f)
            placed++
        }
        return b
    }

    private fun buildPines(
        terrain: AuroraTerrain,
        nearestEye: (Vec3) -> Vec3,
        lampPos: Vec3,
        moonOn: (Vec3, Vec3) -> Float,
        auroraOn: (Float, Float, Vec3) -> Float,
    ): Pair<StrokeMeshBuilder, StrokeMeshBuilder> {
        val cores = StrokeMeshBuilder(terrain.pines.size * 7)
        val strokes = StrokeMeshBuilder(26000)
        val rng = LcgRng(55219L)
        val focusY = terrain.spawn.y

        for (p in terrain.pines) {
            val treeCenter = Vec3(p.x, p.y + p.h * 0.5f, p.z)
            val eyeRef = nearestEye(treeCenter)
            // Solid dark-spruce inner core cone tucked inside boughs (stops at 0.85*h so top is organic snow-covered foliage!)
            val baseC = OilColor.varnish(OilColor.hazed(Rgb(0.010f, 0.028f, 0.044f), treeCenter, eyeRef, focusY, Atmosphere.AURORA))
            val apex = Vec3(p.x, p.y + p.h * 0.85f, p.z)
            val coreR = p.r * 0.64f
            val sides = 7
            for (k in 0 until sides) {
                val a0 = k.toFloat() / sides * TAU
                val a1 = (k + 1).toFloat() / sides * TAU
                val n = Vec3(cos((a0 + a1) * 0.5f), 0.25f, sin((a0 + a1) * 0.5f)).normalized()
                val i0 = cores.addVertex(apex.x, apex.y, apex.z, n.x, n.y, n.z, 0.5f, 1f, baseC)
                val i1 = cores.addVertex(p.x + cos(a1) * coreR, p.y, p.z + sin(a1) * coreR, n.x, n.y, n.z, 1f, 0f, baseC)
                val i2 = cores.addVertex(p.x + cos(a0) * coreR, p.y, p.z + sin(a0) * coreR, n.x, n.y, n.z, 0f, 0f, baseC)
                cores.addTri(i0, i1, i2)
            }

            // Sculptural arched snow-laden impasto bough strokes (adapted from Je() in aurora_main.js!)
            val nearSpawn = hypot(p.x - terrain.spawn.x, p.z - terrain.spawn.z) < 55f ||
                hypot(p.x - terrain.cabin.x, p.z - terrain.cabin.z) < 32f
            val close = p.full && abs(p.x - eyeRef.x) < 15f && abs(p.z - eyeRef.z) < 25f
            val tiers = if (p.full) (if (nearSpawn) (7 + p.h * 1.15f).toInt() else (5 + p.h * 0.75f).toInt()) else 4
            val leanX = (rng.nextFloat() - 0.5f) * 0.07f
            val leanZ = (rng.nextFloat() - 0.5f) * 0.07f
            val tipX = (rng.nextFloat() - 0.5f) * 0.20f
            val tipZ = (rng.nextFloat() - 0.5f) * 0.20f

            for (tier in 0 until tiers) {
                val o = (tier + 0.45f) / tiers
                val tierY = p.y + p.h * (0.10f + 0.87f * o)
                val tierRadius = p.r * (1f - o * 0.94f).pow(0.78f) + 0.16f
                val cx = p.x + p.h * (leanX * o + tipX * o * o * o)
                val cz = p.z + p.h * (leanZ * o + tipZ * o * o * o)
                val boughs = if (p.full) max(4, (3f + tierRadius * (if (nearSpawn) 4.8f else 3.2f)).toInt()) else 3
                val phase = rng.nextFloat() * TAU
                val fall = 0.29f + 0.54f * (1f - o) + 0.12f * sin(phase)

                for (bi in 0 until boughs) {
                    val ang = phase + (bi + rng.nextFloat() * 0.80f) / boughs * TAU
                    val ca = cos(ang); val sa = sin(ang)
                    val bend = sin(ang * 3f + tier * 1.53f + p.x)
                    val sy = tierY + (if (nearSpawn) .24f * bend else 0f)
                    val cRad = tierRadius * (if (nearSpawn) .97f + .18f * cos(ang * 5f + p.z) else 1f)
                    val droop = fall + (if (nearSpawn) .23f * bend else 0f)
                    val outDir = Vec3(ca, -droop, sa).normalized()
                    val sideDir = Vec3(-sa, 0f, ca)

                    // 1) Dark spruce-needle impasto under-bough
                    run {
                        val pos = Vec3(cx + ca * cRad * 0.56f, sy - cRad * droop * 0.44f, cz + sa * cRad * 0.56f)
                        val n = Vec3(ca, -0.25f, sa).normalized()
                        val rv = OilHash.hash4(rng.nextFloat() * 1000f)
                        val xLit = moonOn(pos, n)
                        var col = OilColor.paint3(Rgb(0.085f, 0.20f, 0.19f), Rgb(0.035f, 0.085f, 0.10f), Rgb(0.012f, 0.03f, 0.055f), xLit * 0.8f, rv.y)
                        col += Rgb(0f, 0.028f, 0.02f) * max(n.y + 0.4f, 0f) * 1.1f
                        col = OilColor.lampOn(OilColor.jitter(col, rv.w, rv.z, rv.y, 0.38f), Rgb(0.15f, 0.20f, 0.09f), pos, n, lampPos, 1.0f, terrain.warmOpenings)
                        val c1 = OilColor.varnish(OilColor.hazed(col, pos, eyeRef, focusY, Atmosphere.AURORA))
                        val c2 = OilColor.varnish(OilColor.hazed(col * 1.48f + Rgb(0f, 0.006f, 0.01f), pos, eyeRef, focusY, Atmosphere.AURORA))
                        val sw = cRad * (0.85f - 0.28f * o) * (0.88f + 0.26f * rv.x)
                        val sl = cRad * (1.38f - 0.38f * o) * (0.88f + 0.26f * rv.x)
                        val slabN = (outDir cross sideDir).normalized()
                        strokes.addDab(pos, outDir, sideDir, slabN, if (close) .64f * sw else sw, sl, (rv.z * 8f).toInt().coerceIn(0, 7), c1, c2, rv.w > 0.5f)
                    }

                    // 2) Thick bright icy-cyan & aurora-mint snow-crust impasto stroke resting on top!
                    run {
                        val pos = Vec3(cx + ca * cRad * 0.62f, sy - cRad * droop * 0.20f + 0.07f, cz + sa * cRad * 0.62f)
                        val n = Vec3(ca * 0.55f, 1f, sa * 0.55f).normalized()
                        val snowDir = Vec3(ca, -droop * 0.68f, sa).normalized()
                        val rv = OilHash.hash4(rng.nextFloat() * 1000f)
                        val xLit = moonOn(pos, n)
                        var col = OilColor.snowPaint(xLit, rv.y, 0.72f * auroraOn(pos.x, pos.z, n), 0.25f + 0.25f * rv.z)
                        col = OilColor.lampOn(OilColor.jitter(col, rv.w, rv.z, rv.y, 0.24f), Rgb(0.95f, 0.95f, 0.95f), pos, n, lampPos, 1.0f, terrain.warmOpenings)
                        val c1 = OilColor.varnish(OilColor.hazed(col, pos, eyeRef, focusY, Atmosphere.AURORA))
                        val c2 = OilColor.varnish(OilColor.hazed(col * 1.24f + Rgb(0f, 0.008f, 0.012f), pos, eyeRef, focusY, Atmosphere.AURORA))
                        val sw = cRad * (0.64f + 0.28f * o) * (0.86f + 0.28f * rv.x)
                        val sl = cRad * (0.98f + 0.26f * o) * (0.86f + 0.28f * rv.x)
                        if (close) {
                            // Splayed forklets and a bent snow cap share a tapered, darker keel.
                            val mid = pos + n * (sw * .06f)
                            val start = pos - snowDir * (sl * .52f)
                            val tip = pos + snowDir * (sl * (.39f + .20f * rv.z))
                            // Two triangular faces per side are sufficient for
                            // the tapered keel. The crossed needles carry colour.
                            fun edge(p: Vec3, tint: Float) = cores.addVertex(p.x, p.y, p.z, n.x, n.y, n.z,
                                0f, 0f, c1 * tint)
                            val base = edge(start, .32f)
                            val ridge = edge(mid + n * (sw * .08f), .90f)
                            val end = edge(tip, .63f)
                            val left = edge(mid - sideDir * (sw * .12f) - n * (sw * .08f), .29f)
                            val right = edge(mid + sideDir * (sw * .12f) - n * (sw * .08f), .46f)
                            cores.addTri(base, left, ridge)
                            cores.addTri(ridge, left, end)
                            cores.addTri(base, ridge, right)
                            cores.addTri(ridge, end, right)
                            for (sign in -1..1 step 2) {
                                val fork = (snowDir + sideDir * (sign * (.38f + .7f * rv.x)) - Vec3.UP * (.14f + .31f * rv.z * sign)).normalized()
                                strokes.addArchedDab(mid - snowDir * (sl * .18f), fork, (n cross fork).normalized(), n,
                                    sw * .34f, sl * (.48f + rv.y * .22f), sw * .055f, if (sign < 0) 3 else 7,
                                    c1 * .62f, c2, basePinned = true)
                            }
                        }
                        if (nearSpawn) {
                            strokes.addArchedDab(pos, snowDir, sideDir, n, sw * (if (close) .69f else .9f), sl, archLift = sw * 0.16f, cell = (rv.z * 8f).toInt().coerceIn(0, 7), c1 = c1, c2 = c2, flipU = rv.w > 0.5f)
                        } else {
                            strokes.addDab(pos, snowDir, sideDir, n, sw, sl, (rv.z * 8f).toInt().coerceIn(0, 7), c1, c2, rv.w > 0.5f)
                        }
                    }
                }
            }
            // Soft snow-dusted spruce crown tuft (3 crossed angled boughs at the apex instead of a floating stick)
            val spirePos = Vec3(p.x + p.h * (leanX + tipX), p.y + p.h * 0.94f, p.z + p.h * (leanZ + tipZ))
            val spCol = OilColor.varnish(OilColor.hazed(OilColor.snowPaint(0.72f, 0.5f, 0.62f, 0.25f), spirePos, eyeRef, focusY, Atmosphere.AURORA))
            for (k in 0 until 3) {
                val a = k * 2.094f
                val d = Vec3(cos(a) * 0.45f, -0.88f, sin(a) * 0.45f).normalized()
                val sd = Vec3(-sin(a), 0f, cos(a))
                strokes.addDab(spirePos + Vec3(cos(a) * 0.08f, 0f, sin(a) * 0.08f), d, sd, (d cross sd).normalized(), 0.24f + p.h * 0.025f, 0.42f + p.h * 0.04f, k, spCol, (spCol * 1.18f).clamp01Rgb())
            }
        }

        return cores to strokes
    }

    private fun buildFjordAndMountains(
        terrain: AuroraTerrain,
        noise: NoiseTable,
        eyeRef: Vec3,
    ): Pair<StrokeMeshBuilder, StrokeMeshBuilder> {
        val base = StrokeMeshBuilder(5000)
        val strokes = StrokeMeshBuilder(17200)
        val rng = LcgRng(7373L)
        val focusY = terrain.spawn.y

        // Vast reflective fjord water disc at y = 0 surrounding the peninsula
        val waterRings = floatArrayOf(120f, 340f, 540f, 760f)
        val segs = 96
        for (ri in 0 until waterRings.size - 1) {
            val r0 = waterRings[ri]
            val r1 = waterRings[ri + 1]
            val start = base.vertexCount
            for (s in 0..segs) {
                val a = s.toFloat() / segs * TAU
                val ca = sin(a); val cz = -cos(a)
                for (rad in floatArrayOf(r0, r1)) {
                    val wp = Vec3(ca * rad, 0f, cz * rad)
                    val wc = OilColor.varnish(OilColor.hazed(OilColor.waterPaint(wp, eyeRef, Vec3.ZERO) * 0.9f, wp, eyeRef, focusY, Atmosphere.AURORA))
                    base.addVertex(wp.x, wp.y, wp.z, 0f, 1f, 0f, s.toFloat() / segs, rad / 760f, wc)
                }
            }
            for (s in 0 until segs) {
                val k = start + s * 2
                base.addQuadIndices(k, k + 1, k + 3, k + 2)
            }
        }

        // 4,500 horizontal aurora-reflecting impasto fjord water swell strokes!
        repeat(4500) { i ->
            val a = rng.nextFloat() * TAU
            val rad = 260f * exp(rng.nextFloat() * kotlin.math.ln(720f / 260f))
            val wp = Vec3(sin(a) * rad, 0.35f, -cos(a) * rad)
            if (abs(wp.x) < terrain.extent && abs(wp.z) < terrain.extent && terrain.heightAt(wp.x, wp.z) > -0.5f) return@repeat
            val r = OilHash.hash4(i * 1.73f + 3f)
            val q = Vec2(wp.x - eyeRef.x, wp.z - eyeRef.z).normalized()
            val along = Vec3(-q.y, 0f, q.x)
            val wobble = Vec3(r.x - 0.5f, (r.y - 0.5f) * 0.5f, r.z - 0.5f) * 0.16f
            var c = OilColor.waterPaint(wp, eyeRef, wobble)
            val colDir = Vec3(wp.x - eyeRef.x, 0.32f * hypot(wp.x - eyeRef.x, wp.z - eyeRef.z), wp.z - eyeRef.z).normalized()
            val auroraMirror = OilColor.auroraSoft(colDir, 0f, 1.35f)
            if (r.w > 0.62f) {
                val mirrorGain = if (r.w > 0.84f) 0.92f else 0.48f
                c += auroraMirror * mirrorGain + Rgb(0.012f, 0.055f, 0.062f) * mirrorGain
            }
            c *= 0.58f + 1.15f * r.x * r.x
            val c1 = OilColor.varnish(OilColor.hazed(OilColor.jitter(c, r.y, r.z, r.w, 0.30f), wp, eyeRef, focusY, Atmosphere.AURORA))
            val c2 = OilColor.varnish(OilColor.hazed(c * 1.48f + Rgb(0f, 0.022f, 0.020f), wp, eyeRef, focusY, Atmosphere.AURORA))
            strokes.addSurfaceDab(wp, Vec3.UP, along, 0.25f, rad * (0.028f + 0.032f * r.y), rad * (0.044f + 0.056f * r.w), (r.x * 4f).toInt().coerceIn(0, 3), c1, c2)
        }

        // Dedicated luminous emerald-cyan-violet Aurora mirror reflection ribbons shimmering on the fjord waters!
        repeat(2400) { i ->
            // Concentrate reflection corridors in the northern, eastern & western fjord bays visible from ridge & overlook
            val bay = i % 3
            val baseAng = when (bay) {
                0 -> -0.15f + (rng.nextFloat() - 0.5f) * 1.25f // North fjord opening
                1 -> 1.15f + (rng.nextFloat() - 0.5f) * 1.15f  // East fjord channel
                else -> -1.25f + (rng.nextFloat() - 0.5f) * 1.15f // West fjord channel
            }
            val rad = 210f + rng.nextFloat().pow(1.15f) * 470f
            val wp = Vec3(sin(baseAng) * rad, 0.42f, -cos(baseAng) * rad)
            if (abs(wp.x) < terrain.extent && abs(wp.z) < terrain.extent && terrain.heightAt(wp.x, wp.z) > -0.5f) return@repeat
            val r = OilHash.hash4(i * 2.31f + 17f)
            val q = Vec2(wp.x - eyeRef.x, wp.z - eyeRef.z).normalized()
            val along = Vec3(-q.y, 0f, q.x)
            val ribbonBand = sin(baseAng * 5.5f + rad * 0.018f) * 0.5f + 0.5f
            val emerald = Rgb(0.06f, 0.46f, 0.34f)
            val violet = Rgb(0.24f, 0.14f, 0.44f)
            val cyan = Rgb(0.08f, 0.38f, 0.48f)
            var refl = emerald.mix(cyan, r.y).mix(violet, ribbonBand * 0.58f) * (0.55f + 0.72f * r.z)
            refl = OilColor.jitter(refl, r.w, r.x, r.y, 0.28f)
            val c1 = OilColor.varnish(OilColor.hazed(refl, wp, eyeRef, focusY, Atmosphere.AURORA))
            val c2 = OilColor.varnish(OilColor.hazed((refl * 1.45f + Rgb(0.02f, 0.06f, 0.05f)).clamp01Rgb(), wp, eyeRef, focusY, Atmosphere.AURORA))
            val w = rad * (0.012f + 0.018f * r.y)
            val l = rad * (0.048f + 0.052f * r.w)
            strokes.addSurfaceDab(wp, Vec3.UP, along, 0.32f, w, l, if (i % 3 == 0) 6 else (i % 3), c1, c2)
        }

        // 3 monumental layered snowy/rocky mountain rings framing the entire 360 horizon!
        data class MtnRing(val r: Float, val top: Float, val seed: Float, val openA: Float, val openMin: Float, val openMax: Float, val count: Int)
        val rings = listOf(
            MtnRing(520f, 165f, 3.1f, 0f, 0.3f, 1.0f, 3400),
            MtnRing(635f, 240f, 11.7f, 0.35f, 0.12f, 0.6f, 3000),
            MtnRing(745f, 315f, 23.9f, 0f, 0f, 0f, 2500),
        )
        fun ringHeight(m: MtnRing, ang: Float): Float {
            val ca = cos(ang); val sa = sin(ang)
            val o = 0.45f + 0.55f * PerlinNoise.noise2D(ca * 2.2f + m.seed, sa * 2.2f) +
                0.28f * PerlinNoise.noise2D(ca * 6.5f, sa * 6.5f + m.seed) +
                0.12f * PerlinNoise.noise2D(ca * 17f + m.seed, sa * 17f)
            val diff = abs(((ang - m.openA + PI.toFloat() * 3f) % TAU) - PI.toFloat())
            val openMul = if (m.openMax > 0f) 0.1f + 0.9f * smoothstep(m.openMin, m.openMax, diff) else 1f
            return m.top * openMul * clamp(o, 0.1f, 1.4f)
        }

        val moon = Atmosphere.AURORA.sunDir
        for ((ri, m) in rings.withIndex()) {
            val start = base.vertexCount
            val rSegs = 180
            for (s in 0..rSegs) {
                val a = s.toFloat() / rSegs * TAU
                val sx = sin(a) * m.r
                val sz = -cos(a) * m.r
                val mh = ringHeight(m, a)
                val botP = Vec3(sx, -15f, sz)
                val topP = Vec3(sx, mh, sz)
                val cBot = OilColor.varnish(OilColor.hazed(Rgb(0.03f, 0.055f, 0.085f), botP, eyeRef, focusY, Atmosphere.AURORA))
                val cTop = OilColor.varnish(OilColor.hazed(Rgb(0.11f, 0.21f, 0.31f), topP, eyeRef, focusY, Atmosphere.AURORA))
                base.addVertex(botP.x, botP.y, botP.z, -sin(a), 0.3f, cos(a), s.toFloat() / rSegs, 0f, cBot)
                base.addVertex(topP.x, topP.y, topP.z, -sin(a), 0.5f, cos(a), s.toFloat() / rSegs, 1f, cTop)
            }
            for (s in 0 until rSegs) {
                val k = start + s * 2
                base.addQuadIndices(k, k + 1, k + 3, k + 2)
            }

            // Bold painterly mountain-face impasto brushstrokes
            repeat(m.count) {
                val a = rng.nextFloat() * TAU
                val mh = ringHeight(m, a)
                val hFrac = rng.nextFloat().pow(0.8f)
                val rad = m.r - 8f - 14f * rng.nextFloat()
                val wp = Vec3(sin(a) * rad, hFrac * mh, -cos(a) * rad)
                val inDir = Vec3(-sin(a), 0.45f, cos(a)).normalized()
                val side = Vec3(cos(a), 0f, sin(a))
                val r4 = OilHash.hash4(rng.nextFloat() * 1000f)
                val xLit = clamp01(inDir.dot(moon) * 1.5f + 0.25f)
                val band = noise.g((wp.x + wp.z) / 520f, wp.y / 260f)
                val stone = hFrac < 0.08f || band + (r4.x - 0.5f) * 0.08f > 0.6f
                val cBase = if (stone) OilColor.rockPaint(xLit, r4.y, r4.z)
                else OilColor.snowPaint(xLit, r4.y, clamp01(0.65f * inDir.y), r4.z * 0.6f)
                val c1 = OilColor.varnish(OilColor.hazed(OilColor.jitter(cBase, r4.y, r4.z, r4.w, 0.20f) * 0.85f, wp, eyeRef, focusY, Atmosphere.AURORA))
                val c2 = OilColor.varnish(OilColor.hazed(cBase * 0.96f, wp, eyeRef, focusY, Atmosphere.AURORA))
                val dir = (Vec3(0f, 0.6f, 0f) + side * (if (ri % 2 == 0) 0.8f else -0.8f) + Vec3(0f, (r4.w - 0.5f) * 0.4f, 0f)).normalized()
                strokes.addDab(wp, dir, (dir cross inDir).normalized(), inDir, m.r * (0.0085f + 0.006f * r4.z), m.r * (0.022f + 0.020f * r4.w), (r4.x * 8f).toInt().coerceIn(0, 7), c1, c2)
            }
        }

        // Warm golden distant fjord village shore lights + broken water reflections!
        val clusters = listOf(0.86f to 16, -1.12f to 9, 2.30f to 7)
        for ((angBase, count) in clusters) {
            repeat(count) {
                val a = angBase + (rng.nextFloat() - 0.5f) * 0.09f
                val rad = 490f - rng.nextFloat() * 18f
                val wp = Vec3(sin(a) * rad, 3.5f + rng.nextFloat() * 9f, -cos(a) * rad)
                val c = Rgb(1.0f, 0.72f, 0.34f).mix(Rgb(1.0f, 0.88f, 0.62f), rng.nextFloat())
                val toEye = Vec3(eyeRef.x - wp.x, 0f, eyeRef.z - wp.z).normalized()
                val across = Vec3(-toEye.z, 0f, toEye.x)
                strokes.addDab(wp, Vec3.UP, across, toEye, 2.2f, 2.4f, 4, c, (c * 1.2f).clamp01Rgb())
                // 3 shimmering horizontal reflections on the fjord water below each village light
                for (g in 1..3) {
                    val rp = Vec3(wp.x + toEye.x * (28f + 18f * g), 0.7f, wp.z + toEye.z * (28f + 18f * g))
                    val rc = c * (0.55f - 0.12f * g)
                    strokes.addSurfaceDab(rp, Vec3.UP, across, 0.4f, 1.4f, 10f - 2f * g, 1, rc, rc * 1.2f)
                }
            }
        }

        return base to strokes
    }

    /**
     * Evaluates the exact 3-curtain Aurora path `foot(u, k)` adapted from `aurora_main.js`
     * scaled cleanly to sit 130m–480m above/around the viewer inside the 820m VR sky dome.
     */
    private fun auroraFoot(u: Float, k: Int, t: Float, out: StrokeMeshBuilder.RayDab) {
        val x: Float
        val y: Float
        val z: Float
        when (k) {
            0 -> {
                val ph = u * 8f - t * 0.05f
                x = 11000f * u + 1500f * sin(ph)
                y = 1950f + 240f * sin(u * 5f + t * 0.05f) + 90f * sin(u * 31f - t * 0.7f)
                z = -9200f + 2300f * cos(ph * 0.83f + 0.5f) + 800f * sin(u * 19f + t * 0.33f) + 260f * sin(u * 47f - t * 0.65f)
            }
            1 -> {
                x = 15500f * u + 800f * sin(u * 6f + t * 0.04f)
                y = 2450f + 120f * sin(u * 23f + t * 0.5f)
                z = -15200f + 1600f * sin(u * 5f + 1.3f + t * 0.03f) + 500f * sin(u * 29f - t * 0.4f)
            }
            else -> {
                val ang = lerp(-1.42f, 1.10f, u * 0.5f + 0.5f)
                z = 2600f * kotlin.math.tan(ang)
                x = 1900f + 1500f * sin(z / 2600f + t * 0.05f) + 420f * sin(z / 700f - t * 0.33f)
                y = 2150f + 120f * sin(z / 500f + t * 0.6f)
            }
        }
        val dist = max(sqrt(x * x + y * y + z * z), 1f)
        val scale = when (k) {
            0 -> 580f
            1 -> 690f
            else -> 485f
        } / dist
        out.x = x * scale
        out.y = y * scale
        out.z = z * scale
    }

    /**
     * Continuous silky glowing base veil (rendered with `glowAdditive`, ZERO dark outlines or gaps!)
     * uniting all 3 monumental aurora ribbons from emerald lower rim to violet upper crown.
     */
    fun buildAuroraVeilStrokes(): StrokeMeshBuilder {
        val b = StrokeMeshBuilder(1200)
        val dab = b.rayDab()
        val rng = LcgRng(9091L)
        val counts = intArrayOf(520, 260, 380)
        for (k in 0..2) {
            val n = counts[k]
            for (i in 0 until n) {
                val u = (i.toFloat() / (n - 1)) * 1.94f - 0.97f + (rng.nextFloat() - 0.5f) * 0.012f
                val edge = smoothstep(1.0f, 0.78f, abs(u))
                if (edge < 0.05f) continue
                val r = OilHash.hash4(i * 2.13f + k * 71f)
                auroraFoot(u, k, 0f, dab)
                val foot = Vec3(dab.x, dab.y, dab.z)
                val toCenter = (-foot).normalized()
                val along = Vec3((r.w - 0.5f) * 0.08f, 1f, 0f).normalized()
                val across = (along cross toCenter).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }

                // Lower luminous electric-emerald & mint-lime aurora ribbon (blazing energy right above the ridge!)
                val lowLen = (if (k == 1) 145f else 195f) * (0.78f + 0.45f * r.z)
                val lowW = (26f + 18f * r.y) * (if (k == 1) 1.2f else 1.0f)
                val cLow1 = Rgb(0.10f, 0.58f, 0.34f) * edge
                val cLow2 = Rgb(0.03f, 0.30f, 0.34f) * edge
                b.addDab(foot, along, across, toCenter, lowW, lowLen, i % 4, cLow1, cLow2, basePinned = true)

                // Soaring upper cyan-to-violet aurora crown veil
                val hiPos = foot + Vec3(0f, lowLen * 0.52f, 0f)
                val hiLen = lowLen * 1.15f
                val cHi1 = Rgb(0.04f, 0.22f, 0.34f) * edge
                val cHi2 = Rgb(0.24f, 0.06f, 0.42f) * edge
                b.addDab(hiPos, along, across, toCenter, lowW * 1.15f, hiLen, (i + 2) % 4, cHi1, cHi2, basePinned = true)
            }
        }
        return b
    }

    private class CurtainNoise(k: Int) {
        private val noise = NoiseTable.shared
        val reach = NoiseTable.Row(noise, .21f + k * .17f, 0)
        val ray = NoiseTable.Row(noise, .63f + k * .29f, 1)
        val fine = NoiseTable.Row(noise, .11f + k * .4f, 2)
        val height = NoiseTable.Row(noise, .37f + k * .2f, 3)
    }

    // Safe publication by JVM class initialization. Only the immutable rows
    // depend on the curtain, never time, eye position or controller feedback.
    private object CurtainRows {
        val bands = Array(3) { CurtainNoise(it) }
        val length = NoiseTable.Row(NoiseTable.shared, .77f, 3)
    }

    internal fun buildRaySeeds(): List<CurtainRaySeed> {
        val rng = LcgRng(9092L)
        val list = ArrayList<CurtainRaySeed>(1450)
        val counts = intArrayOf(680, 250, 520)
        for (k in 0..2) {
            repeat(counts[k]) {
                val u0 = rng.nextFloat()
                val e = rng.nextFloat()
                val seed = rng.nextFloat() * 1000f
                val rw = OilHash.hash4(seed).w
                val kind = when {
                    rw < 0.54f -> 0
                    rw < 0.78f -> 1
                    rw < 0.94f -> 2
                    else -> 3
                }
                list.add(CurtainRaySeed(u0, e * e, seed, k, kind))
            }
        }
        return list
    }

    /**
     * Live 3D dynamic animation for 1,450 silky shimmering emerald-cyan-violet-rose aurora curtain spires!
     * Rendered via `glowAdditive` with silky vertical bristle glow cells (`0..3`) and linear HDR color!
     */
    fun updateAuroraRays(
        b: StrokeMeshBuilder,
        seeds: List<CurtainRaySeed>,
        time: Float,
        glowStrength: Float,
        initial: Boolean = false,
        rippleState: AuroraRippleState? = null,
        brushDirection: Float = 0f,
        brushPressure: Float = 0f,
        sight: CabinSight? = null,
    ) {
        // Keep the 1.7 * t phase finite even for a corrupt animation clock.
        val t = if ((time * 1.7f).isFinite()) time else 0f
        val glow = sanitizeFinite(glowStrength, 1f).coerceAtLeast(0f)
        val direction = clamp(sanitizeFinite(brushDirection), -1f, 1f)
        val pressure = clamp01(sanitizeFinite(brushPressure))
        val dab = b.rayDab()
        val rows = CurtainRows.bands
        val lengthRow = CurtainRows.length
        val hasRipple = rippleState?.hasActiveWave == true
        val waves = rippleState?.waves
        b.clearForRewrite()
        if (initial) b.expandBounds(0f, 220f, -200f, 760f, 520f, 760f)
        val tilt = direction * .24f * pressure
        val norm = sqrt(tilt * tilt + 1f)
        val alongX = tilt / norm
        val alongY = 1f / norm

        for (i in seeds.indices) {
            val s = seeds[i]
            val k = s.curtain
            val speed = if (k == 1) -0.002f else 0.0032f
            val u = fract(s.u0 + t * speed) * 2f - 1f
            auroraFoot(u, k, t, dab)
            val noise = rows[k]
            if (sight != null) {
                val maxLength = (if (k == 1) 185f else 245f) * 1.4f * (if (hasRipple) 1.79f else 1.38f)
                if (!sight.seesRay(dab.x, dab.y, dab.z, s.kind, pressure, maxLength)) continue
            }
            val edge = smoothstep(1.0f, 0.78f, abs(u)) * glow
            val r = s.r
            val q = s.q
            val near = if (k == 2) 1f else 0f

            var reach = smoothstep(0.24f, 0.68f, noise.reach.sample(u * 0.33f + t * 0.004f + k * 0.31f))
            reach = max(reach, 0.56f * near)
            val ray = lerp(1.0f, 0.45f, near) * noise.ray.sample(u * lerp(5f, 17f, near) - t * 0.028f) + 0.35f * near
            val fine = noise.fine.sample(u * lerp(21f, 55f, near) + t * 0.07f)
            val surgeD = (fract(u * 0.5f + 0.5f - t * 0.035f + k * 0.37f) - 0.5f) / 0.08f
            val surge = exp(-(surgeD * surgeD))

            var waveBoost = 0f
            if (hasRipple && waves != null) {
                for (wIdx in waves.indices) {
                    val wv = waves[wIdx]
                    if (!wv.active || wv.maxAge <= 0f || !wv.maxAge.isFinite() || !wv.age.isFinite() ||
                        !wv.strength.isFinite() || !wv.uCenter.isFinite() || !wv.radius.isFinite()) continue
                    val env = clamp01(1f - wv.age / wv.maxAge)
                    val ringDist = abs(abs(u - wv.uCenter) - wv.radius) / 0.15f
                    waveBoost += wv.strength * exp(-(ringDist * ringDist)) * env
                }
                if (waveBoost > 1.35f) waveBoost = 1.35f
            }

            val intensity = max(reach, 0.58f * surge) * (0.36f + 0.64f * smoothstep(0.28f, 0.75f, ray)) *
                (0.60f + 0.85f * fine) * (1f + 1.50f * surge) * (1f + 0.88f * waveBoost)

            val baseLen = (if (k == 1) 185f else 245f) *
                (0.60f + 0.80f * lengthRow.sample(u * 1.1f - t * 0.003f)) *
                (1f + 0.38f * surge + 0.30f * waveBoost)
            val s0 = s.start
            val power: Float
            val h: Float
            var tip = 0f
            when (s.kind) {
                0 -> {
                    val sp = noise.height.sample(u * (if (k == 2) 83f else 37f) - t * 0.02f)
                    val tall = (0.34f + 0.42f * r.z) * (0.72f + 1.45f * sp * sp)
                    val mid = s0 + tall * 0.42f
                    val bold = q.x > 0.82f
                    val crown = 0.32f * smoothstep(0.35f, 0.75f, mid) * smoothstep(0.35f, 0.85f, intensity)
                    val burn = intensity * (exp(-mid * 1.65f) + crown) * (0.85f + 0.25f * sin(mid * 7f - t * 1.7f + u * 55f)) * edge
                    power = burn * (0.72f + 1.05f * q.z * q.z) * (if (bold) 1.35f else 1.0f)
                    tip = min(1.05f, s0 + tall * 0.95f)
                    h = baseLen * tall
                }
                1 -> {
                    val tall = 0.36f + 0.32f * r.z
                    val mid = s0 + tall * 0.48f
                    val burn = intensity * exp(-mid * 1.7f) * edge
                    power = burn * 0.58f
                    h = baseLen * tall
                }
                2 -> {
                    power = smoothstep(0.22f, 0.75f, intensity) * 1.15f * edge
                    h = baseLen * (0.12f + 0.14f * r.z)
                }
                else -> {
                    power = smoothstep(0.38f, 0.86f, intensity) * (0.58f + 0.55f * surge) * edge
                    h = baseLen * (0.10f + 0.12f * r.z)
                }
            }

            val clampedPow = min(power, 1.30f)
            val alive = smoothstep(0.03f, 0.14f, clampedPow)
            if (sight != null && alive == 0f) continue
            val paint = if (pressure == 0f) 0f else pressure * (.5f + .5f * sin(8f * u - t * direction))
            dab.y += s0 * baseLen + 27f * paint
            val gain = (if (s.kind == 2) 0.85f else 0.64f) * alive * clampedPow
            s.colors(dab.colors, intensity, tip, gain, paint)
            b.addRay(dab, alongX, if (s.kind == 3) -alongY else alongY,
                s.width * alive * (1f + paint * .7f), h * alive, i % 4)
        }
    }

    internal fun buildSnowSeeds(count: Int): List<SnowParticleSeed> = List(count) { id ->
        val r = OilHash.hash4(id * 1.13f + 3f)
        val q = OilHash.hash4(id * 2.71f + 19f)
        SnowParticleSeed(r.x, r.y, r.z, r.w, q.x, q.y, q.z, q.w, flake = q.x > 0.62f)
    }

    private fun wrapBox(v: Float, origin: Float, span: Float): Float {
        val d = ((v - origin + span * 0.5f) % span + span) % span
        return d - span * 0.5f + origin
    }

    /** Updates live 3D drifting snowflakes & wind-swept ground spindrift streaks around the viewer! */
    fun updateSnowFlurries(
        b: StrokeMeshBuilder,
        seeds: List<SnowParticleSeed>,
        terrain: AuroraTerrain,
        eyePos: Vec3,
        lampPos: Vec3,
        time: Float,
        initial: Boolean = false,
        snowImpulse: AuroraSnowImpulse? = null,
        sight: CabinSight? = null,
    ) {
        val wind = Atmosphere.AURORA.wind
        val boxX = 46f; val boxY = 14f; val boxZ = 46f
        val activeLamp = snowImpulse?.lampPos?.takeIf { it.isFinite() } ?: lampPos
        val lampStrength = 1.0f + (snowImpulse?.lampBoost ?: 0f) * 0.85f
        val swirlStrength = snowImpulse?.swirlStrength ?: 0f
        val swirlCenter = snowImpulse?.swirlCenter ?: Vec3.ZERO
        b.clearForRewrite()
        if (initial) b.expandBounds(0f, 220f, 0f, 520f, 260f, 520f)

        for (i in seeds.indices) {
            val s = seeds[i]
            var px = s.rx * boxX + wind.x * time * (if (s.flake) 1.2f + 1.4f * s.qy else 4.8f + 5.5f * s.qy)
            var py = s.ry * boxY - (if (s.flake) time * (0.45f + 0.45f * s.rw) else 0f)
            var pz = s.rz * boxZ + wind.y * time * (if (s.flake) 1.2f + 1.4f * s.qy else 4.8f + 5.5f * s.qy)
            if (s.flake) {
                px += sin(time * (0.7f + s.qz) + s.qw * 20f) * 0.55f
                pz += cos(time * (0.9f + s.qw) + s.qz * 20f) * 0.55f
            }
            px = wrapBox(px, eyePos.x, boxX)
            py = wrapBox(py, eyePos.y + 4.5f, boxY)
            pz = wrapBox(pz, eyePos.z, boxZ)

            var swirlFactor = 0f
            if (swirlStrength > 0.02f && s.flake) {
                val dx = px - swirlCenter.x
                val dz = pz - swirlCenter.z
                val d = hypot(dx, dz)
                if (d < 8.0f && d > 0.05f) {
                    val f = (1f - d / 8.0f) * swirlStrength
                    swirlFactor = f
                    val ang = f * (1.25f + 0.45f * sin(time * 3.5f + s.qw * 12f))
                    val cs = cos(ang); val sn = sin(ang)
                    px = swirlCenter.x + dx * cs - dz * sn
                    pz = swirlCenter.z + dx * sn + dz * cs
                    py += f * (0.65f + 0.55f * s.qz)
                }
            }

            val ground = terrain.heightAt(px, pz)
            val horizDist = hypot(px - eyePos.x, pz - eyePos.z)
            val edge = 1f - smoothstep(boxX * 0.36f, boxX * 0.5f, horizDist)
            val inRoom = terrain.inCabinFloor(px, pz)
            val alive: Float
            val w: Float
            val l: Float
            val along: Vec3
            if (s.flake) {
                alive = if (inRoom) 0f else smoothstep(ground, ground + 0.4f, py) * edge
                w = (0.042f + 0.032f * s.qz) * (1f + 0.35f * swirlFactor)
                l = w * (1.15f + 0.45f * swirlFactor)
                along = Vec3.UP
            } else {
                py = ground + 0.08f + 0.48f * s.ry * s.ry
                alive = if (inRoom) 0f else edge * (0.45f + 0.55f * s.qw)
                w = 0.045f
                l = 0.55f + 0.70f * s.qz
                along = Vec3(wind.x, 0.12f * sin(time * 2f + s.qw * 9f), wind.y).normalized()
            }

            val pos = Vec3(px, py, pz)
            if (sight != null && (alive <= 0f || !sight.seesSnow(pos, .5f * (w + l) * alive))) continue
            var c = Rgb(0.32f, 0.52f, 0.62f).mix(Rgb(0.55f, 0.78f, 0.82f), s.qz)
            if (swirlFactor > 0.01f) {
                c = c.mix(Rgb(0.50f, 1.0f, 0.82f), swirlFactor * 0.55f)
            }
            val lk = clamp01(OilColor.lampAt(pos, Vec3.UP, activeLamp, lampStrength) * 1.4f)
            c = c.mix(Rgb(0.98f, 0.78f, 0.48f), lk * 0.85f)
            val toEye = (eyePos - pos).normalized()
            val across = (along cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            b.addDab(pos, along, across, toEye, w * alive, l * alive, if (s.flake) 4 else (i % 3), c, (c * 1.18f).clamp01Rgb())
        }
    }

    // --------------------------------------------------------- New Zero-GC Wonder Dynamic Pools

    const val SKY_METEOR_COUNT = 12
    const val METEOR_SEGMENTS = 6
    const val SKY_SWIRL_STAR_COUNT = 48
    const val SKY_FJORD_GLINT_COUNT = 40
    const val SKY_WONDER_QUADS = SKY_METEOR_COUNT * METEOR_SEGMENTS + SKY_SWIRL_STAR_COUNT + SKY_FJORD_GLINT_COUNT // 160

    const val HEARTH_FLAME_PAIRS = 28
    const val HEARTH_SPARK_COUNT = 32
    const val HEARTH_WALL_GLOW_COUNT = 12
    const val CABIN_CANDLE_SLOTS = 6
    const val NEAR_ICE_DUST_COUNT = 114
    const val HEARTH_DUST_QUADS = HEARTH_FLAME_PAIRS * 2 + HEARTH_SPARK_COUNT + HEARTH_WALL_GLOW_COUNT + CABIN_CANDLE_SLOTS + NEAR_ICE_DUST_COUNT // 220

    const val CHIMNEY_SMOKE_COUNT = 52
    const val MUG_STEAM_COUNT = 20
    const val SMOKE_STEAM_QUADS = CHIMNEY_SMOKE_COUNT + MUG_STEAM_COUNT // 72

    private val ZERO_RGB = Rgb(0f, 0f, 0f)

    fun buildSkyWonderSeeds(): List<SkyWonderSeed> {
        val rng = LcgRng(9921L)
        val out = ArrayList<SkyWonderSeed>(SKY_METEOR_COUNT + SKY_SWIRL_STAR_COUNT + SKY_FJORD_GLINT_COUNT)
        // 12 staggered shooting oil-paint meteors arching across the Arctic night sky
        repeat(SKY_METEOR_COUNT) { i ->
            out.add(
                SkyWonderSeed(
                    phase = (i.toFloat() / SKY_METEOR_COUNT) * 9.5f + rng.nextFloat() * 1.4f,
                    period = 7.5f + rng.nextFloat() * 4.5f,
                    u0 = rng.nextFloat() * TAU,
                    elev = 0.24f + rng.nextFloat() * 0.44f,
                    heading = (if (i % 2 == 0) 1f else -1f) * (0.45f + rng.nextFloat() * 0.45f),
                    kind = 0,
                )
            )
        }
        // 48 pulsing Van Gogh Starry-Night nebula glints & multi-ring star twinkles
        repeat(SKY_SWIRL_STAR_COUNT) { i ->
            out.add(
                SkyWonderSeed(
                    phase = rng.nextFloat() * TAU,
                    period = 2.4f + rng.nextFloat() * 3.8f,
                    u0 = (i.toFloat() / SKY_SWIRL_STAR_COUNT) * TAU + (rng.nextFloat() - 0.5f) * 0.14f,
                    elev = 0.18f + rng.nextFloat() * 0.64f,
                    heading = rng.nextFloat(),
                    kind = 1,
                )
            )
        }
        // 40 shimmering distant aurora-curtain horizon sparkles hovering over the fjord
        repeat(SKY_FJORD_GLINT_COUNT) { i ->
            out.add(
                SkyWonderSeed(
                    phase = rng.nextFloat() * TAU,
                    period = 1.8f + rng.nextFloat() * 2.8f,
                    u0 = (i.toFloat() / SKY_FJORD_GLINT_COUNT) * TAU,
                    elev = -0.055f - rng.nextFloat() * 0.085f,
                    heading = rng.nextFloat(),
                    kind = 2,
                )
            )
        }
        return out
    }

    /**
     * Updates live shooting oil-paint meteors (cyan-gold curved trails), twinkling Starry Night
     * nebula halos, and shimmering aurora fjord reflections under `skyRoot` (`SKY_WONDER_QUADS` = 160 quads).
     */
    fun updateSkyWonder(
        b: StrokeMeshBuilder,
        seeds: List<SkyWonderSeed>,
        time: Float,
        initial: Boolean = false,
    ) {
        b.clearForRewrite()
        if (initial) b.expandBounds(0f, 120f, 0f, 760f, 680f, 760f)

        val skyShell = 660f
        for (i in seeds.indices) {
            val s = seeds[i]
            when (s.kind) {
                0 -> {
                    // Shooting oil-paint meteor: active for 1.35s out of each period
                    val cyc = ((time + s.phase) % s.period + s.period) % s.period
                    val activeDur = 1.35f
                    if (cyc > activeDur) {
                        repeat(METEOR_SEGMENTS) {
                            b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 0, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                        }
                        continue
                    }
                    val u = cyc / activeDur
                    val env = sin(u * PI.toFloat()).pow(0.72f)
                    val azBase = s.u0 + u * 0.56f * s.heading
                    val elBase = s.elev - u * 0.24f - u * u * 0.08f
                    val headPos = Vec3(
                        cos(elBase) * sin(azBase) * skyShell,
                        sin(elBase) * skyShell,
                        -cos(elBase) * cos(azBase) * skyShell,
                    )
                    val azPrev = s.u0 + (u - 0.03f) * 0.56f * s.heading
                    val elPrev = s.elev - (u - 0.03f) * 0.24f - (u - 0.03f) * (u - 0.03f) * 0.08f
                    val prevPos = Vec3(
                        cos(elPrev) * sin(azPrev) * skyShell,
                        sin(elPrev) * skyShell,
                        -cos(elPrev) * cos(azPrev) * skyShell,
                    )
                    val travelDir = (headPos - prevPos).normalized()
                    val toCenter = (-headPos).normalized()
                    val across = (travelDir cross toCenter).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }

                    for (seg in 0 until METEOR_SEGMENTS) {
                        val sf = seg.toFloat() / METEOR_SEGMENTS
                        val tailBack = sf * 58f
                        val segPos = headPos - travelDir * tailBack
                        val fade = (1f - sf).pow(1.45f) * env
                        val isHead = seg == 0
                        val cHead = Rgb(0.95f, 1.00f, 0.88f).mix(Rgb(0.32f, 0.96f, 0.82f), sf * 0.65f)
                        val cTail = Rgb(1.00f, 0.80f, 0.34f).mix(Rgb(0.24f, 0.68f, 0.86f), sf)
                        val gain = (if (isHead) 1.55f else 1.05f) * fade
                        val w = (if (isHead) 6.5f else lerp(4.8f, 1.4f, sf)) * (0.65f + 0.35f * env)
                        val l = (if (isHead) 16f else 15.5f) * (0.65f + 0.35f * env)
                        b.addDab(
                            center = segPos,
                            along = travelDir,
                            across = across,
                            normal = toCenter,
                            width = w,
                            length = l,
                            cell = if (isHead) 6 else (seg % 4),
                            c1 = cTail * gain,
                            c2 = cHead * gain,
                            alreadyLinear = true,
                        )
                    }
                }
                1 -> {
                    // Twinkling Van Gogh hero star / gently rotating nebula swirl glint
                    val az = s.u0 + time * 0.0025f * (if (s.heading > 0.5f) 1f else -1f)
                    val el = s.elev
                    val rDist = 720f
                    val pos = Vec3(cos(el) * sin(az) * rDist, sin(el) * rDist, -cos(el) * cos(az) * rDist)
                    val toCenter = (-pos).normalized()
                    val right = (toCenter cross Vec3.UP).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                    val up = (right cross toCenter).normalized()
                    val rotA = time * 0.25f + s.phase
                    val along = (up * cos(rotA) + right * sin(rotA)).normalized()
                    val across = (toCenter cross along).normalized()
                    val pulse = 0.45f + 0.55f * (0.5f + 0.5f * sin(time * (TAU / s.period) + s.phase))
                    val warmStar = s.heading > 0.55f
                    val col = if (warmStar) Rgb(0.95f, 0.84f, 0.42f) else Rgb(0.30f, 0.86f, 0.92f)
                    val sz = (if (warmStar) 18f else 32f) * (0.75f + 0.35f * pulse)
                    val gain = (if (warmStar) 0.52f else 0.22f) * pulse
                    b.addDab(pos, along, across, toCenter, sz, sz, if (warmStar) 6 else 7, col * gain, col * (gain * 1.15f), alreadyLinear = true)
                }
                else -> {
                    // Shimmering fjord horizon aurora mirror glint
                    val az = s.u0 + sin(time * 0.12f + s.phase) * 0.03f
                    val el = s.elev
                    val rDist = 590f
                    val pos = Vec3(cos(el) * sin(az) * rDist, sin(el) * rDist, -cos(el) * cos(az) * rDist)
                    val toCenter = (-pos).normalized()
                    val across = (Vec3.UP cross toCenter).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                    val shimmer = 0.30f + 0.70f * (0.5f + 0.5f * sin(time * (TAU / s.period) + s.phase))
                    val col = Rgb(0.10f, 0.72f, 0.50f).mix(Rgb(0.42f, 0.22f, 0.74f), s.heading) * (0.34f * shimmer)
                    b.addDab(pos, across, Vec3.UP, toCenter, 4.5f, 34f + 22f * s.heading, 4 + (i % 2), col, col * 1.2f, alreadyLinear = true)
                }
            }
        }
    }

    fun buildHearthSeeds(): List<HearthSparkSeed> = List(HEARTH_FLAME_PAIRS + HEARTH_SPARK_COUNT + NEAR_ICE_DUST_COUNT) { idx ->
        val r = OilHash.hash4(idx * 3.17f + 13.7f)
        HearthSparkSeed(r.x, r.y, r.z, r.w)
    }

    /**
     * Updates live cabin fireplace flames, rising embers, flickering warm interior firelight bounce,
     * dancing candle wicks, AND near-field (0.6-4.2m) 3D stereo ice-crystal diamond dust!
     * Fixed capacity = [HEARTH_DUST_QUADS] (220 quads).
     */
    fun updateHearthAndIceDust(
        b: StrokeMeshBuilder,
        seeds: List<HearthSparkSeed>,
        terrain: AuroraTerrain,
        fireCenter: Vec3,
        candlePositions: List<Vec3>,
        eyePos: Vec3,
        lampPos: Vec3,
        time: Float,
        initial: Boolean = false,
        snowImpulse: AuroraSnowImpulse? = null,
    ) {
        b.clearForRewrite()
        if (initial) b.expandBounds(0f, 220f, 0f, 520f, 260f, 520f)

        val distToCabin = hypot(eyePos.x - terrain.cabin.x, eyePos.z - terrain.cabin.z)
        val cabinFireVisible = distToCabin < 32f
        val flicker = 0.86f + 0.14f * sin(time * 9.3f) + 0.08f * sin(time * 16.7f + 1.1f)

        // 1) 28 crossed pairs (56 quads) of lively rising hearth flames
        for (i in 0 until HEARTH_FLAME_PAIRS) {
            val s = seeds[i]
            if (!cabinFireVisible) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 4, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.FORWARD, Vec3.RIGHT, 0f, 0f, 5, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                continue
            }
            val life = fract(s.rx + time * (1.25f + 0.95f * s.ry))
            val swayZ = sin(time * (5.5f + 3.2f * s.rz) + s.rw * TAU) * (0.04f + 0.09f * life)
            val swayX = cos(time * (4.8f + 2.6f * s.rw) + s.rz * TAU) * 0.03f * life
            val p = fireCenter + Vec3(
                -0.14f + (s.rz - 0.5f) * 0.16f + swayX,
                -0.36f + life * 0.86f,
                (s.rw - 0.5f) * 0.72f * (1f - life * 0.58f) + swayZ,
            )
            val cCore = Rgb(1.00f, 0.96f, 0.62f)
            val cMid = Rgb(1.00f, 0.56f, 0.10f)
            val cTip = Rgb(0.95f, 0.18f, 0.03f)
            val col = if (life < 0.45f) cCore.mix(cMid, life / 0.45f) else cMid.mix(cTip, (life - 0.45f) / 0.55f)
            val env = sin(life * PI.toFloat()).pow(0.65f) * flicker * 0.85f
            val sz = (1f - life * 0.52f) * (0.85f + 0.30f * s.ry)
            val lean = Vec3(swayX * 2f, 1f, swayZ * 2.5f).normalized()
            val c1 = col * env
            val c2 = (col * 1.25f) * env
            b.addDab(p, lean, Vec3(0f, 0f, 1f), Vec3(1f, 0f, 0f), 0.22f * sz, 0.42f * sz, 4 + (i % 2), c1, c2, alreadyLinear = true)
            b.addDab(p, lean, Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f), 0.22f * sz, 0.42f * sz, 5 - (i % 2), c1, c2, alreadyLinear = true)
        }

        // 2) 32 rising glowing embers & sparks swirling into the chimney flue
        for (i in 0 until HEARTH_SPARK_COUNT) {
            val s = seeds[HEARTH_FLAME_PAIRS + i]
            if (!cabinFireVisible) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 6, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                continue
            }
            val life = fract(s.ry + time * (0.55f + 0.65f * s.rx))
            val ang = time * (2.2f + 2.0f * s.rz) + s.rw * TAU
            val rad = 0.08f + 0.26f * (1f - life * 0.4f) * s.rz
            val p = fireCenter + Vec3(
                -0.12f + cos(ang) * rad * 0.45f,
                -0.25f + life * 1.15f,
                sin(ang) * rad * 1.55f,
            )
            val toEye = (eyePos - p).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.FORWARD else it.normalized() }
            val env = sin(life * PI.toFloat()) * (0.75f + 0.25f * sin(time * 14f + i * 2.1f))
            val sparkC = Rgb(1.0f, 0.84f, 0.34f).mix(Rgb(1.0f, 0.34f, 0.05f), life) * (1.25f * env)
            val sz = (0.042f + 0.036f * s.rx) * (1f - 0.45f * life)
            b.addDab(p, Vec3.UP, across, toEye, sz, sz * 1.35f, 6, sparkC, sparkC, alreadyLinear = true)
        }

        // 3) 12 flickering warm firelight wall/hearth/rafter bounce glazes breathing across the cozy studio!
        val bounceOffsets = arrayOf(
            Vec3(-2.30f, 0.65f, 0.00f), Vec3(-2.15f, 1.30f, -0.55f), Vec3(-2.15f, 1.30f, 0.55f),
            Vec3(-1.55f, 0.22f, 0.25f), Vec3(-1.35f, 1.45f, -1.25f), Vec3(-0.65f, 2.45f, -0.15f),
            Vec3(-2.45f, 0.55f, -0.75f), Vec3(-2.45f, 0.55f, 0.75f), Vec3(-0.20f, 1.25f, 0.45f),
            Vec3(0.45f, 1.40f, -0.45f), Vec3(-1.85f, 2.60f, 0.00f), Vec3(0.05f, 2.75f, -0.10f),
        )
        for (i in 0 until HEARTH_WALL_GLOW_COUNT) {
            if (!cabinFireVisible) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 4, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                continue
            }
            val p = terrain.cabin + bounceOffsets[i]
            val toEye = (eyePos - p).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.FORWARD else it.normalized() }
            val localFlicker = 0.78f + 0.22f * sin(time * (6.2f + i * 0.7f) + i * 1.4f)
            val warm = Rgb(1.0f, 0.48f, 0.11f) * (0.095f * localFlicker * flicker)
            val sz = if (i < 4) 1.55f else 1.95f
            b.addDab(p, Vec3.UP, across, toEye, sz, sz, 4 + (i % 2), warm, warm, alreadyLinear = true)
        }

        // 4) 6 dancing candle flames (mantel candelabra, table candle, hanging chandelier!)
        for (i in 0 until CABIN_CANDLE_SLOTS) {
            if (!cabinFireVisible || i >= candlePositions.size) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 4, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                continue
            }
            val sway = sin(time * (8.4f + i * 1.3f) + i * 2.1f) * 0.008f
            val p = candlePositions[i] + Vec3(sway, 0f, sway * 0.7f)
            val toEye = (eyePos - p).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.FORWARD else it.normalized() }
            val pulse = 0.85f + 0.15f * sin(time * (11.2f + i * 1.9f))
            val c1 = Rgb(1.0f, 0.68f, 0.18f) * (0.95f * pulse)
            val c2 = Rgb(1.0f, 0.96f, 0.70f) * (1.25f * pulse)
            b.addDab(p, Vec3.UP, across, toEye, 0.055f * pulse, 0.115f * pulse, 4, c1, c2, alreadyLinear = true)
        }

        // 5) 114 near-field (0.6-4.2m) shimmering 3D stereo ice-crystal diamond dust around the viewer!
        val activeLamp = snowImpulse?.lampPos?.takeIf { it.isFinite() } ?: lampPos
        val swirlStr = snowImpulse?.swirlStrength ?: 0f
        val swirlCenter = snowImpulse?.swirlCenter ?: Vec3.ZERO
        val wind = Atmosphere.AURORA.wind
        val box = 8.4f
        val boxY = 4.2f
        val seedBase = HEARTH_FLAME_PAIRS + HEARTH_SPARK_COUNT
        for (i in 0 until NEAR_ICE_DUST_COUNT) {
            val s = seeds[seedBase + i]
            var px = s.rx * box + wind.x * time * (0.45f + 0.55f * s.ry) + sin(time * (0.9f + s.rz) + s.rw * TAU) * 0.35f
            var py = s.ry * boxY - time * (0.14f + 0.18f * s.rw) + sin(time * 1.3f + s.rx * TAU) * 0.12f
            var pz = s.rz * box + wind.y * time * (0.45f + 0.55f * s.ry) + cos(time * (1.0f + s.rw) + s.rz * TAU) * 0.35f

            px = wrapBox(px, eyePos.x, box)
            py = wrapBox(py, eyePos.y + 0.25f, boxY)
            pz = wrapBox(pz, eyePos.z, box)

            if (swirlStr > 0.02f) {
                val dx = px - swirlCenter.x
                val dz = pz - swirlCenter.z
                val d = hypot(dx, dz)
                if (d < 4.5f && d > 0.05f) {
                    val f = (1f - d / 4.5f) * swirlStr
                    val ang = f * 1.45f
                    val cs = cos(ang); val sn = sin(ang)
                    px = swirlCenter.x + dx * cs - dz * sn
                    pz = swirlCenter.z + dx * sn + dz * cs
                    py += f * 0.35f
                }
            }

            val inRoom = terrain.inCabinFloor(px, pz)
            val dEye = sqrt((px - eyePos.x).let { it * it } + (py - eyePos.y).let { it * it } + (pz - eyePos.z).let { it * it })
            val rangeFade = smoothstep(0.45f, 0.90f, dEye) * (1f - smoothstep(3.1f, 4.2f, dEye))
            val ground = terrain.heightAt(px, pz)
            val alive = if (inRoom) 0f else rangeFade * smoothstep(ground, ground + 0.25f, py)
            if (alive < 0.02f) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 6, ZERO_RGB, ZERO_RGB, alreadyLinear = true)
                continue
            }
            val pos = Vec3(px, py, pz)
            val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(time * (3.2f + 4.4f * s.rw) + i * 2.7f)).pow(2f)
            val lk = clamp01(OilColor.lampAt(pos, Vec3.UP, activeLamp, 1.25f) * 1.6f)
            var col = Rgb(0.42f, 0.94f, 0.98f).mix(Rgb(0.54f, 1.0f, 0.72f), s.rz)
            col = col.mix(Rgb(1.0f, 0.84f, 0.44f), lk * 0.85f) * (0.48f * twinkle * alive)
            val toEye = (eyePos - pos).normalized()
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val sz = (0.022f + 0.026f * s.rx) * (0.7f + 0.5f * twinkle)
            b.addDab(pos, Vec3.UP, across, toEye, sz, sz, 6, col, col * 1.2f, alreadyLinear = true)
        }
    }

    /**
     * Updates translucent rising warm-grey cabin chimney woodsmoke puffs (`52` quads) and delicate
     * curling steam wisps rising from the hot ceramic mug (`20` quads) rendered via `impastoFading`.
     */
    fun updateSmokeAndSteam(
        b: StrokeMeshBuilder,
        chimneyTop: Vec3,
        mugSteamOrigin: Vec3,
        eyePos: Vec3,
        time: Float,
        initial: Boolean = false,
    ) {
        b.clearForRewrite()
        if (initial) b.expandBounds(chimneyTop.x, chimneyTop.y + 4f, chimneyTop.z, 24f, 16f, 24f)

        val wind = Atmosphere.AURORA.wind
        val distToCabin = hypot(eyePos.x - chimneyTop.x, eyePos.z - chimneyTop.z)

        // 1) 52 billowing warm-grey woodsmoke puffs curling downwind from the stone chimney
        for (i in 0 until CHIMNEY_SMOKE_COUNT) {
            val r = OilHash.hash4(i * 3.13f + 9.7f)
            val life = fract(i.toFloat() / CHIMNEY_SMOKE_COUNT + time * 0.075f)
            val p = chimneyTop + Vec3(
                wind.x * life * life * 9.5f + sin(life * 8.5f + time * 0.9f + r.z * TAU) * (0.25f + 0.55f * life),
                life * 7.8f,
                wind.y * life * life * 9.5f + cos(life * 7.5f + time * 0.8f + r.w * TAU) * (0.25f + 0.55f * life),
            )
            val alpha = smoothstep(0f, 0.14f, life) * (1f - smoothstep(0.45f, 1f, life)) * 0.44f
            val c = OilColor.varnish(Rgb(0.42f, 0.46f, 0.50f).mix(Rgb(0.16f, 0.34f, 0.38f), life * 0.72f))
            val sz = (0.42f + 1.85f * life) * (0.82f + 0.34f * r.x)
            val toEye = (eyePos - p).let { if (it.lengthSq() < 1e-4f) Vec3.FORWARD else it.normalized() }
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val rotA = life * 1.4f + r.y * TAU
            val along = (Vec3.UP * cos(rotA) + across * sin(rotA)).normalized()
            val ortho = (toEye cross along).normalized()
            b.addDab(p, along, ortho, toEye, sz * 0.82f, sz, 4 + (i % 2), c, (c * 1.15f).clamp01Rgb(), alpha = alpha)
        }

        // 2) 20 delicate curling translucent steam wisps rising from the hot ceramic mug inside the cabin
        val mugVisible = distToCabin < 14f
        for (i in 0 until MUG_STEAM_COUNT) {
            if (!mugVisible) {
                b.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 6, ZERO_RGB, ZERO_RGB, alpha = 0f)
                continue
            }
            val r = OilHash.hash4(i * 4.71f + 2.3f)
            val life = fract(i.toFloat() / MUG_STEAM_COUNT + time * 0.28f)
            val curl = 0.025f + 0.055f * life
            val p = mugSteamOrigin + Vec3(
                sin(life * 7.0f + time * 1.6f + r.x * TAU) * curl,
                life * 0.44f,
                cos(life * 6.5f + time * 1.4f + r.y * TAU) * curl,
            )
            val alpha = smoothstep(0f, 0.18f, life) * (1f - smoothstep(0.48f, 1f, life)) * 0.38f
            val c = Rgb(0.98f, 0.90f, 0.76f)
            val toEye = (eyePos - p).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
            val across = (Vec3.UP cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.FORWARD else it.normalized() }
            val w = 0.036f + 0.068f * life
            val l = 0.085f + 0.11f * life
            b.addDab(p, Vec3.UP, across, toEye, w, l, if (i % 2 == 0) 3 else 7, c, c, alpha = alpha)
        }
    }
}
