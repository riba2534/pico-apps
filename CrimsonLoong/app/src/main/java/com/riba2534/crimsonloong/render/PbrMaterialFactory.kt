package com.riba2534.crimsonloong.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.riba2534.crimsonloong.core.ProceduralTextureData
import com.riba2534.crimsonloong.core.ProceduralWonderTextures

/**
 * Centralized PBR & procedural wonder texture/material factory with deduplication and clean resource ownership.
 * Uses Bitmap-backed creation for skies/procedural maps (with straight-alpha premultiplied guard)
 * and default-filter REPEAT samplers matching Spatial SDK samples.
 */
class PbrMaterialFactory(private val assets: AssetManager) {
    private val texCache = HashMap<String, TextureResource>()
    private val owned = ArrayList<Resource>()

    // Matches official SDK BaseColorTextureParameterEntity sample: only override wrap mode, leave default filters!
    private val repeatSampler = MaterialTextureSampler().apply {
        sWrapMode = SamplerWrapMode.REPEAT
        tWrapMode = SamplerWrapMode.REPEAT
    }

    fun <T : Resource> track(res: T): T {
        owned.add(res)
        return res
    }

    /** Load an asset PNG/JPG via Android BitmapFactory -> TextureResource.create (100% proven clean path). */
    fun loadBitmapTexture(assetPath: String): TextureResource {
        val key = "bmp|$assetPath"
        texCache[key]?.let { return it }
        val bmp = assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
            ?: error("Failed to decode bitmap asset: $assetPath")
        val tex = try {
            track(TextureResource.create(bmp))
        } finally {
            bmp.recycle()
        }
        texCache[key] = tex
        return tex
    }

    fun loadTexture(assetPath: String, linearData: Boolean = false): TextureResource {
        val key = "$assetPath|$linearData"
        texCache[key]?.let { return it }
        val tex = if (linearData) {
            val opt = TextureCreateOption().apply {
                name = assetPath
                mipmapMode = TextureMipmapMode.GENERATE_ALL
                textureEncoding = TextureEncoding.LINEAR
                colorSpace = TextureColorSpace.RAW
            }
            track(TextureResource.load(assetPath, option = opt))
        } else {
            // Standard sRGB albedo/emissive: Bitmap decode guarantees clean color space & mipmaps across all sizes
            loadBitmapTexture(assetPath)
        }
        texCache[key] = tex
        return tex
    }

    /**
     * Uploads a pure-Kotlin [ProceduralTextureData] into a cached Spatial SDK [TextureResource].
     * Always clears `isPremultiplied = false` BEFORE `setPixels` on straight-alpha sprites so transparent/masked
     * fringes never turn dark or black under mipmapping.
     */
    fun createProceduralTexture(data: ProceduralTextureData): TextureResource {
        val key = "proc|${data.name}|${data.width}x${data.height}"
        texCache[key]?.let { return it }
        val bmp = Bitmap.createBitmap(data.width, data.height, Bitmap.Config.ARGB_8888)
        if (data.straightAlpha) {
            bmp.isPremultiplied = false
        }
        bmp.setPixels(data.pixels, 0, data.width, 0, 0, data.width, data.height)
        val tex = try {
            track(TextureResource.create(bmp))
        } finally {
            bmp.recycle()
        }
        texCache[key] = tex
        return tex
    }

    fun param(tex: TextureResource, repeat: Boolean = true): MaterialTextureParameter =
        if (repeat) MaterialTextureParameter(tex, repeatSampler) else MaterialTextureParameter(tex)

