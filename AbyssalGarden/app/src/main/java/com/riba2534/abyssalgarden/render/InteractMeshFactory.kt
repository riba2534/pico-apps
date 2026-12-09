package com.riba2534.abyssalgarden.render

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates ultra-lightweight procedural `ABYM` v1 payloads (< 1,300 tris total) in memory for
 * dual-hand bioluminescent wisps, volumetric dive torch cone, and gossamer sonar ripple shells.
 * Runs off the main thread on `Dispatchers.Default` in < 4 ms and reuses [BinaryMeshLoader].
 */
object InteractMeshFactory {

    private class MeshBuilder(private val name: String) {
        private val verts = FloatArray(16384)
        private var vFloats = 0
        private val indices = IntArray(16384)
        private var iCount = 0
        private var minX = Float.POSITIVE_INFINITY
        private var minY = Float.POSITIVE_INFINITY
        private var minZ = Float.POSITIVE_INFINITY
        private var maxX = Float.NEGATIVE_INFINITY
        private var maxY = Float.NEGATIVE_INFINITY
        private var maxZ = Float.NEGATIVE_INFINITY

        val vertexCount: Int get() = vFloats / 12

        fun addVertex(
            px: Float, py: Float, pz: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, a: Float,
            u: Float, v: Float,
        ): Int {
            val idx = vertexCount
            if (px < minX) minX = px; if (px > maxX) maxX = px
            if (py < minY) minY = py; if (py > maxY) maxY = py
            if (pz < minZ) minZ = pz; if (pz > maxZ) maxZ = pz
            val base = vFloats
            verts[base] = px; verts[base + 1] = py; verts[base + 2] = pz
            verts[base + 3] = nx; verts[base + 4] = ny; verts[base + 5] = nz
            verts[base + 6] = r; verts[base + 7] = g; verts[base + 8] = b; verts[base + 9] = a
            verts[base + 10] = u; verts[base + 11] = v
            vFloats += 12
            return idx
        }

        fun addTri(a: Int, b: Int, c: Int) {
            indices[iCount++] = a
            indices[iCount++] = b
            indices[iCount++] = c
        }

        fun addQuad(a: Int, b: Int, c: Int, d: Int) {
            addTri(a, b, c)
            addTri(a, c, d)
        }

        fun build(padExtent: Float = 0.05f): AbymPayload {
            val vc = vertexCount
            val ic = iCount
            val stride = 48
            val headerBytes = 44
            val vbBytes = vc * stride
            val ibBytes = ic * 4
            val raw = ByteArray(headerBytes + vbBytes + ibBytes)
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            val cz = (minZ + maxZ) * 0.5f
            val hx = (maxX - minX) * 0.5f + padExtent
            val hy = (maxY - minY) * 0.5f + padExtent
            val hz = (maxZ - minZ) * 0.5f + padExtent

            raw[0] = 'A'.code.toByte()
            raw[1] = 'B'.code.toByte()
            raw[2] = 'Y'.code.toByte()
            raw[3] = 'M'.code.toByte()
            bb.position(4)
            bb.putInt(1) // version
            bb.putInt(0) // flags = 0 (POS+NORM+COL+UV0)
            bb.putInt(vc)
            bb.putInt(ic)
            bb.putFloat(cx); bb.putFloat(cy); bb.putFloat(cz)
            bb.putFloat(hx); bb.putFloat(hy); bb.putFloat(hz)

            for (i in 0 until vFloats) bb.putFloat(verts[i])
            for (i in 0 until ic) bb.putInt(indices[i])

            return AbymPayload(
                name = name,
                flags = 0,
                strideBytes = stride,
                vertexCount = vc,
                indexCount = ic,
                centerX = cx, centerY = cy, centerZ = cz,
                halfX = hx, halfY = hy, halfZ = hz,
                rawBytes = raw,
                vertexByteOffset = headerBytes,
                vertexByteLength = vbBytes,
                indexByteOffset = headerBytes + vbBytes,
                indexByteLength = ibBytes,
            )
        }
    }

    /**
     * Hand fingertip bioluminescent pearl core (r=2.2cm) + 8 orbiting plankton motes +
     * optional delicate 22cm directional water-current filament for Left-Hand steer mode.
     */
    fun buildHandWispPayload(name: String, includeSteerFilament: Boolean): AbymPayload {
        val mb = MeshBuilder(name)
        // 1. Core bioluminescent pearl orb (12 x 8 UV sphere, mode = 0.1, part = 0.1)
        appendUvSphere(mb, radius = 0.022f, lonSegs = 12, latSegs = 8, mode = 0.10f, part = 0.10f, seed = 0f)

        // 2. 8 orbiting bioluminescent plankton motes (tiny octahedra displaced in vertex shader)
        for (m in 0 until 8) {
            val seed = (m + 0.5f) / 8f
            appendOctahedron(mb, radius = 0.0038f, mode = 0.10f, part = 0.65f, seed = seed)
        }

        // 3. Optional left-hand directional water-current filament (angled +12° matching wrist steer)
        if (includeSteerFilament) {
            val dirY = 0.2079117f
            val dirZ = -0.9781476f
            val upY = 0.9781476f
            val upZ = 0.2079117f
            val segs = 8
            val startD = 0.032f
            val endD = 0.24f
            val r0 = 0.0045f
            val r1 = 0.0012f
            val base = mb.vertexCount
            for (ring in 0..1) {
                val t = ring.toFloat()
                val dist = startD + (endD - startD) * t
                val r = r0 + (r1 - r0) * t
                val cy = dirY * dist
                val cz = dirZ * dist
                for (i in 0..segs) {
                    val u = i.toFloat() / segs
                    val ang = u * (2.0 * PI).toFloat()
                    val ca = cos(ang)
                    val sa = sin(ang)
                    val nx = ca
                    val ny = sa * upY
                    val nz = sa * upZ
                    mb.addVertex(
                        px = nx * r, py = cy + ny * r, pz = cz + nz * r,
                        nx = nx, ny = ny, nz = nz,
                        r = 0.10f, g = 0.92f, b = 0f, a = 1f,
                        u = u, v = t,
                    )
                }
            }
            val row = segs + 1
            for (i in 0 until segs) {
                val a = base + i
                val b = base + i + 1
                val c = base + row + i + 1
                val d = base + row + i
                mb.addQuad(a, b, c, d)
            }
        }
        // Generous bounds so orbiting motes and velocity lag trail never frustum-cull
        return mb.build(padExtent = 0.35f)
    }

