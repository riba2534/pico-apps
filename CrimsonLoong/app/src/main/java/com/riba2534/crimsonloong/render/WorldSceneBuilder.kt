package com.riba2534.crimsonloong.render

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.riba2534.crimsonloong.core.AtmosphereState
import com.riba2534.crimsonloong.core.ClothFlutterData
import com.riba2534.crimsonloong.core.DragonTrack
import com.riba2534.crimsonloong.core.FilmAnchors
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.ProceduralWonderTextures
import com.riba2534.crimsonloong.core.Quat
import com.riba2534.crimsonloong.core.RawCInstRecord
import com.riba2534.crimsonloong.core.TerrainMeshRefiner
import com.riba2534.crimsonloong.core.Vec3
import com.riba2534.crimsonloong.core.clamp
import com.riba2534.crimsonloong.core.lerp
import com.riba2534.crimsonloong.core.pulse
import com.riba2534.crimsonloong.core.sm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Live handles returned after building the full Crimson Loong fantasy world. */
class CrimsonWorldRefs(
    val skyRoot: Entity,
    val worldRoot: Entity,
    val duskSkyEntity: Entity,
    val stormSkyOpaqueEntity: Entity,
    val stormSkyFadeEntity: Entity,
    val flashSkyEntity: Entity,
    val stormSkyMat: UnlitMaterial,
    val flashDomeMat: UnlitMaterial,
    val sunLight: DirectionalLightComponent,
    val fillLight: DirectionalLightComponent,
    val mapleCrimsonMat: UnlitMaterial,
    val mapleGoldMat: UnlitMaterial,
    val pineMat: UnlitMaterial,
    val cliffVineMat: UnlitMaterial,
    val lakeMat: PhysicallyBasedMaterial,
    val lakeShimmerMat: UnlitMaterial,
    val lakeShimmerSleeve: ScrollingJetSleeve,
    val lanternHaloMat: UnlitMaterial,
    val clothMesh: MeshResource,
    val clothFlutter: ClothFlutterData,
    val redDragon: DynamicDragonRenderer,
    val whiteDragon: DynamicDragonRenderer,
    val redTrack: DragonTrack,
    val whiteTrack: DragonTrack,
    val anchors: FilmAnchors,
    val vfx: VfxSystem,
    val matFactory: PbrMaterialFactory,
    val waterfallSheets: List<Entity>,
    val waterfallFlowSleeve: ScrollingJetSleeve,
    val plungeRingA: Entity,
    val plungeRingB: Entity,
    val plungeRingAMat: UnlitMaterial,
    val plungeRingBMat: UnlitMaterial,
    val buildTimeMs: Long,
) {
    private var lastStormMix = -1f
    private var lastFlashAlpha = -1f
    private var lastSunLux = -1f
    private var lastWaterfallTime = Float.NaN
    private var lastClothTime = Float.NaN
    private var lastLanternGlow = -1f
    private var lastPlungeAlphaA = -1f
    private var lastPlungeAlphaB = -1f

    fun updateAtmosphere(
        atm: AtmosphereState,
        extraLightningFlash: Float = 0f,
        wallTime: Float = atm.time,
    ) {
        // Use OPAQUE depth-writing sky domes at stormMix=0 and stormMix=1 so TRANSPARENT VFX beams & mist NEVER sort behind the storm sky!
        val smix = clamp(atm.stormMix, 0f, 1f)
        val fullStorm = smix >= 0.96f
        val showFade = smix > 0.005f && !fullStorm
        val showDusk = !fullStorm
        val fadeJustEnabled = showFade && !stormSkyFadeEntity.selfEnabled
        if (duskSkyEntity.selfEnabled != showDusk) duskSkyEntity.enabled = showDusk
        if (stormSkyOpaqueEntity.selfEnabled != fullStorm) stormSkyOpaqueEntity.enabled = fullStorm
        if (stormSkyFadeEntity.selfEnabled != showFade) stormSkyFadeEntity.enabled = showFade
        if (fadeJustEnabled || abs(smix - lastStormMix) > 0.012f) {
            lastStormMix = smix
            if (showFade) stormSkyMat.setOpacity(smix)
            fillLight.color = Color4(
                lerp(0.64f, 0.38f, smix),
                lerp(0.74f, 0.50f, smix),
                lerp(0.92f, 0.78f, smix),
                1f,
            )
            fillLight.intensity = lerp(850f, 760f, smix)
            // Shift backlit autumn maples, cliff vines & pines smoothly from sunlit golden-crimson into cool tempest
            val mR = lerp(1.08f, 0.64f, smix)
            val mG = lerp(0.94f, 0.60f, smix)
            val mB = lerp(0.84f, 0.78f, smix)
            mapleCrimsonMat.setBaseColor(Color4(mR, mG * 0.90f, mB * 0.85f, 1f))
            mapleGoldMat.setBaseColor(Color4(mR * 1.04f, mG * 0.98f, mB * 0.82f, 1f))
            pineMat.setBaseColor(Color4(lerp(0.74f, 0.42f, smix), lerp(0.84f, 0.52f, smix), lerp(0.66f, 0.64f, smix), 1f))
            cliffVineMat.setBaseColor(Color4(lerp(0.92f, 0.52f, smix), lerp(0.94f, 0.60f, smix), lerp(0.84f, 0.72f, smix), 1f))
            // Shift emerald mountain lake reflection depth from sunlit jade to storm deep-teal
            lakeMat.setBaseColor(Color4(lerp(0.92f, 0.62f, smix), lerp(0.98f, 0.76f, smix), lerp(0.96f, 0.88f, smix), 1f))
            lakeMat.setEmissiveColor(Color4(lerp(0.022f, 0.014f, smix), lerp(0.078f, 0.048f, smix), lerp(0.072f, 0.078f, smix), 1f))
            lakeShimmerMat.setBaseColor(Color4(lerp(0.24f, 0.14f, smix), lerp(0.32f, 0.24f, smix), lerp(0.28f, 0.34f, smix), 1f))
        }

        val combinedStormFlash = atm.stormFlash + clamp(extraLightningFlash, 0f, 1.5f)
        val flashAlpha = clamp(combinedStormFlash * 0.32f + atm.blastWhite * 0.76f, 0f, 0.90f)
        val showFlash = flashAlpha > 0.008f
        if (flashSkyEntity.selfEnabled != showFlash) flashSkyEntity.enabled = showFlash
        if (showFlash && abs(flashAlpha - lastFlashAlpha) > 0.015f) {
            lastFlashAlpha = flashAlpha
            flashDomeMat.setBaseColor(
                Color4(
                    lerp(0.75f, 1.0f, atm.blastWhite) * flashAlpha,
                    lerp(0.86f, 0.98f, atm.blastWhite) * flashAlpha,
                    1.0f * flashAlpha,
                    1f,
                ),
            )
        } else if (!showFlash) {
            lastFlashAlpha = 0f
        }

        val extraLux = clamp(extraLightningFlash, 0f, 1.5f) * 2800f
        val combinedSunLux = lerp(atm.sunLux, atm.stormLux + 1100f, smix) + extraLux
        if (abs(combinedSunLux - lastSunLux) > 25f) {
            lastSunLux = combinedSunLux
            sunLight.intensity = combinedSunLux
            val fl = clamp(combinedStormFlash * 0.65f, 0f, 1f)
            sunLight.color = Color4(
                lerp(lerp(1.00f, 0.76f, clamp(extraLightningFlash, 0f, 1f)), lerp(0.60f, 0.92f, fl), smix),
                lerp(lerp(0.80f, 0.88f, clamp(extraLightningFlash, 0f, 1f)), lerp(0.76f, 0.94f, fl), smix),
                lerp(lerp(0.56f, 1.00f, clamp(extraLightningFlash, 0f, 1f)), 1.00f, smix),
                1f,
            )
        }

        // Temple warm lantern glow halos: gentle amber candle flicker, guttering briefly after BLAST, glowing richly in finale dusk!
        val blastGutter = 1f - 0.45f * pulse(atm.time, FilmBeats.BLAST + 0.35f, 0.15f, 3.6f)
        val duskWarmth = 1f + 0.48f * sm(FilmBeats.OUT, FilmBeats.DUR - 1f, atm.time) + 0.22f * smix
        val lanternGlow = (0.50f + 0.06f * sin(wallTime * 3.1f) + 0.03f * cos(wallTime * 7.3f)) * blastGutter * duskWarmth
        if (abs(lanternGlow - lastLanternGlow) > 0.02f) {
            lastLanternGlow = lanternGlow
            lanternHaloMat.setBaseColor(Color4(1.00f * lanternGlow, 0.60f * lanternGlow, 0.18f * lanternGlow, 1f))
        }

        // Continuous cascading waterfall UV scroll, expanding plunge-pool foam ripples & drifting emerald lake caustics (~30Hz!)
        if (lastWaterfallTime.isNaN() || abs(wallTime - lastWaterfallTime) > 0.030f) {
            lastWaterfallTime = wallTime
            waterfallSheets.forEachIndexed { idx, ent ->
                val pulseY = 1.0f + 0.022f * sin(wallTime * 7.5f + idx * 1.9f)
                ent.transform().scaleVector = Vector3(1f, pulseY, 1f)
            }
            // Scroll rushing waterfall foam ropes downward continuously (+v offset pulls upper texture rows downward!)
            waterfallFlowSleeve.updateUvScroll(uOffset = 0f, vOffset = wallTime * 1.38f)

            // Drift translucent emerald lake caustic shimmer gently across the water
            lakeShimmerSleeve.updateUvScroll(
                uOffset = wallTime * 0.055f,
                vOffset = -wallTime * 0.072f,
            )

            // Two out-of-phase expanding frothy plunge-pool ripple rings right where the waterfall hits the lake!
            val pA = (wallTime * 0.42f) % 1f
            val pB = (wallTime * 0.42f + 0.5f) % 1f
            val scA = lerp(11.5f, 24.5f, pA)
            val scB = lerp(11.5f, 24.5f, pB)
            val opA = clamp(sin(pA * Math.PI.toFloat()) * 0.72f, 0f, 0.78f)
            val opB = clamp(sin(pB * Math.PI.toFloat()) * 0.72f, 0f, 0.78f)
            plungeRingA.transform().scaleVector = Vector3(scA, scA, 1f)
            plungeRingB.transform().scaleVector = Vector3(scB, scB, 1f)
            if (abs(opA - lastPlungeAlphaA) > 0.025f) {
                lastPlungeAlphaA = opA
                plungeRingAMat.setOpacity(opA)
            }
            if (abs(opB - lastPlungeAlphaB) > 0.025f) {
                lastPlungeAlphaB = opB
                plungeRingBMat.setOpacity(opB)
            }
        }

        // Wind-fluttering golden temple banners, gate pennants & pavilion curtains (~30Hz, gust-responsive!)
        if (lastClothTime.isNaN() || abs(wallTime - lastClothTime) > 0.032f) {
            lastClothTime = wallTime
            updateWindCloth(wallTime, atm.gust)
        }
    }

    private fun updateWindCloth(wallTime: Float, gust: Float) {
        val g = clamp(gust, 0f, 1.8f)
        val freq = 3.0f + g * 2.4f
        val amp = 0.13f + g * 0.22f
        val nv = clothFlutter.vertexCount
        val bp = clothFlutter.basePos
        val bn = clothFlutter.baseNor
        val fw = clothFlutter.flutterWeight
        val ph = clothFlutter.phase
        val dr = clothFlutter.dropMeters
        clothMesh.updateRawMeshVertexBuffer(0) { dst ->
            var off = 0
            for (i in 0 until nv) {
                val p3 = i * 3
                val w = fw[i]
                if (w <= 0.002f) {
                    dst.putFloat(off, bp[p3])
                    dst.putFloat(off + 4, bp[p3 + 1])
                    dst.putFloat(off + 8, bp[p3 + 2])
                } else {
                    val waveA = sin(wallTime * freq + ph[i] - dr[i] * 1.45f)
                    val waveB = cos(wallTime * (freq * 1.65f) + ph[i] * 1.7f - dr[i] * 2.3f) * 0.35f
                    val disp = (waveA + waveB) * amp * w
                    // Prevailing canyon breeze blows along (-0.75, 0, +0.66) plus slight lift on gust peaks
                    dst.putFloat(off, bp[p3] + disp * -0.78f - g * 0.09f * w)
                    dst.putFloat(off + 4, bp[p3 + 1] + abs(disp) * 0.16f)
                    dst.putFloat(off + 8, bp[p3 + 2] + disp * 0.68f + g * 0.07f * w)
                }
                dst.putFloat(off + 12, bn[p3])
                dst.putFloat(off + 16, bn[p3 + 1])
                dst.putFloat(off + 20, bn[p3 + 2])
                off += 24
            }
            true
        }
    }

    fun close() {
        matFactory.closeAll()
    }
}

