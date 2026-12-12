package com.riba2534.crimsonloong.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Raw decoded CMesh payload in pure Kotlin (shared by BinaryMeshLoader & JVM unit tests). */
data class RawCMeshData(
    val vertexCount: Int,
    val indexCount: Int,
    val hasTangent: Boolean,
    val useUint32: Boolean,
    val center: Vec3,
    val halfExtent: Vec3,
    val vertexBytes: ByteArray,
    val indexBytes: ByteArray,
    val colors: ByteArray? = null,
)

/** Result of sealing missing-triangle holes and repairing flipped windings on cliff rock meshes. */
data class RockPatchReport(
    val patchedCliff: RawCMeshData,
    val flippedTrianglesFixed: Int,
    val holesSealed: Int,
    val trianglesAdded: Int,
    val remainingSmallTrueHoles: Int,
)

/** Precomputed per-vertex wind-flutter anchor weights for `arch_cloth.cmesh` (108 banners & curtains). */
class ClothFlutterData(
    val vertexCount: Int,
    val indexCount: Int,
    val basePos: FloatArray,
    val baseNor: FloatArray,
    val baseUv: FloatArray,
    val indices: IntArray,
    val flutterWeight: FloatArray,
    val phase: FloatArray,
    val dropMeters: FloatArray,
    val componentCount: Int,
    val center: Vec3,
    val halfExtent: Vec3,
)

/** Filtered `.cinst` transform record in pure Kotlin. */
data class RawCInstRecord(
    val pos: Vec3,
    val quat: Quat,
    val scale: Vec3,
)

/**
 * Pure-Kotlin terrain, foliage-instance & cloth geometry refiner:
 * - Parses `.cmesh` & `.cinst` cleanly for both runtime and JVM unit tests
 * - Detects and seals true missing-triangle holes across combined `rock_cliff` + `rock_moss` topology
 *   without overlapping moss patches
 * - Repairs inverted triangle winding where geometric normal opposes vertex normal
 * - Strips hidden dummy sentinel instances (`y < -100` or `scale < 0.01`) from `flora_pine.cinst`
 * - Computes per-component top-anchored wind flutter weights for `arch_cloth.cmesh`
 */
object TerrainMeshRefiner {
    private const val CMSH_HEADER_BYTES = 44

    fun parseRawCMesh(raw: ByteArray): RawCMeshData {
        require(raw.size >= CMSH_HEADER_BYTES) { "CMesh too small: ${raw.size}" }
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        require(
            bb.get(0) == 'C'.code.toByte() &&
                bb.get(1) == 'M'.code.toByte() &&
                bb.get(2) == 'S'.code.toByte() &&
                bb.get(3) == 'H'.code.toByte(),
        ) { "Invalid CMSH magic" }
        val ver = bb.getInt(4)
        require(ver == 1) { "Unsupported CMSH version: $ver" }
        val flags = bb.getInt(8)
        val nv = bb.getInt(12)
        val ni = bb.getInt(16)
        val cx = bb.getFloat(20); val cy = bb.getFloat(24); val cz = bb.getFloat(28)
        val hx = max(bb.getFloat(32), 0.02f)
        val hy = max(bb.getFloat(36), 0.02f)
        val hz = max(bb.getFloat(40), 0.02f)
        val hasTan = (flags and 1) != 0
        val useU32 = (flags and 4) != 0
        val vStride = if (hasTan) 48 else 32
        val vBytesLen = nv * vStride
        val iBytesLen = ni * if (useU32) 4 else 2
        val colorOffset = CMSH_HEADER_BYTES + vBytesLen + iBytesLen
        val colorBytes = if ((flags and 2) != 0) nv * 4 else 0
        require(raw.size >= colorOffset + colorBytes) {
            "Truncated CMSH: expected ${colorOffset + colorBytes}, got ${raw.size}"
        }
        return RawCMeshData(
            vertexCount = nv,
            indexCount = ni,
            hasTangent = hasTan,
            useUint32 = useU32,
            center = Vec3(cx, cy, cz),
            halfExtent = Vec3(hx, hy, hz),
            vertexBytes = raw.copyOfRange(CMSH_HEADER_BYTES, CMSH_HEADER_BYTES + vBytesLen),
            indexBytes = raw.copyOfRange(CMSH_HEADER_BYTES + vBytesLen, colorOffset),
            colors = if (colorBytes > 0) raw.copyOfRange(colorOffset, colorOffset + colorBytes) else null,
        )
    }

