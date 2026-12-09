package com.riba2534.iphoneduo.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.ImageBasedLightingSampleQuality
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector2
import com.riba2534.iphoneduo.model.Display
import com.riba2534.iphoneduo.model.DuoSize
import com.riba2534.iphoneduo.model.Finish
import com.riba2534.iphoneduo.model.Point
import com.riba2534.iphoneduo.model.Pose
import com.riba2534.iphoneduo.model.Rotation
import java.io.DataInputStream
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

private const val TAG = "DuoScene"
private const val STRIDE = 32

fun Point.sdk() = Vector3(x, y, z)
fun Vector3.point() = Point(x, y, z)
fun Quat.rotation() = Rotation(x, y, z, w).unit()
fun Entity.transform() = components[TransformComponent::class.java]!!
fun Entity.pose(p: Pose) {
    val q = p.rotation.unit()
    transform().setPosition(p.point.sdk())
    transform().setQuaternion(Quat(q.x, q.y, q.z, q.w))
}

private class Batch(val part: String, val finish: String, val data: FloatArray, val indices: ShortArray) {
    val name = "$part-$finish"
    val bends = part == "bend"

    fun staticModel(): MeshModel = MeshModel(
        positions = List(data.size / 8) { i -> Vector3(data[i * 8], data[i * 8 + 1], data[i * 8 + 2]) },
        triangleIndices = indices.map { it.toInt() and 0xffff },
        normals = List(data.size / 8) { i -> Vector3(data[i * 8 + 3], data[i * 8 + 4], data[i * 8 + 5]) },
        uv0 = List(data.size / 8) { i -> Vector2(data[i * 8 + 6], data[i * 8 + 7]) },
    )

    fun dynamicMesh(): MeshResource = RawMeshDescriptorBuilder().use { builder ->
        builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = STRIDE))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, recordByteOffset = 12))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, recordByteOffset = 24))
            .indexCount(indices.size)
            .vertexCount(data.size / 8)
            .isDynamic(bends)
            .boundingBox(BoundingBox(Vector3(0f, 0f, .02f), Vector3(.096f, .065f, .083f)))
            .addSubMesh(0, indices.size, 0, name)
            .build().use { descriptor ->
                RawMesh.create(descriptor).use { raw ->
                    raw.populateVertexBuffer(0) { buffer -> buffer.asFloatBuffer().put(data); true }
                    raw.populateIndicesBuffer { buffer -> buffer.asShortBuffer().put(indices); true }
                    MeshResource.createWithRawMesh(raw, name)
                }
            }
    }

    fun writeBend(buffer: ByteBuffer, angle: Float): Boolean {
        if (angle < .0001f) {
            buffer.asFloatBuffer().put(data)
            return true
        }
        val center = DuoSize.PIVOT_Z + DuoSize.BEND_HALF / sin(angle)
        val radiusAtZero = DuoSize.BEND_HALF / tan(angle) + DuoSize.PIVOT_Z
        for (i in data.indices step 8) {
            val theta = (data[i] / DuoSize.BEND_HALF).coerceIn(-1f, 1f) * angle
            val s = sin(theta)
            val c = cos(theta)
            val r = radiusAtZero - data[i + 2]
            val o = i * 4
            buffer.putFloat(o, r * s)
            buffer.putFloat(o + 4, data[i + 1])
            buffer.putFloat(o + 8, center - r * c)
            buffer.putFloat(o + 12, c * data[i + 3] - s * data[i + 5])
            buffer.putFloat(o + 16, data[i + 4])
            buffer.putFloat(o + 20, s * data[i + 3] + c * data[i + 5])
            buffer.putFloat(o + 24, data[i + 6])
            buffer.putFloat(o + 28, data[i + 7])
        }
        return true
    }
}