object WorldSceneBuilder {
    private const val TAG = "CrimsonWorld"

    private class DecodedAssets(
        val meshes: Map<String, ReadyMesh>,
        val insts: Map<String, List<MeshInstancesResource.Instance>>,
        val lanternRecords: List<RawCInstRecord>,
        val clothFlutter: ClothFlutterData,
        val redTrack: DragonTrack,
        val whiteTrack: DragonTrack,
        val anchors: FilmAnchors,
    )

    suspend fun build(
        context: Context,
        onProgress: (Float, String) -> Unit,
    ): CrimsonWorldRefs {
        val t0 = SystemClock.elapsedRealtime()
        onProgress(0.05f, "正在解析赤龍圣谷高精度三维网格与轨线…")

        val decoded = withContext(Dispatchers.Default) {
            val am = context.assets
            // Load cliff + moss raw meshes first to seal the 7 left-cliff holes, fix windings & harmonize moss UVs!
            val rawCliff = BinaryMeshLoader.loadRawCMesh(am, "meshes/rock_cliff.cmesh")
            val rawMoss = BinaryMeshLoader.loadRawCMesh(am, "meshes/rock_moss.cmesh")
            val patchReport = TerrainMeshRefiner.patchCliffHolesAndWinding(rawCliff, rawMoss)
            val harmonizedMoss = TerrainMeshRefiner.harmonizeMossMesh(rawMoss)
            Log.i(
                TAG,
                "Terrain refined: sealed ${patchReport.holesSealed} cliff holes (+${patchReport.trianglesAdded} tris), " +
                    "fixed ${patchReport.flippedTrianglesFixed} flipped tris",
            )

            // Analyze arch_cloth connected banners for real-time top-anchored wind flutter
            val rawCloth = BinaryMeshLoader.loadRawCMesh(am, "meshes/arch_cloth.cmesh")
            val clothFlutter = TerrainMeshRefiner.analyzeClothFlutterWeights(rawCloth)

            val staticMeshKeys = listOf(
                "arch_crimson", "arch_jade", "arch_gold", "arch_dark",
                "arch_roof", "arch_stone", "arch_paper", "arch_cord",
                "arch_plaque", "arch_lantern",
                "flora_maple_fol", "flora_maple_trunk", "flora_pine_fol", "flora_pine_trunk",
                "dragon_head_up", "dragon_head_jaw", "dragon_antlers",
                "dragon_teeth_up", "dragon_gums_up", "dragon_teeth_lo", "dragon_gums_lo",
                "dragon_frill_r", "dragon_frill_l", "dragon_lid_u", "dragon_lid_l",
                "dragon_leg_r", "dragon_leg_l", "dragon_mane_head",
            )
            val meshes = LinkedHashMap<String, ReadyMesh>(staticMeshKeys.size + 2)
            val parsedCliff = ParsedCMesh.fromRaw(patchReport.patchedCliff)
            val parsedMoss = ParsedCMesh.fromRaw(harmonizedMoss)
            meshes["rock_cliff"] = ReadyMesh(parsedCliff.toMeshModel(), parsedCliff.boundingBox())
            meshes["rock_moss"] = ReadyMesh(parsedMoss.toMeshModel(), parsedMoss.boundingBox())
            for (k in staticMeshKeys) {
                val parsed = BinaryMeshLoader.loadCMeshBytes(am, "meshes/$k.cmesh")
                meshes[k] = ReadyMesh(parsed.toMeshModel(), parsed.boundingBox())
            }

            val lanternRecords = BinaryMeshLoader.loadRawCInst(am, "meshes/arch_lanterns.cinst")
            val insts = LinkedHashMap<String, List<MeshInstancesResource.Instance>>()
            insts["arch_lanterns"] = BinaryMeshLoader.toMeshInstances(lanternRecords, "lan")
            // Fuller autumn maple & Huangshan pine foliage with invalid y=-900 sentinels stripped automatically!
            insts["flora_maple_crimson"] = BinaryMeshLoader.loadCInst(am, "meshes/flora_maple_crimson.cinst", "mc", stride = 2, scaleMul = 1.34f)
            insts["flora_maple_gold"] = BinaryMeshLoader.loadCInst(am, "meshes/flora_maple_gold.cinst", "mg", stride = 2, scaleMul = 1.34f)
            insts["flora_maple_trunks"] = BinaryMeshLoader.loadCInst(am, "meshes/flora_maple_trunks.cinst", "mt", stride = 2, scaleMul = 1.15f)
            insts["flora_pine"] = BinaryMeshLoader.loadCInst(am, "meshes/flora_pine.cinst", "pf", stride = 3, scaleMul = 1.22f)
            insts["flora_pine_trunks"] = BinaryMeshLoader.loadCInst(am, "meshes/flora_pine_trunks.cinst", "pt", stride = 3, scaleMul = 1.12f)
            insts["dragon_head_mane"] = BinaryMeshLoader.loadCInst(am, "meshes/dragon_head_mane.cinst", "hm", stride = 2, scaleMul = 1.22f)
            insts["dragon_jaw_mane"] = BinaryMeshLoader.loadCInst(am, "meshes/dragon_jaw_mane.cinst", "jm", scaleMul = 1.10f)

            val redTrack = DragonTrack.parse(am.open("meshes/dragon_anim_red.canm").use { it.readBytes() })
            val whiteTrack = DragonTrack.parse(am.open("meshes/dragon_anim_white.canm").use { it.readBytes() })
            val anchors = FilmAnchors.parseJson(am.open("meshes/dragon_rails.json").bufferedReader().use { it.readText() })
            DecodedAssets(meshes, insts, lanternRecords, clothFlutter, redTrack, whiteTrack, anchors)
        }
        val tDecode = SystemClock.elapsedRealtime()
        Log.i(TAG, "Decoded ${decoded.meshes.size} meshes & 2 CANM tracks in ${tDecode - t0} ms")
        onProgress(0.25f, "正在构建高清暮云苍穹与立体光影…")
        yield()

        val matFactory = PbrMaterialFactory(context.assets)
        val meshRes = HashMap<String, MeshResource>(decoded.meshes.size)
        var builtCount = 0
        for ((k, parsed) in decoded.meshes) {
            meshRes[k] = matFactory.track(BinaryMeshLoader.buildMeshResource(parsed, k))
            builtCount++
            if (builtCount % 4 == 0) {
                onProgress(0.25f + 0.25f * (builtCount.toFloat() / decoded.meshes.size), "正在上传高清三维几何 ($builtCount/${decoded.meshes.size})…")
                yield()
            }
        }

        // ---- 1) Volumetric Cloud Sky Domes (proven Bitmap -> TextureResource.create + depthWrite = true) ----
        onProgress(0.54f, "正在展开暮云天穹与雷暴穹顶…")
        yield()
        val skyRoot = Entity().apply { setName("sky_root") }
        val duskSkyMesh = matFactory.track(BinaryMeshLoader.createSkySphere(380f, 40, 80, "sky_dusk_dome"))
        val stormSkyMesh = matFactory.track(BinaryMeshLoader.createSkySphere(372f, 36, 72, "sky_storm_dome"))
        val flashSkyMesh = matFactory.track(BinaryMeshLoader.createSkySphere(364f, 20, 40, "sky_flash_dome"))

        val duskSkyMat = matFactory.createUnlit(
            texturePath = "sky/sky_dusk.png",
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            depthWrite = true,
            applyToneMapping = false,
            repeat = false,
        )
        yield()
        val stormSkyOpaqueMat = matFactory.createUnlit(
            texturePath = "sky/sky_storm.png",
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            depthWrite = true,
            applyToneMapping = false,
            repeat = false,
        )
        val stormSkyMat = matFactory.createUnlit(
            texturePath = "sky/sky_storm.png",
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
            repeat = false,
            opacity = 0.0f,
        )
        val flashDomeMat = matFactory.createUnlit(
            baseColor = Color4(0f, 0f, 0f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        val duskSkyEntity = ModelEntity(duskSkyMesh, duskSkyMat).apply { setName("sky_dusk") }
        val stormSkyOpaqueEntity = ModelEntity(duskSkyMesh, stormSkyOpaqueMat).apply {
            setName("sky_storm_opaque")
            enabled = false
        }
        val stormSkyFadeEntity = ModelEntity(stormSkyMesh, stormSkyMat).apply {
            setName("sky_storm_fade")
            enabled = false
        }
        val flashSkyEntity = ModelEntity(flashSkyMesh, flashDomeMat).apply {
            setName("sky_flash")
            enabled = false
        }
        skyRoot.addChild(duskSkyEntity)
        skyRoot.addChild(stormSkyOpaqueEntity)
        skyRoot.addChild(stormSkyFadeEntity)
        skyRoot.addChild(flashSkyEntity)
        yield()

        // ---- 2) World Root: Sealed Zhangjiajie Cliffs, Harmonized Sandstone-Moss Ledges & Temples ----
        val worldRoot = Entity().apply { setName("world_root") }

        onProgress(0.64f, "正在精雕张家界层岩绝壁与古建朱漆楼阁…")
        yield()
        val rockCliffMat = matFactory.createPbr(
            albedoPath = "textures/rock_albedo.png",
            normalPath = "textures/rock_normal.png",
            roughnessPath = "textures/rock_roughness.png",
            baseColor = Color4(0.84f, 0.80f, 0.76f, 1f),
            normalScale = 1.35f,
            metallic = 0.02f,
            repeat = true,
        )
        // Harmonized weathered-sandstone + mountain lichen + fallen autumn leaves PBR (eradicates stark green cliff triangles!)
        val blendedMossTex = matFactory.createProceduralTexture(ProceduralWonderTextures.generateRockMossBlended())
        val rockMossMat = matFactory.createPbr(
            normalPath = "textures/rock_normal.png",
            roughnessPath = "textures/rock_roughness.png",
            baseColor = Color4(0.86f, 0.84f, 0.79f, 1f),
            normalScale = 1.15f,
            metallic = 0.01f,
            repeat = true,
        ).apply {
            setBaseColorTextureParameter(matFactory.param(blendedMossTex, repeat = true))
        }
        worldRoot.addChild(ModelEntity(meshRes.getValue("rock_cliff"), rockCliffMat).apply { setName("rock_cliff") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("rock_moss"), rockMossMat).apply { setName("rock_moss") })
        yield()

        val archCrimsonMat = matFactory.createPbr(
            albedoPath = "textures/arch_crimson_albedo.png",
            normalPath = "textures/arch_wood_normal.png",
            normalScale = 0.85f,
            metallic = 0.06f,
            roughness = 0.36f,
            repeat = true,
        )
        val archJadeMat = matFactory.createPbr(
            albedoPath = "textures/arch_jade_albedo.png",
            normalPath = "textures/arch_wood_normal.png",
            normalScale = 0.65f,
            metallic = 0.14f,
            roughness = 0.42f,
            repeat = true,
        )
        val archGoldMat = matFactory.createPbr(
            baseColor = Color4(0.95f, 0.74f, 0.26f, 1f),
            emissiveColor = Color4(0.22f, 0.14f, 0.03f, 1f),
            metallic = 0.86f,
            roughness = 0.24f,
        )
        val archDarkMat = matFactory.createPbr(
            baseColor = Color4(0.18f, 0.12f, 0.10f, 1f),
            normalPath = "textures/arch_wood_normal.png",
            normalScale = 0.75f,
            metallic = 0.04f,
            roughness = 0.56f,
            repeat = true,
        )
        val archRoofMat = matFactory.createPbr(
            albedoPath = "textures/arch_roof_albedo.png",
            normalPath = "textures/arch_roof_normal.png",
            normalScale = 1.20f,
            metallic = 0.16f,
            roughness = 0.34f,
            repeat = true,
        )
        val archStoneMat = matFactory.createPbr(
            albedoPath = "textures/arch_stone_albedo.png",
            normalPath = "textures/rock_normal.png",
            normalScale = 0.75f,
            metallic = 0.0f,
            roughness = 0.78f,
            repeat = true,
        )
        val archPaperMat = matFactory.createUnlit(
            texturePath = "textures/arch_paper_emissive.png",
            baseColor = Color4(1.36f, 1.04f, 0.70f, 1f),
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            repeat = true,
        )
        val archClothMat = matFactory.createPbr(
            albedoPath = "textures/arch_cloth_albedo.png",
            emissivePath = "textures/arch_cloth_albedo.png",
            emissiveColor = Color4(0.36f, 0.22f, 0.05f, 1f),
            metallic = 0.12f,
            roughness = 0.58f,
            culling = MaterialCullingMode.NONE,
            repeat = false,
        )
        val archCordMat = matFactory.createPbr(
            baseColor = Color4(0.14f, 0.09f, 0.07f, 1f),
            roughness = 0.85f,
        )
        val archPlaqueMat = matFactory.createPbr(
            albedoPath = "textures/arch_plaque.png",
            emissivePath = "textures/arch_plaque.png",
            emissiveColor = Color4(0.96f, 0.72f, 0.26f, 1f),
            metallic = 0.58f,
            roughness = 0.26f,
            repeat = false,
        )
        val archLanternMat = matFactory.createUnlit(
            texturePath = "textures/arch_lantern_albedo.png",
            baseColor = Color4(1.48f, 1.12f, 0.76f, 1f),
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            repeat = false,
        )

        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_crimson"), archCrimsonMat).apply { setName("arch_crimson") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_jade"), archJadeMat).apply { setName("arch_jade") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_gold"), archGoldMat).apply { setName("arch_gold") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_dark"), archDarkMat).apply { setName("arch_dark") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_roof"), archRoofMat).apply { setName("arch_roof") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_stone"), archStoneMat).apply { setName("arch_stone") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_paper"), archPaperMat).apply { setName("arch_paper") })
        // Dynamic wind-fluttering golden banners, gate streamers & pavilion curtains (154 connected pieces!)
        val clothMesh = matFactory.track(BinaryMeshLoader.createDynamicClothMesh(decoded.clothFlutter, "arch_cloth_dynamic"))
        worldRoot.addChild(ModelEntity(clothMesh, archClothMat).apply { setName("arch_cloth") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_cord"), archCordMat).apply { setName("arch_cord") })
        worldRoot.addChild(ModelEntity(meshRes.getValue("arch_plaque"), archPlaqueMat).apply { setName("arch_plaque") })
        val lanternInst = matFactory.track(MeshInstancesResource.create("arch_lanterns", decoded.insts.getValue("arch_lanterns")))
        worldRoot.addChild(Entity().apply {
            setName("arch_lanterns")
            components.set(ModelComponent(meshRes.getValue("arch_lantern"), archLanternMat).apply { meshInstances = lanternInst })
        })

        // Batched volumetric golden lantern & warm temple-window glow halos (1 Entity, 1 Draw Call, 0 extra PointLights!)
        val lanternHaloTex = matFactory.createProceduralTexture(ProceduralWonderTextures.generateLanternHalo())
        val lanternHaloMat = matFactory.createUnlitWithTexture(
            texture = lanternHaloTex,
            baseColor = Color4(0.68f, 0.42f, 0.14f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        val haloSpecs = ArrayList<Pair<Vec3, Float>>(decoded.lanternRecords.size + 6)
        for (rec in decoded.lanternRecords) {
            val r = clamp((rec.scale.x + rec.scale.y) * 0.5f * 1.65f, 1.25f, 2.65f)
            haloSpecs.add(Vec3(rec.pos.x, rec.pos.y + 0.10f, rec.pos.z) to r)
        }
        // Subtle warm golden window aura tucked into temple bays (kept well clear of the central 「赤龍」 plaque!)
        haloSpecs.add(Vec3(-7.2f, 26.8f, -14.0f) to 3.6f)
        haloSpecs.add(Vec3(7.2f, 26.8f, -14.0f) to 3.6f)
        haloSpecs.add(Vec3(-25.8f, 29.8f, -1.8f) to 4.6f)
        haloSpecs.add(Vec3(31.2f, 24.0f, 9.5f) to 5.2f)
        haloSpecs.add(Vec3(-15.5f, 8.4f, 29.0f) to 3.4f)
        haloSpecs.add(Vec3(9.5f, 3.6f, 39.1f) to 3.8f)
        val lanternHaloMesh = matFactory.track(BinaryMeshLoader.createGlowHaloBatchMesh(haloSpecs, "arch_lantern_halos"))
        worldRoot.addChild(ModelEntity(lanternHaloMesh, lanternHaloMat).apply { setName("arch_lantern_halos") })
        yield()

        // ---- 3) Vibrant Backlit Autumn Crimson/Gold Maples, Huangshan Pines & Hanging Cliff Vines ----
        onProgress(0.74f, "正在栽植百株秋枫红叶、悬崖垂藤与黄山奇松…")
        yield()
        val mapleCrimsonMat = matFactory.createUnlit(
            texturePath = "textures/flora_maple_crimson.png",
            baseColor = Color4(1.08f, 0.86f, 0.74f, 1f),
            blending = BlendingMode.MASKED,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = true,
            repeat = false,
            opacityThreshold = 0.22f,
        )
        val mapleGoldMat = matFactory.createUnlit(
            texturePath = "textures/flora_maple_gold.png",
            baseColor = Color4(1.12f, 0.92f, 0.68f, 1f),
            blending = BlendingMode.MASKED,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = true,
            repeat = false,
            opacityThreshold = 0.22f,
        )
        val pineMat = matFactory.createUnlit(
            texturePath = "textures/flora_pine.png",
            baseColor = Color4(0.74f, 0.84f, 0.66f, 1f),
            blending = BlendingMode.MASKED,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = true,
            repeat = false,
            opacityThreshold = 0.24f,
        )
        val barkMat = matFactory.createPbr(
            albedoPath = "textures/flora_bark_albedo.png",
            normalPath = "textures/flora_bark_normal.png",
            normalScale = 1.0f,
            metallic = 0.0f,
            roughness = 0.85f,
            repeat = true,
        )
        val cliffVineTex = matFactory.createProceduralTexture(ProceduralWonderTextures.generateCliffVine())
        val cliffVineMat = matFactory.createUnlitWithTexture(
            texture = cliffVineTex,
            baseColor = Color4(0.92f, 0.94f, 0.84f, 1f),
            blending = BlendingMode.MASKED,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = true,
            repeat = false,
            opacityThreshold = 0.34f,
        )

        fun addInstanced(name: String, meshKey: String, instKey: String, mat: com.pico.spatial.core.ecs.resource.Material) {
            val list = decoded.insts.getValue(instKey)
            if (list.isEmpty()) return
            val res = matFactory.track(MeshInstancesResource.create(name, list))
            worldRoot.addChild(Entity().apply {
                setName(name)
                components.set(ModelComponent(meshRes.getValue(meshKey), mat).apply { meshInstances = res })
            })
        }
        addInstanced("flora_maple_crimson", "flora_maple_fol", "flora_maple_crimson", mapleCrimsonMat)
        addInstanced("flora_maple_gold", "flora_maple_fol", "flora_maple_gold", mapleGoldMat)
        addInstanced("flora_maple_trunks", "flora_maple_trunk", "flora_maple_trunks", barkMat)
        addInstanced("flora_pine", "flora_pine_fol", "flora_pine", pineMat)
        addInstanced("flora_pine_trunks", "flora_pine_trunk", "flora_pine_trunks", barkMat)

        // Lush hanging cliff vines draped along right canyon cliff ledges, waterfall rim & lakeside rock pedestals
        val vineMesh = matFactory.track(BinaryMeshLoader.createHangingCrossQuad(4.2f, 6.2f, "cliff_vine_quad"))
        val vineInstances = buildCliffVineInstances()
        val vineInstRes = matFactory.track(MeshInstancesResource.create("flora_cliff_vines", vineInstances))
        worldRoot.addChild(Entity().apply {
            setName("flora_cliff_vines")
            components.set(ModelComponent(vineMesh, cliffVineMat).apply { meshInstances = vineInstRes })
        })
        yield()

        // ---- 4) Dual-Layer Shimmering Emerald Lake, Expanding Plunge Ripples & Scrolling 3-Layer Waterfall ----
        val lakeMesh = matFactory.track(BinaryMeshLoader.createTiledPlaneXZ(240f, 280f, 20f, 24f, 16, 16, "emerald_lake"))
        val lakeAlbedo = matFactory.createEmeraldLakeAlbedo()
        val lakeMat = matFactory.createPbr(
            baseColor = Color4(0.92f, 0.98f, 0.96f, 1f),
            emissiveColor = Color4(0.022f, 0.078f, 0.072f, 1f),
            normalPath = "textures/water_normal.png",
            normalScale = 0.78f,
            metallic = 0.28f,
            roughness = 0.14f,
            repeat = true,
        ).apply {
            setBaseColorTextureParameter(matFactory.param(lakeAlbedo, repeat = true))
        }
        worldRoot.addChild(ModelEntity(lakeMesh, lakeMat).apply {
            setName("emerald_lake")
            transform().setPosition(Vector3(0f, 0.05f, 24f))
        })

        // Animated shimmering caustic reflection veil floating 0.07m over the emerald lake (169 verts, ADD)
        val lakeShimmerSleeve = BinaryMeshLoader.createDynamicScrollingPlaneXZ(
            width = 160f,
            depth = 190f,
            uvTileX = 14f,
            uvTileZ = 16f,
            segsX = 12,
            segsZ = 12,
            name = "emerald_lake_shimmer",
        )
        matFactory.track(lakeShimmerSleeve.mesh)
        val lakeShimmerMat = matFactory.createUnlitWithTexture(
            texture = lakeAlbedo,
            baseColor = Color4(0.24f, 0.32f, 0.28f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
        )
        worldRoot.addChild(ModelEntity(lakeShimmerSleeve.mesh, lakeShimmerMat).apply {
            setName("emerald_lake_shimmer")
            transform().setPosition(Vector3(0f, 0.12f, 28f))
        })

        // Two out-of-phase expanding frothy plunge-pool foam ripple rings at the waterfall foot!
        val rippleTex = matFactory.createProceduralTexture(ProceduralWonderTextures.generateWaterRippleRing())
        val plungeMesh = matFactory.track(BinaryMeshLoader.createQuadXY(1.0f, 1.0f, "waterfall_plunge_ring"))
        val plungeRingAMat = matFactory.createUnlitWithTexture(
            texture = rippleTex,
            baseColor = Color4(0.95f, 0.99f, 1.0f, 1f),
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            opacity = 0.70f,
        )
        val plungeRingBMat = matFactory.createUnlitWithTexture(
            texture = rippleTex,
            baseColor = Color4(0.92f, 0.98f, 1.0f, 1f),
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            opacity = 0.55f,
        )
        val plungeRingA = ModelEntity(plungeMesh, plungeRingAMat).apply {
            setName("waterfall_plunge_ring_a")
            transform().setPosition(Vector3(0f, 0.17f, -4.4f))
            transform().setQuaternion(Quat.fromAxisAngle(Vec3.RIGHT, -1.5708f).sdk())
            transform().scaleVector = Vector3(14f, 14f, 1f)
        }
        val plungeRingB = ModelEntity(plungeMesh, plungeRingBMat).apply {
            setName("waterfall_plunge_ring_b")
            transform().setPosition(Vector3(0f, 0.19f, -4.2f))
            transform().setQuaternion((Quat.fromAxisAngle(Vec3.RIGHT, -1.5708f) * Quat.fromAxisAngle(Vec3.FORWARD, 1.1f)).sdk())
            transform().scaleVector = Vector3(19f, 19f, 1f)
        }
        worldRoot.addChild(plungeRingA)
        worldRoot.addChild(plungeRingB)

        // Base waterfall veil + dynamic scrolling 3-layer curved cascading white-water ropes!
        val fallMesh = matFactory.track(BinaryMeshLoader.createQuadXY(6.2f, 19.6f, "waterfall_sheet"))
        val fallMat = matFactory.createUnlit(
            texturePath = "textures/waterfall_foam.png",
            baseColor = Color4(0.90f, 0.97f, 1.0f, 1f),
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            opacity = 0.68f,
        )
        val waterfallSheets = listOf(-0.20f, 0.25f).mapIndexed { i, dz ->
            ModelEntity(fallMesh, fallMat).apply {
                setName("waterfall_$i")
                transform().setPosition(Vector3(0f, 9.2f, -7.1f + dz))
                transform().setQuaternion(Quat.fromAxisAngle(Vec3.RIGHT, -0.17f).sdk())
            }.also { worldRoot.addChild(it) }
        }
        val waterfallFlowSleeve = BinaryMeshLoader.createDynamicWaterfallMesh("waterfall_flow_dynamic")
        matFactory.track(waterfallFlowSleeve.mesh)
        val waterfallFlowTex = matFactory.createProceduralTexture(ProceduralWonderTextures.generateWaterfallFlow())
        val waterfallFlowMat = matFactory.createUnlitWithTexture(
            texture = waterfallFlowTex,
            baseColor = Color4(0.72f, 0.86f, 0.94f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
        )
        worldRoot.addChild(ModelEntity(waterfallFlowSleeve.mesh, waterfallFlowMat).apply {
            setName("waterfall_flow_ropes")
        })
        yield()

        // ---- 5) Cinema 2-Light Rig (Sculpted Sunset Shadows + Cool Sky Fill -> 2x Faster GPU!) ----
        val sunLight = DirectionalLightComponent(Color4(1.0f, 0.80f, 0.56f, 1f), 3600f)
        worldRoot.addChild(Entity().apply {
            setName("sun_light")
            components.set(sunLight)
            val dir = Vec3(-0.68f, -0.46f, -0.57f).normalized()
            transform().setQuaternion(Quat.lookRotation(dir, Vec3.UP).sdk())
        })
        val fillLight = DirectionalLightComponent(Color4(0.64f, 0.74f, 0.92f, 1f), 850f)
        worldRoot.addChild(Entity().apply {
            setName("fill_light")
            components.set(fillLight)
            val dir = Vec3(0.38f, -0.35f, 0.85f).normalized()
            transform().setQuaternion(Quat.lookRotation(dir, Vec3.UP).sdk())
        })
        yield()

        // ---- 6) Sculpted 172m Crimson Loong & 150m White Loong (with recessed molten throat furnace!) ----
        onProgress(0.84f, "正在唤醒百米赤龍与霜白神龙（2K 法线鳞甲）…")
        yield()
        val eyeSphere = matFactory.track(BinaryMeshLoader.createEyeSphere(0.32f * 2.75f, 16, 24, "dragon_eye_sphere"))
        // Recessed radius 0.35 * 2.75 (0.9625) mathematically verified 0.00m protrusion under lower jaw!
        val throatSphere = matFactory.track(BinaryMeshLoader.createEyeSphere(0.35f * 2.75f, 12, 18, "dragon_throat_sphere"))
        val sharedDragonMeshes = DragonSharedMeshes(
            headUp = meshRes.getValue("dragon_head_up"),
            headJaw = meshRes.getValue("dragon_head_jaw"),
            antlers = meshRes.getValue("dragon_antlers"),
            teethUp = meshRes.getValue("dragon_teeth_up"),
            gumsUp = meshRes.getValue("dragon_gums_up"),
            teethLo = meshRes.getValue("dragon_teeth_lo"),
            gumsLo = meshRes.getValue("dragon_gums_lo"),
            frillR = meshRes.getValue("dragon_frill_r"),
            frillL = meshRes.getValue("dragon_frill_l"),
            lidU = meshRes.getValue("dragon_lid_u"),
            lidL = meshRes.getValue("dragon_lid_l"),
            legR = meshRes.getValue("dragon_leg_r"),
            legL = meshRes.getValue("dragon_leg_l"),
            eyeBall = eyeSphere,
            throatBall = throatSphere,
            maneHeadClump = meshRes.getValue("dragon_mane_head"),
            headManeInstances = decoded.insts.getValue("dragon_head_mane"),
            jawManeInstances = decoded.insts.getValue("dragon_jaw_mane"),
        )
        val redDragon = DynamicDragonRenderer(
            isRed = true,
            bodyLen = 172f,
            nSegs = 128,
            nRad = 20,
            shared = sharedDragonMeshes,
            matFactory = matFactory,
        )
        yield()
        val whiteDragon = DynamicDragonRenderer(
            isRed = false,
            bodyLen = 150f,
            nSegs = 112,
            nRad = 20,
            shared = sharedDragonMeshes,
            matFactory = matFactory,
        )
        worldRoot.addChild(redDragon.root)
        worldRoot.addChild(whiteDragon.root)
        yield()

        // ---- 7) Real-Time Volumetric Cinema VFX & Living 360° Wonder System ----
        onProgress(0.95f, "正在注入冰火超新星对波、分叉天雷、水墨云雾与仙鹤飞雨…")
        yield()
        val vfx = VfxSystem(worldRoot, matFactory)

        val totalMs = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "Built full ultra-HD Crimson Loong world in $totalMs ms")
        onProgress(1.0f, "赤龍已苏醒")

        return CrimsonWorldRefs(
            skyRoot = skyRoot,
            worldRoot = worldRoot,
            duskSkyEntity = duskSkyEntity,
            stormSkyOpaqueEntity = stormSkyOpaqueEntity,
            stormSkyFadeEntity = stormSkyFadeEntity,
            flashSkyEntity = flashSkyEntity,
            stormSkyMat = stormSkyMat,
            flashDomeMat = flashDomeMat,
            sunLight = sunLight,
            fillLight = fillLight,
            mapleCrimsonMat = mapleCrimsonMat,
            mapleGoldMat = mapleGoldMat,
            pineMat = pineMat,
            cliffVineMat = cliffVineMat,
            lakeMat = lakeMat,
            lakeShimmerMat = lakeShimmerMat,
            lakeShimmerSleeve = lakeShimmerSleeve,
            lanternHaloMat = lanternHaloMat,
            clothMesh = clothMesh,
            clothFlutter = decoded.clothFlutter,
            redDragon = redDragon,
            whiteDragon = whiteDragon,
            redTrack = decoded.redTrack,
            whiteTrack = decoded.whiteTrack,
            anchors = decoded.anchors,
            vfx = vfx,
            matFactory = matFactory,
            waterfallSheets = waterfallSheets,
            waterfallFlowSleeve = waterfallFlowSleeve,
            plungeRingA = plungeRingA,
            plungeRingB = plungeRingB,
            plungeRingAMat = plungeRingAMat,
            plungeRingBMat = plungeRingBMat,
            buildTimeMs = totalMs,
        )
    }

    /** Artfully placed trailing cliff ivy curtains softening cliff rims, right mountain ledges & pavilion pedestals. */
    private fun buildCliffVineInstances(): List<MeshInstancesResource.Instance> {
        val specs = listOf(
            // Left pavilion rock pedestal rim (softens stone island top seen in 01/02/06)
            Triple(Vec3(-11.2f, 5.4f, 32.8f), 0.4f, Vec3(0.95f, 0.78f, 0.95f)),
            Triple(Vec3(-15.8f, 5.5f, 34.4f), 0.1f, Vec3(1.10f, 0.85f, 1.10f)),
            Triple(Vec3(-20.4f, 5.4f, 32.0f), -0.5f, Vec3(0.95f, 0.82f, 0.95f)),
            Triple(Vec3(-10.0f, 5.3f, 27.6f), 1.1f, Vec3(0.90f, 0.72f, 0.90f)),
            // Waterfall dam cliff rim left & right of sluice arch
            Triple(Vec3(-6.2f, 20.6f, -7.8f), 0.15f, Vec3(1.25f, 1.45f, 1.25f)),
            Triple(Vec3(-11.4f, 21.2f, -6.4f), 0.25f, Vec3(1.35f, 1.55f, 1.35f)),
            Triple(Vec3(6.4f, 20.6f, -7.8f), -0.15f, Vec3(1.25f, 1.45f, 1.25f)),
            Triple(Vec3(12.2f, 20.8f, -6.2f), -0.30f, Vec3(1.30f, 1.50f, 1.30f)),
            // Left upper hall cliff ledge face (ledgeL)
            Triple(Vec3(-17.8f, 24.4f, 3.6f), 0.55f, Vec3(1.35f, 1.75f, 1.35f)),
            Triple(Vec3(-23.2f, 24.6f, 6.2f), 0.35f, Vec3(1.45f, 1.85f, 1.45f)),
            Triple(Vec3(-30.5f, 24.8f, 4.8f), 0.20f, Vec3(1.40f, 1.70f, 1.40f)),
            Triple(Vec3(-14.6f, 24.0f, -1.8f), 0.80f, Vec3(1.20f, 1.55f, 1.20f)),
            // Right upper hall terrace cliff rim (terR)
            Triple(Vec3(16.2f, 18.6f, 15.8f), -0.45f, Vec3(1.40f, 1.75f, 1.40f)),
            Triple(Vec3(22.4f, 18.8f, 20.2f), -0.35f, Vec3(1.45f, 1.80f, 1.45f)),
            Triple(Vec3(28.8f, 18.8f, 22.8f), -0.25f, Vec3(1.35f, 1.65f, 1.35f)),
            Triple(Vec3(13.8f, 18.5f, 9.6f), -0.75f, Vec3(1.25f, 1.60f, 1.25f)),
            // Right mountain slope upper & mid rock ledges (dresses right cliff seen in 01/02/04/05!)
            Triple(Vec3(35.0f, 36.5f, 46.0f), -0.95f, Vec3(1.85f, 2.25f, 1.85f)),
            Triple(Vec3(41.5f, 44.0f, 34.0f), -1.10f, Vec3(2.05f, 2.40f, 2.05f)),
            Triple(Vec3(48.0f, 52.0f, 18.0f), -1.15f, Vec3(2.15f, 2.50f, 2.15f)),
            Triple(Vec3(52.5f, 48.0f, -4.0f), -1.25f, Vec3(2.10f, 2.45f, 2.10f)),
            Triple(Vec3(56.0f, 56.0f, -26.0f), -1.30f, Vec3(2.25f, 2.60f, 2.25f)),
            Triple(Vec3(31.5f, 28.0f, 62.0f), -0.85f, Vec3(1.70f, 2.00f, 1.70f)),
            Triple(Vec3(38.0f, 34.0f, 26.0f), -1.05f, Vec3(1.80f, 2.10f, 1.80f)),
            Triple(Vec3(44.5f, 38.0f, 6.0f), -1.20f, Vec3(1.90f, 2.20f, 1.90f)),
            // Left canyon cliff wall accent vines
            Triple(Vec3(-26.5f, 32.0f, 52.0f), 1.15f, Vec3(1.85f, 2.35f, 1.85f)),
            Triple(Vec3(-29.5f, 42.0f, 34.0f), 1.05f, Vec3(2.00f, 2.55f, 2.00f)),
            Triple(Vec3(-33.5f, 46.0f, 14.0f), 0.95f, Vec3(2.10f, 2.65f, 2.10f)),
            Triple(Vec3(-24.5f, 22.0f, 68.0f), 1.20f, Vec3(1.65f, 2.10f, 1.65f)),
            // Hero karst spire ledges
            Triple(Vec3(12.5f, 56.0f, -55.0f), 0.20f, Vec3(1.60f, 2.10f, 1.60f)),
            Triple(Vec3(-13.5f, 44.0f, -46.0f), 0.45f, Vec3(1.50f, 1.90f, 1.50f)),
            Triple(Vec3(-1.5f, 32.0f, -36.5f), -0.15f, Vec3(1.30f, 1.70f, 1.30f)),
            Triple(Vec3(34.0f, 52.0f, -71.0f), -0.45f, Vec3(1.65f, 2.10f, 1.65f)),
        )
        return specs.mapIndexed { idx, (pos, yaw, sc) ->
            MeshInstancesResource.Instance(
                "vine_$idx",
                Transform(pos.sdk(), Quat.fromYaw(yaw).sdk(), sc.sdk()),
            )
        }
    }
}