    /**
     * Parses `.cinst` records while discarding invalid sentinel rows (e.g. hidden Three.js slots
     * baked at `y = -900, scale = 0` in `flora_pine.cinst`).
     */
    fun filterCInstRecords(
        raw: ByteArray,
        stride: Int = 1,
        maxCount: Int = Int.MAX_VALUE,
        scaleMul: Float = 1.0f,
    ): List<RawCInstRecord> {
        require(raw.size >= 8) { "CInst too small: ${raw.size}" }
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        require(
            bb.get(0) == 'C'.code.toByte() &&
                bb.get(1) == 'I'.code.toByte() &&
                bb.get(2) == 'N'.code.toByte() &&
                bb.get(3) == 'S'.code.toByte(),
        ) { "Invalid CINS magic" }
        val count = bb.getInt(4)
        val step = stride.coerceAtLeast(1)
        val out = ArrayList<RawCInstRecord>(min(count, maxCount))
        var validSeen = 0
        var off = 8
        for (i in 0 until count) {
            val px = bb.getFloat(off); val py = bb.getFloat(off + 4); val pz = bb.getFloat(off + 8)
            val qx = bb.getFloat(off + 12); val qy = bb.getFloat(off + 16)
            val qz = bb.getFloat(off + 20); val qw = bb.getFloat(off + 24)
            val sx = bb.getFloat(off + 28) * scaleMul
            val sy = bb.getFloat(off + 32) * scaleMul
            val sz = bb.getFloat(off + 36) * scaleMul
            off += 40

            val valid = px.isFinite() && py.isFinite() && pz.isFinite() &&
                py > -100f &&
                sx.isFinite() && sy.isFinite() && sz.isFinite() &&
                abs(sx) >= 0.01f && abs(sy) >= 0.01f && abs(sz) >= 0.01f
            if (!valid) continue

            if (validSeen % step == 0 && out.size < maxCount) {
                out.add(RawCInstRecord(Vec3(px, py, pz), Quat(qx, qy, qz, qw).normalized(), Vec3(sx, sy, sz)))
            }
            validSeen++
        }
        return out
    }