private fun AssetManager.readText(name: String) = open("duo/$name").bufferedReader().use { it.readText() }
private fun AssetManager.bitmap(name: String): Bitmap = open("duo/$name").use { BitmapFactory.decodeStream(it) }
private fun AssetManager.batches(): List<Batch> {
    val meta = JSONArray(readText("geometry.json"))
    return DataInputStream(open("duo/geometry.bin").buffered()).use { stream ->
        List(meta.length()) { i ->
            val part = meta.getJSONObject(i)
            val vertices = part.getInt("vertices")
            val data = FloatArray(vertices * 8) { stream.readFloat() }
            require(vertices <= 65_536)
            val indices = ShortArray(part.getInt("indices")) { stream.readInt().toShort() }
            Batch(part.getString("part"), part.getString("material"), data, indices)
        }
    }
}

internal fun pbr(
    color: Color4, metallic: Float, roughness: Float, blending: BlendingMode = BlendingMode.OPAQUE,
) = PhysicallyBasedMaterial.create(blending).apply {
        setBaseColor(color)
        setMetallic(metallic)
        setRoughness(roughness)
        setCullingMode(MaterialCullingMode.NONE)
    }

internal fun tone(r: Float, g: Float, b: Float) = Color4(r, g, b, 1f)
internal fun gray(v: Float) = tone(v, v, v)
private val glassBlack = tone(.0035f, .0045f, .0063f)

