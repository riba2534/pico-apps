package com.riba2534.oilpaint3d.scene

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.riba2534.oilpaint3d.BuildConfig
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.riba2534.oilpaint3d.oil.AuroraTerrain
import com.riba2534.oilpaint3d.oil.AutumnTerrain
import com.riba2534.oilpaint3d.oil.Rgb
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.render.BrushAtlas
import com.riba2534.oilpaint3d.render.PaintArchive
import com.riba2534.oilpaint3d.render.GroundPaint
import com.riba2534.oilpaint3d.render.SkyAndGroundTextures
import kotlinx.coroutines.async
import kotlin.math.pow
import com.riba2534.oilpaint3d.render.RawMeshFactory
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import com.riba2534.oilpaint3d.render.sdk
import com.riba2534.oilpaint3d.render.transform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** Shared ultra-HD brush materials initialized once per session (holds strong texture refs). */
class SharedOilMaterials(
    val archive: PaintArchive,
    val impastoMasked: UnlitMaterial,
    val impastoFading: UnlitMaterial,
    val solidOpaque: UnlitMaterial,
    val glowAdditive: UnlitMaterial,
    val clampSampler: MaterialTextureSampler,
    @Suppress("unused") val impastoTex: TextureResource,
    @Suppress("unused") val glowTex: TextureResource,
    @Suppress("unused") val whiteTex: TextureResource,
)

/** One mesh for both eyes. Swap only after a successful upload. */
class OutdoorBatch(
    val builder: StrokeMeshBuilder,
    private val full: Pair<Entity, MeshResource>,
    private val smaller: Array<StrokeMeshBuilder>,
    private val models: List<Pair<Entity, MeshResource>>,
) {
    private var active: Entity? = full.first
    var visible = builder.vertexCount / 4
        private set
    var submitted = visible
        private set

    internal var compactUs = 0L
        private set
    internal var submitUs = 0L
        private set

    fun submit() {
        val begin = if (BuildConfig.DEBUG) System.nanoTime() else 0L
        visible = builder.vertexCount / 4
        val data = builder.finishQuads(smaller)
        val destination = if (data === builder) full else models[smaller.indexOf(data)]
        val ready = if (BuildConfig.DEBUG) System.nanoTime() else 0L
        val ok = visible == 0 || RawMeshFactory.updateDynamicVertices(destination.second, data)
        if (BuildConfig.DEBUG) {
            compactUs = (ready - begin) / 1000
            submitUs = if (visible == 0) 0L else (System.nanoTime() - ready) / 1000
            if (ok) submitted = if (visible > 0) data.vertexCount / 4 else 0
        }
        if (!ok) return
        val next = if (visible > 0) destination.first else null
        if (next !== active) {
            active?.enabled = false
            next?.enabled = true
            active = next
        }
    }
}

class BuiltAuroraScene(
    val terrain: AuroraTerrain,
    val skyRoot: Entity,
    val worldRoot: Entity,
    val wandererRoot: Entity,
    val wandererCloakEntity: Entity,
    val wandererLanternEntity: Entity?,
    val cabinCatEntity: Entity,
    val fireCenter: Vec3,
    val chimneyTop: Vec3,
    val mugSteamOrigin: Vec3,
    val candlePositions: List<Vec3>,
    val rays: OutdoorBatch,
    val raySeeds: List<AuroraSceneBuilder.CurtainRaySeed>,
    val snow: OutdoorBatch,
    val snowSeeds: List<AuroraSceneBuilder.SnowParticleSeed>,
    val skyWonderMesh: MeshResource,
    val skyWonderBuilder: StrokeMeshBuilder,
    val skyWonderSeeds: List<AuroraSceneBuilder.SkyWonderSeed>,
    val hearthDustMesh: MeshResource,
    val hearthDustBuilder: StrokeMeshBuilder,
    val hearthSeeds: List<AuroraSceneBuilder.HearthSparkSeed>,
    val smokeSteamMesh: MeshResource,
    val smokeSteamBuilder: StrokeMeshBuilder,
    @Suppress("unused") val skyTex: TextureResource,
    @Suppress("unused") val groundTex: TextureResource,
    val buildMs: Long,
)