    /**
     * Repairs inverted face winding and seals small closed missing-triangle holes (3..18 edges,
     * max loop diameter < 95m) across the combined `rock_cliff` + `rock_moss` topology.
     *
     * Edges present in `rock_moss` are respected as closed, ensuring zero accidental triangles are
     * generated across moss-patch boundaries.
     */
    fun patchCliffHolesAndWinding(
        cliff: RawCMeshData,
        moss: RawCMeshData? = null,
        maxLoopEdges: Int = 18,
        maxLoopDiameter: Float = 95f,
    ): RockPatchReport {
        val cStride = if (cliff.hasTangent) 48 else 32
        val cPos = FloatArray(cliff.vertexCount * 3)
        val cNor = FloatArray(cliff.vertexCount * 3)
        extractPosNor(cliff.vertexBytes, cliff.vertexCount, cStride, cPos, cNor)

        val cIdx = readIndices(cliff.indexBytes, cliff.indexCount, cliff.useUint32)
        val flippedFixed = fixInvertedWinding(cPos, cNor, cIdx)

        // Weld positions to 1mm integer grid across cliff (+ optional moss) to identify true open holes
        val weldMap = HashMap<Long, Int>(cliff.vertexCount + (moss?.vertexCount ?: 0))
        val weldRepCliff = ArrayList<Int>(cliff.vertexCount) // cliff vertex index for each weld id (-1 if moss-only)
        val weldPosX = ArrayList<Float>(cliff.vertexCount)
        val weldPosY = ArrayList<Float>(cliff.vertexCount)
        val weldPosZ = ArrayList<Float>(cliff.vertexCount)

        fun getOrAddWeld(x: Float, y: Float, z: Float, cliffVertIdx: Int): Int {
            val key = packPosKey(x, y, z)
            val existing = weldMap[key]
            if (existing != null) {
                if (weldRepCliff[existing] < 0 && cliffVertIdx >= 0) {
                    weldRepCliff[existing] = cliffVertIdx
                }
                return existing
            }
            val id = weldRepCliff.size
            weldMap[key] = id
            weldRepCliff.add(cliffVertIdx)
            weldPosX.add(x); weldPosY.add(y); weldPosZ.add(z)
            return id
        }

        val cliffToWeld = IntArray(cliff.vertexCount)
        for (i in 0 until cliff.vertexCount) {
            val k = i * 3
            cliffToWeld[i] = getOrAddWeld(cPos[k], cPos[k + 1], cPos[k + 2], i)
        }

        val directedEdges = HashSet<Long>(cliff.indexCount)
        fun addTriEdges(w0: Int, w1: Int, w2: Int) {
            if (w0 == w1 || w1 == w2 || w2 == w0) return
            directedEdges.add(packEdge(w0, w1))
            directedEdges.add(packEdge(w1, w2))
            directedEdges.add(packEdge(w2, w0))
        }

        var ti = 0
        while (ti + 2 < cIdx.size) {
            addTriEdges(cliffToWeld[cIdx[ti]], cliffToWeld[cIdx[ti + 1]], cliffToWeld[cIdx[ti + 2]])
            ti += 3
        }

        if (moss != null) {
            val mStride = if (moss.hasTangent) 48 else 32
            val mPos = FloatArray(moss.vertexCount * 3)
            val mNor = FloatArray(moss.vertexCount * 3)
            extractPosNor(moss.vertexBytes, moss.vertexCount, mStride, mPos, mNor)
            val mIdx = readIndices(moss.indexBytes, moss.indexCount, moss.useUint32)
            fixInvertedWinding(mPos, mNor, mIdx)
            val mossToWeld = IntArray(moss.vertexCount)
            for (i in 0 until moss.vertexCount) {
                val k = i * 3
                mossToWeld[i] = getOrAddWeld(mPos[k], mPos[k + 1], mPos[k + 2], -1)
            }
            var mi = 0
            while (mi + 2 < mIdx.size) {
                addTriEdges(mossToWeld[mIdx[mi]], mossToWeld[mIdx[mi + 1]], mossToWeld[mIdx[mi + 2]])
                mi += 3
            }
        }

        // Open boundary half-edges: (a -> b) exists in mesh, reverse (b -> a) does NOT exist.
        // To fill the hole with matching winding, the hole boundary runs along (b -> a).
        val nextMap = HashMap<Int, ArrayList<Int>>()
        val openEdges = HashSet<Long>()
        for (edge in directedEdges) {
            val a = (edge ushr 32).toInt()
            val b = (edge and 0xFFFFFFFFL).toInt()
            if (!directedEdges.contains(packEdge(b, a))) {
                // Hole-fill edge goes b -> a
                openEdges.add(packEdge(b, a))
                nextMap.getOrPut(b) { ArrayList(2) }.add(a)
            }
        }

        val visitedEdges = HashSet<Long>()
        val extraIndices = ArrayList<Int>(128)
        var holesSealed = 0
        var remainingSmall = 0

        for (startEdge in openEdges) {
            if (!visitedEdges.add(startEdge)) continue
            val startNode = (startEdge ushr 32).toInt()
            var cur = (startEdge and 0xFFFFFFFFL).toInt()
            val loop = ArrayList<Int>(16)
            loop.add(startNode)
            var closed = false
            var steps = 0
            while (steps <= maxLoopEdges + 4) {
                steps++
                if (cur == startNode) {
                    closed = true
                    break
                }
                loop.add(cur)
                val outs = nextMap[cur] ?: break
                var chosen = -1
                for (cand in outs) {
                    val pe = packEdge(cur, cand)
                    if (!visitedEdges.contains(pe)) {
                        chosen = cand
                        visitedEdges.add(pe)
                        break
                    }
                }
                if (chosen < 0) break
                cur = chosen
            }

            if (!closed || loop.size < 3 || loop.size > maxLoopEdges) continue

            // Check bounding box size and verify all loop vertices exist in cliff mesh
            var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            var allInCliff = true
            for (wid in loop) {
                if (weldRepCliff[wid] < 0) {
                    allInCliff = false
                    break
                }
                val x = weldPosX[wid]; val y = weldPosY[wid]; val z = weldPosZ[wid]
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            }
            val dx = maxX - minX; val dy = maxY - minY; val dz = maxZ - minZ
            val diam = sqrt(dx * dx + dy * dy + dz * dz)
            // Skip bottom skirt edges sitting near y <= 0
            if (!allInCliff || diam > maxLoopDiameter || maxY < 4.0f) {
                if (allInCliff && maxY >= 10f && diam <= maxLoopDiameter) remainingSmall++
                continue
            }

            // Compute loop average vertex normal to ensure every patched fan triangle faces outward!
            var avgNx = 0f; var avgNy = 0f; var avgNz = 0f
            for (wid in loop) {
                val cv = weldRepCliff[wid] * 3
                avgNx += cNor[cv]; avgNy += cNor[cv + 1]; avgNz += cNor[cv + 2]
            }
            val anchor = weldRepCliff[loop[0]]
            for (i in 1 until loop.size - 1) {
                val v1 = weldRepCliff[loop[i]]
                val v2 = weldRepCliff[loop[i + 1]]
                if (anchor == v1 || v1 == v2 || v2 == anchor) continue
                val (fnx, fny, fnz) = triCross(cPos, anchor, v1, v2)
                if (fnx * avgNx + fny * avgNy + fnz * avgNz >= 0f) {
                    extraIndices.add(anchor); extraIndices.add(v1); extraIndices.add(v2)
                } else {
                    extraIndices.add(anchor); extraIndices.add(v2); extraIndices.add(v1)
                }
            }
            holesSealed++
        }

        val finalCount = cIdx.size + extraIndices.size
        val outU32 = cliff.useUint32 || cliff.vertexCount > 65535
        val outIdxBuf = ByteBuffer.allocate(finalCount * if (outU32) 4 else 2).order(ByteOrder.LITTLE_ENDIAN)
        for (idx in cIdx) {
            if (outU32) outIdxBuf.putInt(idx) else outIdxBuf.putShort(idx.toShort())
        }
        for (idx in extraIndices) {
            if (outU32) outIdxBuf.putInt(idx) else outIdxBuf.putShort(idx.toShort())
        }

        val patched = cliff.copy(
            indexCount = finalCount,
            useUint32 = outU32,
            indexBytes = outIdxBuf.array(),
        )
        return RockPatchReport(
            patchedCliff = patched,
            flippedTrianglesFixed = flippedFixed,
            holesSealed = holesSealed,
            trianglesAdded = extraIndices.size / 3,
            remainingSmallTrueHoles = remainingSmall,
        )
    }

