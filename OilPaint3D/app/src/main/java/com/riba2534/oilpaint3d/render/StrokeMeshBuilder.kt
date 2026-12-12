package com.riba2534.oilpaint3d.render

import com.riba2534.oilpaint3d.oil.OilColor
import com.riba2534.oilpaint3d.oil.Quat
import com.riba2534.oilpaint3d.oil.Rgb
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.oil.clamp01
import com.riba2534.oilpaint3d.oil.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-boxing primitive-array 3D mesh & brushstroke builder.
 * Stores interleaved vertex attributes ready for direct native ByteBuffer upload via `RawMesh`:
 *   - POSITION: float3 (12 B)
 *   - NORMAL:   float3 (12 B)
 *   - UV0:      float2 (8 B)
 *   - COLOR:    float4 linear RGBA (16 B, exact sRGB->Linear decoded for Filament, supports HDR glow!)
 * Total stride = 48 bytes/vertex (16-byte GPU cache aligned).
 */
class StrokeMeshBuilder(initialQuads: Int = 4096) {
    private var vertCap = max(64, initialQuads * 4)
    private var idxCap = max(96, initialQuads * 6)

    var pos = FloatArray(vertCap * 3)
        private set
    var nrm = FloatArray(vertCap * 3)
        private set
    var uv = FloatArray(vertCap * 2)
        private set
    /** Linear-space RGBA floats (4 floats per vertex) for lossless darks & HDR additive luminescence. */
    var col = FloatArray(vertCap * 4)
        private set
    var indices = IntArray(idxCap)
        private set

    var vertexCount: Int = 0
        private set
    var indexCount: Int = 0
        private set

    var minX = Float.POSITIVE_INFINITY
        private set
    var minY = Float.POSITIVE_INFINITY
        private set
    var minZ = Float.POSITIVE_INFINITY
        private set
    var maxX = Float.NEGATIVE_INFINITY
        private set
    var maxY = Float.NEGATIVE_INFINITY
        private set
    var maxZ = Float.NEGATIVE_INFINITY
        private set

    // Static archives already use the SDK layout. Dynamic builders keep one scratch array.
    var parts: List<StrokeMeshBuilder> = emptyList()
        internal set
    var bakedVertices: ByteArray? = null
        private set
    private var scratch = FloatArray(0)

    // The SDK only uploads vertex data after creation. Freeze initial bounds
    // and topology and write directly to the interleaved buffer on rewrites.
    private var streamingCount = 0
    private var dirtyFloats = 0
    internal fun streamVertices() {
        check(vertexCount > 0 && bakedVertices == null)
        packedVertices()
        streamingCount = vertexCount
        dirtyFloats = vertexCount * 12
    }

    private object Transfer {
        // Dense enough for sub-8-bit interpolation error even at dark values.
        val samples = FloatArray(4097) { OilColor.srgbToLinear(it / 2048f) }
        fun linear(c: Float): Float {
            if (c <= 0f) return 0f
            if (c >= 2f) return OilColor.srgbToLinear(c)
            val u = c * 2048f
            val i = u.toInt()
            return samples[i] + (samples[i + 1] - samples[i]) * (u - i)
        }
    }

    fun packedVertices(): FloatArray {
        if (streamingCount != 0) {
            check(vertexCount == streamingCount)
            return scratch
        }
        val n = vertexCount * 12
        if (scratch.size < n) scratch = FloatArray(n)
        val dst = scratch
        var j = 0
        for (i in 0 until vertexCount) {
            val p = i * 3
            val c = i * 4
            dst[j++] = pos[p]; dst[j++] = pos[p + 1]; dst[j++] = pos[p + 2]
            dst[j++] = nrm[p]; dst[j++] = nrm[p + 1]; dst[j++] = nrm[p + 2]
            dst[j++] = uv[i * 2]; dst[j++] = uv[i * 2 + 1]
            dst[j++] = col[c]; dst[j++] = col[c + 1]; dst[j++] = col[c + 2]; dst[j++] = col[c + 3]
        }
        return dst
    }

