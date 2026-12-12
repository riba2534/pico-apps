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
import com.riba2534.crimsonloong.BuildConfig
import com.riba2534.crimsonloong.core.ProceduralTextureData
import android.os.SystemClock
import android.util.Log
import com.riba2534.crimsonloong.core.WonderPack
import com.riba2534.crimsonloong.core.SurfaceDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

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

    /** Two concurrent decoders bound transient memory. Only the stage thread creates SDK resources. */
    suspend fun warmTextures(onProgress: (Float, String) -> Unit) = coroutineScope {
        val t0 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        val pack = withContext(Dispatchers.Default) { WonderPack.read(assets.open(WonderPack.FILE)) }
        val unpack = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        for ((_, data) in pack) {
            uploadProcedural(data)
            yield()
        }
        val uploaded = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        if (BuildConfig.DEBUG) Log.i("CrimsonWorld", "wonder maps=${pack.size} inflateMs=${unpack - t0} uploadMs=${uploaded - unpack}")
        val paths = assets.list("textures").orEmpty().filter {
            it.endsWith(".png")
        }.map { "textures/$it" } + "sky/sky_storm.png"
        var decodeNs = 0L
        var nativeMs = 0L
        var count = 0
        for (pair in paths.chunked(2)) {
            // Each decoder owns its slot. Release hands the bitmap straight to the upload loop.
            val durations = if (BuildConfig.DEBUG) LongArray(pair.size) else null
            val jobs = pair.mapIndexed { index, path -> async(Dispatchers.Default) {
                if (BuildConfig.DEBUG && durations != null) {
                    val since = SystemClock.elapsedRealtimeNanos()
                    decode(path).also { durations[index] = SystemClock.elapsedRealtimeNanos() - since }
                } else decode(path)
            } }
            for ((i, job) in jobs.withIndex()) {
                val bmp = job.await()
                if (BuildConfig.DEBUG && durations != null) decodeNs += durations[i]
                val start = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
                val path = pair[i]
                val linear = path.endsWith("_normal.png") || path.endsWith("_metallic.png") || path.endsWith("_roughness.png")
                upload(path, linear, bmp)
                if (BuildConfig.DEBUG) nativeMs += SystemClock.elapsedRealtime() - start
                count++
                yield()
            }
            onProgress(0.32f + 0.28f * count / paths.size, "正在铺陈山水与鳞甲 · $count / ${paths.size}")
        }
        if (BuildConfig.DEBUG) Log.i("CrimsonWorld", "png count=$count totalMs=${SystemClock.elapsedRealtime() - uploaded} decodeWorkerMs=${decodeNs / 1_000_000L} nativeCallsMs=$nativeMs")
    }

    private fun decode(path: String): Bitmap {
        val adjust = path.endsWith("_roughness.png") || path.contains("dragon_eye_")
        val options = BitmapFactory.Options().apply {
            inMutable = adjust
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = assets.open(path).use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Cannot decode $path")
        if (adjust) {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            if (path.contains("dragon_eye_")) SurfaceDetail.iris(pixels, w, h)
            else SurfaceDetail.roughness(pixels, path.contains("rock_"))
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        }
        return bitmap
    }

    private fun upload(path: String, linear: Boolean, bmp: Bitmap): TextureResource {
        val tex = try {
            if (linear) {
                val options = TextureCreateOption().apply {
                    name = path
                    mipmapMode = TextureMipmapMode.GENERATE_ALL
                    textureEncoding = TextureEncoding.LINEAR
                    colorSpace = TextureColorSpace.RAW
                }
                TextureResource.create(bmp, options)
            } else TextureResource.create(bmp)
        } finally {
            bmp.recycle()
        }
        texCache["$path|$linear"] = track(tex)
        return tex
    }

    fun loadTexture(assetPath: String, linearData: Boolean = false): TextureResource =
        texCache["$assetPath|$linearData"] ?: upload(assetPath, linearData, decode(assetPath))

    fun procedural(name: String): TextureResource = texCache.getValue("proc|$name")

    /**
     * Uploads a pure-Kotlin [ProceduralTextureData] into a cached Spatial SDK [TextureResource].
     * Always clears `isPremultiplied = false` BEFORE `setPixels` on straight-alpha sprites so transparent/masked
     * fringes never turn dark or black under mipmapping.
     */
    private fun uploadProcedural(data: ProceduralTextureData): TextureResource {
        val key = "proc|${data.name}"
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
        procedural("emerald_lake_albedo")

    fun closeAll() {
        owned.asReversed().forEach { runCatching { it.close() } }
        owned.clear()
        texCache.clear()
    }
}