class BuiltAutumnScene(
    val terrain: AutumnTerrain,
    val skyRoot: Entity,
    val worldRoot: Entity,
    val wandererRoot: Entity,
    val wandererCloakEntity: Entity,
    val fallingLeavesMesh: MeshResource,
    val fallingLeavesBuilder: StrokeMeshBuilder,
    val leafSeeds: List<AutumnSceneBuilder.FallingLeafSeed>,
    val livingStreamBirdsMesh: MeshResource,
    val livingStreamBirdsBuilder: StrokeMeshBuilder,
    val birdSeeds: List<AutumnSceneBuilder.BirdSeed>,
    val streamDriftSeeds: List<AutumnSceneBuilder.StreamDriftSeed>,
    val sunbeamDustMesh: MeshResource,
    val sunbeamDustBuilder: StrokeMeshBuilder,
    val dustSeeds: List<AutumnSceneBuilder.FallingLeafSeed>,
    @Suppress("unused") val skyTex: TextureResource,
    @Suppress("unused") val groundTex: TextureResource,
    val buildMs: Long,
)

/**
 * Builds and uploads ultra-HD textures and RawMesh batches asynchronously off the main thread,
 * yielding between native SDK uploads so the PICO Space Pro compositor never stalls.
 */
object SceneHost {
    private const val TAG = "OilPaintScene"

    private fun srgbOption(name: String) = TextureCreateOption().apply {
        this.name = name
        mipmapMode = TextureMipmapMode.GENERATE_ALL
        colorSpace = TextureColorSpace.SRGB
        textureEncoding = TextureEncoding.SRGB
    }

    private fun clampTrilinearSampler() = MaterialTextureSampler().apply {
        minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
        magFilter = SamplerMagFilter.LINEAR
        sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
    }

    private fun bitmap(data: IntArray, width: Int, straight: Boolean = false): Bitmap =
        Bitmap.createBitmap(width, data.size / width, Bitmap.Config.ARGB_8888).apply {
            if (straight) isPremultiplied = false
            setPixels(data, 0, width, 0, 0, width, height)
        }