    /** Keep the original index layout in all meshes. Compact only after
     * culling, never truncate, and collapse any unused tail to zero area. */
    internal fun finishQuads(compact: Array<StrokeMeshBuilder>): StrokeMeshBuilder {
        check(streamingCount > 0 && vertexCount % 4 == 0)
        val dst = compact.firstOrNull { vertexCount <= it.streamingCount } ?: this
        check(vertexCount <= dst.streamingCount)
        val written = vertexCount * 12
        if (dst !== this) {
            scratch.copyInto(dst.scratch, endIndex = written)
            // This builder is also a staging area. A later, larger tier can
            // expose its prefix even if the full mesh was hidden meanwhile.
            dirtyFloats = max(dirtyFloats, written)
        }
        if (written < dst.dirtyFloats) dst.scratch.fill(0f, written, dst.dirtyFloats)
        dst.dirtyFloats = written
        dst.vertexCount = dst.streamingCount
        dst.indexCount = dst.streamingCount / 4 * 6
        return dst
    }

    internal fun loadStatic(vertices: ByteArray, triangles: IntArray) {
        bakedVertices = vertices
        vertexCount = vertices.size / 48
        indices = triangles
        indexCount = triangles.size
    }

    private fun ensureVerts(extra: Int) {
        val need = vertexCount + extra
        if (need <= vertCap) return
        var newCap = vertCap
        while (newCap < need) newCap = newCap + (newCap ushr 1) + 256
        pos = pos.copyOf(newCap * 3)
        nrm = nrm.copyOf(newCap * 3)
        uv = uv.copyOf(newCap * 2)
        col = col.copyOf(newCap * 4)
        vertCap = newCap
    }

    private fun ensureIndices(extra: Int) {
        val need = indexCount + extra
        if (need <= idxCap) return
        var newCap = idxCap
        while (newCap < need) newCap = newCap + (newCap ushr 1) + 384
        indices = indices.copyOf(newCap)
        idxCap = newCap
    }

    // Single writer, like scratch. Scene preparation and live updates on distinct
    // builders must never share a mutable foot position or pair of pigments.
    private var ray: RayDab? = null
    internal fun rayDab(): RayDab = ray ?: RayDab().also { ray = it }

    internal class RayDab {
        var x = 0f
        var y = 0f
        var z = 0f
        val colors = FloatArray(6)
    }

    /** Base-pinned, upright glow stroke. Retain the atlas cell of the original
     * seed even when indoor culling moves this quad into a different slot. */
    internal fun addRay(dab: RayDab, alongX: Float, alongY: Float, width: Float, length: Float, cell: Int) {
        val x = dab.x + 0f // Same base offset as adding Vec3(0, dy, 0), including signed zero.
        val y = dab.y
        val z = dab.z + 0f
        val dist = sqrt(x * x + y * y + z * z)
        val valid = dist > 1e-6f && dist.isFinite()
        val nx = if (valid) -x / dist else 0f
        val ny = if (valid) -y / dist else 1f
        val nz = if (valid) -z / dist else 0f
        val rx = alongY * nz - 0f * ny
        val ry = 0f * nx - alongX * nz
        val rz = alongX * ny - alongY * nx
        val normSq = rx * rx + ry * ry + rz * rz
        val side = sqrt(normSq)
        val fallback = normSq < 1e-4f
        val hw = width * .5f
        val hl = length * .5f
        val ax = if (fallback) hw else rx / side * hw
        val ay = if (fallback) 0f else ry / side * hw
        val az = if (fallback) 0f else rz / side * hw
        val bx = alongX * hl
        val by = alongY * hl
        val cx = x + bx
        val cy = y + by
        val uv = BrushAtlas.uvForCell(cell)
        val rgb = dab.colors
        val r = rgb[0]
        val g = rgb[1]
        val b = rgb[2]
        val r2 = rgb[3]
        val g2 = rgb[4]
        val b2 = rgb[5]
        val start = vertexCount
        addVertex(cx - ax - bx, cy - ay - by, z - az, nx, ny, nz, uv.u0, uv.v0, r, g, b)
        addVertex(cx + ax - bx, cy + ay - by, z + az, nx, ny, nz, uv.u1, uv.v0,
            lerp(r, r2, .45f), lerp(g, g2, .45f), lerp(b, b2, .45f))
        addVertex(cx + ax + bx, cy + ay + by, z + az, nx, ny, nz, uv.u1, uv.v1, r2, g2, b2)
        addVertex(cx - ax + bx, cy - ay + by, z - az, nx, ny, nz, uv.u0, uv.v1,
            lerp(r, r2, .72f), lerp(g, g2, .72f), lerp(b, b2, .72f))
        addQuadIndices(start, start + 1, start + 2, start + 3)
    }