class DuoScene private constructor(
    val root: Entity,
    val studio: Entity,
    val deskShadow: Entity,
    private val leaves: Map<String, Entity>,
    private val spine: Entity,
    private val bendMeshes: List<Pair<Batch, MeshResource>>,
    private val materials: Map<String, PhysicallyBasedMaterial>,
    private val palette: Map<Finish, Map<String, Color4>>,
    private val screens: Map<Pair<Display, Boolean>, TextureResource>,
    private val flatGlass: TextureResource,
    private val bentGlass: TextureResource,
) : AutoCloseable {
    private var previousInner = Display.OFF
    private var previousOuter = Display.OFF
    private var previousFinish: Finish? = null
    private var lastFold = Float.NaN
    private var lastDesk: Point? = null
    private var glassBent = false

    override fun close() {
        screens.values.forEach { it.close() }
        flatGlass.close()
        bentGlass.close()
    }

    fun setDeskShadow(center: Point?) {
        if (center == lastDesk) return
        lastDesk = center
        deskShadow.enabled = center != null
        if (center == null) return
        deskShadow.pose(Pose(center + Point(0f, .003f, 0f), Rotation.axis(Point.RIGHT, -PI.toFloat() / 2f)))
    }

    fun setFold(degrees: Float) {
        if (lastFold == degrees) return
        lastFold = degrees
        val angle = DuoSize.foldAngle(degrees)
        // Keep the exhibition glass flat at 180°. A folded display scatters a
        // little more light over the repeatedly flexed strip.
        val curved = degrees < 172f
        if (glassBent != curved) {
            materials.getValue("inner").setRoughnessTexture(if (curved) bentGlass else flatGlass)
            glassBent = curved
        }
        leaves.getValue("left").pose(DuoSize.leaf(angle, true))
        leaves.getValue("right").pose(DuoSize.leaf(angle, false))
        bendMeshes.forEach { (batch, mesh) -> mesh.updateRawMeshVertexBuffer(0) { batch.writeBend(it, angle) } }
        spine.enabled = degrees < 178f
        spine.transform().setPosition(Vector3(0f, 0f, -.0048f * cos(angle)))
        spine.transform().setScaleVector(Vector3(.30f + .70f * sin(angle), 1f, .4f + .6f * sin(angle)))
    }

    fun setFinish(value: Finish) {
        if (value == previousFinish) return
        val colors = palette.getValue(value)
        colors.forEach { (key, color) -> materials.getValue(key).setBaseColor(color) }
        materials.getValue("ceramic").setRoughness(if (value == Finish.WHITE) .31f else .43f)
        materials.getValue("button").setBaseColor(colors.getValue("titanium"))
        materials.getValue("logo").setBaseColor(if (value == Finish.WHITE) tone(.66f, .65f, .63f) else tone(.025f, .045f, .067f))
        materials.getValue("island").setBaseColor(if (value == Finish.WHITE) tone(.86f, .853f, .83f) else tone(.024f, .041f, .066f))
        previousFinish = value
    }

    fun setDisplay(degrees: Float, mode: Display) {
        val (inner, outer) = DuoSize.screens(degrees, mode)
        if (inner != previousInner) display("inner", inner, true)
        if (outer != previousOuter) display("outer", outer, false)
        previousInner = inner
        previousOuter = outer
    }

    private fun display(material: String, mode: Display, inner: Boolean) {
        val surface = materials.getValue(material)
        val texture = screens[mode to inner]
        if (texture == null) {
            surface.setEmissiveColor(gray(0f))
            surface.setBaseColor(glassBlack)
            if (inner) surface.setMetallic(.17f) else surface.setRoughness(.092f)
        } else {
            surface.setEmissiveTexture(texture)
            surface.setEmissiveColor(gray(.88f))
            surface.setBaseColor(glassBlack)
            // A dark optical coating lowers OLED reflectance while lit. Use the
            // SDK's colored specular workflow because the standard material has no IOR input.
            if (inner) surface.setMetallic(.78f) else surface.setRoughness(.15f)
        }
    }

    companion object {
        suspend fun build(assets: AssetManager): DuoScene {
            val started = android.os.SystemClock.elapsedRealtime()
            val prepared = withContext(Dispatchers.Default) {
                val innerDisplay = async { buildDisplayArt(inner = true) }
                val outerDisplay = async { buildDisplayArt(inner = false) }
                val surfaces = async { makeStudioSurfaces() }
                val paletteJson = JSONObject(assets.readText("palette.json"))
                val palette = Finish.entries.associateWith { value ->
                    val json = paletteJson.getJSONObject(value.assetKey)
                    listOf("titanium", "ceramic", "spine").associateWith { key ->
                        val color = json.getJSONArray(key)
                        tone(color.getDouble(0).toFloat(), color.getDouble(1).toFloat(), color.getDouble(2).toFloat())
                    }
                }
                val batches = assets.batches()
                val staticModels = batches.filterNot { it.bends }.associateWith { it.staticModel() }
                Prepared(batches, staticModels, innerDisplay.await() + outerDisplay.await(), palette, assets.bitmap("finish-normal.png"), assets.bitmap("titanium-normal.png"), skyArt(), lensArt(), foldRoughness(), surfaces.await())
            }
            Log.i(TAG, "Prepared ${prepared.batches.size} mesh batches and six 2K display textures in ${android.os.SystemClock.elapsedRealtime() - started}ms")
            val screenTextures = mutableMapOf<Pair<Display, Boolean>, TextureResource>()
            for ((key, art) in prepared.screenArt) {
                screenTextures[key] = TextureResource.create(art).apply { toGlobal() }
                yield()
            }
            val linear = TextureCreateOption().apply { textureEncoding = TextureEncoding.LINEAR }
            val brushed = TextureResource.create(prepared.brush, linear)
            yield()
            val fine = TextureResource.create(prepared.finish, linear)
            yield()
            val coating = TextureResource.create(prepared.coating)
            yield()
            val bentGlass = TextureResource.create(prepared.foldRoughness, linear).apply { toGlobal() }
            yield()
            val flatGlass = TextureResource.create(flatRoughness(), linear).apply { toGlobal() }
            yield()
            val materials = mapOf(
                "titanium" to pbr(gray(.82f), .84f, .27f).apply { setNormalTexture(brushed); setNormalScale(.15f) },
                "spine" to pbr(gray(.78f), .83f, .32f).apply { setNormalTexture(brushed); setNormalScale(.15f) },
                "ceramic" to pbr(gray(.95f), .04f, .31f).apply { setNormalTexture(fine); setNormalScale(.07f) },
                "button" to pbr(gray(.83f), .62f, .36f).apply { setNormalTexture(fine); setNormalScale(.14f) },
                "cover" to pbr(glassBlack, .04f, .36f),
                "seal" to pbr(tone(.016f, .017f, .019f), .03f, .51f),
                "dark" to pbr(tone(.015f, .016f, .019f), .2f, .62f),
                "island" to pbr(gray(.82f), .08f, .27f),
                "lens" to pbr(tone(.013f, .022f, .036f), .06f, .12f, BlendingMode.TRANSPARENT).apply {
                    setOpacity(.32f)
                    setDepthWrite(false)
                    setEmissiveTexture(coating)
                    setEmissiveColor(gray(.31f))
                },
                "lens_inner" to pbr(tone(.012f, .030f, .049f), .44f, .20f),
                "lens_rim" to pbr(tone(.045f, .052f, .060f), .78f, .25f),
                "sensor" to pbr(tone(.018f, .031f, .039f), .44f, .35f),
                "flash" to pbr(tone(.78f, .72f, .58f), .26f, .31f),
                "port" to pbr(tone(.24f, .245f, .25f), .70f, .38f),
                "logo" to pbr(gray(.68f), .26f, .38f),
                "inner" to pbr(glassBlack, .17f, 1f).apply {
                    setRoughnessTexture(flatGlass)
                    setSpecularAntiAliasingVariance(.23f)
                    setSpecularAntiAliasingThreshold(.25f)
                },
                "outer" to pbr(glassBlack, .09f, .092f),
            )
            val root = Entity().apply { setName("iPhone Duo") }
            val parts = listOf("left", "right", "bend", "spine").associateWith { name ->
                Entity().apply { setName(name); root.addChild(this) }
            }
            val bend = mutableListOf<Pair<Batch, MeshResource>>()
            prepared.batches.forEachIndexed { index, batch ->
                val mesh = if (batch.bends) batch.dynamicMesh() else MeshResource.createWithMeshModel(
                    prepared.staticModels.getValue(batch), name = batch.name,
                )
                val material = materials.getValue(batch.finish)
                val entity = ModelEntity(mesh, material).apply { setName(batch.name) }
                parts.getValue(batch.part).addChild(entity)
                if (batch.bends) bend += batch to mesh
                if (index % 2 == 1) yield()
            }
            val sky = TextureResource.create(prepared.sky)
            yield()
            val lime = TextureResource.create(prepared.surfaces.lime)
            yield()
            val oak = TextureResource.create(prepared.surfaces.oak)
            yield()
            val shadow = TextureResource.create(prepared.surfaces.shadow)
            val studio = buildStudio(sky, lime, oak, shadow)
            val deskShadow = buildShadow("MR table contact", .24f, .15f, shadow).apply { enabled = false }
            yield()
            val lightingStart = android.os.SystemClock.elapsedRealtime()
            val ibl = runCatching {
                TextureResource.load("duo/softboxes.hdr", option = ImageBasedLightingGenerationOption().apply {
                    textureEncoding = TextureEncoding.LINEAR
                    desiredCubemapFaceSize = 128
                    sampleQuality = ImageBasedLightingSampleQuality.NORMAL
                })
            }.onFailure { Log.w(TAG, "Softbox IBL unavailable; directional lights remain active", it) }.getOrNull()
            if (ibl != null) {
                root.components[StageEnvironmentLightingComponent::class.java] = StageEnvironmentLightingComponent(ImageBasedLightSource.Single(ibl), 1.15f)
            }
            val scene = DuoScene(root, studio, deskShadow, parts, parts.getValue("spine"), bend, materials, prepared.palette, screenTextures, flatGlass, bentGlass)
            scene.setFinish(Finish.WHITE)
            scene.setFold(180f)
            scene.setDisplay(180f, Display.LOCK)
            Log.i(TAG, "Scene ready in ${android.os.SystemClock.elapsedRealtime() - started}ms (IBL ${android.os.SystemClock.elapsedRealtime() - lightingStart}ms)")
            return scene
        }

        private fun buildDisplayArt(inner: Boolean): Map<Pair<Display, Boolean>, Bitmap> {
            val background = wallpaper(inner)
            return buildMap {
                for (mode in Display.entries.filterNot { it == Display.OFF }) {
                    put(mode to inner, screenArt(background, mode, inner))
                }
            }
        }

        fun lights(): Entity = Entity().apply {
            setName("Softbox lights")
            light("Key", tone(1f, .975f, .940f), 1600f, -.62f, -.43f)
            light("Fill", tone(.87f, .93f, 1f), 950f, -.17f, .72f)
            light("Rim", tone(.88f, .93f, 1f), 1850f, .43f, 2.70f)
        }

        private fun Entity.light(name: String, tint: Color4, lux: Float, pitch: Float, yaw: Float) {
            addChild(Entity().apply {
                setName(name)
                components.set(DirectionalLightComponent(tint, lux))
                pose(Pose(Point.ORIGIN, Rotation.axis(Point.UP, yaw) * Rotation.axis(Point.RIGHT, pitch)))
            })
        }

        private fun skyArt(): Bitmap {
            val width = 1024
            val height = 512
            val pixels = IntArray(width * height) { i ->
                val u = (i % width).toFloat() / width
                val v = (i / width).toFloat() / height
                val horizon = exp(-((v - .49f) * 6.0f).pow(2))
                val gradient = horizon * (.72f + .28f * cos(u * 4f * PI.toFloat()))
                android.graphics.Color.rgb((19 + 58 * gradient).toInt(), (18 + 52 * gradient).toInt(), (17 + 47 * gradient).toInt())
            }
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }

        private fun flatRoughness() = Bitmap.createBitmap(
            IntArray(64) { android.graphics.Color.rgb(136, 136, 136) }, 8, 8, Bitmap.Config.ARGB_8888,
        )

        private fun foldRoughness(): Bitmap {
            val width = 512
            val pixels = IntArray(width * 8) { i ->
                val x = (i % width).toFloat() / (width - 1) - .5f
                // Diffuse reflected light progressively over the nano-textured OLED bend.
                val value = (136f + 61f * exp(-(x * 18f).pow(2))).roundToInt()
                android.graphics.Color.rgb(value, value, value)
            }
            return Bitmap.createBitmap(pixels, width, 8, Bitmap.Config.ARGB_8888)
        }

        private fun lensArt(): Bitmap {
            val side = 1024
            val pixels = IntArray(side * side) { i ->
                val x = (i % side) * (2f / side) - 1f
                val y = (i / side) * (2f / side) - 1f
                val r = sqrt(x * x + y * y)
                val ring = .4f * exp(-((r - .47f) * 34).pow(2)) + .65f * exp(-((r - .74f) * 42).pow(2))
                val glow = exp(-(((x + .28f) * 5.1f).pow(2) + ((y + .41f) * 6.8f).pow(2)))
                val reflection = ring * (.4f + .6f * abs(x * .7f - y * .5f)) + glow
                android.graphics.Color.rgb((1 + 48 * reflection).toInt(), (2 + 80 * reflection).toInt(), (4 + 126 * reflection).toInt())
            }
            return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        }

        private data class Prepared(
            val batches: List<Batch>, val staticModels: Map<Batch, MeshModel>, val screenArt: Map<Pair<Display, Boolean>, Bitmap>,
            val palette: Map<Finish, Map<String, Color4>>, val finish: Bitmap, val brush: Bitmap, val sky: Bitmap, val coating: Bitmap, val foldRoughness: Bitmap, val surfaces: StudioSurfaces,
        )
    }
}
