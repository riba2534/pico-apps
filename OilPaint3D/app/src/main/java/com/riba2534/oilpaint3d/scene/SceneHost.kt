package com.riba2534.oilpaint3d.scene

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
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
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.render.BrushAtlas
import com.riba2534.oilpaint3d.render.RawMeshFactory
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import com.riba2534.oilpaint3d.render.sdk
import com.riba2534.oilpaint3d.render.transform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** Shared ultra-HD brush materials initialized once per session (holds strong texture refs). */
class SharedOilMaterials(
    val impastoMasked: UnlitMaterial,
    val impastoFading: UnlitMaterial,
    val solidOpaque: UnlitMaterial,
    val glowAdditive: UnlitMaterial,
    val clampSampler: MaterialTextureSampler,
    @Suppress("unused") val impastoTex: TextureResource,
    @Suppress("unused") val glowTex: TextureResource,
    @Suppress("unused") val whiteTex: TextureResource,
)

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
    val auroraRaysMesh: MeshResource,
    val auroraRaysBuilder: StrokeMeshBuilder,
    val raySeeds: List<AuroraSceneBuilder.CurtainRaySeed>,
    val snowFlurryMesh: MeshResource,
    val snowFlurryBuilder: StrokeMeshBuilder,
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

    suspend fun createSharedMaterials(onProgress: (Float, String) -> Unit): SharedOilMaterials {
        onProgress(0.02f, "研磨厚涂油画笔触图集 · Mixing impasto brushes")
        val atlasPair = withContext(Dispatchers.Default) {
            BrushAtlas.generate(impastoCellSize = 512, glowCellSize = 256)
        }
        yield()
        val sampler = clampTrilinearSampler()
        val impastoTex = TextureResource.create(atlasPair.impasto, srgbOption("impasto_atlas"))
        atlasPair.impasto.recycle()
        yield()
        val glowTex = TextureResource.create(atlasPair.glow, srgbOption("glow_atlas"))
        atlasPair.glow.recycle()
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
        yield()
        return entity to mesh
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
        val t0 = SystemClock.elapsedRealtime()
        val prep = withContext(Dispatchers.Default) {
            AuroraSceneBuilder.prepare { p, label -> onProgress(p * 0.72f, label) }
        }
        val t1 = SystemClock.elapsedRealtime()
        Log.i(TAG, "Aurora CPU prepare ${t1 - t0} ms")
        onProgress(0.76f, "上传 4K 极光画布到显存 · Uploading textures & strokes")

        // Opaque sky sphere MUST keep depthWrite = true in Full stage style!
        val skyTex = TextureResource.create(prep.skyBitmap, srgbOption("aurora_sky_4k"))
        prep.skyBitmap.recycle()
        yield()
        val groundTex = TextureResource.create(prep.groundBitmap, srgbOption("aurora_ground_2k"))
        prep.groundBitmap.recycle()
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
        skyRoot.addChild(uploadEntity("aurora_veil_strokes", prep.auroraBodyStrokes, shared.glowAdditive).first)
        val (auroraRaysEnt, auroraRaysMesh) = uploadEntity("aurora_rays_dyn", prep.auroraRaysDynamic, shared.glowAdditive, dynamic = true)
        skyRoot.addChild(auroraRaysEnt)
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

        val (snowEnt, snowMesh) = uploadEntity("aurora_snow_flurry", prep.snowFlurryDynamic, shared.impastoMasked, dynamic = true)
        worldRoot.addChild(snowEnt)
        val (hearthDustEnt, hearthDustMesh) = uploadEntity("aurora_hearth_dust_dyn", prep.hearthAndDustDynamic, shared.glowAdditive, dynamic = true)
        worldRoot.addChild(hearthDustEnt)
        val (smokeSteamEnt, smokeSteamMesh) = uploadEntity("aurora_smoke_steam_dyn", prep.smokeAndSteamDynamic, shared.impastoFading, dynamic = true)
        worldRoot.addChild(smokeSteamEnt)

        val (wandererRoot, wandererCloakEnt, wandererLanternEnt) = mountWanderer("aurora", prep.wanderer, shared)
        worldRoot.addChild(wandererRoot)

        val totalMs = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "Aurora ready in $totalMs ms (CPU=${t1 - t0} ms, GPU upload=${totalMs - (t1 - t0)} ms)")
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
            auroraRaysMesh = auroraRaysMesh,
            auroraRaysBuilder = prep.auroraRaysDynamic,
            raySeeds = prep.raySeeds,
            snowFlurryMesh = snowMesh,
            snowFlurryBuilder = prep.snowFlurryDynamic,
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
        val t0 = SystemClock.elapsedRealtime()
        val prep = withContext(Dispatchers.Default) {
            AutumnSceneBuilder.prepare { p, label -> onProgress(p * 0.72f, label) }
        }
        val t1 = SystemClock.elapsedRealtime()
        Log.i(TAG, "Autumn CPU prepare ${t1 - t0} ms")
        onProgress(0.76f, "上传 4K 秋林与清溪画布到显存 · Uploading forest canvas")

        val skyTex = TextureResource.create(prep.skyBitmap, srgbOption("autumn_sky_4k"))
        prep.skyBitmap.recycle()
        yield()
        val groundTex = TextureResource.create(prep.groundBitmap, srgbOption("autumn_ground_2k"))
        prep.groundBitmap.recycle()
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

        val totalMs = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "Autumn ready in $totalMs ms (CPU=${t1 - t0} ms, GPU upload=${totalMs - (t1 - t0)} ms)")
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