    /** Packs sRGB [Rgb] into an unpacked linear-space RGBA quadruplet (or raw linear when [alreadyLinear]=true). */
    fun addVertex(
        px: Float, py: Float, pz: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        c: Rgb,
        a: Float = 1f,
        alreadyLinear: Boolean = false,
    ): Int = addVertex(px, py, pz, nx, ny, nz, u, v, c.r, c.g, c.b, a, alreadyLinear)

    private fun addVertex(
        px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float,
        u: Float, v: Float, red: Float, green: Float, blue: Float,
        a: Float = 1f, alreadyLinear: Boolean = false,
    ): Int {
        if (streamingCount != 0) {
            val i = vertexCount++
            var offset = i * 12
            scratch[offset++] = px
            scratch[offset++] = py
            scratch[offset++] = pz
            scratch[offset++] = nx
            scratch[offset++] = ny
            scratch[offset++] = nz
            scratch[offset++] = u
            scratch[offset++] = 1f - v
            scratch[offset++] = if (alreadyLinear) max(0f, red) else Transfer.linear(red)
            scratch[offset++] = if (alreadyLinear) max(0f, green) else Transfer.linear(green)
            scratch[offset++] = if (alreadyLinear) max(0f, blue) else Transfer.linear(blue)
            scratch[offset] = clamp01(a)
            return i
        }
        ensureVerts(1)
        val i = vertexCount++
        val p3 = i * 3
        pos[p3] = px; pos[p3 + 1] = py; pos[p3 + 2] = pz
        nrm[p3] = nx; nrm[p3 + 1] = ny; nrm[p3 + 2] = nz
        val u2 = i * 2
        uv[u2] = u; uv[u2 + 1] = 1f - v // PICO Unlit samples from the lower left, bitmap rows start at the top.
        val c4 = i * 4
        if (alreadyLinear) {
            col[c4] = max(0f, red)
            col[c4 + 1] = max(0f, green)
            col[c4 + 2] = max(0f, blue)
        } else {
            col[c4] = OilColor.srgbToLinear(red)
            col[c4 + 1] = OilColor.srgbToLinear(green)
            col[c4 + 2] = OilColor.srgbToLinear(blue)
        }
        col[c4 + 3] = clamp01(a)
        if (px < minX) minX = px; if (px > maxX) maxX = px
        if (py < minY) minY = py; if (py > maxY) maxY = py
        if (pz < minZ) minZ = pz; if (pz > maxZ) maxZ = pz
        return i
    }

    fun addTri(i0: Int, i1: Int, i2: Int) {
        ensureIndices(3)
        val k = indexCount
        indices[k] = i0; indices[k + 1] = i1; indices[k + 2] = i2
        indexCount = k + 3
    }

    fun addQuadIndices(i0: Int, i1: Int, i2: Int, i3: Int) {
        if (streamingCount != 0) {
            indexCount += 6
            return
        }
        ensureIndices(6)
        val k = indexCount
        indices[k] = i0; indices[k + 1] = i1; indices[k + 2] = i2
        indices[k + 3] = i0; indices[k + 4] = i2; indices[k + 5] = i3
        indexCount = k + 6
    }

