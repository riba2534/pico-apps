package com.riba2534.abyssalgarden.render

import android.content.Context
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoded in-memory ABYM mesh payload ready for zero-copy upload to RawMesh. */
class AbymPayload(
    val name: String,
    val flags: Int,
    val strideBytes: Int,
    val vertexCount: Int,
    val indexCount: Int,
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val halfX: Float,
    val halfY: Float,
    val halfZ: Float,
    val rawBytes: ByteArray,
    val vertexByteOffset: Int,
    val vertexByteLength: Int,
    val indexByteOffset: Int,
    val indexByteLength: Int,
)

data class MeshUploadResult(
    val mesh: MeshResource,
    val vertexCount: Int,
    val triangleCount: Int,
)

/**
 * Loads `ABYM` v1 binary meshes produced by `tools/gen_abyssal.cpp`.
 * Decode runs on a background thread; [uploadToGpu] runs on the Main thread.
 */
object BinaryMeshLoader {
    private const val HEADER_BYTES = 44

    fun readAssetBytes(context: Context, assetPath: String): ByteArray =
        context.assets.open(assetPath).use { it.readBytes() }

    fun decode(name: String, bytes: ByteArray): AbymPayload {
        require(bytes.size >= HEADER_BYTES) { "ABYM asset $name too short (${bytes.size}B)" }
        require(
            bytes[0] == 'A'.code.toByte() &&
                bytes[1] == 'B'.code.toByte() &&
                bytes[2] == 'Y'.code.toByte() &&
                bytes[3] == 'M'.code.toByte(),
        ) { "Invalid ABYM magic in $name" }

        val hdr = ByteBuffer.wrap(bytes, 4, HEADER_BYTES - 4).order(ByteOrder.LITTLE_ENDIAN)
        val version = hdr.int
        require(version == 1) { "Unsupported ABYM version $version in $name" }
        val flags = hdr.int
        val vc = hdr.int
        val ic = hdr.int
        val cx = hdr.float
        val cy = hdr.float
        val cz = hdr.float
        val hx = hdr.float
        val hy = hdr.float
        val hz = hdr.float

        val strideBytes = when (flags) {
            0 -> 48 // POS(12) + NORM(12) + COL(16) + UV0(8)
            1 -> 56 // + UV1(8)
            3 -> 72 // + UV1(8) + UV2(16)
            else -> error("Unsupported ABYM vertex flags $flags in $name")
        }
        val vbLen = vc * strideBytes
        val ibLen = ic * 4
        require(HEADER_BYTES + vbLen + ibLen <= bytes.size) {
            "Truncated ABYM $name: need ${HEADER_BYTES + vbLen + ibLen}, got ${bytes.size}"
        }
        return AbymPayload(
            name = name,
            flags = flags,
            strideBytes = strideBytes,
            vertexCount = vc,
            indexCount = ic,
            centerX = cx,
            centerY = cy,
            centerZ = cz,
            halfX = hx,
            halfY = hy,
            halfZ = hz,
            rawBytes = bytes,
            vertexByteOffset = HEADER_BYTES,
            vertexByteLength = vbLen,
            indexByteOffset = HEADER_BYTES + vbLen,
            indexByteLength = ibLen,
        )
    }

    /** Uploads [payload] to a native PICO [MeshResource] on the Main thread. */
    fun uploadToGpu(payload: AbymPayload): MeshUploadResult {
        val mesh = RawMeshDescriptorBuilder().use { builder ->
            builder
                .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = payload.strideBytes))
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.POSITION,
                        valueType = MeshVertexAttributeType.FLOAT3,
                        isNormalized = false,
                        recordByteOffset = 0,
                        streamLayoutIndex = 0,
                    ),
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.NORMAL,
                        valueType = MeshVertexAttributeType.FLOAT3,
                        isNormalized = false,
                        recordByteOffset = 12,
                        streamLayoutIndex = 0,
                    ),
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.COLOR,
                        valueType = MeshVertexAttributeType.FLOAT4,
                        isNormalized = false,
                        recordByteOffset = 24,
                        streamLayoutIndex = 0,
                    ),
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.UV0,
                        valueType = MeshVertexAttributeType.FLOAT2,
                        isNormalized = false,
                        recordByteOffset = 40,
                        streamLayoutIndex = 0,
                    ),
                )

            if ((payload.flags and 1) != 0) {
                builder.streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.UV1,
                        valueType = MeshVertexAttributeType.FLOAT2,
                        isNormalized = false,
                        recordByteOffset = 48,
                        streamLayoutIndex = 0,
                    ),
                )
            }
            if ((payload.flags and 2) != 0) {
                builder.streamAttribute(
                    RawMeshStreamAttribute(
                        attribute = MeshVertexAttribute.UV2,
                        valueType = MeshVertexAttributeType.FLOAT4,
                        isNormalized = false,
                        recordByteOffset = 56,
                        streamLayoutIndex = 0,
                    ),
                )
            }

            builder
                .vertexCount(payload.vertexCount)
                .indexCount(payload.indexCount)
                .indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(
                    BoundingBox(
                        Vector3(payload.centerX, payload.centerY, payload.centerZ),
                        Vector3(payload.halfX, payload.halfY, payload.halfZ),
                    ),
                )
                .addSubMesh(
                    indexStart = 0,
                    indexCount = payload.indexCount,
                    materialIndex = 0,
                    name = payload.name,
                )
                .build()
                .use { descriptor ->
                    require(descriptor.isValid()) { "RawMeshDescriptor invalid for ${payload.name}" }
                    RawMesh.create(descriptor).use { raw ->
                        require(raw.isValid()) { "RawMesh.create failed for ${payload.name}" }
                        val vOk = raw.populateVertexBuffer(0) { buf ->
                            buf.position(0)
                            buf.put(payload.rawBytes, payload.vertexByteOffset, payload.vertexByteLength)
                            true
                        }
                        require(vOk) { "populateVertexBuffer failed for ${payload.name}" }
                        val iOk = raw.populateIndicesBuffer { buf ->
                            buf.position(0)
                            buf.put(payload.rawBytes, payload.indexByteOffset, payload.indexByteLength)
                            true
                        }
                        require(iOk) { "populateIndicesBuffer failed for ${payload.name}" }
                        MeshResource.createWithRawMesh(raw, payload.name)
                    }
                }
        }
        return MeshUploadResult(
            mesh = mesh,
            vertexCount = payload.vertexCount,
            triangleCount = payload.indexCount / 3,
        )
    }
}