    fun createPbr(
        albedoPath: String? = null,
        normalPath: String? = null,
        metallicPath: String? = null,
        roughnessPath: String? = null,
        emissivePath: String? = null,
        baseColor: Color4 = Color4.WHITE,
        metallic: Float = 0.0f,
        roughness: Float = 0.5f,
        normalScale: Float = 1.0f,
        emissiveColor: Color4 = Color4(0f, 0f, 0f, 1f),
        blending: BlendingMode = BlendingMode.OPAQUE,
        culling: MaterialCullingMode = MaterialCullingMode.BACK,
        repeat: Boolean = true,
        opacityThreshold: Float = 0.45f,
        depthWrite: Boolean = true,
    ): PhysicallyBasedMaterial = track(PhysicallyBasedMaterial.create(blending)).apply {
        setBaseColor(baseColor)
        setMetallic(metallic)
        setRoughness(roughness)
        setCullingMode(culling)
        setDepthWrite(depthWrite)
        setSpecularAntiAliasingThreshold(0.18f)
        setSpecularAntiAliasingVariance(0.16f)
        if (blending == BlendingMode.MASKED) {
            setOpacityThreshold(opacityThreshold)
        }
        if (albedoPath != null) {
            val tex = loadTexture(albedoPath, linearData = false)
            if (repeat) setBaseColorTextureParameter(MaterialTextureParameter(tex, repeatSampler))
            else setBaseColorTexture(tex)
        }
        if (normalPath != null) {
            val tex = loadTexture(normalPath, linearData = true)
            if (repeat) setNormalTextureParameter(MaterialTextureParameter(tex, repeatSampler))
            else setNormalTexture(tex)
            setNormalScale(normalScale)
        }
        if (metallicPath != null) {
            val tex = loadTexture(metallicPath, linearData = true)
            if (repeat) setMetallicTextureParameter(MaterialTextureParameter(tex, repeatSampler))
            else setMetallicTexture(tex)
            setMetallic(1.0f)
        }
        if (roughnessPath != null) {
            val tex = loadTexture(roughnessPath, linearData = true)
            if (repeat) setRoughnessTextureParameter(MaterialTextureParameter(tex, repeatSampler))
            else setRoughnessTexture(tex)
            setRoughness(1.0f)
        }
        if (emissivePath != null) {
            val tex = loadTexture(emissivePath, linearData = false)
            if (repeat) setEmissiveTextureParameter(MaterialTextureParameter(tex, repeatSampler))
            else setEmissiveTexture(tex)
            setEmissiveColor(emissiveColor)
        } else if (emissiveColor.red > 0f || emissiveColor.green > 0f || emissiveColor.blue > 0f) {
            setEmissiveColor(emissiveColor)
        }
    }

    fun createUnlit(
        texturePath: String? = null,
        baseColor: Color4 = Color4.WHITE,
        blending: BlendingMode = BlendingMode.OPAQUE,
        culling: MaterialCullingMode = MaterialCullingMode.NONE,
        depthWrite: Boolean = (blending == BlendingMode.OPAQUE || blending == BlendingMode.MASKED),
        applyToneMapping: Boolean = false,
        repeat: Boolean = false,
        opacity: Float = 1.0f,
        opacityThreshold: Float = 0.22f,
    ): UnlitMaterial = createUnlitWithTexture(
        texture = texturePath?.let { loadTexture(it, linearData = false) },
        baseColor = baseColor,
        blending = blending,
        culling = culling,
        depthWrite = depthWrite,
        applyToneMapping = applyToneMapping,
        repeat = repeat,
        opacity = opacity,
        opacityThreshold = opacityThreshold,
    )

    fun createUnlitWithTexture(
        texture: TextureResource? = null,
        baseColor: Color4 = Color4.WHITE,
        blending: BlendingMode = BlendingMode.OPAQUE,
        culling: MaterialCullingMode = MaterialCullingMode.NONE,
        depthWrite: Boolean = (blending == BlendingMode.OPAQUE || blending == BlendingMode.MASKED),
        applyToneMapping: Boolean = false,
        repeat: Boolean = false,
        opacity: Float = 1.0f,
        opacityThreshold: Float = 0.22f,
    ): UnlitMaterial = track(UnlitMaterial.create(blending)).apply {
        setBaseColor(baseColor)
        setCullingMode(culling)
        setDepthWrite(depthWrite)
        setApplyToneMapping(applyToneMapping)
        if (blending == BlendingMode.MASKED) {
            setOpacityThreshold(opacityThreshold)
        } else if (blending != BlendingMode.OPAQUE) {
            setOpacity(opacity)
        }
        if (texture != null) {
            if (repeat) setBaseColorTextureParameter(MaterialTextureParameter(texture, repeatSampler))
            else setBaseColorTexture(texture)
        }
    }

    /** Creates the upgraded shimmering emerald alpine lake albedo (seamless 512x512). */
    fun createEmeraldLakeAlbedo(): TextureResource =
        createProceduralTexture(ProceduralWonderTextures.generateEmeraldLakeAlbedo())

    fun closeAll() {
        owned.asReversed().forEach { runCatching { it.close() } }
        owned.clear()
        texCache.clear()
    }
}