    /**
     * Adds an oriented 3D impasto oil-paint brushstroke quad with two-tone pigment streak (`c1` -> `c2`).
     * [along] runs along stroke length (V), [across] runs across stroke width (U).
     * When [basePinned] is true, the stroke starts at [center] and extends full [length] along [along].
     */
    fun addDab(
        center: Vec3,
        along: Vec3,
        across: Vec3,
        normal: Vec3,
        width: Float,
        length: Float,
        cell: Int,
        c1: Rgb,
        c2: Rgb,
        flipU: Boolean = false,
        flipV: Boolean = false,
        basePinned: Boolean = false,
        alpha: Float = 1f,
        alreadyLinear: Boolean = false,
    ) {
        val hw = width * 0.5f
        val hl = length * 0.5f
        val ax = across.x * hw; val ay = across.y * hw; val az = across.z * hw
        val bx = along.x * hl; val by = along.y * hl; val bz = along.z * hl
        val cx = if (basePinned) center.x + bx else center.x
        val cy = if (basePinned) center.y + by else center.y
        val cz = if (basePinned) center.z + bz else center.z

        val cellUv = BrushAtlas.uvForCell(cell)
        val u0 = if (flipU) cellUv.u1 else cellUv.u0
        val u1 = if (flipU) cellUv.u0 else cellUv.u1
        val v0 = if (flipV) cellUv.v1 else cellUv.v0
        val v1 = if (flipV) cellUv.v0 else cellUv.v1

        val colB = c1.mix(c2, 0.45f)
        val colD = c1.mix(c2, 0.72f)

        val i0 = addVertex(cx - ax - bx, cy - ay - by, cz - az - bz, normal.x, normal.y, normal.z, u0, v0, c1, alpha, alreadyLinear)
        val i1 = addVertex(cx + ax - bx, cy + ay - by, cz + az - bz, normal.x, normal.y, normal.z, u1, v0, colB, alpha, alreadyLinear)
        val i2 = addVertex(cx + ax + bx, cy + ay + by, cz + az + bz, normal.x, normal.y, normal.z, u1, v1, c2, alpha, alreadyLinear)
        val i3 = addVertex(cx - ax + bx, cy - ay + by, cz - az + bz, normal.x, normal.y, normal.z, u0, v1, colD, alpha, alreadyLinear)
        addQuadIndices(i0, i1, i2, i3)
    }

    /**
     * Adds a gently arched 3D brushstroke (6 vertices, 4 triangles) for rich volumetric pine boughs,
     * arching fern fronds, and foreground hero foliage that stay sculptural from every 6DoF VR angle.
     */
    fun addArchedDab(
        center: Vec3,
        along: Vec3,
        across: Vec3,
        normal: Vec3,
        width: Float,
        length: Float,
        archLift: Float,
        cell: Int,
        c1: Rgb,
        c2: Rgb,
        flipU: Boolean = false,
        basePinned: Boolean = false,
    ) {
        val hw = width * 0.5f
        val hl = length * 0.5f
        val ax = across.x * hw; val ay = across.y * hw; val az = across.z * hw
        val bx = along.x * hl; val by = along.y * hl; val bz = along.z * hl
        val cx = if (basePinned) center.x + bx else center.x
        val cy = if (basePinned) center.y + by else center.y
        val cz = if (basePinned) center.z + bz else center.z
        val lx = normal.x * archLift; val ly = normal.y * archLift; val lz = normal.z * archLift

        val cellUv = BrushAtlas.uvForCell(cell)
        val u0 = if (flipU) cellUv.u1 else cellUv.u0
        val u1 = if (flipU) cellUv.u0 else cellUv.u1
        val v0 = cellUv.v0
        val vm = (cellUv.v0 + cellUv.v1) * 0.5f
        val v1 = cellUv.v1

        val colM = c1.mix(c2, 0.55f)

        val i0 = addVertex(cx - ax - bx, cy - ay - by, cz - az - bz, normal.x, normal.y, normal.z, u0, v0, c1)
        val i1 = addVertex(cx + ax - bx, cy + ay - by, cz + az - bz, normal.x, normal.y, normal.z, u1, v0, c1)
        val i2 = addVertex(cx - ax * 1.06f + lx, cy - ay * 1.06f + ly, cz - az * 1.06f + lz, normal.x, normal.y, normal.z, u0, vm, colM)
        val i3 = addVertex(cx + ax * 1.06f + lx, cy + ay * 1.06f + ly, cz + az * 1.06f + lz, normal.x, normal.y, normal.z, u1, vm, colM)
        val i4 = addVertex(cx - ax * 0.88f + bx, cy - ay * 0.88f + by, cz - az * 0.88f + bz, normal.x, normal.y, normal.z, u0, v1, c2)
        val i5 = addVertex(cx + ax * 0.88f + bx, cy + ay * 0.88f + by, cz + az * 0.88f + bz, normal.x, normal.y, normal.z, u1, v1, c2)

        addQuadIndices(i0, i1, i3, i2)
        addQuadIndices(i2, i3, i5, i4)
    }

