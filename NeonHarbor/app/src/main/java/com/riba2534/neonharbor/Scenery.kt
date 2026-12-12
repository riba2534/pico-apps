package com.riba2534.neonharbor

import android.content.res.AssetManager
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

internal const val TAG = "NeonHarbor"
internal val Entity.pose get() = requireNotNull(components[TransformComponent::class.java])
internal fun yaw(angle: Float) = Quat(0f, sin(angle / 2), 0f, cos(angle / 2))

private class Chunk(val fields: List<String>, val bytes: ByteArray) {
    val name = fields[0]
    private val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    private val count = buf.getInt(4)
    private val indices = buf.getInt(8)
    private val center = Vector3(mid(12), mid(16), mid(20))
    private val half = Vector3(size(12), size(16), size(20))
    val sector = Sector(center.x, center.z, hypot(half.x, half.z), fields[3].toInt())
    val bounds = FloatArray(6) { buf.getFloat(12 + it * 4) }

    private fun mid(offset: Int) = (buf.getFloat(offset) + buf.getFloat(offset + 12)) * .5f
    private fun size(offset: Int) = mid(offset) - buf.getFloat(offset) + .16f

    init {
        require(buf.getInt(0) == 0x3230484e && count in 3..200_000 && indices in 3..900_000)
        require(indices % 3 == 0 && bytes.size == 36 + count * 48 + indices * 4)
    }

    fun upload(): MeshResource {
        RawMeshDescriptorBuilder().use { b ->
            fun attribute(type: MeshVertexAttribute, format: MeshVertexAttributeType, offset: Int) {
                b.streamAttribute(RawMeshStreamAttribute(type, format, false, offset, 0))
            }
            b.streamLayout(RawMeshStreamLayout(0, 0, 48))
            attribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, 0)
            attribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, 12)
            attribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, 24)
            attribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.FLOAT4, 32)
            val descriptor = b.vertexCount(count).indexCount(indices).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(BoundingBox(center, half))
                .addSubMesh(0, indices, 0, name, PrimitiveType.TRIANGLES).build()
            descriptor.use {
                RawMesh.create(it).use { mesh ->
                    check(mesh.isValid())
                    check(mesh.populateVertexBuffer(0) { data ->
                        data.put(bytes, 36, count * 48)
                        true
                    })
                    check(mesh.populateIndicesBuffer { data ->
                        data.put(bytes, 36 + count * 48, indices * 4)
                        true
                    })
                    return MeshResource.createWithRawMesh(mesh, name)
                }
            }
        }
    }
}

private class Part(val entity: ModelEntity, val motion: String, chunk: Chunk) {
    private val bounds = chunk.bounds
    private val footprint = chunk.sector
    fun visible(w: Walk, pitch: Float): Boolean = footprint.visible(w, pitch) &&
        !occludedByWarehouse(w, bounds[0], bounds[2], bounds[3], bounds[5], bounds[4])
    val tx = entity.pose
    val key = if (motion.startsWith("key")) motion.last().digitToInt() else -1
    var shown = true
    private var depression = 0f
    fun press(down: Float) {
        if (down == depression) return
        depression = down
        tx.setPosition(Vector3(0f, -down, 0f))
    }
    fun show(visible: Boolean) {
        if (shown != visible) {
            entity.enabled = visible
            shown = visible
        }
    }
}

internal class Scenery(private val root: Entity) : AutoCloseable {
    private val frame = root.pose
    private val meshResources = ArrayList<MeshResource>()
    private val textures = ArrayList<TextureResource>()
    private val materials = LinkedHashMap<String, ShaderGraphMaterial>()
    val shaders get() = materials.values
    private lateinit var surface: ShaderGraphMaterial
    private lateinit var quay: ShaderGraphMaterial
    private lateinit var mist: ShaderGraphMaterial
    private val parts = ArrayList<Part>()
    private var bundle: AssetBundle? = null
    private var closed = false
    private var lastOffset = Float.NaN
    private var previousX = Float.NaN
    private var previousY = Float.NaN
    private var previousZ = Float.NaN
    private var lastProgress = -1
    private var visible = 0
    private var lastDial = Float.NaN
    private lateinit var radio: Part