    /** Soft volumetric dive torch cone extending 5.2m along local -Z (mode = 0.50). */
    fun buildTorchConePayload(name: String = "DiveTorchCone"): AbymPayload {
        val mb = MeshBuilder(name)
        val segs = 16
        val rings = 5
        val zStart = -0.04f
        val zEnd = -5.2f
        val rStart = 0.045f
        val rEnd = 1.18f
        val base = mb.vertexCount
        for (j in 0..rings) {
            val v = j.toFloat() / rings
            val z = zStart + (zEnd - zStart) * v
            val r = rStart + (rEnd - rStart) * v
            for (i in 0..segs) {
                val u = i.toFloat() / segs
                val ang = u * (2.0 * PI).toFloat()
                val ca = cos(ang)
                val sa = sin(ang)
                // Outward cone normal tilted slightly toward +Z
                val nLen = sqrt(1f + 0.22f * 0.22f)
                mb.addVertex(
                    px = ca * r, py = sa * r, pz = z,
                    nx = ca / nLen, ny = sa / nLen, nz = 0.22f / nLen,
                    r = 0.50f, g = 0f, b = 0f, a = 1f,
                    u = u, v = v,
                )
            }
        }
        val row = segs + 1
        for (j in 0 until rings) {
            for (i in 0 until segs) {
                val a = base + j * row + i
                val b = base + j * row + i + 1
                val c = base + (j + 1) * row + i + 1
                val d = base + (j + 1) * row + i
                mb.addQuad(a, b, c, d)
            }
        }
        return mb.build(padExtent = 0.15f)
    }

    /** Smooth unit sphere shell (24 x 16 = 768 tris) scaled to active sonar wave radius (mode = 0.90). */
    fun buildSonarShellPayload(name: String = "SonarRippleShell"): AbymPayload {
        val mb = MeshBuilder(name)
        appendUvSphere(mb, radius = 1f, lonSegs = 24, latSegs = 16, mode = 0.90f, part = 0f, seed = 0f)
        return mb.build(padExtent = 0.08f)
    }

    private fun appendUvSphere(
        mb: MeshBuilder,
        radius: Float,
        lonSegs: Int,
        latSegs: Int,
        mode: Float,
        part: Float,
        seed: Float,
    ) {
        val base = mb.vertexCount
        for (j in 0..latSegs) {
            val v = j.toFloat() / latSegs
            val theta = v * PI.toFloat()
            val sinT = sin(theta)
            val cosT = cos(theta)
            for (i in 0..lonSegs) {
                val u = i.toFloat() / lonSegs
                val phi = u * (2.0 * PI).toFloat()
                val nx = sinT * cos(phi)
                val ny = cosT
                val nz = sinT * sin(phi)
                mb.addVertex(
                    px = nx * radius, py = ny * radius, pz = nz * radius,
                    nx = nx, ny = ny, nz = nz,
                    r = mode, g = part, b = seed, a = 1f,
                    u = u, v = v,
                )
            }
        }
        val row = lonSegs + 1
        for (j in 0 until latSegs) {
            for (i in 0 until lonSegs) {
                val a = base + j * row + i
                val b = base + j * row + i + 1
                val c = base + (j + 1) * row + i + 1
                val d = base + (j + 1) * row + i
                mb.addQuad(a, d, c, b)
            }
        }
    }

    private fun appendOctahedron(
        mb: MeshBuilder,
        radius: Float,
        mode: Float,
        part: Float,
        seed: Float,
    ) {
        val top = mb.addVertex(0f, radius, 0f, 0f, 1f, 0f, mode, part, seed, 1f, 0.5f, 0f)
        val bot = mb.addVertex(0f, -radius, 0f, 0f, -1f, 0f, mode, part, seed, 1f, 0.5f, 1f)
        val px = mb.addVertex(radius, 0f, 0f, 1f, 0f, 0f, mode, part, seed, 1f, 0f, 0.5f)
        val nz = mb.addVertex(0f, 0f, -radius, 0f, 0f, -1f, mode, part, seed, 1f, 0.25f, 0.5f)
        val nx = mb.addVertex(-radius, 0f, 0f, -1f, 0f, 0f, mode, part, seed, 1f, 0.5f, 0.5f)
        val pz = mb.addVertex(0f, 0f, radius, 0f, 0f, 1f, mode, part, seed, 1f, 0.75f, 0.5f)

        mb.addTri(top, px, nz); mb.addTri(top, nz, nx)
        mb.addTri(top, nx, pz); mb.addTri(top, pz, px)
        mb.addTri(bot, nz, px); mb.addTri(bot, nx, nz)
        mb.addTri(bot, pz, nx); mb.addTri(bot, px, pz)
    }
}