    /**
     * Smoothly harmonizes `rock_moss.cmesh` UVs so blended sandstone-lichen-leaf patina aligns
     * seamlessly with world rock strata instead of flat coarse patch tiling, and repairs inverted windings.
     */
    fun harmonizeMossMesh(moss: RawCMeshData): RawCMeshData {
        val stride = if (moss.hasTangent) 48 else 32
        val outV = moss.vertexBytes.copyOf()
        val vb = ByteBuffer.wrap(outV).order(ByteOrder.LITTLE_ENDIAN)
        val pos = FloatArray(moss.vertexCount * 3)
        val nor = FloatArray(moss.vertexCount * 3)
        for (i in 0 until moss.vertexCount) {
            val base = i * stride
            val px = vb.getFloat(base); val py = vb.getFloat(base + 4); val pz = vb.getFloat(base + 8)
            val nx = vb.getFloat(base + 12); val ny = vb.getFloat(base + 16); val nz = vb.getFloat(base + 20)
            pos[i * 3] = px; pos[i * 3 + 1] = py; pos[i * 3 + 2] = pz
            nor[i * 3] = nx; nor[i * 3 + 1] = ny; nor[i * 3 + 2] = nz
            // Continuous diagonal-blended strata UV (eliminates blocky 45° corner seams)
            val u = (px * 0.068f + pz * 0.042f)
            val v = (pz * 0.068f - px * 0.032f + py * 0.055f)
            vb.putFloat(base + 24, u)
            vb.putFloat(base + 28, v)
        }
        val idx = readIndices(moss.indexBytes, moss.indexCount, moss.useUint32)
        fixInvertedWinding(pos, nor, idx)
        val outI = ByteBuffer.allocate(idx.size * if (moss.useUint32) 4 else 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in idx) {
            if (moss.useUint32) outI.putInt(v) else outI.putShort(v.toShort())
        }
        return moss.copy(vertexBytes = outV, indexBytes = outI.array())
    }