    private fun texture(name: String): MaterialTextureParameter {
        val tex = TextureResource(
            path = "$name.png", loadType = LoadType.FROM_ASSETS,
            option = TextureCreateOption().apply {
                this.name = "harbor_$name"
                colorSpace = TextureColorSpace.RAW
                textureEncoding = TextureEncoding.LINEAR
                mipmapMode = TextureMipmapMode.GENERATE_ALL
            }
        )
        textures.add(tex)
        return MaterialTextureParameter(tex, MaterialTextureSampler().apply {
            sWrapMode = SamplerWrapMode.REPEAT
            tWrapMode = SamplerWrapMode.REPEAT
            minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            magFilter = SamplerMagFilter.LINEAR
            lodMin = 0
            lodMax = 10
        })
    }

    suspend fun load(assets: AssetManager, status: (String) -> Unit): Shift {
        val start = SystemClock.elapsedRealtime()
        val (city, list) = withContext(Dispatchers.IO) {
            val city = Harbor.parse(assets.open("walls.txt").bufferedReader().use { it.readText() })
            city to assets.open("city.txt").bufferedReader().use { it.readLines().map { line -> line.split(" ") } }
        }
        val shaders = AssetBundle.load("asset://harbor.bundle", LoadType.FROM_ASSETS)
        bundle = shaders
        check(shaders.valid)
        val grain = texture("grain")
        delay(12)
        val reflection = texture("shine")
        delay(12)
        val ambient = texture("occlusion")
        for (name in listOf("Surface", "Quay", "Mist")) {
            val mat = ShaderGraphMaterial.loadFromAssetBundle(shaders, "Scenes/Harbor/Root/$name")
            materials[name] = mat
            mat.setBlendingMode(if (name == "Mist") BlendingMode.ADD else BlendingMode.OPAQUE)
            mat.setDepthTest(true)
            mat.setDepthWrite(name != "Mist")
            mat.setCullingMode(MaterialCullingMode.NONE)
            if (name != "Mist") mat.setParameter("grain", grain)
            if (name == "Quay") {
                mat.setParameter("shine", reflection)
                mat.setParameter("occlusion", ambient)
            }
            delay(12)
        }
        surface = materials.getValue("Surface")
        quay = materials.getValue("Quay")
        mist = materials.getValue("Mist")
        var triangles = 0
        var slice = SystemClock.elapsedRealtimeNanos()
        for ((index, fields) in list.withIndex()) {
            val chunk = withContext(Dispatchers.IO) {
                Chunk(fields, assets.open(fields[0] + ".nh").use { it.readBytes() })
            }
            currentCoroutineContext().ensureActive()
            check(!closed)
            val mesh = chunk.upload()
            meshResources.add(mesh)
            triangles += mesh.getTriangleCount()
            val second = when (fields[2]) {
                "hand" -> "left"
                "front" -> "rear"
                else -> null
            }
            repeat(if (second != null) 2 else 1) { copy ->
                val obj = ModelEntity(mesh, materials.getValue(fields[1]))
                obj.setName(chunk.name + copy)
                root.addChild(obj)
                val part = Part(obj, if (copy == 0) fields[2] else requireNotNull(second), chunk)
                parts.add(part)
                if (chunk.name == "wares2") radio = part
            }
            if (index % 4 == 0) status("铺设港区  ${index + 1} / ${list.size}")
            if (SystemClock.elapsedRealtimeNanos() - slice > 3_500_000L) {
                delay(12)
                slice = SystemClock.elapsedRealtimeNanos()
            }
        }
        Log.i(TAG, "Stage ready parts=${parts.size} triangles=$triangles loadMs=${SystemClock.elapsedRealtime() - start}")
        return Shift(Walk(city))
    }

