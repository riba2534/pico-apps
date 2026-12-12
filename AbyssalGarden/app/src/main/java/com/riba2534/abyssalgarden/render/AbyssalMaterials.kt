package com.riba2534.abyssalgarden.render

import com.riba2534.abyssalgarden.DEBUG_DIAGNOSTICS
import android.util.Log
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector4
import com.riba2534.abyssalgarden.garden.MantaOrbit
import com.riba2534.abyssalgarden.garden.SonarSystem
import java.io.Closeable

/**
 * Holds all 8 custom GLSL [ShaderGraphMaterial] programs (7 core underwater shaders +
 * `AbyssalInteract` for dual-hand bioluminescent wisps, volumetric dive torch, and sonar shells)
 * and the 4 linear high-resolution procedural textures (`detail_2048`, `caustics_1024`,
 * `ground_map_512`, and `leviathan_2048` for the patrolling bioluminescent Abyssal Leviathan).
 */
class AbyssalMaterials private constructor(
    private val bundle: AssetBundle,
    val detailTex: TextureResource,
    val causTex: TextureResource,
    val groundTex: TextureResource,
    val leviathanTex: TextureResource,
    val solidTerrainMat: ShaderGraphMaterial,
    val solidPropMat: ShaderGraphMaterial,
    val floraMat: ShaderGraphMaterial,
    val mantaMats: List<ShaderGraphMaterial>,
    val fishMat: ShaderGraphMaterial,
    val leviathanMat: ShaderGraphMaterial,
    val leviathanAuraMat: ShaderGraphMaterial,
    val jellyMat: ShaderGraphMaterial,
    val waterMat: ShaderGraphMaterial,
    val skyMat: ShaderGraphMaterial,
    val godRaysMat: ShaderGraphMaterial,
    val bubblesMat: ShaderGraphMaterial,
    val particlesMat: ShaderGraphMaterial,
    val handWispLeftMat: ShaderGraphMaterial,
    val handWispRightMat: ShaderGraphMaterial,
    val torchConeMat: ShaderGraphMaterial,
    val sonarShellMats: List<ShaderGraphMaterial>,
) : Closeable {

    private val allTimeMaterials: List<ShaderGraphMaterial> = buildList {
        add(solidTerrainMat)
        add(solidPropMat)
        add(floraMat)
        addAll(mantaMats)
        add(fishMat)
        add(leviathanMat)
        add(leviathanAuraMat)
        add(jellyMat)
        add(waterMat)
        add(godRaysMat)
        add(bubblesMat)
        add(particlesMat)
    }

    private val allPoseMaterials: List<ShaderGraphMaterial> = allTimeMaterials + skyMat +
        listOf(handWispLeftMat, handWispRightMat, torchConeMat) + sonarShellMats

    private val litWorldMaterials: List<ShaderGraphMaterial> = buildList {
        add(solidTerrainMat)
        add(solidPropMat)
        add(floraMat)
        addAll(mantaMats)
        add(fishMat)
        add(leviathanMat)
        add(leviathanAuraMat)
    }

    private val handAwareMaterials: List<ShaderGraphMaterial> = litWorldMaterials + jellyMat

    private var previousRoot: Vector4? = null
    private var previousRot: Vector4? = null
    private val previous = arrayOfNulls<Vector4>(9)
    private val previousExcite = FloatArray(mantaMats.size + 1) { Float.NaN }
    private fun Vector4.same(v: Vector4?) =
        v != null && x == v.x && y == v.y && z == v.z && w == v.w

    private fun changed(i: Int, value: Vector4): Boolean {
        if (value.same(previous[i])) return false
        previous[i] = value
        return true
    }

    fun updateFrameUniforms(timeSec: Float, rootPos: Vector4, rootRot: Vector4, left: Boolean,
        right: Boolean, torch: Boolean, shellMask: Int) {
        if (left) handWispLeftMat.setParameter("uTime", timeSec)
        if (right) handWispRightMat.setParameter("uTime", timeSec)
        if (torch) torchConeMat.setParameter("uTime", timeSec)
        for (i in sonarShellMats.indices) if ((shellMask and (1 shl i)) != 0) {
            sonarShellMats[i].setParameter("uTime", timeSec)
        }
        for (mat in allTimeMaterials) {
            mat.setParameter("uTime", timeSec)
        }
        if (rootPos.same(previousRoot) && rootRot.same(previousRot)) return
        previousRoot = rootPos
        previousRot = rootRot
        for (mat in allPoseMaterials) {
            mat.setParameter("rootPos", rootPos)
            mat.setParameter("rootRot", rootRot)
        }
    }

    fun updateInteractiveUniforms(
        handPosL: Vector4,
        handPosR: Vector4,
        torchDir: Vector4,
        sonar0Pos: Vector4,
        sonar0Meta: Vector4,
        sonar1Pos: Vector4,
        sonar1Meta: Vector4,
        swimFlow: Vector4,
        eye: Vector4,
        mantaExcite: FloatArray,
        leviathanExcite: Float = 0f,
    ) {
        if (changed(0, handPosL)) for (mat in handAwareMaterials) mat.setParameter("uHandPosL", handPosL)
        if (changed(1, handPosR)) for (mat in handAwareMaterials) mat.setParameter("uHandPosR", handPosR)
        if (changed(2, sonar0Pos)) for (mat in handAwareMaterials) mat.setParameter("uSonar0Pos", sonar0Pos)
        if (changed(3, sonar0Meta)) for (mat in handAwareMaterials) mat.setParameter("uSonar0Meta", sonar0Meta)
        if (changed(4, sonar1Pos)) for (mat in handAwareMaterials) mat.setParameter("uSonar1Pos", sonar1Pos)
        if (changed(5, sonar1Meta)) for (mat in handAwareMaterials) mat.setParameter("uSonar1Meta", sonar1Meta)
        if (changed(6, torchDir)) for (mat in litWorldMaterials) mat.setParameter("uTorchDir", torchDir)
        if (changed(7, swimFlow)) particlesMat.setParameter("uSwimFlow", swimFlow)
        if (changed(8, eye)) {
            particlesMat.setParameter("uEyeCenter", eye)
            bubblesMat.setParameter("uEyeCenter", eye)
        }
        for (i in mantaMats.indices) {
            val ex = mantaExcite.getOrNull(i) ?: 0f
            if (previousExcite[i] == ex) continue
            previousExcite[i] = ex
            mantaMats[i].setParameter("mantaExcite", ex)
        }
        if (previousExcite.last() != leviathanExcite) {
            previousExcite[previousExcite.lastIndex] = leviathanExcite
            leviathanMat.setParameter("mantaExcite", leviathanExcite)
            leviathanAuraMat.setParameter("mantaExcite", leviathanExcite)
        }
    }

    override fun close() {
        runCatching { bundle.close() }
    }

    companion object {
        private const val TAG = "AbyssalMaterials"
        private const val BUNDLE_URI = "asset://abyssal.bundle"
        private const val PATH_SOLID = "Scenes/AbyssalShaders/Root/AbyssalSolid"
        private const val PATH_FLORA = "Scenes/AbyssalShaders/Root/AbyssalFlora"
        private const val PATH_CREATURE = "Scenes/AbyssalShaders/Root/AbyssalCreature"
        private const val PATH_JELLY = "Scenes/AbyssalShaders/Root/AbyssalJelly"
        private const val PATH_WATER = "Scenes/AbyssalShaders/Root/AbyssalWater"
        private const val PATH_SKY = "Scenes/AbyssalShaders/Root/AbyssalSky"
        private const val PATH_FX = "Scenes/AbyssalShaders/Root/AbyssalFx"
        private const val PATH_INTERACT = "Scenes/AbyssalShaders/Root/AbyssalInteract"

        fun load(): AbyssalMaterials {
            val bundle = AssetBundle.load(BUNDLE_URI, LoadType.FROM_ASSETS)
            require(bundle.valid) { "Failed to load $BUNDLE_URI" }

            val linearOpt = { texName: String, mip: TextureMipmapMode ->
                TextureCreateOption().apply {
                    name = texName
                    colorSpace = TextureColorSpace.RAW
                    textureEncoding = TextureEncoding.LINEAR
                    mipmapMode = mip
                }
            }

            val detailTex = TextureResource(
                path = "abyssal/detail_2048.png",
                loadType = LoadType.FROM_ASSETS,
                option = linearOpt("abyssal_detail_2048", TextureMipmapMode.GENERATE_ALL),
            )
            val causTex = TextureResource(
                path = "abyssal/caustics_1024.png",
                loadType = LoadType.FROM_ASSETS,
                option = linearOpt("abyssal_caustics_1024", TextureMipmapMode.GENERATE_ALL),
            )
            val groundTex = TextureResource(
                path = "abyssal/ground_map_512.png",
                loadType = LoadType.FROM_ASSETS,
                option = linearOpt("abyssal_ground_512", TextureMipmapMode.NONE),
            )
            val leviathanTex = TextureResource(
                path = "abyssal/leviathan_2048.png",
                loadType = LoadType.FROM_ASSETS,
                option = linearOpt("abyssal_leviathan_2048", TextureMipmapMode.GENERATE_ALL),
            )

            val repeatSampler = MaterialTextureSampler().apply {
                sWrapMode = SamplerWrapMode.REPEAT
                tWrapMode = SamplerWrapMode.REPEAT
                minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
                magFilter = SamplerMagFilter.LINEAR
                lodMin = 0
                lodMax = 10
            }
            val clampSampler = MaterialTextureSampler().apply {
                sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                minFilter = SamplerMinFilter.LINEAR
                magFilter = SamplerMagFilter.LINEAR
            }
            val leviathanSampler = MaterialTextureSampler().apply {
                sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
                magFilter = SamplerMagFilter.LINEAR
                lodMin = 0
                lodMax = 10
            }

            val detailParam = MaterialTextureParameter(detailTex, repeatSampler)
            val causParam = MaterialTextureParameter(causTex, repeatSampler)
            val groundParam = MaterialTextureParameter(groundTex, clampSampler)
            val leviathanParam = MaterialTextureParameter(leviathanTex, leviathanSampler)

            fun loadSolid(culling: MaterialCullingMode): ShaderGraphMaterial =
                ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_SOLID).apply {
                    setBlendingMode(BlendingMode.OPAQUE)
                    setDepthTest(true)
                    setDepthWrite(true)
                    setCullingMode(culling)
                    setParameter("detailTex", detailParam)
                    setParameter("causTex", causParam)
                    setParameter("groundTex", groundParam)
                }

            fun loadInteract(): ShaderGraphMaterial =
                ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_INTERACT).apply {
                    setBlendingMode(BlendingMode.ADD)
                    setDepthTest(true)
                    setDepthWrite(false)
                    setCullingMode(MaterialCullingMode.NONE)
                    setParameter("causTex", causParam)
                }

            val solidTerrainMat = loadSolid(MaterialCullingMode.BACK)
            val solidPropMat = loadSolid(MaterialCullingMode.NONE)

            val floraMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_FLORA).apply {
                setBlendingMode(BlendingMode.OPAQUE)
                setDepthTest(true)
                setDepthWrite(true)
                setCullingMode(MaterialCullingMode.NONE)
                setParameter("detailTex", detailParam)
                setParameter("causTex", causParam)
            }

            val mantaMats = MantaOrbit.SPECS.map { spec ->
                ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_CREATURE).apply {
                    setBlendingMode(BlendingMode.OPAQUE)
                    setDepthTest(true)
                    setDepthWrite(true)
                    setCullingMode(MaterialCullingMode.NONE)
                    setParameter("mantaPhase", spec.seed)
                    setParameter("mantaExcite", 0f)
                    setParameter("detailTex", detailParam)
                    setParameter("causTex", causParam)
                }
            }

            val fishMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_CREATURE).apply {
                setBlendingMode(BlendingMode.OPAQUE)
                setDepthTest(true)
                setDepthWrite(true)
                setCullingMode(MaterialCullingMode.NONE)
                setParameter("mantaPhase", 0f)
                setParameter("mantaExcite", 0f)
                setParameter("detailTex", detailParam)
                setParameter("causTex", causParam)
            }

            // Living 28m Abyssal Leviathan body (OPAQUE) & bioluminescent spirit aura (ADD) reuse PATH_CREATURE (0 new PSOs)
            val leviathanMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_CREATURE).apply {
                setBlendingMode(BlendingMode.OPAQUE)
                setDepthTest(true)
                setDepthWrite(true)
                setCullingMode(MaterialCullingMode.NONE)
                setParameter("mantaPhase", 0f)
                setParameter("mantaExcite", 0f)
                setParameter("detailTex", leviathanParam)
                setParameter("causTex", causParam)
            }

            val leviathanAuraMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_CREATURE).apply {
                setBlendingMode(BlendingMode.ADD)
                setDepthTest(true)
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.NONE)
                setParameter("mantaPhase", 0f)
                setParameter("mantaExcite", 0f)
                setParameter("detailTex", leviathanParam)
                setParameter("causTex", causParam)
            }

            val jellyMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_JELLY).apply {
                setBlendingMode(BlendingMode.TRANSPARENT)
                setDepthTest(true)
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.NONE)
            }

            val waterMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_WATER).apply {
                setBlendingMode(BlendingMode.OPAQUE)
                setDepthTest(true)
                setDepthWrite(true)
                setCullingMode(MaterialCullingMode.NONE)
                setParameter("causTex", causParam)
            }

            // CRITICAL PICO Full Stage rule: Opaque Unlit sky dome MUST keep depthWrite = true!
            val skyMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_SKY).apply {
                setBlendingMode(BlendingMode.OPAQUE)
                setDepthTest(true)
                setDepthWrite(true)
                setCullingMode(MaterialCullingMode.NONE)
            }

            val godRaysMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_FX).apply {
                setBlendingMode(BlendingMode.ADD)
                setDepthTest(true)
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.BACK)
                setParameter("causTex", causParam)
            }

            val bubblesMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_FX).apply {
                setBlendingMode(BlendingMode.TRANSPARENT)
                setDepthTest(true)
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.NONE)
                setParameter("causTex", causParam)
            }

            val particlesMat = ShaderGraphMaterial.loadFromAssetBundle(bundle, PATH_FX).apply {
                setBlendingMode(BlendingMode.ADD)
                setDepthTest(true)
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.NONE)
                setParameter("causTex", causParam)
            }

            val handWispLeftMat = loadInteract()
            val handWispRightMat = loadInteract()
            val torchConeMat = loadInteract()
            val sonarShellMats = List(SonarSystem.MAX_WAVES) { loadInteract() }

            if (DEBUG_DIAGNOSTICS) Log.i(
                TAG,
                "Loaded 8 custom GLSL ShaderGraph shaders (${mantaMats.size} mantas + Abyssal Leviathan, 4 linear textures, " +
                    "dual-hand interact + ${sonarShellMats.size} sonar shells); " +
                    "solidParams=${solidTerrainMat.getParameterNames().joinToString(",")}",
            )

            return AbyssalMaterials(
                bundle = bundle,
                detailTex = detailTex,
                causTex = causTex,
                groundTex = groundTex,
                leviathanTex = leviathanTex,
                solidTerrainMat = solidTerrainMat,
                solidPropMat = solidPropMat,
                floraMat = floraMat,
                mantaMats = mantaMats,
                fishMat = fishMat,
                leviathanMat = leviathanMat,
                leviathanAuraMat = leviathanAuraMat,
                jellyMat = jellyMat,
                waterMat = waterMat,
                skyMat = skyMat,
                godRaysMat = godRaysMat,
                bubblesMat = bubblesMat,
                particlesMat = particlesMat,
                handWispLeftMat = handWispLeftMat,
                handWispRightMat = handWispRightMat,
                torchConeMat = torchConeMat,
                sonarShellMats = sonarShellMats,
            )
        }
    }
}
