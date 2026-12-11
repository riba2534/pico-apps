package com.riba2534.crimsonloong.render

import android.content.res.AssetManager
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.riba2534.crimsonloong.core.ClothFlutterData
import com.riba2534.crimsonloong.core.EffectCard
import com.riba2534.crimsonloong.core.LakeShimmer
import com.riba2534.crimsonloong.core.Quat
import com.riba2534.crimsonloong.core.RawCInstRecord
import com.riba2534.crimsonloong.core.RawCMeshData
import com.riba2534.crimsonloong.core.TAU
import com.riba2534.crimsonloong.core.TerrainMeshRefiner
import com.riba2534.crimsonloong.core.Vec3
import com.riba2534.crimsonloong.core.clamp
import com.riba2534.crimsonloong.core.sm
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import com.pico.spatial.core.math.Quat as SQuat

fun Vec3.sdk(): Vector3 = Vector3(
    if (x.isFinite()) x else 0f,
    if (y.isFinite()) y else 0f,
    if (z.isFinite()) z else 0f,
)

fun Quat.sdk(): SQuat = normalized().let { SQuat(it.x, it.y, it.z, it.w) }

fun Entity.transform(): TransformComponent = components[TransformComponent::class.java]!!

/** Packs normalized RGBA [0..1] into UBYTE4 little-endian integer (R in low byte, A in high byte). */
fun packVertexColorRgba(r: Float, g: Float, b: Float, a: Float = 1f): Int {
    val rb = (clamp(r, 0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val gb = (clamp(g, 0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val bb = (clamp(b, 0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    val ab = (clamp(a, 0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    return rb or (gb shl 8) or (bb shl 16) or (ab shl 24)
}

/** Direct-upload geometry with explicit index width and a local-space bounding box. */
class ParsedCMesh(
    val vertexCount: Int,
    val indexCount: Int,
    val hasTangent: Boolean,
    val useUint32: Boolean,
    val center: Vec3,
    val halfExtent: Vec3,
    val vertexBytes: ByteArray,
    val indexBytes: ByteArray,
    val colors: ByteArray? = null,
) {
    fun boundingBox(): BoundingBox = BoundingBox(center.sdk(), halfExtent.sdk())

    companion object {
        fun fromRaw(raw: RawCMeshData): ParsedCMesh = ParsedCMesh(
            vertexCount = raw.vertexCount,
            indexCount = raw.indexCount,
            hasTangent = raw.hasTangent,
            useUint32 = raw.useUint32,
            center = raw.center,
            halfExtent = raw.halfExtent,
            vertexBytes = raw.vertexBytes,
            indexBytes = raw.indexBytes,
            colors = raw.colors,
        )
    }
}

/**
 * Dynamic UV-scrollable jet sleeve (`RawMesh`, Slot 0 static POS+NOR, Slot 1 dynamic UV0 + UBYTE4 COLOR)
 * enabling smooth rushing fire/frost plasma flow without hard cone edges.
 */
class ScrollingJetSleeve(
    val mesh: MeshResource,
    val axialSegs: Int,
    val radialSegs: Int,
    private val baseU: FloatArray,
    private val baseV: FloatArray,
    private val vertexColors: IntArray,
) {
    fun updateUvScroll(uOffset: Float, vOffset: Float, vScale: Float = 1.0f) {
        mesh.updateRawMeshVertexBuffer(1) { dst ->
            var off = 0
            val n = baseU.size
            for (i in 0 until n) {
                dst.putFloat(off, baseU[i] + uOffset)
                dst.putFloat(off + 4, baseV[i] * vScale + vOffset)
                dst.putInt(off + 8, vertexColors[i])
                off += 12
            }
            true
        }
    }
}

object BinaryMeshLoader {
    /** Pure CPU/IO decode — call on Dispatchers.Default. */
    fun loadRawCMesh(assets: AssetManager, assetPath: String): RawCMeshData {
        val raw = assets.open(assetPath).use { it.readBytes() }
        return TerrainMeshRefiner.parseRawCMesh(raw)
    }

    fun loadCMeshBytes(assets: AssetManager, assetPath: String): ParsedCMesh =
        ParsedCMesh.fromRaw(loadRawCMesh(assets, assetPath))

    fun parseCMesh(raw: ByteArray): ParsedCMesh =
        ParsedCMesh.fromRaw(TerrainMeshRefiner.parseRawCMesh(raw))

    /** CMSH stores exactly the interleaved position, normal, UV and optional tangent layout.
     * Keep the original 16/32-bit indices and copy each buffer once, without boxed vertex lists. */
    fun buildMeshResource(parsed: ParsedCMesh, name: String): MeshResource = RawMeshDescriptorBuilder().use { b ->
        val stride = if (parsed.hasTangent) 48 else 32
        b.isDynamic(false)
            .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = stride))
            .streamLayout(RawMeshStreamLayout(bufferSlot = 1, baseOffset = 0, stride = 4))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 0, 1))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 24, 0))
        if (parsed.hasTangent) {
            b.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.TANGENT, MeshVertexAttributeType.FLOAT4, false, 32, 0))
        }
        b.vertexCount(parsed.vertexCount)
            .indexCount(parsed.indexCount)
            .indexType(if (parsed.useUint32) MeshIndexSizeType.UNSIGNED_INT else MeshIndexSizeType.UNSIGNED_SHORT)
            .boundingBox(parsed.boundingBox())
            .addSubMesh(0, parsed.indexCount, 0, name)
            .build().use { desc ->
                RawMesh.create(desc).use { raw ->
                    raw.populateVertexBuffer(0) { it.put(parsed.vertexBytes); true }
                    // RawMesh does not initialize missing colour channels on device.
                    raw.populateVertexBuffer(1) { it.put(parsed.colors ?: ByteArray(parsed.vertexCount * 4) { -1 }); true }
                    raw.populateIndicesBuffer { it.put(parsed.indexBytes); true }
                    MeshResource.createWithRawMesh(raw, name)
                }
            }
    }

    /** Decodes compact .cinst records (stripping invalid `y < -100` / zero-scale sentinel rows). */
    fun loadRawCInst(
        assets: AssetManager,
        assetPath: String,
        stride: Int = 1,
        maxCount: Int = Int.MAX_VALUE,
        scaleMul: Float = 1.0f,
    ): List<RawCInstRecord> {
        val raw = assets.open(assetPath).use { it.readBytes() }
        return TerrainMeshRefiner.filterCInstRecords(raw, stride = stride, maxCount = maxCount, scaleMul = scaleMul)
    }

    fun toMeshInstances(records: List<RawCInstRecord>, idPrefix: String): List<MeshInstancesResource.Instance> {
        val out = ArrayList<MeshInstancesResource.Instance>(records.size)
        for (i in records.indices) {
            val r = records[i]
            val t = Transform(r.pos.sdk(), r.quat.sdk(), r.scale.sdk())
            out.add(MeshInstancesResource.Instance("${idPrefix}_$i", t))
        }
        return out
    }

    fun loadCInst(
        assets: AssetManager,
        assetPath: String,
        idPrefix: String,
        stride: Int = 1,
        maxCount: Int = Int.MAX_VALUE,
        scaleMul: Float = 1.0f,
    ): List<MeshInstancesResource.Instance> =
        toMeshInstances(loadRawCInst(assets, assetPath, stride, maxCount, scaleMul), idPrefix)

    /**
     * Inward-facing equirectangular sky sphere matching bakeSkyEquirect:
     * u = 0.5 -> -Z (valley forward), v = 1 -> +Y (zenith), v = 0 -> -Y (nadir).
     */
    fun createSkySphere(radius: Float, latSegs: Int, lonSegs: Int, name: String): MeshResource {
        val nv = (latSegs + 1) * (lonSegs + 1)
        val ni = latSegs * lonSegs * 6
        val vBuf = ByteBuffer.allocate(nv * 32).order(ByteOrder.LITTLE_ENDIAN)
        val iBuf = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)

        for (iy in 0..latSegs) {
            val v = iy.toFloat() / latSegs.toFloat()
            val theta = (v - 0.5f) * PI.toFloat()
            val cosT = cos(theta); val sinT = sin(theta)
            for (ix in 0..lonSegs) {
                val u = ix.toFloat() / lonSegs.toFloat()
                val phi = (u - 0.5f) * TAU
                val dx = cosT * sin(phi)
                val dy = sinT
                val dz = -cosT * cos(phi)
                vBuf.putFloat(dx * radius).putFloat(dy * radius).putFloat(dz * radius)
                vBuf.putFloat(-dx).putFloat(-dy).putFloat(-dz)
                vBuf.putFloat(u).putFloat(v)
            }
        }
        val stride = lonSegs + 1
        for (iy in 0 until latSegs) {
            for (ix in 0 until lonSegs) {
                val a = iy * stride + ix
                val b = a + 1; val c = a + stride; val d = c + 1
                iBuf.putShort(a.toShort()).putShort(c.toShort()).putShort(b.toShort())
                iBuf.putShort(b.toShort()).putShort(c.toShort()).putShort(d.toShort())
            }
        }
        return buildMeshResource(
            ParsedCMesh(nv, ni, false, false, Vec3.ZERO, Vec3(radius, radius, radius), vBuf.array(), iBuf.array()),
            name,
        )
    }

    /** Outward UV sphere oriented with front (+Z) at u=0.5, v=0.5 (matches dragon eye & throat furnace textures!). */
    fun createEyeSphere(radius: Float, latSegs: Int = 18, lonSegs: Int = 28, name: String): MeshResource {
        val nv = (latSegs + 1) * (lonSegs + 1)
        val ni = latSegs * lonSegs * 6
        val vBuf = ByteBuffer.allocate(nv * 32).order(ByteOrder.LITTLE_ENDIAN)
        val iBuf = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)

        for (iy in 0..latSegs) {
            val v = iy.toFloat() / latSegs.toFloat()
            val th = (v - 0.5f) * PI.toFloat()
            val cT = cos(th); val sT = sin(th)
            for (ix in 0..lonSegs) {
                val u = ix.toFloat() / lonSegs.toFloat()
                val phi = (u - 0.5f) * TAU
                val nx = cT * sin(phi); val ny = sT; val nz = cT * cos(phi)
                vBuf.putFloat(nx * radius).putFloat(ny * radius).putFloat(nz * radius)
                vBuf.putFloat(nx).putFloat(ny).putFloat(nz)
                vBuf.putFloat(u).putFloat(v)
            }
        }
        val stride = lonSegs + 1
        for (iy in 0 until latSegs) {
            for (ix in 0 until lonSegs) {
                val a = iy * stride + ix
                val b = a + 1; val c = a + stride; val d = c + 1
                iBuf.putShort(a.toShort()).putShort(b.toShort()).putShort(c.toShort())
                iBuf.putShort(b.toShort()).putShort(d.toShort()).putShort(c.toShort())
            }
        }
        return buildMeshResource(
            ParsedCMesh(nv, ni, false, false, Vec3.ZERO, Vec3(radius, radius, radius), vBuf.array(), iBuf.array()),
            name,
        )
    }

    /** Horizontal tiled plane on XZ with tangents for PBR normal mapping (emerald lake!). */
    fun createTiledPlaneXZ(
        width: Float,
        depth: Float,
        uvTileX: Float,
        uvTileZ: Float,
        segsX: Int = 16,
        segsZ: Int = 16,
        name: String,
    ): MeshResource {
        val nv = (segsX + 1) * (segsZ + 1)
        val ni = segsX * segsZ * 6
        val vBuf = ByteBuffer.allocate(nv * 48).order(ByteOrder.LITTLE_ENDIAN)
        val iBuf = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (iz in 0..segsZ) {
            val fz = iz.toFloat() / segsZ
            val z = (fz - 0.5f) * depth
            for (ix in 0..segsX) {
                val fx = ix.toFloat() / segsX
                val x = (fx - 0.5f) * width
                vBuf.putFloat(x).putFloat(0f).putFloat(z)
                vBuf.putFloat(0f).putFloat(1f).putFloat(0f)
                vBuf.putFloat(fx * uvTileX).putFloat(fz * uvTileZ)
                vBuf.putFloat(1f).putFloat(0f).putFloat(0f).putFloat(1f)
            }
        }
        val stride = segsX + 1
        for (iz in 0 until segsZ) {
            for (ix in 0 until segsX) {
                val a = iz * stride + ix
                val b = a + 1; val c = a + stride; val d = c + 1
                iBuf.putShort(a.toShort()).putShort(c.toShort()).putShort(b.toShort())
                iBuf.putShort(b.toShort()).putShort(c.toShort()).putShort(d.toShort())
            }
        }
        return buildMeshResource(
            ParsedCMesh(nv, ni, true, false, Vec3.ZERO, Vec3(width * 0.5f, 0.2f, depth * 0.5f), vBuf.array(), iBuf.array()),
            name,
        )
    }

    /** Dynamic UV-scrollable horizontal lake shimmer plane (Slot 0 static POS+NOR, Slot 1 dynamic UV0+COLOR). */
    fun createLakeShimmer(
        width: Float,
        depth: Float,
        uvTileX: Float,
        uvTileZ: Float,
        name: String,
    ): ScrollingJetSleeve {
        val segsX = LakeShimmer.axis.lastIndex
        val segsZ = LakeShimmer.axis.lastIndex
        val nv = (segsX + 1) * (segsZ + 1)
        val ni = segsX * segsZ * 6
        val posNor = ByteBuffer.allocate(nv * 24).order(ByteOrder.LITTLE_ENDIAN)
        val baseU = FloatArray(nv)
        val baseV = FloatArray(nv)
        val colors = IntArray(nv)
        val idx = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
        var k = 0
        for (fz in LakeShimmer.axis) {
            val z = (fz - 0.5f) * depth
            val edgeZ = LakeShimmer.edge(fz)
            for (fx in LakeShimmer.axis) {
                val x = (fx - 0.5f) * width
                val edgeX = LakeShimmer.edge(fx)
                val fade = edgeX * edgeZ
                posNor.putFloat(x).putFloat(0f).putFloat(z)
                posNor.putFloat(0f).putFloat(1f).putFloat(0f)
                baseU[k] = fx * uvTileX
                baseV[k] = fz * uvTileZ
                colors[k] = packVertexColorRgba(fade, fade, fade, 1f)
                k++
            }
        }
        val stride = segsX + 1
        for (iz in 0 until segsZ) {
            for (ix in 0 until segsX) {
                val a = iz * stride + ix
                val b = a + 1; val c = a + stride; val d = c + 1
                idx.putShort(a.toShort()).putShort(c.toShort()).putShort(b.toShort())
                idx.putShort(b.toShort()).putShort(c.toShort()).putShort(d.toShort())
            }
        }
        val mesh = createTwoSlotDynamicMesh(
            name = name,
            nv = nv,
            ni = ni,
            slot0Initial = posNor.array(),
            slot1Initial = buildUvColorBytes(baseU, baseV, colors),
            indices = idx.array(),
            useUint32 = false,
            bboxCenter = Vec3.ZERO,
            bboxHalfExtent = Vec3(width * 0.5f, 0.5f, depth * 0.5f),
        )
        return ScrollingJetSleeve(mesh, segsZ, segsX, baseU, baseV, colors)
    }

    /** Convex +Z fan with UVs in the original unit square. */
    fun createEffectCard(shape: EffectCard, name: String): MeshResource {
        val count = shape.outline.size
        val vertices = ByteBuffer.allocate(count * 32).order(ByteOrder.LITTLE_ENDIAN)
        for (p in shape.outline) {
            vertices.putFloat(p.x).putFloat(p.y).putFloat(0f)
            vertices.putFloat(0f).putFloat(0f).putFloat(1f)
            vertices.putFloat(p.x + 0.5f).putFloat(p.y + 0.5f)
        }
        val indices = ByteBuffer.allocate((count - 2) * 6).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 1 until count - 1) {
            indices.putShort(0).putShort(i.toShort()).putShort((i + 1).toShort())
        }
        return buildMeshResource(
            ParsedCMesh(count, indices.capacity() / 2, false, false, Vec3.ZERO,
                Vec3(0.5f, shape.halfHeight, 0.1f), vertices.array(), indices.array()),
            name,
        )
    }

    fun createQuadXY(width: Float, height: Float, name: String): MeshResource {
        val hw = width * 0.5f; val hh = height * 0.5f
        val vBuf = ByteBuffer.allocate(4 * 32).order(ByteOrder.LITTLE_ENDIAN)
        val verts = arrayOf(
            floatArrayOf(-hw, -hh, 0f, 0f, 0f, 1f, 0f, 0f),
            floatArrayOf(hw, -hh, 0f, 0f, 0f, 1f, 1f, 0f),
            floatArrayOf(hw, hh, 0f, 0f, 0f, 1f, 1f, 1f),
            floatArrayOf(-hw, hh, 0f, 0f, 0f, 1f, 0f, 1f),
        )
        for (v in verts) for (f in v) vBuf.putFloat(f)
        val iBuf = ByteBuffer.allocate(6 * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (idx in shortArrayOf(0, 1, 2, 0, 2, 3)) iBuf.putShort(idx)
        return buildMeshResource(
            ParsedCMesh(4, 6, false, false, Vec3.ZERO, Vec3(hw, hh, 0.1f), vBuf.array(), iBuf.array()),
            name,
        )
    }

    /** Two crossed vertical quads anchored at top (y=0 down to y=-height) for lush volumetric hanging cliff vines! */
    fun createHangingCrossQuad(width: Float, height: Float, name: String): MeshResource {
        val hw = width * 0.5f
        val vBuf = ByteBuffer.allocate(8 * 32).order(ByteOrder.LITTLE_ENDIAN)
        // Plane A in XY
        val verts = arrayOf(
            floatArrayOf(-hw, -height, 0f, 0f, 0f, 1f, 0f, 0f),
            floatArrayOf(hw, -height, 0f, 0f, 0f, 1f, 1f, 0f),
            floatArrayOf(hw, 0f, 0f, 0f, 0f, 1f, 1f, 1f),
            floatArrayOf(-hw, 0f, 0f, 0f, 0f, 1f, 0f, 1f),
            // Plane B in ZY (crossed 90 deg)
            floatArrayOf(0f, -height, -hw, 1f, 0f, 0f, 0f, 0f),
            floatArrayOf(0f, -height, hw, 1f, 0f, 0f, 1f, 0f),
            floatArrayOf(0f, 0f, hw, 1f, 0f, 0f, 1f, 1f),
            floatArrayOf(0f, 0f, -hw, 1f, 0f, 0f, 0f, 1f),
        )
        for (v in verts) for (f in v) vBuf.putFloat(f)
        val iBuf = ByteBuffer.allocate(12 * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (idx in shortArrayOf(0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7)) iBuf.putShort(idx)
        return buildMeshResource(
            ParsedCMesh(8, 12, false, false, Vec3(0f, -height * 0.5f, 0f), Vec3(hw, height * 0.5f, hw), vBuf.array(), iBuf.array()),
            name,
        )
    }

    /**
     * Single static batched mesh of 3-plane crossed warm glow halos around all temple lanterns & warm windows
     * (1 Entity, 1 Draw Call, 0 per-frame CPU overhead!).
     */
    fun createGlowHaloBatchMesh(
        centersAndRadii: List<Pair<Vec3, Float>>,
        name: String,
    ): MeshResource {
        val count = centersAndRadii.size.coerceAtLeast(1)
        val nv = count * 8 // Two vertical planes share one batch.
        val ni = count * 12
        val vBuf = ByteBuffer.allocate(nv * 32).order(ByteOrder.LITTLE_ENDIAN)
        val iBuf = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY

        fun putPlane(cx: Float, cy: Float, cz: Float, ux: Float, uy: Float, uz: Float, vx: Float, vy: Float, vz: Float, nx: Float, ny: Float, nz: Float) {
            vBuf.putFloat(cx - ux - vx).putFloat(cy - uy - vy).putFloat(cz - uz - vz).putFloat(nx).putFloat(ny).putFloat(nz).putFloat(0f).putFloat(0f)
            vBuf.putFloat(cx + ux - vx).putFloat(cy + uy - vy).putFloat(cz + uz - vz).putFloat(nx).putFloat(ny).putFloat(nz).putFloat(1f).putFloat(0f)
            vBuf.putFloat(cx + ux + vx).putFloat(cy + uy + vy).putFloat(cz + uz + vz).putFloat(nx).putFloat(ny).putFloat(nz).putFloat(1f).putFloat(1f)
            vBuf.putFloat(cx - ux + vx).putFloat(cy - uy + vy).putFloat(cz - uz + vz).putFloat(nx).putFloat(ny).putFloat(nz).putFloat(0f).putFloat(1f)
        }

        centersAndRadii.forEachIndexed { idx, (pos, r) ->
            if (pos.x - r < minX) minX = pos.x - r; if (pos.x + r > maxX) maxX = pos.x + r
            if (pos.y - r < minY) minY = pos.y - r; if (pos.y + r > maxY) maxY = pos.y + r
            if (pos.z - r < minZ) minZ = pos.z - r; if (pos.z + r > maxZ) maxZ = pos.z + r
            putPlane(pos.x, pos.y, pos.z, r, 0f, 0f, 0f, r, 0f, 0f, 0f, 1f)
            putPlane(pos.x, pos.y, pos.z, 0f, 0f, r, 0f, r, 0f, 1f, 0f, 0f)
            val base = idx * 8
            for (p in 0 until 2) {
                val a = base + p * 4
                iBuf.putShort(a.toShort()).putShort((a + 1).toShort()).putShort((a + 2).toShort())
                iBuf.putShort(a.toShort()).putShort((a + 2).toShort()).putShort((a + 3).toShort())
            }
        }
        val center = Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
        val half = Vec3(max((maxX - minX) * 0.5f, 1f), max((maxY - minY) * 0.5f, 1f), max((maxZ - minZ) * 0.5f, 1f))
        return buildMeshResource(
            ParsedCMesh(nv, ni, false, false, center, half, vBuf.array(), iBuf.array()),
            name,
        )
    }

    /**
     * Single batched 2-layer curved parabolic waterfall curtain with dynamic UV-scrolling in Slot 1
     * and smooth top/bottom RGB edge fade (1 Entity, 1 Draw Call, 0.7 KB per frame!).
     */
    fun createDynamicWaterfallMesh(name: String): ScrollingJetSleeve {
        val layers = 2
        val segsY = 10
        val nv = layers * (segsY + 1) * 2
        val ni = layers * segsY * 6
        val posNor = ByteBuffer.allocate(nv * 24).order(ByteOrder.LITTLE_ENDIAN)
        val baseU = FloatArray(nv)
        val baseV = FloatArray(nv)
        val colors = IntArray(nv)
        val idx = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
        val dzOffsets = floatArrayOf(-0.24f, 0.48f)
        val widthFactors = floatArrayOf(0.94f, 1.13f)

        var vk = 0
        for (ly in 0 until layers) {
            val zOff = dzOffsets[ly]
            val wMul = widthFactors[ly]
            val vPhase = ly * 0.37f
            for (iy in 0..segsY) {
                val f = iy.toFloat() / segsY // 0 = lake plunge, 1 = sluice lip
                val y = -0.3f + f * 19.2f
                // Parabolic forward arc as water leaps out of the sluice arch at z=-8.8 -> plunges at z=-5.0
                val drop = 1f - f
                val z = -8.75f + zOff + drop * (1.25f + 2.45f * drop)
                val halfW = (2.65f + 1.15f * drop) * wMul
                val edgeFade = sm(0.0f, 0.12f, f) * (1f - sm(0.88f, 1.0f, f))
                val layerBright = (0.62f + 0.14f * ly) * edgeFade
                val col = packVertexColorRgba(layerBright, layerBright * 1.04f, layerBright * 1.08f, 1f)
                // Left & right edge of sheet
                posNor.putFloat(-halfW).putFloat(y).putFloat(z).putFloat(0f).putFloat(0.22f).putFloat(0.97f)
                baseU[vk] = 0f; baseV[vk] = f * 1.65f + vPhase; colors[vk] = col; vk++
                posNor.putFloat(halfW).putFloat(y).putFloat(z).putFloat(0f).putFloat(0.22f).putFloat(0.97f)
                baseU[vk] = 1f; baseV[vk] = f * 1.65f + vPhase; colors[vk] = col; vk++
            }
            val layerBase = ly * (segsY + 1) * 2
            for (iy in 0 until segsY) {
                val a = layerBase + iy * 2
                val b = a + 1; val c = a + 2; val d = a + 3
                idx.putShort(a.toShort()).putShort(b.toShort()).putShort(c.toShort())
                idx.putShort(b.toShort()).putShort(d.toShort()).putShort(c.toShort())
            }
        }
        val mesh = createTwoSlotDynamicMesh(
            name = name,
            nv = nv,
            ni = ni,
            slot0Initial = posNor.array(),
            slot1Initial = buildUvColorBytes(baseU, baseV, colors),
            indices = idx.array(),
            useUint32 = false,
            bboxCenter = Vec3(0f, 9.4f, -6.8f),
            bboxHalfExtent = Vec3(5.5f, 11.0f, 4.5f),
        )
        return ScrollingJetSleeve(mesh, segsY, 1, baseU, baseV, colors)
    }

    /**
     * Open tapered jet sleeve along +Z with optional organic billowing silhouette & Slot-1 UV scroll.
     * When [fadeEndsRgb] is true (for `ADD` layers), vertex RGB cleanly decays to (0,0,0) at z=0 and z=length
     * with an organic scalloped tip so ZERO hard cone cutoffs ever appear!
     */
    fun createDynamicScrollingJetConeZ(
        r0: Float,
        r1: Float,
        length: Float,
        radialSegs: Int = 20,
        axialSegs: Int = 10,
        name: String,
        fadeEndsRgb: Boolean = true,
        billowAmp: Float = 0.08f,
        uRepeat: Float = 1.0f,
    ): ScrollingJetSleeve {
        val nv = (axialSegs + 1) * (radialSegs + 1)
        val ni = axialSegs * radialSegs * 6
        val posNor = ByteBuffer.allocate(nv * 24).order(ByteOrder.LITTLE_ENDIAN)
        val baseU = FloatArray(nv)
        val baseV = FloatArray(nv)
        val colors = IntArray(nv)
        val idx = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)

        var vk = 0
        for (ia in 0..axialSegs) {
            val v = ia.toFloat() / axialSegs
            val z = v * length
            // Organic flame/frost flare: swells powerfully through mid-jet, softly rounds off near tip
            val flareProfile = v * (0.55f + 0.45f * v) * (1f - 0.14f * sm(0.75f, 1.0f, v))
            val baseR = r0 + (r1 - r0) * flareProfile
            for (ir in 0..radialSegs) {
                val u = ir.toFloat() / radialSegs
                val a = u * TAU
                val ca = cos(a); val sa = sin(a)
                val radialRipple = 1f + billowAmp * sin(a * 3f + v * 5.2f) * sin(v * PI.toFloat())
                val r = baseR * radialRipple
                val nx = ca; val ny = sa; val nz = -(r1 - r0) / max(length, 0.1f)
                val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
                posNor.putFloat(ca * r).putFloat(sa * r).putFloat(z)
                posNor.putFloat(nx / nl).putFloat(ny / nl).putFloat(nz / nl)
                baseU[vk] = u * uRepeat
                baseV[vk] = v
                if (fadeEndsRgb) {
                    val nozzle = sm(0.0f, 0.12f, v)
                    val tipScallop = 0.08f * sin(a * 4f + 0.7f)
                    val tipFade = 1f - sm(0.56f + tipScallop, 0.99f, v)
                    val k = clamp(nozzle * tipFade, 0f, 1f)
                    colors[vk] = packVertexColorRgba(k, k, k, 1f)
                } else {
                    colors[vk] = -1
                }
                vk++
            }
        }
        val stride = radialSegs + 1
        for (ia in 0 until axialSegs) {
            for (ir in 0 until radialSegs) {
                val a = ia * stride + ir
                val b = a + 1; val c = a + stride; val d = c + 1
                idx.putShort(a.toShort()).putShort(c.toShort()).putShort(b.toShort())
                idx.putShort(b.toShort()).putShort(c.toShort()).putShort(d.toShort())
            }
        }
        val maxR = max(r0, r1) * (1f + billowAmp + 0.1f)
        val mesh = createTwoSlotDynamicMesh(
            name = name,
            nv = nv,
            ni = ni,
            slot0Initial = posNor.array(),
            slot1Initial = buildUvColorBytes(baseU, baseV, colors),
            indices = idx.array(),
            useUint32 = false,
            bboxCenter = Vec3(0f, 0f, length * 0.5f),
            bboxHalfExtent = Vec3(maxR, maxR, length * 0.55f),
        )
        return ScrollingJetSleeve(mesh, axialSegs, radialSegs, baseU, baseV, colors)
    }

    /** Open tapered cone along +Z (kept for splash crown and simple static geometry). */
    fun createJetConeZ(r0: Float, r1: Float, length: Float, radialSegs: Int = 20, axialSegs: Int = 8, name: String): MeshResource {
        val nv = (axialSegs + 1) * (radialSegs + 1)
        val ni = axialSegs * radialSegs * 6
        val vBuf = ByteBuffer.allocate(nv * 32).order(ByteOrder.LITTLE_ENDIAN)
        val iBuf = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (ia in 0..axialSegs) {
            val v = ia.toFloat() / axialSegs
            val z = v * length
            val r = r0 + (r1 - r0) * (v * (0.45f + 0.55f * v))
            for (ir in 0..radialSegs) {
                val u = ir.toFloat() / radialSegs
                val a = u * TAU
                val ca = cos(a); val sa = sin(a)
                val nx = ca; val ny = sa; val nz = -(r1 - r0) / max(length, 0.1f)
                val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
                vBuf.putFloat(ca * r).putFloat(sa * r).putFloat(z)
                vBuf.putFloat(nx / nl).putFloat(ny / nl).putFloat(nz / nl)
                vBuf.putFloat(u).putFloat(v)
            }
        }
        val stride = radialSegs + 1
        for (ia in 0 until axialSegs) {
            for (ir in 0 until radialSegs) {
                val a = ia * stride + ir
                val b = a + 1; val c = a + stride; val d = c + 1
                iBuf.putShort(a.toShort()).putShort(c.toShort()).putShort(b.toShort())
                iBuf.putShort(b.toShort()).putShort(c.toShort()).putShort(d.toShort())
            }
        }
        val maxR = max(r0, r1)
        return buildMeshResource(
            ParsedCMesh(nv, ni, false, false, Vec3(0f, 0f, length * 0.5f), Vec3(maxR, maxR, length * 0.5f), vBuf.array(), iBuf.array()),
            name,
        )
    }

    /** Flat glowing ring in XY plane (shockwave / plasma ring / pearl halo). */
    fun createRingXY(rInner: Float, rOuter: Float, segs: Int = 48, name: String): MeshResource {
        val nv = (segs + 1) * 2
        val ni = segs * 6
        val vBuf = ByteBuffer.allocate(nv * 32).order(ByteOrder.LITTLE_ENDIAN)
        val iBuf = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0..segs) {
            val u = i.toFloat() / segs
            val a = u * TAU
            val ca = cos(a); val sa = sin(a)
            vBuf.putFloat(ca * rInner).putFloat(sa * rInner).putFloat(0f)
            vBuf.putFloat(0f).putFloat(0f).putFloat(1f).putFloat(u).putFloat(0f)
            vBuf.putFloat(ca * rOuter).putFloat(sa * rOuter).putFloat(0f)
            vBuf.putFloat(0f).putFloat(0f).putFloat(1f).putFloat(u).putFloat(1f)
        }
        for (i in 0 until segs) {
            val a = i * 2; val b = a + 1; val c = a + 2; val d = a + 3
            iBuf.putShort(a.toShort()).putShort(b.toShort()).putShort(c.toShort())
            iBuf.putShort(b.toShort()).putShort(d.toShort()).putShort(c.toShort())
        }
        return buildMeshResource(
            ParsedCMesh(nv, ni, false, false, Vec3.ZERO, Vec3(rOuter, rOuter, 0.1f), vBuf.array(), iBuf.array()),
            name,
        )
    }

    /** Dynamic wind-fluttering cloth mesh (`arch_cloth.cmesh`): Slot 0 dynamic POS+NOR, Slot 1 static UV0+COLOR. */
    fun createDynamicClothMesh(flutter: ClothFlutterData, name: String): MeshResource {
        val nv = flutter.vertexCount
        val ni = flutter.indexCount
        val slot0 = ByteBuffer.allocate(nv * 24).order(ByteOrder.LITTLE_ENDIAN)
        val slot1 = ByteBuffer.allocate(nv * 12).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until nv) {
            val p3 = i * 3; val u2 = i * 2
            slot0.putFloat(flutter.basePos[p3]).putFloat(flutter.basePos[p3 + 1]).putFloat(flutter.basePos[p3 + 2])
            slot0.putFloat(flutter.baseNor[p3]).putFloat(flutter.baseNor[p3 + 1]).putFloat(flutter.baseNor[p3 + 2])
            slot1.putFloat(flutter.baseUv[u2]).putFloat(flutter.baseUv[u2 + 1]).putInt(-1)
        }
        val useU32 = nv > 65535
        val idx = ByteBuffer.allocate(ni * if (useU32) 4 else 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in flutter.indices) {
            if (useU32) idx.putInt(v) else idx.putShort(v.toShort())
        }
        return createTwoSlotDynamicMesh(
            name = name,
            nv = nv,
            ni = ni,
            slot0Initial = slot0.array(),
            slot1Initial = slot1.array(),
            indices = idx.array(),
            useUint32 = useU32,
            bboxCenter = flutter.center,
            bboxHalfExtent = flutter.halfExtent,
        )
    }

    /**
     * Pre-allocated dynamic quad pool (`maxQuads` independent world-space quads in ONE draw call!):
     * - Slot 0 (dynamic, 28B/v): `POSITION(12B) + NORMAL(12B) + COLOR(4B UBYTE4)` -> per-quad transform & color fade!
     * - Slot 1 (static, 8B/v): `UV0(8B)` -> standard `[0,1]x[0,1]` quad UVs.
     */
    fun createDynamicQuadPoolMesh(
        maxQuads: Int,
        name: String,
        bboxCenter: Vec3 = Vec3(0f, 45f, 0f),
        bboxHalfExtent: Vec3 = Vec3(260f, 220f, 260f),
    ): MeshResource {
        val nv = maxQuads * 4
        val ni = maxQuads * 6
        val slot0 = ByteBuffer.allocate(nv * 28).order(ByteOrder.LITTLE_ENDIAN)
        val slot1 = ByteBuffer.allocate(nv * 8).order(ByteOrder.LITTLE_ENDIAN)
        val idx = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (q in 0 until maxQuads) {
            repeat(4) {
                slot0.putFloat(0f).putFloat(0f).putFloat(0f)
                slot0.putFloat(0f).putFloat(0f).putFloat(1f)
                slot0.putInt(-1)
            }
            slot1.putFloat(0f).putFloat(0f)
            slot1.putFloat(1f).putFloat(0f)
            slot1.putFloat(1f).putFloat(1f)
            slot1.putFloat(0f).putFloat(1f)
            val a = q * 4
            idx.putShort(a.toShort()).putShort((a + 1).toShort()).putShort((a + 2).toShort())
            idx.putShort(a.toShort()).putShort((a + 2).toShort()).putShort((a + 3).toShort())
        }
        return RawMeshDescriptorBuilder().use { b ->
            b.isDynamic(true)
                .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = 28))
                .streamLayout(RawMeshStreamLayout(bufferSlot = 1, baseOffset = 0, stride = 8))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 24, 0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
                .vertexCount(nv)
                .indexCount(ni)
                .indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                .boundingBox(BoundingBox(bboxCenter.sdk(), bboxHalfExtent.sdk()))
                .addSubMesh(0, ni, 0, name)
                .build()
                .use { desc ->
                    RawMesh.create(desc).use { raw ->
                        raw.populateVertexBuffer(0) { dst -> dst.position(0); dst.put(slot0.array()); true }
                        raw.populateVertexBuffer(1) { dst -> dst.position(0); dst.put(slot1.array()); true }
                        raw.populateIndicesBuffer { dst -> dst.position(0); dst.put(idx.array()); true }
                        MeshResource.createWithRawMesh(raw, name)
                    }
                }
        }
    }

    /**
     * Single batched dynamic mesh for 18 sculpted oriental White Cranes (`丹顶鹤` — snow-white body/inner wings,
     * ink-black flight tips & fanned tail, crimson crown crest — 14 verts / 10 tris per crane!).
     */
    fun createDynamicCraneFlockMesh(craneCount: Int, name: String): MeshResource {
        val vertsPerCrane = 14
        val nv = craneCount * vertsPerCrane
        val slot0 = ByteBuffer.allocate(nv * 24).order(ByteOrder.LITTLE_ENDIAN)
        val slot1 = ByteBuffer.allocate(nv * 12).order(ByteOrder.LITTLE_ENDIAN)

        val white = packVertexColorRgba(0.98f, 0.98f, 0.96f, 1f)
        val cream = packVertexColorRgba(0.92f, 0.91f, 0.88f, 1f)
        val ink = packVertexColorRgba(0.10f, 0.11f, 0.14f, 1f)
        val crimsonCrown = packVertexColorRgba(0.88f, 0.16f, 0.10f, 1f)
        // Vertex palette matching VfxSystem crane layout:
        // 0: beak, 1: crown, 2: chest/neck base, 3: back/pelvis, 4: tailL, 5: tailR,
        // 6: L-shoulder, 7: L-elbowF, 8: L-elbowB, 9: L-tip (ink),
        // 10: R-shoulder, 11: R-elbowF, 12: R-elbowB, 13: R-tip (ink)
        val perCraneCol = intArrayOf(
            ink, crimsonCrown, white, cream, ink, ink,
            white, white, ink, ink,
            white, white, ink, ink,
        )
        val localTris = intArrayOf(
            // Slender head/neck & torso
            0, 1, 2,
            1, 3, 2,
            // Fanned black-tipped tail
            3, 4, 5,
            2, 3, 6,
            2, 10, 3,
            // Left inner & outer wing
            6, 7, 8,
            6, 8, 3,
            7, 9, 8,
            // Right inner & outer wing
            10, 12, 11,
            10, 3, 12,
            11, 12, 13,
        )
        val actualNi = craneCount * localTris.size
        val actualIdx = ByteBuffer.allocate(actualNi * 2).order(ByteOrder.LITTLE_ENDIAN)

        for (c in 0 until craneCount) {
            val base = c * vertsPerCrane
            for (v in 0 until vertsPerCrane) {
                slot0.putFloat(0f).putFloat(0f).putFloat(0f)
                slot0.putFloat(0f).putFloat(1f).putFloat(0f)
                slot1.putFloat(0.5f).putFloat(0.5f).putInt(perCraneCol[v])
            }
            for (t in localTris) actualIdx.putShort((base + t).toShort())
        }
        return createTwoSlotDynamicMesh(
            name = name,
            nv = nv,
            ni = actualNi,
            slot0Initial = slot0.array(),
            slot1Initial = slot1.array(),
            indices = actualIdx.array(),
            useUint32 = false,
            bboxCenter = Vec3(0f, 65f, -40f),
            bboxHalfExtent = Vec3(220f, 140f, 220f),
        )
    }

    private fun buildUvColorBytes(u: FloatArray, v: FloatArray, colors: IntArray): ByteArray {
        val buf = ByteBuffer.allocate(u.size * 12).order(ByteOrder.LITTLE_ENDIAN)
        for (i in u.indices) {
            buf.putFloat(u[i]).putFloat(v[i]).putInt(colors[i])
        }
        return buf.array()
    }

    private fun createTwoSlotDynamicMesh(
        name: String,
        nv: Int,
        ni: Int,
        slot0Initial: ByteArray,
        slot1Initial: ByteArray,
        indices: ByteArray,
        useUint32: Boolean,
        bboxCenter: Vec3,
        bboxHalfExtent: Vec3,
    ): MeshResource = RawMeshDescriptorBuilder().use { b ->
        b.isDynamic(true)
            .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = 24))
            .streamLayout(RawMeshStreamLayout(bufferSlot = 1, baseOffset = 0, stride = 12))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 8, 1))
            .vertexCount(nv)
            .indexCount(ni)
            .indexType(if (useUint32) MeshIndexSizeType.UNSIGNED_INT else MeshIndexSizeType.UNSIGNED_SHORT)
            .boundingBox(BoundingBox(bboxCenter.sdk(), bboxHalfExtent.sdk()))
            .addSubMesh(0, ni, 0, name)
            .build()
            .use { desc ->
                RawMesh.create(desc).use { raw ->
                    raw.populateVertexBuffer(0) { dst -> dst.position(0); dst.put(slot0Initial); true }
                    raw.populateVertexBuffer(1) { dst -> dst.position(0); dst.put(slot1Initial); true }
                    raw.populateIndicesBuffer { dst -> dst.position(0); dst.put(indices); true }
                    MeshResource.createWithRawMesh(raw, name)
                }
            }
    }
}