    fun draw(game: Shift, head: Head, left: Finger, right: Finger, eyeY: Float) {
        val w = game.walk
        val angle = w.yaw - head.yaw
        val c = cos(angle)
        val s = sin(angle)
        // Inverse of the city-space head transform. A snap never orbits the old origin.
        val x = head.x - c * w.x + s * w.z
        val y = head.y - eyeY
        val z = head.z - s * w.x - c * w.z
        if (x != previousX || y != previousY || z != previousZ) {
            frame.setPosition(Vector3(x, y, z))
            previousX = x
            previousY = y
            previousZ = z
        }
        val clock = Vector4(w.x, eyeY, w.z, game.time)
        val materialPose = if (angle != lastOffset || lastProgress != game.restored)
            Vector4(c, s, game.restored.toFloat(), 0f) else null
        if (lastOffset != angle) frame.setQuaternion(yaw(-angle))
        lastOffset = angle
        lastProgress = game.restored
        surface.setParameter("walk", clock)
        mist.setParameter("walk", clock)
        quay.setParameter("walk", clock)
        quay.setParameter("pose", Vector4(c, s, game.cart, game.train))
        if (materialPose != null) {
            surface.setParameter("pose", materialPose)
        }
        val t = game.time
        visible = 0
        // Both axles share a mesh and the roll angle is tied to the distance travelled.
        val roll = game.cart / (.203f * 2f)
        val wheels = Quat(sin(roll), 0f, 0f, cos(roll))
        for (i in parts.indices) {
            val part = parts[i]
            val tx = part.tx
            when (part.motion) {
                "fixed" -> part.show(part.visible(w, head.pitchY))
                "dial", "needle" -> {
                    part.show(radio.shown)
                    if (lastDial != game.dial) {
                        if (part.motion == "dial") {
                            val halfAngle = game.dial * .81f
                            tx.setPosition(Vector3(-2.449f, 1.193f, -5.994f))
                            tx.setQuaternion(Quat(sin(halfAngle), 0f, 0f, cos(halfAngle)))
                        } else tx.setPosition(Vector3(-2.489f, 1.327f, -6.1f + .106f * game.dial))
                    }
                }
                "train" -> tx.setPosition(Vector3(game.train, 0f, 0f))
                "porter" -> tx.setPosition(Vector3(CART_X, 0f, game.cart))
                "front", "rear" -> {
                    tx.setPosition(Vector3(CART_X, .193f, game.cart + if (part.motion == "front") -.347f else .347f))
                    tx.setQuaternion(wheels)
                }
                "boat" -> tx.setPosition(Vector3((t * 1.29f + 29f) % 68f - 34f, sin(t) * .074f, -24f))
                "ferry" -> tx.setPosition(Vector3(36f - (t * 1.71f + 34f) % 72f, cos(t) * .081f, -28f))
                "left", "hand" -> {
                    val hand = if (part.motion == "left") left else right
                    part.show(hand.valid)
                    if (hand.valid) tx.setPosition(Vector3(hand.x, hand.y, hand.z))
                }
                else -> if (part.key >= 0) {
                    val down = if (game.pressed == part.key) game.travel else 0f
                    part.press(down)
                }
            }
            if (part.shown) visible++
        }
        lastDial = game.dial
    }

    fun count() = visible

    // The city moves relative to the player. Both the board and shader inputs
    // are in the tracking frame, so only a new placement needs a uniform update.
    fun panel(origin: ViewOrigin, placement: PanelPlacement, dock: Boolean) {
        val radius = PanelPlacement.width(dock) * placement.depth * .5f
        val height = radius * (if (dock) 168f else 760f) / 960f
        val a = placement.angle
        mist.setParameter("pose", Vector4(cos(a), -sin(a), height, 0f))
        mist.setParameter("panel", origin.board(placement.x, placement.y, placement.z, radius))
    }

    fun hidePanel() {
        mist.setParameter("panel", Vector4(0f, 0f, 0f, 0f))
    }

    override fun close() {
        if (closed) return
        closed = true
        for (part in parts) if (part.entity.valid) part.entity.destroy()
        parts.clear()
        meshResources.forEach { it.close() }
        materials.values.forEach { it.close() }
        textures.forEach { it.close() }
        bundle?.close()
    }
}