    /**
     * Analyzes connected cloth panels in `arch_cloth.cmesh` (108 banners, gate streamers, curtains,
     * bunting flags) so each piece stays pinned to its top rod while its hanging body flutters in the wind!
     */
    fun analyzeClothFlutterWeights(cloth: RawCMeshData): ClothFlutterData {
        val stride = if (cloth.hasTangent) 48 else 32
        val nv = cloth.vertexCount
        val vb = ByteBuffer.wrap(cloth.vertexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val basePos = FloatArray(nv * 3)
        val baseNor = FloatArray(nv * 3)
        val baseUv = FloatArray(nv * 2)
        for (i in 0 until nv) {
            val b = i * stride
            basePos[i * 3] = vb.getFloat(b)
            basePos[i * 3 + 1] = vb.getFloat(b + 4)
            basePos[i * 3 + 2] = vb.getFloat(b + 8)
            baseNor[i * 3] = vb.getFloat(b + 12)
            baseNor[i * 3 + 1] = vb.getFloat(b + 16)
            baseNor[i * 3 + 2] = vb.getFloat(b + 20)
            baseUv[i * 2] = vb.getFloat(b + 24)
            baseUv[i * 2 + 1] = vb.getFloat(b + 28)
        }
        val idx = readIndices(cloth.indexBytes, cloth.indexCount, cloth.useUint32)

        // Union-find across triangles AND welded spatial neighbors (2mm tolerance)
        val parent = IntArray(nv) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) {
                parent[r] = parent[parent[r]]
                r = parent[r]
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }
        val posMap = HashMap<Long, Int>(nv)
        for (i in 0 until nv) {
            val key = packPosKey(basePos[i * 3], basePos[i * 3 + 1], basePos[i * 3 + 2], scale = 500f)
            val prev = posMap.putIfAbsent(key, i)
            if (prev != null) union(prev, i)
        }
        var ti = 0
        while (ti + 2 < idx.size) {
            union(idx[ti], idx[ti + 1])
            union(idx[ti + 1], idx[ti + 2])
            ti += 3
        }

        val compMinY = HashMap<Int, Float>()
        val compMaxY = HashMap<Int, Float>()
        for (i in 0 until nv) {
            val r = find(i)
            val y = basePos[i * 3 + 1]
            compMinY[r] = min(compMinY[r] ?: Float.POSITIVE_INFINITY, y)
            compMaxY[r] = max(compMaxY[r] ?: Float.NEGATIVE_INFINITY, y)
        }

        val flutterWeight = FloatArray(nv)
        val phase = FloatArray(nv)
        val dropMeters = FloatArray(nv)
        for (i in 0 until nv) {
            val r = find(i)
            val maxY = compMaxY[r] ?: basePos[i * 3 + 1]
            val minY = compMinY[r] ?: basePos[i * 3 + 1]
            val span = max(maxY - minY, 0.35f)
            val drop = max(0f, maxY - basePos[i * 3 + 1])
            val normDrop = clamp(drop / span, 0f, 1f)
            // Keep top 8% firmly pinned to roof beams / cords; smoothly release hanging banner tail
            val w = sm(0.06f, 0.96f, normDrop).pow(1.25f) * clamp(span / 1.8f, 0.35f, 1.35f)
            flutterWeight[i] = w
            dropMeters[i] = drop
            phase[i] = basePos[i * 3] * 0.27f + basePos[i * 3 + 2] * 0.19f + (r % 17) * 0.37f
        }

        return ClothFlutterData(
            vertexCount = nv,
            indexCount = idx.size,
            basePos = basePos,
            baseNor = baseNor,
            baseUv = baseUv,
            indices = idx,
            flutterWeight = flutterWeight,
            phase = phase,
            dropMeters = dropMeters,
            componentCount = compMinY.size,
            center = cloth.center,
            halfExtent = Vec3(cloth.halfExtent.x + 2f, cloth.halfExtent.y + 1.5f, cloth.halfExtent.z + 2f),
        )
    }

