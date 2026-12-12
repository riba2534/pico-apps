package com.riba2534.lanternlanes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.createBitmap
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.riba2534.lanternlanes.game.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

internal fun Entity.transform()=components[TransformComponent::class.java]!!
internal fun Rotation.sdk()=Quat(x.toFloat(),y.toFloat(),z.toFloat(),w.toFloat())
internal fun vec(x: Double,y: Double,z: Double)=Vector3(x.toFloat(),y.toFloat(),z.toFloat())

/** 头部 32 字节，随后是与 SDK 同布局的小端交错浮点流和无符号 32 位索引。 */
class BufferMesh(val data: ByteArray) {
    private val header=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val count=header.int
    val indices=header.int
    val center=FloatArray(3) { header.float }
    val half=FloatArray(3) { header.float }
    init {
        require(count in 3..200000 && indices in 3..600000 && indices%3==0)
        require(data.size==32+count*48+indices*4)
    }

    fun upload(name: String): MeshResource {
        val descriptor=RawMeshDescriptorBuilder().use { b ->
            b.streamLayout(RawMeshStreamLayout(0,0,48))
            fun field(attribute: MeshVertexAttribute,type: MeshVertexAttributeType,at: Int) {
                b.streamAttribute(RawMeshStreamAttribute(attribute,type,false,at,0))
            }
            field(MeshVertexAttribute.POSITION,MeshVertexAttributeType.FLOAT3,0)
            field(MeshVertexAttribute.NORMAL,MeshVertexAttributeType.FLOAT3,12)
            field(MeshVertexAttribute.UV0,MeshVertexAttributeType.FLOAT2,24)
            field(MeshVertexAttribute.COLOR,MeshVertexAttributeType.FLOAT4,32)
            b.vertexCount(count).indexCount(indices)
                .indexType(MeshIndexSizeType.UNSIGNED_INT).isDynamic(false)
                .boundingBox(BoundingBox(Vector3(center[0],center[1],center[2]),Vector3(half[0],half[1],half[2])))
                .addSubMesh(0,indices,0,name,PrimitiveType.TRIANGLES).build()
        }
        return descriptor.use { d ->
            RawMesh.create(d).use { raw ->
                check(raw.isValid())
                check(raw.populateVertexBuffer(0) { it.put(data,32,count*48).rewind(); true })
                check(raw.populateIndicesBuffer { it.put(data,32+count*48,indices*4).rewind(); true })
                MeshResource.createWithRawMesh(raw,name)
            }
        }
    }
}

class World {
    val root=Entity().apply { setName("LanternLanes") }
    private val rig=Rig()
    private val meshes=HashMap<String,MeshResource>()
    private val nodes=ArrayList<Entity>()
    private val current=ArrayList<String>()
    private val fixed=listOf("hall","club","spares","maple")

    suspend fun load(context: Context,progress: (Int)->Unit) {
        val keys=fixed+listOf("pin","sweep","pearl","shade","aim","lift")+List(10) { "tile$it" }
        val bitmap=withContext(Dispatchers.IO) {
            context.assets.open("maple.png").use { checkNotNull(BitmapFactory.decodeStream(it)) }
        }
        val white=createBitmap(4,4).apply { eraseColor(-1) }
        fun material(texture: Bitmap,fade: Boolean=false)=UnlitMaterial.create(
            if (fade) BlendingMode.FADE else BlendingMode.OPAQUE
        ).apply {
            setBaseColor(Color4(1f,1f,1f,1f))
            setBaseColorTexture(TextureResource.create(texture))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(!fade)
        }
        val wood=material(bitmap)
        bitmap.recycle()
        yield()
        val solid=material(white)
        val shadow=material(white,true)
        white.recycle()
        keys.forEachIndexed { i,key ->
            val mesh=withContext(Dispatchers.IO) {
                BufferMesh(context.assets.open("$key.llm").use { it.readBytes() })
            }
            meshes[key]=mesh.upload(key)
            progress(5+(i+1)*85/keys.size)
            yield()
        }
        fun make(key: String): Entity {
            val mat=when (key) { "maple" -> wood; "shade" -> shadow; else -> solid }
            return ModelEntity(meshes.getValue(key),mat).also { it.setName(key); root.addChild(it) }
        }
        fixed.forEach { make(it) }
        rig.bodies.forEachIndexed { i,b ->
            nodes+=make(b.mesh)
            current+=b.mesh
            if (i%6==5) { progress(90+i/3); yield() }
        }
        progress(100)
    }

    fun anchor(a: Anchor,offsetY: Double=0.0) {
        root.transform().setPosition(vec(a.rootX,offsetY,a.rootZ)).setQuaternion(a.q.sdk())
    }

    fun sync(game: Game) {
        rig.update(game)
        for(i in rig.bodies.indices) {
            val b=rig.bodies[i]
            if(!b.dirty) continue
            val e=nodes[i]
            if(e.selfEnabled!=b.enabled) e.enabled=b.enabled
            if(!b.enabled) { b.synced(); continue }
            if(b.mesh!=current[i]) {
                e.components[ModelComponent::class.java]!!.mesh=meshes.getValue(b.mesh)
                current[i]=b.mesh
            }
            val transform=e.transform()
            if(b.moved) transform.setPosition(vec(b.x,b.y,b.z))
            if(b.resized && b.mesh=="shade") transform.setScaleVector(vec(b.sx,1.0,b.sz))
            if(b.rotated) transform.setQuaternion(b.q.sdk())
            b.synced()
        }
    }
}