    // LUT avoids four million nonlinear conversions on the headset.
    private fun glaze(sky: Bitmap, layer: IntArray) {
        val mix = IntArray(65536) {
            val energy = ((it shr 8) / 255f).pow(2.2f) + ((it and 255) / 255f).pow(2.2f)
            (energy.coerceAtMost(1f).pow(1f / 2.2f) * 255f + 0.5f).toInt()
        }
        val row = IntArray(sky.width)
        for (y in 0 until sky.height / 2) {
            sky.getPixels(row, 0, row.size, 0, y, row.size, 1)
            for (x in row.indices) {
                val v = layer[y * row.size + x]
                if (v == 0) continue
                val c = row[x]
                val r = mix[((c shr 8) and 65280) or (v shr 16)]
                val g = mix[(c and 65280) or ((v shr 8) and 255)]
                val b = mix[((c shl 8) and 65280) or (v and 255)]
                row[x] = (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
            sky.setPixels(row, 0, row.size, 0, y, row.size, 1)
        }
    }

    suspend fun createSharedMaterials(assets: android.content.res.AssetManager, onProgress: (Float, String) -> Unit): SharedOilMaterials {
        onProgress(0.02f, "研磨厚涂油画笔触图集 · Mixing impasto brushes")
        val archive = PaintArchive(open = { assets.open(it) }, log = if (BuildConfig.DEBUG) {
            { message -> if (BuildConfig.DEBUG) Log.i(TAG, message) }
        } else null)
        val atlasPair = withContext(Dispatchers.Default) {
            val fallback by lazy { BrushAtlas.renderPixelsSync() }
            val pigment = async { bitmap(archive.pixels("impasto", 2048 * 1024) { fallback.impastoPixels }, 2048, true) }
            val light = bitmap(archive.pixels("glow", 1024 * 512) { fallback.glowPixels }, 1024)
            pigment.await() to light
        }
        yield()
        val sampler = clampTrilinearSampler()
        val impastoTex = TextureResource.create(atlasPair.first, srgbOption("impasto_atlas"))
        atlasPair.first.recycle()
        yield()
        val glowTex = TextureResource.create(atlasPair.second, srgbOption("glow_atlas"))
        atlasPair.second.recycle()
        yield()

        // Tiny 4x4 pure white texture so UnlitMaterial solid meshes stay crisp with vertex colors
        val whiteBmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFFFFFF.toInt()) }
        val whiteTex = TextureResource.create(whiteBmp, srgbOption("white_solid"))
        whiteBmp.recycle()
        yield()

        val impastoMat = UnlitMaterial.create(BlendingMode.MASKED).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(impastoTex, sampler, 0))
            setOpacityThreshold(0.50f)
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(true)
        }
        // Softly fading impasto material reusing the unpremultiplied 512px brush atlas (zero dark halos!)
        val impastoFadingMat = UnlitMaterial.create(BlendingMode.FADE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(impastoTex, sampler, 0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(false)
        }
        val solidMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(whiteTex, sampler, 0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(true)
        }
        val glowMat = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(glowTex, sampler, 0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(false)
        }
        return SharedOilMaterials(
            archive = archive,
            impastoMasked = impastoMat,
            impastoFading = impastoFadingMat,
            solidOpaque = solidMat,
            glowAdditive = glowMat,
            clampSampler = sampler,
            impastoTex = impastoTex,
            glowTex = glowTex,
            whiteTex = whiteTex,
        )
    }

    private suspend fun uploadEntity(
        name: String,
        builder: StrokeMeshBuilder,
        mat: Material,
        dynamic: Boolean = false,
    ): Pair<Entity, MeshResource> {
        val mesh = RawMeshFactory.create(builder, name, dynamic = dynamic)
        val entity = ModelEntity(mesh, mat).apply { setName(name) }
        builder.parts.forEachIndexed { index, part ->
            yield()
            val partName = "${name}_$index"
            entity.addChild(ModelEntity(RawMeshFactory.create(part, partName), mat).apply { setName(partName) })
        }
        yield()
        return entity to mesh
    }

    private suspend fun outdoorBatch(parent: Entity, name: String, data: StrokeMeshBuilder,
                                     material: Material, vararg capacities: Int): OutdoorBatch {
        val full = uploadEntity(name, data, material, dynamic = true)
        parent.addChild(full.first)
        val center = data.boundsCenter()
        val half = data.boundsHalf()
        val black = Rgb(0f, 0f, 0f)
        val smaller = Array(capacities.size) { StrokeMeshBuilder(capacities[it]) }
        val models = smaller.mapIndexed { i, small ->
            small.expandBounds(center.x, center.y, center.z, half.x, half.y, half.z)
            repeat(capacities[i]) {
                small.addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 0, black, black)
            }
            val model = uploadEntity("${name}_through_windows_$i", small, material, dynamic = true)
            model.first.enabled = false
            parent.addChild(model.first)
            model
        }
        return OutdoorBatch(data, full, smaller, models)
    }

    private suspend fun mountWanderer(
        prefix: String,
        meshes: WandererBuilder.WandererMeshes,
        shared: SharedOilMaterials,
    ): Triple<Entity, Entity, Entity?> {
        val wandererRoot = Entity().apply { setName("${prefix}Wanderer") }
        wandererRoot.addChild(uploadEntity("${prefix}_wanderer_solid", meshes.solidBody, shared.solidOpaque).first)
        wandererRoot.addChild(uploadEntity("${prefix}_wanderer_dabs", meshes.impastoDabs, shared.impastoMasked).first)
        wandererRoot.addChild(uploadEntity("${prefix}_wanderer_shadow", meshes.shadowPatch, shared.impastoMasked).first)

        // Pivoted flowing cloak sub-entity at shoulder hinge for natural walking sway!
        val cloakEnt = Entity().apply {
            setName("${prefix}_wanderer_cloak")
            transform().setPosition(WandererBuilder.CLOAK_PIVOT.sdk())
        }
        cloakEnt.addChild(uploadEntity("${prefix}_wanderer_cloak_solid", meshes.cloakSolid, shared.solidOpaque).first)
        cloakEnt.addChild(uploadEntity("${prefix}_wanderer_cloak_dabs", meshes.cloakDabs, shared.impastoMasked).first)
        wandererRoot.addChild(cloakEnt)

        var lanternEnt: Entity? = null
        meshes.lanternGlow?.let {
            val ent = uploadEntity("${prefix}_lantern_glow", it, shared.glowAdditive).first
            ent.transform().setPosition(WandererBuilder.LANTERN_LOCAL_POS.sdk())
            wandererRoot.addChild(ent)
            lanternEnt = ent
        }
        meshes.lanternSnowPool?.let {
            wandererRoot.addChild(uploadEntity("${prefix}_lantern_pool", it, shared.glowAdditive).first)
        }
        return Triple(wandererRoot, cloakEnt, lanternEnt)
    }

    suspend fun buildAurora(
        shared: SharedOilMaterials,
        onProgress: (Float, String) -> Unit,
    ): BuiltAuroraScene {
        val t0 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        var bakedVeil = false
        val (prep, skyBitmap, groundBitmap) = withContext(Dispatchers.Default) {
            val scene = async { AuroraSceneBuilder.prepare(shared.archive) { p, label -> onProgress(p * 0.72f, label) } }
            val sky = async {
                val image = SkyAndGroundTextures.auroraSky()
                val layer = shared.archive.pixels("veil", 4096 * 1024) { IntArray(0) }
                if (layer.isNotEmpty()) {
                    glaze(image, layer)
                    bakedVeil = true
                }
                image
            }
            val prepared = scene.await()
            val ground = shared.archive.pixels("snow", 1024 * 1024) {
                GroundPaint.auroraTerrainUnderpainting(prepared.terrain)
            }
            Triple(prepared, sky.await(), bitmap(ground, 1024))
        }
        val t1 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        if (BuildConfig.DEBUG) Log.i(TAG, "Aurora CPU prepare ${t1 - t0} ms")
        onProgress(0.76f, "上传 4K 极光画布到显存 · Uploading textures & strokes")

        // Opaque sky sphere MUST keep depthWrite = true in Full stage style!
        val skyTex = TextureResource.create(skyBitmap, srgbOption("aurora_sky_4k"))
        skyBitmap.recycle()
        yield()
        val groundTex = TextureResource.create(groundBitmap, srgbOption("aurora_ground_2k"))
        groundBitmap.recycle()
        yield()

        val skyMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(skyTex, shared.clampSampler, 0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(true)
        }
        val groundMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(groundTex, shared.clampSampler, 0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(true)
        }

        val skyRoot = Entity().apply { setName("auroraSkyRoot") }
        skyRoot.addChild(uploadEntity("aurora_sky_dome", prep.skyDome, skyMat).first)
        if (BuildConfig.DEBUG) Log.i(TAG, "staticVeilBaked=$bakedVeil")
        if (!bakedVeil) {
            val fallback = withContext(Dispatchers.Default) { AuroraSceneBuilder.buildAuroraVeilStrokes() }
            skyRoot.addChild(uploadEntity("aurora_veil_strokes", fallback, shared.glowAdditive).first)
        }
        val rays = outdoorBatch(skyRoot, "aurora_rays_dyn", prep.auroraRaysDynamic, shared.glowAdditive,
            384, 768, 1056)
        val (skyWonderEnt, skyWonderMesh) = uploadEntity("aurora_sky_wonder_dyn", prep.skyWonderDynamic, shared.glowAdditive, dynamic = true)
        skyRoot.addChild(skyWonderEnt)
        onProgress(0.86f, "装载极地山峰、峡湾倒影与针叶林 · Mounting landscape")

        val worldRoot = Entity().apply { setName("auroraWorldRoot") }
        worldRoot.addChild(uploadEntity("aurora_terrain", prep.terrainMesh, groundMat).first)
        worldRoot.addChild(uploadEntity("aurora_snow_strokes", prep.snowGroundStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("aurora_rock_horns", prep.rockHornStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("aurora_pine_cores", prep.pineCores, shared.solidOpaque).first)
        worldRoot.addChild(uploadEntity("aurora_pine_strokes", prep.pineStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("aurora_fjord_base", prep.fjordBase, shared.solidOpaque).first)
        worldRoot.addChild(uploadEntity("aurora_fjord_strokes", prep.fjordAndMtnStrokes, shared.impastoMasked).first)
        onProgress(0.93f, "点亮温暖画室木屋与提灯旅人 · Lighting atelier cabin & lantern")

        worldRoot.addChild(uploadEntity("aurora_cabin_solid", prep.cabin.solid, shared.solidOpaque).first)
        worldRoot.addChild(uploadEntity("aurora_cabin_strokes", prep.cabin.strokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("aurora_cabin_frost", prep.cabin.translucentFrost, shared.impastoFading).first)
        worldRoot.addChild(uploadEntity("aurora_cabin_glow", prep.cabin.additiveGlow, shared.glowAdditive).first)

        // Breathing curled ginger cat pivoted on the cozy hearth rug!
        val cabinCatEnt = Entity().apply {
            setName("aurora_cabin_cat")
            transform().setPosition(prep.cabin.catPivot.sdk())
        }
        cabinCatEnt.addChild(uploadEntity("aurora_cabin_cat_solid", prep.cabin.catSolid, shared.solidOpaque).first)
        cabinCatEnt.addChild(uploadEntity("aurora_cabin_cat_strokes", prep.cabin.catStrokes, shared.impastoMasked).first)
        worldRoot.addChild(cabinCatEnt)

        val snow = outdoorBatch(worldRoot, "aurora_snow_flurry", prep.snowFlurryDynamic, shared.impastoMasked, 192)
        val (hearthDustEnt, hearthDustMesh) = uploadEntity("aurora_hearth_dust_dyn", prep.hearthAndDustDynamic, shared.glowAdditive, dynamic = true)
        worldRoot.addChild(hearthDustEnt)
        val (smokeSteamEnt, smokeSteamMesh) = uploadEntity("aurora_smoke_steam_dyn", prep.smokeAndSteamDynamic, shared.impastoFading, dynamic = true)
        worldRoot.addChild(smokeSteamEnt)

        val (wandererRoot, wandererCloakEnt, wandererLanternEnt) = mountWanderer("aurora", prep.wanderer, shared)
        worldRoot.addChild(wandererRoot)

        val totalMs = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() - t0 else 0L
        if (BuildConfig.DEBUG) Log.i(TAG, "Aurora ready in $totalMs ms (CPU=${t1 - t0} ms, SDK mount=${totalMs - (t1 - t0)} ms)")
        onProgress(1.0f, "极光画卷完成")
        return BuiltAuroraScene(
            terrain = prep.terrain,
            skyRoot = skyRoot,
            worldRoot = worldRoot,
            wandererRoot = wandererRoot,
            wandererCloakEntity = wandererCloakEnt,
            wandererLanternEntity = wandererLanternEnt,
            cabinCatEntity = cabinCatEnt,
            fireCenter = prep.cabin.fireCenter,
            chimneyTop = prep.cabin.chimneyTop,
            mugSteamOrigin = prep.cabin.mugSteamOrigin,
            candlePositions = prep.cabin.candlePositions,
            rays = rays,
            raySeeds = prep.raySeeds,
            snow = snow,
            snowSeeds = prep.snowSeeds,
            skyWonderMesh = skyWonderMesh,
            skyWonderBuilder = prep.skyWonderDynamic,
            skyWonderSeeds = prep.skyWonderSeeds,
            hearthDustMesh = hearthDustMesh,
            hearthDustBuilder = prep.hearthAndDustDynamic,
            hearthSeeds = prep.hearthSeeds,
            smokeSteamMesh = smokeSteamMesh,
            smokeSteamBuilder = prep.smokeAndSteamDynamic,
            skyTex = skyTex,
            groundTex = groundTex,
            buildMs = totalMs,
        )
    }

    suspend fun buildAutumn(
        shared: SharedOilMaterials,
        onProgress: (Float, String) -> Unit,
    ): BuiltAutumnScene {
        val t0 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        val (prep, skyBitmap, groundBitmap) = withContext(Dispatchers.Default) {
            val scene = async { AutumnSceneBuilder.prepare(shared.archive) { p, label -> onProgress(p * 0.72f, label) } }
            val sky = async {
                val image = SkyAndGroundTextures.autumnSky()
                image
            }
            val prepared = scene.await()
            val ground = shared.archive.pixels("leaves", 1024 * 1024) {
                GroundPaint.autumnTerrainUnderpainting(prepared.terrain)
            }
            Triple(prepared, sky.await(), bitmap(ground, 1024))
        }
        val t1 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        if (BuildConfig.DEBUG) Log.i(TAG, "Autumn CPU prepare ${t1 - t0} ms")
        onProgress(0.76f, "上传 4K 秋林与清溪画布到显存 · Uploading forest canvas")

        val skyTex = TextureResource.create(skyBitmap, srgbOption("autumn_sky_4k"))
        skyBitmap.recycle()
        yield()
        val groundTex = TextureResource.create(groundBitmap, srgbOption("autumn_ground_2k"))
        groundBitmap.recycle()
        yield()

        val skyMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(skyTex, shared.clampSampler, 0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(true)
        }
        val groundMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTextureParameter(MaterialTextureParameter(groundTex, shared.clampSampler, 0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(true)
        }

        val skyRoot = Entity().apply { setName("autumnSkyRoot") }
        skyRoot.addChild(uploadEntity("autumn_sky_dome", prep.skyDome, skyMat).first)
        onProgress(0.84f, "装载金秋树林、清溪木桥与微距花菇 · Mounting woodland")

        val worldRoot = Entity().apply { setName("autumnWorldRoot") }
        worldRoot.addChild(uploadEntity("autumn_terrain", prep.terrainMesh, groundMat).first)
        worldRoot.addChild(uploadEntity("autumn_leaf_carpet", prep.leafCarpetStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("autumn_ferns_grass", prep.fernGrassStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("autumn_trunks_solid", prep.trunksSolid, shared.solidOpaque).first)
        worldRoot.addChild(uploadEntity("autumn_bark_strokes", prep.barkStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("autumn_canopy_strokes", prep.canopyStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("autumn_stream_bridge_solid", prep.streamBridgeSolid, shared.solidOpaque).first)
        worldRoot.addChild(uploadEntity("autumn_stream_bridge_strokes", prep.streamBridgeStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("autumn_ecology_solid", prep.ecologySolid, shared.solidOpaque).first)
        worldRoot.addChild(uploadEntity("autumn_ecology_strokes", prep.ecologyStrokes, shared.impastoMasked).first)
        worldRoot.addChild(uploadEntity("autumn_sunbeams", prep.sunbeamShafts, shared.glowAdditive).first)

        val (leavesEnt, leavesMesh) = uploadEntity("autumn_falling_leaves", prep.fallingLeavesDynamic, shared.impastoMasked, dynamic = true)
        worldRoot.addChild(leavesEnt)
        val (livingEnt, livingMesh) = uploadEntity("autumn_living_stream_birds", prep.livingStreamBirdsDynamic, shared.impastoMasked, dynamic = true)
        worldRoot.addChild(livingEnt)
        val (dustEnt, dustMesh) = uploadEntity("autumn_sunbeam_dust", prep.sunbeamDustDynamic, shared.glowAdditive, dynamic = true)
        worldRoot.addChild(dustEnt)

        val (wandererRoot, wandererCloakEnt, _) = mountWanderer("autumn", prep.wanderer, shared)
        worldRoot.addChild(wandererRoot)

        val totalMs = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() - t0 else 0L
        if (BuildConfig.DEBUG) Log.i(TAG, "Autumn ready in $totalMs ms (CPU=${t1 - t0} ms, SDK mount=${totalMs - (t1 - t0)} ms)")
        onProgress(1.0f, "秋日林海完成")
        return BuiltAutumnScene(
            terrain = prep.terrain,
            skyRoot = skyRoot,
            worldRoot = worldRoot,
            wandererRoot = wandererRoot,
            wandererCloakEntity = wandererCloakEnt,
            fallingLeavesMesh = leavesMesh,
            fallingLeavesBuilder = prep.fallingLeavesDynamic,
            leafSeeds = prep.leafSeeds,
            livingStreamBirdsMesh = livingMesh,
            livingStreamBirdsBuilder = prep.livingStreamBirdsDynamic,
            birdSeeds = prep.birdSeeds,
            streamDriftSeeds = prep.streamDriftSeeds,
            sunbeamDustMesh = dustMesh,
            sunbeamDustBuilder = prep.sunbeamDustDynamic,
            dustSeeds = prep.dustSeeds,
            skyTex = skyTex,
            groundTex = groundTex,
            buildMs = totalMs,
        )
    }
}