    /** Adds a surface-lying brushstroke (`lie = 1`) tangent to [surfaceNormal] along [dirHint]. */
    fun addSurfaceDab(
        pos: Vec3,
        surfaceNormal: Vec3,
        dirHint: Vec3,
        heightOffset: Float,
        width: Float,
        length: Float,
        cell: Int,
        c1: Rgb,
        c2: Rgb,
        flipU: Boolean = false,
        flipV: Boolean = false,
        alreadyLinear: Boolean = false,
    ) {
        val nn = surfaceNormal.normalized()
        val proj = dirHint - nn * dirHint.dot(nn)
        val along = if (proj.lengthSq() > 1e-6f) proj.normalized() else (nn cross Vec3(1f, 0f, 0f)).normalized()
        val across = (nn cross along).normalized()
        addDab(
            center = pos + nn * heightOffset,
            along = along,
            across = across,
            normal = nn,
            width = width,
            length = length,
            cell = cell,
            c1 = c1,
            c2 = c2,
            flipU = flipU,
            flipV = flipV,
            alreadyLinear = alreadyLinear,
        )
    }

    /** Adds a tapered tubular mesh (tree trunk or branch) with per-vertex color callback. */
    fun addTube(
        points: List<Vec3>,
        radii: List<Float>,
        sides: Int,
        colorFn: (world: Vec3, normal: Vec3, t: Float, angle: Float) -> Rgb,
    ) {
        if (points.size < 2) return
        val baseIdx = vertexCount
        var ref = Vec3(1f, 0f, 0.3f).normalized()
        for (i in points.indices) {
            val prev = points[max(0, i - 1)]
            val next = points[min(points.lastIndex, i + 1)]
            val tangent = (next - prev).normalized()
            var right = ref - tangent * ref.dot(tangent)
            if (right.lengthSq() < 1e-6f) right = (tangent cross Vec3(0f, 0f, 1f))
            right = right.normalized()
            ref = right
            val binorm = (tangent cross right).normalized()
            val t = i.toFloat() / (points.size - 1)
            val rad = radii[i]
            val p = points[i]
            for (s in 0 until sides) {
                val ang = s.toFloat() / sides * (2f * PI.toFloat())
                val ca = cos(ang); val sa = sin(ang)
                val n = Vec3(right.x * ca + binorm.x * sa, right.y * ca + binorm.y * sa, right.z * ca + binorm.z * sa).normalized()
                val wp = Vec3(p.x + n.x * rad, p.y + n.y * rad, p.z + n.z * rad)
                val c = colorFn(wp, n, t, ang)
                addVertex(wp.x, wp.y, wp.z, n.x, n.y, n.z, s.toFloat() / sides, t, c)
            }
        }
        for (i in 0 until points.size - 1) {
            for (s in 0 until sides) {
                val a = baseIdx + i * sides + s
                val b = baseIdx + i * sides + (s + 1) % sides
                val c = baseIdx + (i + 1) * sides + s
                val d = baseIdx + (i + 1) * sides + (s + 1) % sides
                addTri(a, b, c)
                addTri(b, d, c)
            }
        }
    }