    // ---- Internal Helpers ----

    private fun extractPosNor(bytes: ByteArray, nv: Int, stride: Int, pos: FloatArray, nor: FloatArray) {
        val vb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until nv) {
            val b = i * stride
            pos[i * 3] = vb.getFloat(b)
            pos[i * 3 + 1] = vb.getFloat(b + 4)
            pos[i * 3 + 2] = vb.getFloat(b + 8)
            nor[i * 3] = vb.getFloat(b + 12)
            nor[i * 3 + 1] = vb.getFloat(b + 16)
            nor[i * 3 + 2] = vb.getFloat(b + 20)
        }
    }

    private fun readIndices(bytes: ByteArray, count: Int, useUint32: Boolean): IntArray {
        val ib = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = IntArray(count)
        if (useUint32) {
            for (i in 0 until count) out[i] = ib.getInt()
        } else {
            for (i in 0 until count) out[i] = ib.getShort().toInt() and 0xFFFF
        }
        return out
    }

    private fun fixInvertedWinding(pos: FloatArray, nor: FloatArray, idx: IntArray): Int {
        var fixed = 0
        var i = 0
        while (i + 2 < idx.size) {
            val a = idx[i]; val b = idx[i + 1]; val c = idx[i + 2]
            val (fnx, fny, fnz) = triCross(pos, a, b, c)
            val area2 = sqrt(fnx * fnx + fny * fny + fnz * fnz)
            if (area2 > 1e-6f) {
                val anx = nor[a * 3] + nor[b * 3] + nor[c * 3]
                val any = nor[a * 3 + 1] + nor[b * 3 + 1] + nor[c * 3 + 1]
                val anz = nor[a * 3 + 2] + nor[b * 3 + 2] + nor[c * 3 + 2]
                val dot = (fnx * anx + fny * any + fnz * anz) / area2
                if (dot < -0.25f) {
                    idx[i + 1] = c
                    idx[i + 2] = b
                    fixed++
                }
            }
            i += 3
        }
        return fixed
    }

    private fun triCross(pos: FloatArray, a: Int, b: Int, c: Int): Triple<Float, Float, Float> {
        val ax = pos[a * 3]; val ay = pos[a * 3 + 1]; val az = pos[a * 3 + 2]
        val e1x = pos[b * 3] - ax; val e1y = pos[b * 3 + 1] - ay; val e1z = pos[b * 3 + 2] - az
        val e2x = pos[c * 3] - ax; val e2y = pos[c * 3 + 1] - ay; val e2z = pos[c * 3 + 2] - az
        return Triple(
            e1y * e2z - e1z * e2y,
            e1z * e2x - e1x * e2z,
            e1x * e2y - e1y * e2x,
        )
    }

    private fun packPosKey(x: Float, y: Float, z: Float, scale: Float = 1000f): Long {
        val ix = (x * scale).roundToInt().toLong() and 0x1FFFFFL
        val iy = (y * scale).roundToInt().toLong() and 0x1FFFFFL
        val iz = (z * scale).roundToInt().toLong() and 0x1FFFFFL
        return (ix shl 42) or (iy shl 21) or iz
    }

    private fun packEdge(a: Int, b: Int): Long = (a.toLong() shl 32) or (b.toLong() and 0xFFFFFFFFL)
}
