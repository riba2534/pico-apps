package com.riba2534.oilpaint3d.render

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.math.Vector3
import com.riba2534.oilpaint3d.BuildConfig
import com.riba2534.oilpaint3d.oil.Quat
import com.riba2534.oilpaint3d.oil.Vec3
import java.nio.ByteBuffer
import com.pico.spatial.core.math.Quat as SQuat

fun Vec3.sdk(): Vector3 = Vector3(x, y, z)
fun Quat.sdk(): SQuat = normalized().let { SQuat(it.x, it.y, it.z, it.w) }
fun Entity.transform(): TransformComponent = components[TransformComponent::class.java]!!

/**
 * High-speed direct ByteBuffer RawMesh uploader for PICO Spatial SDK 6.3.4.
 * Interleaved 48-byte (16B-aligned) vertex record:
 *   0..11  POSITION (FLOAT3)
 *  12..23  NORMAL   (FLOAT3)
 *  24..31  UV0      (FLOAT2)
 *  32..47  COLOR    (FLOAT4 linear RGBA — zero dark banding, HDR additive ready)
 */
object RawMeshFactory {
    private const val VERTEX_STRIDE = 48

    fun create(
        builder: StrokeMeshBuilder,
        name: String,
        dynamic: Boolean = false,
        boundsPad: Float = 0.25f,
    ): MeshResource {
        val vCount = builder.vertexCount
        val iCount = builder.indexCount
        require(vCount > 0 && iCount > 0) { "RawMesh '$name' cannot be empty (v=$vCount, i=$iCount)" }

        val packed = if (builder.bakedVertices == null) builder.packedVertices() else null
        val center = builder.boundsCenter()
        val half = builder.boundsHalf(boundsPad)

        val desc = RawMeshDescriptorBuilder().use { b ->
            b.streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = VERTEX_STRIDE))
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.POSITION,
                        valueType = MeshVertexAttributeType.FLOAT3,
                        isNormalized = false,
                        recordByteOffset = 0,
                        streamLayoutIndex = 0,
                    )
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.NORMAL,
                        valueType = MeshVertexAttributeType.FLOAT3,
                        isNormalized = false,
                        recordByteOffset = 12,
                        streamLayoutIndex = 0,
                    )
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.UV0,
                        valueType = MeshVertexAttributeType.FLOAT2,
                        isNormalized = false,
                        recordByteOffset = 24,
                        streamLayoutIndex = 0,
                    )
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.COLOR,
                        valueType = MeshVertexAttributeType.FLOAT4,
                        isNormalized = false,
                        recordByteOffset = 32,
                        streamLayoutIndex = 0,
                    )
                )
                .vertexCount(vCount)
                .indexCount(iCount)
                .indexType(MeshIndexSizeType.UNSIGNED_INT)
                .isDynamic(dynamic)
                .boundingBox(BoundingBox(center.sdk(), half.sdk()))
                .addSubMesh(0, iCount, 0, name, PrimitiveType.TRIANGLES)
                .build()
        }

        val resource = desc.use { d ->
            RawMesh.create(d).use { raw ->
                check(raw.isValid()) { "RawMesh.create failed for $name" }
                check(raw.populateVertexBuffer(0) { buf ->
                    builder.bakedVertices?.let { buf.put(it) } ?: buf.asFloatBuffer().put(packed!!, 0, vCount * 12)
                    true
                }) { "populateVertexBuffer failed for $name" }
                check(raw.populateIndicesBuffer { buf ->
                    writeIndices(buf, builder, iCount)
                    true
                }) { "populateIndicesBuffer failed for $name" }
                MeshResource.createWithRawMesh(raw, name)
            }
        }
        if (dynamic) builder.streamVertices()
        return resource
    }

    var failures = 0L
        private set
    var dynamicBytes = 0L
        private set

    fun updateDynamicVertices(mesh: MeshResource, builder: StrokeMeshBuilder): Boolean {
        val count = builder.vertexCount * 12
        val packed = builder.packedVertices()
        val ok = mesh.updateRawMeshVertexBuffer(0) { buf ->
            buf.asFloatBuffer().put(packed, 0, count)
            true
        }
        if (BuildConfig.DEBUG) {
            if (ok) dynamicBytes += count * 4L
            else if (++failures % 60L == 1L) android.util.Log.w("OilPaintPerf", "Mesh update failed count=$failures")
        } else if (!ok && ++failures % 60L == 1L) {
            android.util.Log.w("OilPaint3D", "Mesh update failed")
        }
        return ok
    }

    private fun writeIndices(buf: ByteBuffer, b: StrokeMeshBuilder, count: Int) {
        val idx = b.indices
        val intBuf = buf.asIntBuffer()
        intBuf.put(idx, 0, count)
    }
}