    /** Adds an axis-aligned or Y-rotated solid painted box (used for cabin shell, furniture, lantern frame). */
    fun addBox(
        center: Vec3,
        sx: Float, sy: Float, sz: Float,
        rotY: Float = 0f,
        rotation: Quat? = null,
        colorFn: (world: Vec3, normal: Vec3) -> Rgb,
    ) {
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val q = rotation ?: if (rotY != 0f) Quat.fromYaw(rotY) else Quat.IDENTITY
        val faces = arrayOf(
            Pair(Vec3(0f, 0f, 1f), arrayOf(Vec3(-hx, -hy, hz), Vec3(hx, -hy, hz), Vec3(hx, hy, hz), Vec3(-hx, hy, hz))),
            Pair(Vec3(0f, 0f, -1f), arrayOf(Vec3(hx, -hy, -hz), Vec3(-hx, -hy, -hz), Vec3(-hx, hy, -hz), Vec3(hx, hy, -hz))),
            Pair(Vec3(1f, 0f, 0f), arrayOf(Vec3(hx, -hy, hz), Vec3(hx, -hy, -hz), Vec3(hx, hy, -hz), Vec3(hx, hy, hz))),
            Pair(Vec3(-1f, 0f, 0f), arrayOf(Vec3(-hx, -hy, -hz), Vec3(-hx, -hy, hz), Vec3(-hx, hy, hz), Vec3(-hx, hy, -hz))),
            Pair(Vec3(0f, 1f, 0f), arrayOf(Vec3(-hx, hy, hz), Vec3(hx, hy, hz), Vec3(hx, hy, -hz), Vec3(-hx, hy, -hz))),
            Pair(Vec3(0f, -1f, 0f), arrayOf(Vec3(-hx, -hy, -hz), Vec3(hx, -hy, -hz), Vec3(hx, -hy, hz), Vec3(-hx, -hy, hz))),
        )
        for ((ln, corners) in faces) {
            val wn = q.rotate(ln).normalized()
            val vIdx = IntArray(4)
            for (k in 0 until 4) {
                val wp = center + q.rotate(corners[k])
                val u = if (k == 1 || k == 2) 1f else 0f
                val v = if (k >= 2) 1f else 0f
                vIdx[k] = addVertex(wp.x, wp.y, wp.z, wn.x, wn.y, wn.z, u, v, colorFn(wp, wn))
            }
            addQuadIndices(vIdx[0], vIdx[1], vIdx[2], vIdx[3])
        }
    }

    /** Adds an inward-facing or outward-facing UV sphere (for equirectangular sky dome & cabin props). */
    fun addSphere(
        center: Vec3,
        radius: Float,
        rings: Int,
        segments: Int,
        inward: Boolean = false,
        deform: ((Vec3) -> Vec3)? = null,
        colorFn: (world: Vec3, normal: Vec3) -> Rgb = { _, _ -> Rgb(1f, 1f, 1f) },
    ) {
        val base = vertexCount
        for (r in 0..rings) {
            val v = r.toFloat() / rings
            val phi = v * PI.toFloat()
            val sp = sin(phi)
            val cp = cos(phi)
            for (s in 0..segments) {
                val u = s.toFloat() / segments
                val theta = u * 2f * PI.toFloat()
                val dx = cos(theta) * sp
                val dy = cp
                val dz = sin(theta) * sp
                val wp = if (deform == null) Vec3(center.x + dx * radius, center.y + dy * radius, center.z + dz * radius)
                    else center + deform(Vec3(dx, dy, dz)) * radius
                val n = if (inward) Vec3(-dx, -dy, -dz) else Vec3(dx, dy, dz)
                val c = colorFn(wp, n)
                addVertex(wp.x, wp.y, wp.z, n.x, n.y, n.z, u, v, c)
            }
        }
        val stride = segments + 1
        for (r in 0 until rings) {
            for (s in 0 until segments) {
                val a = base + r * stride + s
                val b = a + 1
                val c = a + stride
                val d = c + 1
                if (inward) {
                    addTri(a, b, c)
                    addTri(b, d, c)
                } else {
                    addTri(a, c, b)
                    addTri(b, c, d)
                }
            }
        }
    }

    fun boundsCenter(): Vec3 {
        if (vertexCount == 0) return Vec3.ZERO
        return Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
    }

    fun boundsHalf(pad: Float = 0.05f): Vec3 {
        if (vertexCount == 0) return Vec3(1f, 1f, 1f)
        return Vec3(
            max((maxX - minX) * 0.5f + pad, 0.05f),
            max((maxY - minY) * 0.5f + pad, 0.05f),
            max((maxZ - minZ) * 0.5f + pad, 0.05f),
        )
    }

    fun expandBounds(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float) {
        minX = min(minX, cx - hx); maxX = max(maxX, cx + hx)
        minY = min(minY, cy - hy); maxY = max(maxY, cy + hy)
        minZ = min(minZ, cz - hz); maxZ = max(maxZ, cz + hz)
    }

    fun clearForRewrite() {
        dirtyFloats = max(dirtyFloats, vertexCount * 12)
        vertexCount = 0
        indexCount = 0
    }
}
